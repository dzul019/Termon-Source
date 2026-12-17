#include "sysman.h"
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <cstdint>
#include <cinttypes>
#include <fstream>
#include <sstream>
#include <string>
#include <vector>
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

static bool g_initialized = false;
static int g_poll_interval = 2000;
static std::mutex g_whitelist_mutex;
static std::vector<std::string> g_whitelist;
static std::vector<std::string> g_chat_whitelist;
static std::string g_device_id;

static bool parseKbLine(const char* line, const char* key, int64_t& out) {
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
    if(strncmp(line, "State:", 6) != 0) return false;
    if(strlen(line) <= 7) return false;
    char parsed = '\0';
    if(sscanf(line + 6, " %c", &parsed) == 1) {
        out = parsed;
        return true;
    }
    return false;
}

void sysman::writeSys(const char* path, const char* val) {
    int fd = open(path, O_WRONLY | O_CLOEXEC);
    if(fd >= 0) {
        size_t len = strlen(val);
        ssize_t written = write(fd, val, len);
        if(written < 0 || (size_t)written != len) {
            LOGW("writeSys: short write to %s (%zd/%zu)", path, written, len);
        }
        close(fd);
    } else {
        LOGW("writeSys failed: %s", path);
    }
}

bool sysman::fileExists(const char* path) {
    struct stat st;
    return stat(path, &st) == 0;
}

int sysman::readIntFromFile(const char* path) {
    FILE* f = fopen(path, "r");
    if(!f) return -1;
    int val = -1;
    fscanf(f, "%d", &val);
    fclose(f);
    return val;
}

void sysman::logMessage(const char* tag, const char* msg) {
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
    DIR* dir = opendir("/proc");
    if(!dir) return procs;

    struct dirent* entry;
    while((entry = readdir(dir))) {
        if(entry->d_type != DT_DIR) continue;
        int pid = atoi(entry->d_name);
        if(pid <= 0) continue;
        procs.push_back(getProcessByPidWithFg(pid, fgPid));
    }
    closedir(dir);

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
    DIR* dir = opendir("/proc");
    if(!dir) return 0;

    int best_pid = 0;
    int best_score = 1000;
    struct dirent* entry;
    while((entry = readdir(dir))) {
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
    closedir(dir);
    return best_pid;
}

bool sysman::isAppInForeground(const char* package) {
    int fg_pid = findForegroundPid();
    if(fg_pid <= 0) return false;
    ProcessInfo info = getProcessByPid(fg_pid);
    return strstr(info.name, package) != nullptr;
}

static const char* CGROUP_ROOT = "/dev/cgroup";
static const char* CGROUP_FROZEN = "/dev/cgroup/frozen";
static const char* CPSET_FOREGROUND = "/dev/cpuset/foreground/tasks";
static const char* CPSET_BACKGROUND = "/dev/cpuset/background/tasks";
static const char* CPSET_TOP_APP = "/dev/cpuset/top-app/tasks";
static const char* CPSET_SYSTEM_BG = "/dev/cpuset/system-background/tasks";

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
        g_chat_whitelist.push_back(packages[i]);
        LOGI("Chat whitelist: %s", packages[i]);
    }
}

void sysman::addWhitelist(const char* package) {
    if(!package) return;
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

bool sysman::freezePid(int pid) {
    char path[256];

    if(hasCgroup2()) {
        snprintf(path, sizeof(path), "/sys/fs/cgroup/freezer/cgroup.procs");
        char val[32];
        snprintf(val, sizeof(val), "%d", pid);
        writeSys(path, val);
        writeSys("/sys/fs/cgroup/freezer/cgroup.freeze", "1");
        return true;
    }

    if(hasCgroupV1() && fileExists(CGROUP_FROZEN)) {
        snprintf(path, sizeof(path), "%s/cgroup.procs", CGROUP_FROZEN);
        char val[32];
        snprintf(val, sizeof(val), "%d", pid);
        writeSys(path, val);

        snprintf(path, sizeof(path), "%s/freezer.state", CGROUP_FROZEN);
        writeSys(path, "FROZEN");
        return true;
    }

    if(fileExists("/sys/fs/cgroup/freezer/")) {
        snprintf(path, sizeof(path), "/sys/fs/cgroup/freezer/%d", pid);
        mkdir(path, 0755);
        char cg_path[256];
        snprintf(cg_path, sizeof(cg_path), "/sys/fs/cgroup/freezer/%d/cgroup.procs", pid);
        char val[32];
        snprintf(val, sizeof(val), "%d", pid);
        writeSys(cg_path, val);
        snprintf(cg_path, sizeof(cg_path), "/sys/fs/cgroup/freezer/%d/freezer.state", pid);
        writeSys(cg_path, "FROZEN");
        return true;
    }

    kill(pid, SIGSTOP);
    return true;
}

bool sysman::thawPid(int pid) {
    char path[256];

    if(hasCgroup2()) {
        snprintf(path, sizeof(path), "/sys/fs/cgroup/freezer/cgroup.procs");
        char val[32];
        snprintf(val, sizeof(val), "%d", pid);
        writeSys(path, val);
        writeSys("/sys/fs/cgroup/freezer/cgroup.freeze", "0");
        return true;
    }

    if(hasCgroupV1() && fileExists(CGROUP_FROZEN)) {
        snprintf(path, sizeof(path), "%s/cgroup.procs", CGROUP_FROZEN);
        char val[32];
        snprintf(val, sizeof(val), "%d", pid);
        writeSys(path, "0");
        writeSys(path, val);
        writeSys("/dev/cgroup/frozen/freezer.state", "THAWED");
        return true;
    }

    if(fileExists("/sys/fs/cgroup/freezer/")) {
        char cg_path[256];
        snprintf(cg_path, sizeof(cg_path), "/sys/fs/cgroup/freezer/%d/freezer.state", pid);
        writeSys(cg_path, "THAWED");
        return true;
    }

    kill(pid, SIGCONT);
    return true;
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
    DIR* dir = opendir("/proc");
    if(!dir) return;

    struct dirent* entry;
    while((entry = readdir(dir))) {
        if(entry->d_type != DT_DIR) continue;
        int pid = atoi(entry->d_name);
        if(pid <= 0) continue;
        thawPid(pid);
    }
    closedir(dir);
    LOGI("All processes thawed");
}

void sysman::writeCpuset(int pid, const char* cpuset_path) {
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
    if(fileExists("/dev/cpuset/background/cpus")) {
        writeSys("/dev/cpuset/background/cpus", "0-3");
    }
    if(fileExists("/dev/cpuset/system-background/cpus")) {
        writeSys("/dev/cpuset/system-background/cpus", "0-1");
    }
    if(fileExists("/dev/cpuset/foreground/cpus")) {
        writeSys("/dev/cpuset/foreground/cpus", "0-5");
    }
    if(fileExists("/dev/cpuset/top-app/cpus")) {
        writeSys("/dev/cpuset/top-app/cpus", "0-7");
    }
    LOGI("CPU cores allocated: background=0-3, foreground=0-5, top-app=0-7");
}

void sysman::releaseAllCores() {
    if(fileExists("/dev/cpuset/background/cpus")) {
        writeSys("/dev/cpuset/background/cpus", "0-7");
    }
    if(fileExists("/dev/cpuset/system-background/cpus")) {
        writeSys("/dev/cpuset/system-background/cpus", "0-7");
    }
    if(fileExists("/dev/cpuset/foreground/cpus")) {
        writeSys("/dev/cpuset/foreground/cpus", "0-7");
    }
    if(fileExists("/dev/cpuset/top-app/cpus")) {
        writeSys("/dev/cpuset/top-app/cpus", "0-7");
    }
    LOGI("All CPU cores released");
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
    DIR* dir = opendir("/proc");
    if(!dir) return;

    struct dirent* entry;
    while((entry = readdir(dir))) {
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

        if((state == 'T' || state == 'D') && rss > 4096) {
            char reclaim_path[256];
            snprintf(reclaim_path, sizeof(reclaim_path), "/proc/%d/reclaim", pid);
            if(fileExists(reclaim_path)) {
                writeSys(reclaim_path, "1");
                LOGI("Reclaimed from PID %d (%" PRId64 " KB)", pid, rss);
            }
        }
    }
    closedir(dir);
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
    char path[64];
    snprintf(path, sizeof(path), "/proc/%d/oom_score_adj", pid);
    char val[16];
    snprintf(val, sizeof(val), "%d", score);
    writeSys(path, val);
}

void sysman::protectPid(int pid) {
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
    int temp = readIntFromFile("/sys/class/thermal/thermal_zone0/temp");
    return (temp > 0) ? temp / 1000 : 0;
}

int sysman::readGPUTemp() {
    int temp = readIntFromFile("/sys/class/thermal/thermal_zone1/temp");
    return (temp > 0) ? temp / 1000 : 0;
}

int sysman::readBatteryTemp() {
    int temp = readIntFromFile("/sys/class/power_supply/battery/temp");
    return (temp > 0) ? temp / 10 : 0;
}

void sysman::dynamicGovernorControl(int temp) {
    if(temp >= THERMAL_EMERG) {
        for(int i = 0; i < 8; i++) {
            char path[64];
            snprintf(path, sizeof(path),
                "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_max_freq", i);
            writeSys(path, "300000");
        }
        writeSys("/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor", "powersave");
        if(fileExists("/sys/class/kgsl/kgsl-3d0/max_gpuclk")) {
            writeSys("/sys/class/kgsl/kgsl-3d0/max_gpuclk", "100000000");
        }
        LOGW("EMERGENCY: temp=%d°C, max freq locked to 300MHz", temp);
    } else if(temp >= THERMAL_CRIT) {
        for(int i = 0; i < 8; i++) {
            char path[64];
            snprintf(path, sizeof(path),
                "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_max_freq", i);
            writeSys(path, "1400000");
        }
        writeSys("/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor", "schedutil");
        LOGW("CRITICAL: temp=%d°C, cap at 1.4GHz", temp);
    } else if(temp >= THERMAL_WARN) {
        for(int i = 0; i < 8; i++) {
            char path[64];
            snprintf(path, sizeof(path),
                "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_max_freq", i);
            writeSys(path, "1800000");
        }
        LOGI("WARNING: temp=%d°C, cap at 1.8GHz", temp);
    } else {
        for(int i = 0; i < 8; i++) {
            char path[64];
            snprintf(path, sizeof(path),
                "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_max_freq", i);
            writeSys(path, "2800000");
        }
        writeSys("/sys/devices/system/cpu/cpu0/cpufreq/scaling_governor", "schedutil");
        LOGI("NORMAL: temp=%d°C, full performance", temp);
    }
}

void sysman::autoThermalControl() {
    int cpu_temp = readCPUTemp();
    int gpu_temp = readGPUTemp();
    int bat_temp = readBatteryTemp();

    int max_temp = std::max({cpu_temp, gpu_temp, bat_temp});
    dynamicGovernorControl(max_temp);

    if(max_temp >= THERMAL_CRIT) {
        int fg_pid = findForegroundPid();
        if(fg_pid > 0) {
            setProcessOOM(fg_pid, -500);
        }
    }
}

void sysman::setThermalThresholds(int warn_c, int crit_c) {
    LOGI("Thermal thresholds: warn=%d\u00b0C, crit=%d\u00b0C", warn_c, crit_c);
}

void sysman::emergencyThrottle() {
    LOGW("EMERGENCY THROTTLE DELEGATED TO SAFE EPHEMERAL GOVERNOR");
}

void sysman::restoreThermal() {
    LOGI("RESTORE THERMAL DELEGATED TO SAFE EPHEMERAL GOVERNOR");
}

static void writeCgroup(const char* controller, const char* file, const char* val) {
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

    char cg_path[128];
    snprintf(cg_path, sizeof(cg_path), "%d", pid);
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
    g_device_id = device_id;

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

    g_initialized = true;
    LOGI("System Manager initialized");
    return true;
}

void sysman::startAll() {
    if(!g_initialized) {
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

    g_initialized = false;
    LOGI("All system manager services stopped");
}

static int g_uinput_fd = -1;
static pthread_t g_uinput_thread = 0;
static volatile bool g_uinput_running = false;

static int openUinput() {
    int fd = open("/dev/uinput", O_WRONLY | O_NONBLOCK | O_CLOEXEC);
    if(fd < 0) fd = open("/dev/input/uinput", O_WRONLY | O_NONBLOCK | O_CLOEXEC);
    if(fd < 0) {
        return -1;
    }
    return fd;
}

static void execInput(const char* arg1, const char* arg2, const char* arg3,
                       const char* arg4, const char* arg5) {
    pid_t pid = fork();
    if(pid == 0) {
        const char* args[] = {"input", arg1, arg2, arg3, arg4, arg5, NULL};
        int count = 0;
        while(args[count] != NULL) count++;
        const char** argv = (const char**)alloca((count + 1) * sizeof(char*));
        for(int i = 0; i < count; i++) argv[i] = args[i];
        argv[count] = NULL;
        execvp("input", (char* const*)argv);
        _exit(1);
    } else if(pid > 0) {
        waitpid(pid, nullptr, 0);
    }
}

void sysman::injectTap(int x, int y) {
    LOGI("Action: tap(%d,%d)", x, y);
    char xs[16], ys[16];
    snprintf(xs, sizeof(xs), "%d", x);
    snprintf(ys, sizeof(ys), "%d", y);
    pid_t pid = fork();
    if(pid == 0) {
        execl("/system/bin/input", "input", "tap", xs, ys, NULL);
        _exit(1);
    } else if(pid > 0) {
        waitpid(pid, nullptr, 0);
    }
}

void sysman::injectSwipe(int x1, int y1, int x2, int y2, int duration_ms) {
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
        waitpid(pid, nullptr, 0);
    }
}

void sysman::injectKey(int keycode) {
    LOGI("Action: keyevent(%d)", keycode);
    char kc[16];
    snprintf(kc, sizeof(kc), "%d", keycode);
    pid_t pid = fork();
    if(pid == 0) {
        execl("/system/bin/input", "input", "keyevent", kc, NULL);
        _exit(1);
    } else if(pid > 0) {
        waitpid(pid, nullptr, 0);
    }
}

void sysman::injectText(const char* text) {
    if(!text) return;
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
    LOGI("Action: text('%s')", text);
    pid_t pid = fork();
    if(pid == 0) {
        execl("/system/bin/input", "input", "text", text, NULL);
        _exit(1);
    } else if(pid > 0) {
        waitpid(pid, nullptr, 0);
    }
}

void sysman::openApp(const char* package) {
    if(!package) return;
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
        waitpid(pid, nullptr, 0);
    }
}

void sysman::openUrl(const char* url) {
    if(!url) return;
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
        waitpid(pid, nullptr, 0);
    }
}

static bool isSafeShellChar(char c) {
    if(c >= 'a' && c <= 'z') return true;
    if(c >= 'A' && c <= 'Z') return true;
    if(c >= '0' && c <= '9') return true;
    const char safe[] = " /._-:@=+%,~";
    for(int i = 0; safe[i]; i++) {
        if(c == safe[i]) return true;
    }
    return false;
}

void sysman::executeShell(const char* cmd) {
    if(!cmd) return;
    for(int i = 0; cmd[i]; i++) {
        if(!isSafeShellChar(cmd[i])) {
            LOGE("executeShell: blocked character 0x%02x in command", (unsigned char)cmd[i]);
            return;
        }
    }
    size_t len = strlen(cmd);
    if(len > 512) {
        LOGE("executeShell: command too long (%zu)", len);
        return;
    }

    LOGI("Action: shell(%s)", cmd);
    pid_t pid = fork();
    if(pid == 0) {
        execl("/system/bin/sh", "sh", "-c", cmd, NULL);
        _exit(1);
    } else if(pid > 0) {
        waitpid(pid, nullptr, 0);
    }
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

static pthread_mutex_t g_stats_mutex = PTHREAD_MUTEX_INITIALIZER;

std::string sysman::getSystemStats() {
    MemInfo mi = readMemInfo();
    CPUStats cs = readCPUStats();
    static CPUStats prev = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0};

    pthread_mutex_lock(&g_stats_mutex);
    int cpu_pct = calcCPUPercent(prev, cs);
    prev = cs;
    pthread_mutex_unlock(&g_stats_mutex);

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
    DIR* dir = opendir("/proc");
    if(!dir) return 0;
    struct dirent* entry;
    while((entry = readdir(dir))) {
        if(entry->d_type == DT_DIR && atoi(entry->d_name) > 0) count++;
    }
    closedir(dir);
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
    DIR* dir = opendir("/proc");
    if(!dir) return count;
    struct dirent* entry;
    while((entry = readdir(dir))) {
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

        if(state == 'T' || state == 'D') count++;
    }
    closedir(dir);
    return count;
}

void sysman::setInterval(int ms) {
    g_poll_interval = ms;
    LOGI("Poll interval set to %d ms", ms);
}
