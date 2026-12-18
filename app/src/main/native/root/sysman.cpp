#include "sysman.h"
#include "jni_utils.h"
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <cstdint>
#include <cinttypes>
#include <cctype>
#include <cerrno>
#include <fstream>
#include <sstream>
#include <string>
#include <vector>
#include <set>
#include <mutex>
#include <algorithm>
#include <dirent.h>
#include <unistd.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <signal.h>
#include <android/log.h>

#define LOG_TAG "SysMan"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

#define THERMAL_WARN 55
#define THERMAL_CRIT 65
#define THERMAL_EMERG 75

using namespace sysman;

static std::mutex g_state_mutex;
static bool g_initialized = false;
static int g_poll_interval = 2000;
static int g_thermal_warn = THERMAL_WARN;
static int g_thermal_crit = THERMAL_CRIT;
static std::mutex g_whitelist_mutex;
static std::mutex g_frozen_mutex;
static std::set<int> g_frozen_pids;
static std::vector<std::string> g_whitelist;
static std::vector<std::string> g_chat_whitelist;
static std::string g_device_id;

static bool parseKbLine(const char* line, const char* key, int64_t& out) {
    if(!line || !key) return false;
    size_t klen = strlen(key);
    if(strncmp(line, key, klen) != 0) return false;
    const char* p = line + klen;
    while(*p == ' ' || *p == '\t') p++;
    char* endptr = nullptr;
    long long val = strtoll(p, &endptr, 10);
    if(endptr == p) return false;
    out = static_cast<int64_t>(val);
    return true;
}

static bool parseStateChar(const char* line, char& out) {
    if(!line) return false;
    if(strncmp(line, "State:", 6) != 0) return false;
    if(strlen(line) <= 7) return false;
    char parsed = '\0';
    if(sscanf(line + 6, " %c", &parsed) == 1) {
        out = parsed;
        return true;
    }
    return false;
}

static int getCpuCount() {
    long n = sysconf(_SC_NPROCESSORS_CONF);
    if(n < 1) {
        int counted = 0;
        for(int i = 0; i < 128; i++) {
            char path[64];
            snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d", i);
            struct stat st;
            if(stat(path, &st) == 0) {
                counted++;
            } else {
                break;
            }
        }
        return counted > 0 ? counted : 1;
    }
    if(n > 128) n = 128;
    return static_cast<int>(n);
}

static std::string formatCpuRange(int maxIdx) {
    if(maxIdx <= 0) return "0";
    return "0-" + std::to_string(maxIdx);
}

static int selectAvailableFreq(const char* availPath, int targetFreq, bool pickMin, bool pickMax) {
    if(!availPath) return -1;
    std::ifstream f(availPath);
    if(!f.is_open()) return -1;
    std::vector<int> freqs;
    int val = 0;
    while(f >> val) {
        if(val > 0) freqs.push_back(val);
    }
    if(freqs.empty()) return -1;
    std::sort(freqs.begin(), freqs.end());
    if(pickMin) return freqs.front();
    if(pickMax) return freqs.back();
    int best = freqs.front();
    for(int freq : freqs) {
        if(freq <= targetFreq) {
            best = freq;
        } else {
            break;
        }
    }
    return best;
}

static bool isGovernorAvailable(const char* availPath, const char* gov) {
    if(!availPath || !gov) return false;
    std::ifstream f(availPath);
    if(!f.is_open()) return false;
    std::string tok;
    while(f >> tok) {
        if(tok == gov) return true;
    }
    return false;
}

static int readThermalZoneByType(const std::vector<std::string>& keywords) {
    jni_utils::ScopedDir dir("/sys/class/thermal");
    if(!dir) return 0;

    int maxTemp = 0;
    struct dirent* entry;
    while((entry = readdir(dir.get()))) {
        if(strncmp(entry->d_name, "thermal_zone", 12) != 0) continue;

        char typePath[256];
        snprintf(typePath, sizeof(typePath), "/sys/class/thermal/%s/type", entry->d_name);
        std::ifstream tf(typePath);
        if(!tf.is_open()) continue;
        std::string zoneType;
        std::getline(tf, zoneType);
        std::transform(zoneType.begin(), zoneType.end(), zoneType.begin(),
            [](unsigned char c) { return static_cast<char>(std::tolower(c)); });

        bool matched = false;
        for(const auto& kw : keywords) {
            if(zoneType.find(kw) != std::string::npos) {
                matched = true;
                break;
            }
        }
        if(!matched) continue;

        char tempPath[256];
        snprintf(tempPath, sizeof(tempPath), "/sys/class/thermal/%s/temp", entry->d_name);
        int raw = readIntFromFile(tempPath);
        if(raw > 0) {
            int tempC = (raw >= 1000) ? (raw / 1000) : raw;
            if(tempC > maxTemp) {
                maxTemp = tempC;
            }
        }
    }
    return maxTemp;
}

bool sysman::writeSys(const char* path, const char* val) {
    if(!path || !val) return false;
    int fd = open(path, O_WRONLY | O_CLOEXEC);
    if(fd >= 0) {
        size_t len = strlen(val);
        ssize_t written = write(fd, val, len);
        bool ok = (written >= 0 && (size_t)written == len);
        if(!ok) {
            LOGW("writeSys: short write to %s (%zd/%zu)", path, written, len);
        }
        close(fd);
        return ok;
    } else {
        LOGW("writeSys failed: %s", path);
        return false;
    }
}

bool sysman::fileExists(const char* path) {
    if(!path) return false;
    struct stat st;
    return stat(path, &st) == 0;
}

int sysman::readIntFromFile(const char* path) {
    if(!path) return -1;
    FILE* f = fopen(path, "r");
    if(!f) return -1;
    int val = -1;
    if(fscanf(f, "%d", &val) != 1) {
        val = -1;
    }
    fclose(f);
    return val;
}

void sysman::logMessage(const char* tag, const char* msg) {
    if(!tag || !msg) return;
    LOGI("[%s] %s", tag, msg);
}

static ProcessInfo getProcessByPidWithFg(int pid, int fgPid) {
    ProcessInfo info;
    memset(&info, 0, sizeof(info));
    info.pid = pid;

    char path[256];
    snprintf(path, sizeof(path), "/proc/%d/cmdline", pid);
    FILE* f = fopen(path, "r");
    if(f) {
        if(fgets(info.name, sizeof(info.name), f)) {
            char* p = info.name;
            while(*p) { if(*p == '\0' || *p == '\n') break; p++; }
            *p = '\0';
        }
        fclose(f);
    }

    snprintf(path, sizeof(path), "/proc/%d/oom_score", pid);
    info.oom_score = readIntFromFile(path);

    snprintf(path, sizeof(path), "/proc/%d/status", pid);
    f = fopen(path, "r");
    if(f) {
        char line[256];
        while(fgets(line, sizeof(line), f)) {
            if(parseKbLine(line, "VmRSS:", info.rss_kb)) break;
            if(sscanf(line, "Uid: %d", &info.uid) == 1) continue;
        }
        fclose(f);
    }

    {
        std::lock_guard<std::mutex> lock(g_whitelist_mutex);
        for(const auto& pkg : g_chat_whitelist) {
            if(strstr(info.name, pkg.c_str())) {
                info.is_chat_app = true;
                break;
            }
        }
    }

    info.is_foreground = (fgPid > 0 && pid == fgPid);
    info.is_system = (info.uid < 10000);

    return info;
}

ProcessInfo sysman::getProcessByPid(int pid) {
    return getProcessByPidWithFg(pid, findForegroundPid());
}

std::vector<ProcessInfo> sysman::scanProcesses() {
    std::vector<ProcessInfo> procs;
    int fgPid = findForegroundPid();
    jni_utils::ScopedDir dir("/proc");
    if(!dir) return procs;

    struct dirent* entry;
    while((entry = readdir(dir.get()))) {
        if(entry->d_type != DT_DIR) continue;
        int pid = atoi(entry->d_name);
        if(pid <= 0) continue;
        procs.push_back(getProcessByPidWithFg(pid, fgPid));
    }

    std::sort(procs.begin(), procs.end(),
        [](const ProcessInfo& a, const ProcessInfo& b) {
            return a.rss_kb > b.rss_kb;
        });

    return procs;
}

static bool isExcludedForegroundProcess(int pid) {
    if(pid <= 1) return true;

    char path[256];
    snprintf(path, sizeof(path), "/proc/%d/status", pid);
    FILE* sf = fopen(path, "r");
    if(!sf) return true;
    int uid = -1;
    char line[256];
    while(fgets(line, sizeof(line), sf)) {
        if(sscanf(line, "Uid: %d", &uid) == 1) break;
    }
    fclose(sf);
    if(uid < 10000) return true;

    snprintf(path, sizeof(path), "/proc/%d/cmdline", pid);
    FILE* cf = fopen(path, "r");
    if(!cf) return true;
    char cmdline[256];
    cmdline[0] = '\0';
    size_t n = fread(cmdline, 1, sizeof(cmdline) - 1, cf);
    fclose(cf);
    cmdline[n] = '\0';
    if(cmdline[0] == '\0') return true;
    if(strcmp(cmdline, "init") == 0 || strcmp(cmdline, "/init") == 0 ||
       strcmp(cmdline, "system_server") == 0 || strstr(cmdline, "system_server") != nullptr) {
        return true;
    }
    return false;
}

int sysman::findForegroundPid() {
    jni_utils::ScopedDir dir("/proc");
    if(!dir) return 0;

    int best_pid = 0;
    int best_score = 1000;
    struct dirent* entry;
    while((entry = readdir(dir.get()))) {
        if(entry->d_type != DT_DIR) continue;
        int pid = atoi(entry->d_name);
        if(pid <= 1) continue;

        char path[256];
        snprintf(path, sizeof(path), "/proc/%d/oom_score_adj", pid);
        int score = readIntFromFile(path);
        if(score >= 0 && score < best_score) {
            if(isExcludedForegroundProcess(pid)) continue;
            best_score = score;
            best_pid = pid;
            if(best_score == 0) break;
        }
    }
    return best_pid;
}

bool sysman::isAppInForeground(const char* package) {
    if(!package || package[0] == '\0') return false;
    int fg_pid = findForegroundPid();
    if(fg_pid <= 0) return false;
    ProcessInfo info = getProcessByPid(fg_pid);
    return strstr(info.name, package) != nullptr;
}

static const char* CGROUP_ROOT = "/dev/cgroup";
static const char* CGROUP_FROZEN = "/dev/cgroup/frozen";

static bool hasCgroup2() {
    return fileExists("/sys/fs/cgroup/cgroup.controllers");
}

static bool hasCgroupV1() {
    return fileExists(CGROUP_ROOT) || fileExists("/dev/cpuctl");
}

void sysman::setChatWhitelist(const char* packages[]) {
    if(!packages) return;
    std::lock_guard<std::mutex> lock(g_whitelist_mutex);
    g_chat_whitelist.clear();
    for(int i = 0; packages[i] != nullptr; i++) {
        if(packages[i][0] == '\0') continue;
        g_chat_whitelist.push_back(packages[i]);
        LOGI("Chat whitelist: %s", packages[i]);
    }
}

void sysman::addWhitelist(const char* package) {
    if(!package || package[0] == '\0') return;
    std::lock_guard<std::mutex> lock(g_whitelist_mutex);
    for(const auto& p : g_whitelist) {
        if(p == package) return;
    }
    g_whitelist.push_back(package);
    LOGI("Added whitelist: %s", package);
}

void sysman::removeWhitelist(const char* package) {
    if(!package) return;
    std::lock_guard<std::mutex> lock(g_whitelist_mutex);
    g_whitelist.erase(
        std::remove(g_whitelist.begin(), g_whitelist.end(), package),
        g_whitelist.end()
    );
}

bool sysman::isWhitelisted(const char* package) {
    if(!package) return false;
    std::lock_guard<std::mutex> lock(g_whitelist_mutex);
    for(const auto& p : g_whitelist) {
        if(strstr(package, p.c_str())) return true;
    }
    for(const auto& p : g_chat_whitelist) {
        if(strstr(package, p.c_str())) return true;
    }
    return false;
}

static const char* FROZEN_PIDS_PRIMARY = "/data/adb/termon_frozen_pids";
static const char* FROZEN_PIDS_FALLBACK = "/data/local/tmp/termon_frozen_pids";

static bool isNumericDirName(const char* name) {
    if(!name || name[0] == '\0') return false;
    for(const char* p = name; *p; p++) {
        if(!std::isdigit(static_cast<unsigned char>(*p))) return false;
    }
    return true;
}

static bool writeFrozenPidsFile(const char* path, const std::set<int>& pids) {
    std::string buf;
    for(int p : pids) {
        if(p > 1) {
            buf += std::to_string(p);
            buf += '\n';
        }
    }
    int fd = open(path, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC | O_NOFOLLOW, 0600);
    if(fd < 0) return false;
    bool ok = true;
    if(!buf.empty()) {
        ssize_t written = write(fd, buf.data(), buf.size());
        ok = (written >= 0 && static_cast<size_t>(written) == buf.size());
    }
    close(fd);
    return ok;
}

static void clearPersistedFrozenPids() {
    unlink(FROZEN_PIDS_PRIMARY);
    unlink(FROZEN_PIDS_FALLBACK);
}

static void persistFrozenPids(const std::set<int>& pids) {
    if(pids.empty()) {
        clearPersistedFrozenPids();
        return;
    }
    if(!writeFrozenPidsFile(FROZEN_PIDS_PRIMARY, pids)) {
        writeFrozenPidsFile(FROZEN_PIDS_FALLBACK, pids);
    }
}

static void loadPersistedFrozenPidsFrom(const char* path, std::set<int>& out) {
    int fd = open(path, O_RDONLY | O_NOFOLLOW | O_CLOEXEC);
    if(fd < 0) return;
    struct stat st;
    if(fstat(fd, &st) != 0 || !S_ISREG(st.st_mode) || st.st_uid != geteuid() || (st.st_mode & 0077) != 0) {
        close(fd);
        return;
    }
    jni_utils::ScopedFile f(fdopen(fd, "r"));
    if(!f) {
        close(fd);
        return;
    }
    int selfPid = getpid();
    char buf[64];
    while(fgets(buf, sizeof(buf), f.get()) != nullptr) {
        size_t len = strlen(buf);
        while(len > 0 && (buf[len - 1] == '\n' || buf[len - 1] == '\r')) {
            buf[--len] = '\0';
        }
        if(!isNumericDirName(buf)) continue;
        int pid = atoi(buf);
        if(pid > 1 && pid != selfPid) {
            out.insert(pid);
        }
    }
}

static void collectCgroupFrozenPids(const char* baseDir, std::set<int>& out) {
    if(!baseDir) return;
    jni_utils::ScopedDir dir(baseDir);
    if(!dir) return;
    int selfPid = getpid();
    struct dirent* entry;
    while((entry = readdir(dir.get()))) {
        if(!isNumericDirName(entry->d_name)) continue;
        int pid = atoi(entry->d_name);
        if(pid <= 1 || pid == selfPid) continue;
        out.insert(pid);
    }
}

static void recordFrozenPid(int pid) {
    std::lock_guard<std::mutex> lock(g_frozen_mutex);
    g_frozen_pids.insert(pid);
    persistFrozenPids(g_frozen_pids);
}

bool sysman::freezePid(int pid) {
    if(pid <= 1 || pid == getpid()) return false;
    char cg_dir[256];
    char cg_procs[256];
    char cg_ctrl[256];
    char val[32];
    snprintf(val, sizeof(val), "%d", pid);

    if(hasCgroup2() && fileExists("/sys/fs/cgroup/freezer")) {
        snprintf(cg_dir, sizeof(cg_dir), "/sys/fs/cgroup/freezer/%d", pid);
        mkdir(cg_dir, 0755);
        snprintf(cg_procs, sizeof(cg_procs), "/sys/fs/cgroup/freezer/%d/cgroup.procs", pid);
        snprintf(cg_ctrl, sizeof(cg_ctrl), "/sys/fs/cgroup/freezer/%d/cgroup.freeze", pid);
        if(fileExists(cg_ctrl) && writeSys(cg_procs, val)) {
            if(writeSys(cg_ctrl, "1")) {
                recordFrozenPid(pid);
                return true;
            }
            if(fileExists("/sys/fs/cgroup/freezer/cgroup.procs")) {
                writeSys("/sys/fs/cgroup/freezer/cgroup.procs", val);
            } else if(fileExists("/sys/fs/cgroup/cgroup.procs")) {
                writeSys("/sys/fs/cgroup/cgroup.procs", val);
            }
        }
        rmdir(cg_dir);
    }

    if(hasCgroupV1() && fileExists(CGROUP_FROZEN)) {
        snprintf(cg_dir, sizeof(cg_dir), "%s/%d", CGROUP_FROZEN, pid);
        mkdir(cg_dir, 0755);
        snprintf(cg_procs, sizeof(cg_procs), "%s/%d/cgroup.procs", CGROUP_FROZEN, pid);
        snprintf(cg_ctrl, sizeof(cg_ctrl), "%s/%d/freezer.state", CGROUP_FROZEN, pid);
        if(fileExists(cg_ctrl) && writeSys(cg_procs, val)) {
            if(writeSys(cg_ctrl, "FROZEN")) {
                recordFrozenPid(pid);
                return true;
            }
            char parent_procs[256];
            snprintf(parent_procs, sizeof(parent_procs), "%s/cgroup.procs", CGROUP_FROZEN);
            if(fileExists(parent_procs)) {
                writeSys(parent_procs, val);
            } else {
                snprintf(parent_procs, sizeof(parent_procs), "%s/cgroup.procs", CGROUP_ROOT);
                if(fileExists(parent_procs)) {
                    writeSys(parent_procs, val);
                }
            }
        }
        rmdir(cg_dir);
    }

    if(fileExists("/sys/fs/cgroup/freezer")) {
        snprintf(cg_dir, sizeof(cg_dir), "/sys/fs/cgroup/freezer/%d", pid);
        mkdir(cg_dir, 0755);
        snprintf(cg_procs, sizeof(cg_procs), "/sys/fs/cgroup/freezer/%d/cgroup.procs", pid);
        snprintf(cg_ctrl, sizeof(cg_ctrl), "/sys/fs/cgroup/freezer/%d/freezer.state", pid);
        if(fileExists(cg_ctrl) && writeSys(cg_procs, val)) {
            if(writeSys(cg_ctrl, "FROZEN")) {
                recordFrozenPid(pid);
                return true;
            }
            if(fileExists("/sys/fs/cgroup/freezer/cgroup.procs")) {
                writeSys("/sys/fs/cgroup/freezer/cgroup.procs", val);
            } else if(fileExists("/sys/fs/cgroup/cgroup.procs")) {
                writeSys("/sys/fs/cgroup/cgroup.procs", val);
            }
        }
        rmdir(cg_dir);
    }

    if(kill(pid, SIGSTOP) == 0) {
        recordFrozenPid(pid);
        return true;
    }
    return false;
}

static bool thawPidUnlocked(int pid) {
    if(pid <= 1 || pid == getpid()) return false;

    char cg_dir[256];
    char cg_ctrl[256];
    char val[32];
    snprintf(val, sizeof(val), "%d", pid);

    snprintf(cg_dir, sizeof(cg_dir), "/sys/fs/cgroup/freezer/%d", pid);
    snprintf(cg_ctrl, sizeof(cg_ctrl), "/sys/fs/cgroup/freezer/%d/cgroup.freeze", pid);
    if(fileExists(cg_ctrl)) {
        writeSys(cg_ctrl, "0");
        if(fileExists("/sys/fs/cgroup/freezer/cgroup.procs")) {
            writeSys("/sys/fs/cgroup/freezer/cgroup.procs", val);
        } else if(fileExists("/sys/fs/cgroup/cgroup.procs")) {
            writeSys("/sys/fs/cgroup/cgroup.procs", val);
        }
        rmdir(cg_dir);
    }

    snprintf(cg_dir, sizeof(cg_dir), "%s/%d", CGROUP_FROZEN, pid);
    snprintf(cg_ctrl, sizeof(cg_ctrl), "%s/%d/freezer.state", CGROUP_FROZEN, pid);
    if(fileExists(cg_ctrl)) {
        writeSys(cg_ctrl, "THAWED");
        char parent_procs[256];
        snprintf(parent_procs, sizeof(parent_procs), "%s/cgroup.procs", CGROUP_FROZEN);
        if(fileExists(parent_procs)) {
            writeSys(parent_procs, val);
        } else {
            snprintf(parent_procs, sizeof(parent_procs), "%s/cgroup.procs", CGROUP_ROOT);
            if(fileExists(parent_procs)) {
                writeSys(parent_procs, val);
            }
        }
        rmdir(cg_dir);
    }

    snprintf(cg_dir, sizeof(cg_dir), "/sys/fs/cgroup/freezer/%d", pid);
    snprintf(cg_ctrl, sizeof(cg_ctrl), "/sys/fs/cgroup/freezer/%d/freezer.state", pid);
    if(fileExists(cg_ctrl)) {
        writeSys(cg_ctrl, "THAWED");
        if(fileExists("/sys/fs/cgroup/freezer/cgroup.procs")) {
            writeSys("/sys/fs/cgroup/freezer/cgroup.procs", val);
        } else if(fileExists("/sys/fs/cgroup/cgroup.procs")) {
            writeSys("/sys/fs/cgroup/cgroup.procs", val);
        }
        rmdir(cg_dir);
    }

    kill(pid, SIGCONT);
    return true;
}

bool sysman::thawPid(int pid) {
    if(pid <= 1 || pid == getpid()) return false;
    {
        std::lock_guard<std::mutex> lock(g_frozen_mutex);
        if(g_frozen_pids.erase(pid) > 0) {
            persistFrozenPids(g_frozen_pids);
        }
    }
    return thawPidUnlocked(pid);
}

void sysman::freezeBackground() {
    auto procs = scanProcesses();
    int fg_pid = findForegroundPid();

    for(const auto& p : procs) {
        if(p.pid <= 1) continue;
        if(p.pid == fg_pid) continue;
        if(p.is_system) continue;
        if(p.is_chat_app) continue;
        if(isWhitelisted(p.name)) continue;
        if(p.rss_kb < 1024) continue;

        freezePid(p.pid);
        LOGI("Frozen: %s (PID %d, RSS %" PRId64 " KB)", p.name, p.pid, p.rss_kb);
    }
}

void sysman::thawAll() {
    std::set<int> pids;
    {
        std::lock_guard<std::mutex> lock(g_frozen_mutex);
        pids.insert(g_frozen_pids.begin(), g_frozen_pids.end());
        g_frozen_pids.clear();
        loadPersistedFrozenPidsFrom(FROZEN_PIDS_PRIMARY, pids);
        loadPersistedFrozenPidsFrom(FROZEN_PIDS_FALLBACK, pids);
        clearPersistedFrozenPids();
    }
    collectCgroupFrozenPids("/sys/fs/cgroup/freezer", pids);
    collectCgroupFrozenPids(CGROUP_FROZEN, pids);
    for(int pid : pids) {
        thawPidUnlocked(pid);
    }
    LOGI("Tracked processes thawed (%zu)", pids.size());
}

void sysman::writeCpuset(int pid, const char* cpuset_path) {
    if(pid <= 1 || !cpuset_path) return;
    char path[256];
    snprintf(path, sizeof(path), "%s/tasks", cpuset_path);
    char val[32];
    snprintf(val, sizeof(val), "%d", pid);
    writeSys(path, val);
}

void sysman::setCoreAffinity(int pid, const char* cpuset) {
    writeCpuset(pid, cpuset);
}

void sysman::allocateBigLITTLE(int foreground_pid) {
    if(!fileExists("/dev/cpuset/top-app")) return;

    if(foreground_pid > 0) {
        writeCpuset(foreground_pid, "/dev/cpuset/top-app");
        LOGI("Foreground PID %d -> top-app cpuset", foreground_pid);
    }

    auto procs = scanProcesses();
    for(const auto& p : procs) {
        if(p.pid <= 1) continue;
        if(p.pid == foreground_pid) continue;
        if(p.is_system) continue;
        if(p.is_chat_app) {
            writeCpuset(p.pid, "/dev/cpuset/foreground");
            continue;
        }
        if(p.rss_kb > 51200) {
            writeCpuset(p.pid, "/dev/cpuset/foreground");
            continue;
        }
        if(fileExists("/dev/cpuset/background")) {
            writeCpuset(p.pid, "/dev/cpuset/background");
        } else if(fileExists("/dev/cpuset/system-background")) {
            writeCpuset(p.pid, "/dev/cpuset/system-background");
        }
    }
}

void sysman::restrictBackgroundCores() {
    int numCpus = getCpuCount();
    int maxIdx = numCpus - 1;
    int bgMax = std::max(0, (numCpus / 2) - 1);
    int sysBgMax = std::max(0, (numCpus / 4) - 1);
    int fgMax = std::max(0, ((numCpus * 3) / 4) - 1);

    std::string bgRange = formatCpuRange(bgMax);
    std::string sysBgRange = formatCpuRange(sysBgMax);
    std::string fgRange = formatCpuRange(fgMax);
    std::string topRange = formatCpuRange(maxIdx);

    if(fileExists("/dev/cpuset/background/cpus")) {
        writeSys("/dev/cpuset/background/cpus", bgRange.c_str());
    }
    if(fileExists("/dev/cpuset/system-background/cpus")) {
        writeSys("/dev/cpuset/system-background/cpus", sysBgRange.c_str());
    }
    if(fileExists("/dev/cpuset/foreground/cpus")) {
        writeSys("/dev/cpuset/foreground/cpus", fgRange.c_str());
    }
    if(fileExists("/dev/cpuset/top-app/cpus")) {
        writeSys("/dev/cpuset/top-app/cpus", topRange.c_str());
    }
    LOGI("CPU cores allocated: background=%s, foreground=%s, top-app=%s",
         bgRange.c_str(), fgRange.c_str(), topRange.c_str());
}

void sysman::releaseAllCores() {
    int maxIdx = getCpuCount() - 1;
    std::string allRange = formatCpuRange(maxIdx);

    if(fileExists("/dev/cpuset/background/cpus")) {
        writeSys("/dev/cpuset/background/cpus", allRange.c_str());
    }
    if(fileExists("/dev/cpuset/system-background/cpus")) {
        writeSys("/dev/cpuset/system-background/cpus", allRange.c_str());
    }
    if(fileExists("/dev/cpuset/foreground/cpus")) {
        writeSys("/dev/cpuset/foreground/cpus", allRange.c_str());
    }
    if(fileExists("/dev/cpuset/top-app/cpus")) {
        writeSys("/dev/cpuset/top-app/cpus", allRange.c_str());
    }
    LOGI("All CPU cores released (%s)", allRange.c_str());
}

void sysman::focusForeground() {
    int fg_pid = findForegroundPid();
    if(fg_pid <= 0) return;

    allocateBigLITTLE(fg_pid);
    restrictBackgroundCores();
    freezeBackground();
    protectPid(fg_pid);

    LOGI("Focus on foreground PID %d", fg_pid);
}

void sysman::optimizeRAM() {
    adjustSwappiness(20);
    dropPageCache();
    compactMemory();
    reclaimFromFrozen();
    LOGI("RAM optimized");
}

void sysman::reclaimFromFrozen() {
    jni_utils::ScopedDir dir("/proc");
    if(!dir) return;

    struct dirent* entry;
    while((entry = readdir(dir.get()))) {
        if(entry->d_type != DT_DIR) continue;
        int pid = atoi(entry->d_name);
        if(pid <= 0) continue;

        char path[256];
        snprintf(path, sizeof(path), "/proc/%d/status", pid);
        FILE* f = fopen(path, "r");
        if(!f) continue;

        char state = '\0';
        int64_t rss = 0;
        char line[128];
        while(fgets(line, sizeof(line), f)) {
            parseStateChar(line, state);
            if(parseKbLine(line, "VmRSS:", rss)) break;
        }
        fclose(f);

        if(state == 'T' && rss > 4096) {
            char reclaim_path[256];
            snprintf(reclaim_path, sizeof(reclaim_path), "/proc/%d/reclaim", pid);
            if(fileExists(reclaim_path)) {
                writeSys(reclaim_path, "1");
                LOGI("Reclaimed from PID %d (%" PRId64 " KB)", pid, rss);
            }
        }
    }
}

void sysman::dropPageCache() {
    LOGI("Page cache preserved (kernel managed)");
}

void sysman::compactMemory() {
    LOGI("Memory compaction skipped (anti-stutter)");
}

void sysman::adjustSwappiness(int val) {
    char buf[16];
    snprintf(buf, sizeof(buf), "%d", val);
    writeSys("/proc/sys/vm/swappiness", buf);
}

void sysman::setProcessOOM(int pid, int score) {
    if(pid <= 0) return;
    char path[64];
    snprintf(path, sizeof(path), "/proc/%d/oom_score_adj", pid);
    char val[16];
    snprintf(val, sizeof(val), "%d", score);
    writeSys(path, val);
}

void sysman::protectPid(int pid) {
    if(pid <= 0) return;
    setProcessOOM(pid, -1000);
    setProcessOOM(getpid(), -1000);

    char path[256];
    snprintf(path, sizeof(path), "/proc/%d/oom_adj", pid);
    writeSys(path, "-17");

    snprintf(path, sizeof(path), "/proc/%d/oom_adj", getpid());
    writeSys(path, "-17");

    LOGI("PID %d protected from OOM", pid);
}

int sysman::readCPUTemp() {
    return readThermalZoneByType({"cpu", "tsens", "soc", "cluster"});
}

int sysman::readGPUTemp() {
    return readThermalZoneByType({"gpu", "gpuss", "kgsl", "mali", "adreno"});
}

int sysman::readBatteryTemp() {
    int temp = readIntFromFile("/sys/class/power_supply/battery/temp");
    return (temp > 0) ? temp / 10 : 0;
}

static void applyCpuFreqTarget(int targetFreq, bool pickMin, bool pickMax, const char* governor) {
    int numCpus = getCpuCount();
    for(int i = 0; i < numCpus; i++) {
        char availFreqPath[128];
        char maxFreqPath[128];
        char minFreqPath[128];
        snprintf(availFreqPath, sizeof(availFreqPath),
            "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_available_frequencies", i);
        snprintf(maxFreqPath, sizeof(maxFreqPath),
            "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_max_freq", i);
        snprintf(minFreqPath, sizeof(minFreqPath),
            "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_min_freq", i);

        int chosen = selectAvailableFreq(availFreqPath, targetFreq, pickMin, pickMax);
        if(chosen > 0 && fileExists(maxFreqPath)) {
            char freqBuf[32];
            snprintf(freqBuf, sizeof(freqBuf), "%d", chosen);
            int curMin = readIntFromFile(minFreqPath);
            if(curMin > chosen && fileExists(minFreqPath)) {
                writeSys(minFreqPath, freqBuf);
            }
            writeSys(maxFreqPath, freqBuf);
        }

        if(governor) {
            char availGovPath[128];
            char govPath[128];
            snprintf(availGovPath, sizeof(availGovPath),
                "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_available_governors", i);
            snprintf(govPath, sizeof(govPath),
                "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_governor", i);
            if(fileExists(govPath) && isGovernorAvailable(availGovPath, governor)) {
                writeSys(govPath, governor);
            }
        }
    }
}

void sysman::dynamicGovernorControl(int temp) {
    int warnC;
    int critC;
    {
        std::lock_guard<std::mutex> lock(g_state_mutex);
        warnC = g_thermal_warn;
        critC = g_thermal_crit;
    }

    if(temp >= THERMAL_EMERG) {
        applyCpuFreqTarget(0, true, false, "powersave");
        const char* gpuAvail = "/sys/class/kgsl/kgsl-3d0/gpu_available_frequencies";
        const char* gpuMax = "/sys/class/kgsl/kgsl-3d0/max_gpuclk";
        if(fileExists(gpuMax)) {
            int chosenGpu = selectAvailableFreq(gpuAvail, 0, true, false);
            if(chosenGpu > 0) {
                char gpuBuf[32];
                snprintf(gpuBuf, sizeof(gpuBuf), "%d", chosenGpu);
                writeSys(gpuMax, gpuBuf);
            }
        }
        LOGW("EMERGENCY: temp=%dC, clamped to minimum available frequency", temp);
    } else if(temp >= critC) {
        applyCpuFreqTarget(1400000, false, false, "schedutil");
        LOGW("CRITICAL: temp=%dC, clamped near 1.4GHz", temp);
    } else if(temp >= warnC) {
        applyCpuFreqTarget(1800000, false, false, nullptr);
        LOGI("WARNING: temp=%dC, clamped near 1.8GHz", temp);
    } else {
        applyCpuFreqTarget(0, false, true, "schedutil");
        const char* gpuAvail = "/sys/class/kgsl/kgsl-3d0/gpu_available_frequencies";
        const char* gpuMax = "/sys/class/kgsl/kgsl-3d0/max_gpuclk";
        if(fileExists(gpuMax)) {
            int chosenGpu = selectAvailableFreq(gpuAvail, 0, false, true);
            if(chosenGpu > 0) {
                char gpuBuf[32];
                snprintf(gpuBuf, sizeof(gpuBuf), "%d", chosenGpu);
                writeSys(gpuMax, gpuBuf);
            }
        }
        LOGI("NORMAL: temp=%dC, restored maximum available frequency", temp);
    }
}

void sysman::autoThermalControl() {
    int cpu_temp = readCPUTemp();
    int gpu_temp = readGPUTemp();
    int bat_temp = readBatteryTemp();

    int max_temp = std::max({cpu_temp, gpu_temp, bat_temp});
    dynamicGovernorControl(max_temp);

    int critC;
    {
        std::lock_guard<std::mutex> lock(g_state_mutex);
        critC = g_thermal_crit;
    }

    if(max_temp >= critC) {
        int fg_pid = findForegroundPid();
        if(fg_pid > 0) {
            setProcessOOM(fg_pid, -500);
        }
    }
}

void sysman::setThermalThresholds(int warn_c, int crit_c) {
    if(warn_c > 0 && crit_c > warn_c) {
        std::lock_guard<std::mutex> lock(g_state_mutex);
        g_thermal_warn = warn_c;
        g_thermal_crit = crit_c;
    }
    LOGI("Thermal thresholds: warn=%d\u00b0C, crit=%d\u00b0C", warn_c, crit_c);
}

void sysman::emergencyThrottle() {
    LOGW("EMERGENCY THROTTLE TRIGGERED: enforcing emergency thermal clamp");
    dynamicGovernorControl(THERMAL_EMERG);
}

void sysman::restoreThermal() {
    applyCpuFreqTarget(0, false, true, "schedutil");
    const char* gpuAvail = "/sys/class/kgsl/kgsl-3d0/gpu_available_frequencies";
    const char* gpuMax = "/sys/class/kgsl/kgsl-3d0/max_gpuclk";
    if(fileExists(gpuMax)) {
        int chosenGpu = selectAvailableFreq(gpuAvail, 0, false, true);
        if(chosenGpu > 0) {
            char gpuBuf[32];
            snprintf(gpuBuf, sizeof(gpuBuf), "%d", chosenGpu);
            writeSys(gpuMax, gpuBuf);
        }
    }
    LOGI("Thermal settings restored to maximum available frequency and schedutil governor");
}

static void writeCgroup(const char* controller, const char* file, const char* val) {
    if(!controller || !file || !val) return;
    char path[128];
    snprintf(path, sizeof(path), "/sys/fs/cgroup/%s/%s", controller, file);
    if(fileExists(path)) writeSys(path, val);
}

void sysman::protectSelf() {
    int pid = getpid();

    setProcessOOM(pid, -1000);
    writeSys("/proc/self/oom_adj", "-17");
    writeSys("/proc/self/oom_score_adj", "-1000");

    if(fileExists("/dev/cpuset/top-app")) {
        writeCpuset(pid, "/dev/cpuset/top-app");
    }

    writeCgroup("stune/top-app", "boost", "1");
    writeCgroup("cpu/top-app", "cpu.share", "1024");
    writeCgroup("cpu/foreground", "cpu.share", "512");
    writeCgroup("cpu/background", "cpu.share", "50");

    writeCgroup("blkio/top-app", "blkio.weight", "1000");
    writeCgroup("memory/top-app", "memory.priority", "1");

    LOGI("Self protected (PID %d): OOM=-1000, top-app cpuset", pid);
}

void sysman::setFgsPriority() {
    protectSelf();

    if(fileExists("/sys/fs/cgroup/stune/top-app/boost")) {
        writeSys("/sys/fs/cgroup/stune/top-app/boost", "1");
    }
    if(fileExists("/sys/fs/cgroup/cpu/top-app/cpu.share")) {
        writeSys("/sys/fs/cgroup/cpu/top-app/cpu.share", "1024");
    }
    if(fileExists("/sys/fs/cgroup/cpu/foreground/cpu.share")) {
        writeSys("/sys/fs/cgroup/cpu/foreground/cpu.share", "512");
    }
    if(fileExists("/sys/fs/cgroup/cpu/background/cpu.share")) {
        writeSys("/sys/fs/cgroup/cpu/background/cpu.share", "50");
    }
    writeSys("/proc/sys/vm/oom_kill_allocating_task", "0");

    if(fileExists("/sys/module/lowmemorykiller/parameters/adj")) {
        writeSys("/sys/module/lowmemorykiller/parameters/adj",
            "0,100,200,300,900,906");
    }
    LOGI("FGS priority set");
}

void sysman::preventKill(int pid) {
    if(pid <= 0) return;
    setProcessOOM(pid, -1000);

    char path[64];
    snprintf(path, sizeof(path), "/proc/%d/oom_adj", pid);
    writeSys(path, "-17");

    snprintf(path, sizeof(path), "/proc/%d/oom_score_adj", pid);
    writeSys(path, "-1000");

    snprintf(path, sizeof(path), "/proc/%d/cgroup", pid);
    FILE* f = fopen(path, "r");
    if(f) {
        char line[256];
        while(fgets(line, sizeof(line), f)) {
            if(strstr(line, "foreground") || strstr(line, "top-app")) {
                char val[16];
                snprintf(val, sizeof(val), "%d", pid);
                writeSys("/dev/cpuset/top-app/tasks", val);
                break;
            }
        }
        fclose(f);
    }

    LOGI("Kill prevention for PID %d", pid);
}

bool sysman::init(const char* device_id) {
    if(!device_id) return false;
    {
        std::lock_guard<std::mutex> lock(g_state_mutex);
        g_device_id = device_id;
    }

    const char* default_chat[] = {
        "com.whatsapp", "com.telegram", "org.telegram",
        "com.slack", "com.discord", "com.skype.raider",
        "com.google.android.apps.messaging",
        "com.facebook.orca", "com.facebook.mlite",
        "com.twitter.android", "com.instagram.android",
        "com.linecorp.android", "com.tencent.mm",
        "com.signal", "com.viber.voip",
        "com.google.android.talk",
        nullptr
    };
    setChatWhitelist(default_chat);

    addWhitelist("com.ilmi.termon");
    addWhitelist("com.termux");
    addWhitelist("jackpal.androidterm");

    thawAll();

    {
        std::lock_guard<std::mutex> lock(g_state_mutex);
        g_initialized = true;
    }
    LOGI("System Manager initialized");
    return true;
}

void sysman::startAll() {
    bool initialized = false;
    {
        std::lock_guard<std::mutex> lock(g_state_mutex);
        initialized = g_initialized;
    }
    if(!initialized) {
        LOGE("System Manager not initialized!");
        return;
    }

    protectSelf();
    setFgsPriority();
    focusForeground();
    restrictBackgroundCores();
    optimizeRAM();
    autoThermalControl();

    LOGI("All system manager services started");
}

void sysman::stopAll() {
    thawAll();
    releaseAllCores();
    restoreThermal();
    adjustSwappiness(60);

    {
        std::lock_guard<std::mutex> lock(g_state_mutex);
        g_initialized = false;
    }
    LOGI("All system manager services stopped");
}

void sysman::injectTap(int x, int y) {
    if(x < 0 || y < 0) return;
    LOGI("Action: tap(%d,%d)", x, y);
    char xs[16], ys[16];
    snprintf(xs, sizeof(xs), "%d", x);
    snprintf(ys, sizeof(ys), "%d", y);
    pid_t pid = fork();
    if(pid == 0) {
        execl("/system/bin/input", "input", "tap", xs, ys, NULL);
        _exit(1);
    } else if(pid > 0) {
        while (waitpid(pid, nullptr, 0) < 0 && errno == EINTR) {}
    }
}

void sysman::injectSwipe(int x1, int y1, int x2, int y2, int duration_ms) {
    if(x1 < 0 || y1 < 0 || x2 < 0 || y2 < 0) return;
    if(duration_ms < 16) duration_ms = 16;
    else if(duration_ms > 60000) duration_ms = 60000;
    LOGI("Action: swipe(%d,%d->%d,%d,%dms)", x1, y1, x2, y2, duration_ms);
    char buf[6][16];
    snprintf(buf[0], sizeof(buf[0]), "%d", x1);
    snprintf(buf[1], sizeof(buf[1]), "%d", y1);
    snprintf(buf[2], sizeof(buf[2]), "%d", x2);
    snprintf(buf[3], sizeof(buf[3]), "%d", y2);
    snprintf(buf[4], sizeof(buf[4]), "%d", duration_ms);
    pid_t pid = fork();
    if(pid == 0) {
        execl("/system/bin/input", "input", "swipe",
              buf[0], buf[1], buf[2], buf[3], buf[4], NULL);
        _exit(1);
    } else if(pid > 0) {
        while (waitpid(pid, nullptr, 0) < 0 && errno == EINTR) {}
    }
}

void sysman::injectKey(int keycode) {
    if(keycode < 0 || keycode > 0x2ff) return;
    LOGI("Action: keyevent(%d)", keycode);
    char kc[16];
    snprintf(kc, sizeof(kc), "%d", keycode);
    pid_t pid = fork();
    if(pid == 0) {
        execl("/system/bin/input", "input", "keyevent", kc, NULL);
        _exit(1);
    } else if(pid > 0) {
        while (waitpid(pid, nullptr, 0) < 0 && errno == EINTR) {}
    }
}

void sysman::injectText(const char* text) {
    if(!text || text[0] == '\0' || text[0] == '-') return;
    for(int i = 0; text[i]; i++) {
        char c = text[i];
        if(c < 32 || c > 126 || c == '\'' || c == '\\' || c == ';' ||
           c == '|' || c == '&' || c == '$' || c == '`' || c == '"' ||
           c == '(' || c == ')' || c == '{' || c == '}' || c == '<' ||
           c == '>' || c == '!' || c == '#' || c == '[' || c == ']' ||
           c == '~' || c == '*' || c == '?' ) {
            LOGE("injectText: invalid character in text");
            return;
        }
    }
    LOGI("Action: text(%zu bytes)", strlen(text));
    pid_t pid = fork();
    if(pid == 0) {
        execl("/system/bin/input", "input", "text", text, NULL);
        _exit(1);
    } else if(pid > 0) {
        while (waitpid(pid, nullptr, 0) < 0 && errno == EINTR) {}
    }
}

void sysman::openApp(const char* package) {
    if(!package || package[0] == '\0' || package[0] == '-') {
        LOGE("openApp: empty or invalid package name");
        return;
    }
    for(int i = 0; package[i]; i++) {
        char c = package[i];
        if(!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
             (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-')) {
            LOGE("openApp: invalid character in package name");
            return;
        }
    }
    LOGI("Action: openApp(%s)", package);
    pid_t pid = fork();
    if(pid == 0) {
        execl("/system/bin/monkey", "monkey", "-p", package,
              "-c", "android.intent.category.LAUNCHER", "1", NULL);
        _exit(1);
    } else if(pid > 0) {
        while (waitpid(pid, nullptr, 0) < 0 && errno == EINTR) {}
    }
}

void sysman::openUrl(const char* url) {
    if(!url || url[0] == '\0' || url[0] == '-') {
        LOGE("openUrl: empty or invalid url");
        return;
    }
    if(strncmp(url, "https://", 8) != 0 && strncmp(url, "http://", 7) != 0) {
        LOGE("openUrl: url must start with https:// or http://");
        return;
    }
    for(int i = 0; url[i]; i++) {
        char c = url[i];
        if(c < 32 || c > 126 || c == '\'' || c == '\\' || c == ';' ||
           c == '|' || c == '&' || c == '`' || c == '"' || c == '!' ||
           c == '<' || c == '>' || c == ' ' || c == '\t' || c == '\n' ||
           c == '\r') {
            LOGE("openUrl: invalid character in url");
            return;
        }
    }
    LOGI("Action: openUrl(%s)", url);
    pid_t pid = fork();
    if(pid == 0) {
        execl("/system/bin/am", "am", "start", "-a",
              "android.intent.action.VIEW", "-d", url, NULL);
        _exit(1);
    } else if(pid > 0) {
        while (waitpid(pid, nullptr, 0) < 0 && errno == EINTR) {}
    }
}

void sysman::executeShell(const char* cmd) {
    (void)cmd;
    LOGW("executeShell is disabled");
}

struct MemInfo {
    int64_t total_kb;
    int64_t free_kb;
    int64_t avail_kb;
    int64_t cached_kb;
    int64_t swap_total_kb;
    int64_t swap_free_kb;
    int64_t buffers_kb;
    int64_t shmem_kb;
    int64_t sreclaimable_kb;
};

static MemInfo readMemInfo() {
    MemInfo mi;
    memset(&mi, 0, sizeof(mi));
    FILE* f = fopen("/proc/meminfo", "r");
    if(!f) return mi;
    char line[128];
    while(fgets(line, sizeof(line), f)) {
        parseKbLine(line, "MemTotal:", mi.total_kb);
        parseKbLine(line, "MemFree:", mi.free_kb);
        parseKbLine(line, "MemAvailable:", mi.avail_kb);
        parseKbLine(line, "Cached:", mi.cached_kb);
        parseKbLine(line, "SwapTotal:", mi.swap_total_kb);
        parseKbLine(line, "SwapFree:", mi.swap_free_kb);
        parseKbLine(line, "Buffers:", mi.buffers_kb);
        parseKbLine(line, "Shmem:", mi.shmem_kb);
        parseKbLine(line, "SReclaimable:", mi.sreclaimable_kb);
    }
    fclose(f);
    return mi;
}

struct CPUStats {
    uint64_t user, nice, system, idle, iowait, irq, softirq, steal;
    uint64_t total_prev, idle_prev;
};

static CPUStats readCPUStats() {
    CPUStats cs;
    memset(&cs, 0, sizeof(cs));
    FILE* f = fopen("/proc/stat", "r");
    if(!f) return cs;
    char line[256];
    if(fgets(line, sizeof(line), f) && strncmp(line, "cpu", 3) == 0) {
        const char* p = line + 3;
        uint64_t vals[8] = {0, 0, 0, 0, 0, 0, 0, 0};
        for(int i = 0; i < 8; i++) {
            while(*p == ' ' || *p == '\t') p++;
            if(*p == '\0' || *p == '\n') break;
            char* endptr = nullptr;
            unsigned long long v = strtoull(p, &endptr, 10);
            if(endptr == p) break;
            vals[i] = static_cast<uint64_t>(v);
            p = endptr;
        }
        cs.user = vals[0];
        cs.nice = vals[1];
        cs.system = vals[2];
        cs.idle = vals[3];
        cs.iowait = vals[4];
        cs.irq = vals[5];
        cs.softirq = vals[6];
        cs.steal = vals[7];
    }
    fclose(f);
    return cs;
}

static int calcCPUPercent(const CPUStats& prev, const CPUStats& curr) {
    uint64_t prev_idle = prev.idle + prev.iowait;
    uint64_t curr_idle = curr.idle + curr.iowait;
    uint64_t prev_total = prev.user + prev.nice + prev.system + prev.idle +
                          prev.iowait + prev.irq + prev.softirq + prev.steal;
    uint64_t curr_total = curr.user + curr.nice + curr.system + curr.idle +
                          curr.iowait + curr.irq + curr.softirq + curr.steal;
    if(curr_total <= prev_total) return 0;
    uint64_t total_delta = curr_total - prev_total;
    uint64_t idle_delta = (curr_idle > prev_idle) ? (curr_idle - prev_idle) : 0;
    if(total_delta == 0 || idle_delta >= total_delta) return 0;
    return static_cast<int>((total_delta - idle_delta) * 100 / total_delta);
}

static std::mutex g_stats_mutex;

std::string sysman::getSystemStats() {
    MemInfo mi = readMemInfo();
    CPUStats cs = readCPUStats();
    static CPUStats prev = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0};

    int cpu_pct = 0;
    {
        std::lock_guard<std::mutex> lock(g_stats_mutex);
        cpu_pct = calcCPUPercent(prev, cs);
        prev = cs;
    }

    int frozen_count = getFrozenCount();

    char json[1024];
    snprintf(json, sizeof(json),
        "{\"cpu_pct\":%d,\"mem_total_mb\":%" PRId64 ",\"mem_avail_mb\":%" PRId64 ","
        "\"mem_free_mb\":%" PRId64 ",\"mem_cached_mb\":%" PRId64 ","
        "\"swap_total_mb\":%" PRId64 ",\"swap_free_mb\":%" PRId64 ","
        "\"cpu_temp\":%d,\"gpu_temp\":%d,\"bat_temp\":%d,\"frozen\":%d}",
        cpu_pct,
        mi.total_kb / 1024,
        mi.avail_kb / 1024,
        mi.free_kb / 1024,
        mi.cached_kb / 1024,
        mi.swap_total_kb / 1024,
        mi.swap_free_kb / 1024,
        readCPUTemp(),
        readGPUTemp(),
        readBatteryTemp(),
        frozen_count);

    return std::string(json);
}

int sysman::getProcessCount() {
    int count = 0;
    jni_utils::ScopedDir dir("/proc");
    if(!dir) return 0;
    struct dirent* entry;
    while((entry = readdir(dir.get()))) {
        if(entry->d_type == DT_DIR && atoi(entry->d_name) > 0) count++;
    }
    return count;
}

int sysman::getTotalRAM() {
    return static_cast<int>(readMemInfo().total_kb / 1024);
}

int sysman::getAvailRAM() {
    return static_cast<int>(readMemInfo().avail_kb / 1024);
}

int sysman::getFrozenCount() {
    int count = 0;
    jni_utils::ScopedDir dir("/proc");
    if(!dir) return count;
    struct dirent* entry;
    while((entry = readdir(dir.get()))) {
        if(entry->d_type != DT_DIR) continue;
        int pid = atoi(entry->d_name);
        if(pid <= 0) continue;

        char path[64];
        snprintf(path, sizeof(path), "/proc/%d/status", pid);
        FILE* f = fopen(path, "r");
        if(!f) continue;

        char state = 0;
        char line[64];
        while(fgets(line, sizeof(line), f)) {
            if(parseStateChar(line, state)) break;
        }
        fclose(f);

        if(state == 'T') count++;
    }
    return count;
}

void sysman::setInterval(int ms) {
    {
        std::lock_guard<std::mutex> lock(g_state_mutex);
        g_poll_interval = ms;
    }
    LOGI("Poll interval set to %d ms", ms);
}
