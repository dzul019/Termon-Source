#include <jni.h>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <sstream>
#include <string>
#include <vector>
#include <dirent.h>
#include <unistd.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <signal.h>
#include <android/log.h>
#include "jni_utils.h"

#define LOG_TAG "SysManExtended"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static bool fileExists(const char* path) {
    struct stat st;
    return stat(path, &st) == 0;
}

static void writeSys(const char* path, const char* val) {
    int fd = open(path, O_WRONLY | O_CLOEXEC);
    if (fd >= 0) {
        ssize_t ignored = write(fd, val, strlen(val));
        (void)ignored;
        close(fd);
    }
}

static int readIntFromFile(const char* path) {
    FILE* f = fopen(path, "r");
    if (!f) return -1;
    int val = -1;
    if (fscanf(f, "%d", &val) != 1) {
        val = -1;
    }
    fclose(f);
    return val;
}

static std::string readStringFromFile(const char* path) {
    FILE* f = fopen(path, "r");
    if (!f) return "";
    char buf[256];
    if (fgets(buf, sizeof(buf), f)) {
        fclose(f);
        return std::string(buf);
    }
    fclose(f);
    return "";
}

static int getMaxCpuCores() {
    long n = sysconf(_SC_NPROCESSORS_CONF);
    if (n <= 0 || n > 64) return 64;
    return static_cast<int>(n);
}

static bool isSafeSysNodeName(const char* s) {
    if (!s || !s[0] || s[0] == '.') return false;
    size_t len = 0;
    for (int i = 0; s[i]; i++) {
        char c = s[i];
        bool ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
            || (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.';
        if (!ok) return false;
        if (c == '.' && s[i + 1] == '.') return false;
        len++;
        if (len > 64) return false;
    }
    return true;
}

static bool isAllowedSysToken(const char* listPath, const char* candidate, bool stripBrackets) {
    if (!listPath || !candidate || !candidate[0]) return false;
    std::ifstream f(listPath);
    if (!f.is_open()) return false;
    std::string token;
    while (f >> token) {
        if (stripBrackets && token.size() >= 2 && token.front() == '[' && token.back() == ']') {
            token = token.substr(1, token.size() - 2);
        }
        if (token == candidate) {
            return true;
        }
    }
    return false;
}

extern "C" {

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanSetCpuGovernor(JNIEnv *env, jclass, jstring governor) {
    JNI_TRY
    if (!governor) return;
    jni_utils::ScopedUtfChars gov(env, governor);
    if (!gov || env->ExceptionCheck()) return;
    if (!isSafeSysNodeName(gov.c_str())) {
        LOGW("Rejected invalid CPU governor name");
        return;
    }
    bool applied = false;
    int maxCores = getMaxCpuCores();
    for (int i = 0; i < maxCores; i++) {
        char availPath[128];
        char govPath[128];
        snprintf(availPath, sizeof(availPath), "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_available_governors", i);
        snprintf(govPath, sizeof(govPath), "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_governor", i);
        if (fileExists(govPath) && isAllowedSysToken(availPath, gov.c_str(), false)) {
            writeSys(govPath, gov.c_str());
            applied = true;
        }
    }
    if (applied) {
        LOGI("CPU governor set to %s", gov.c_str());
    } else {
        LOGW("CPU governor %s not permitted by scaling_available_governors", gov.c_str());
    }
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanSetCpuFreq(JNIEnv *env, jclass clazz, jint minFreq, jint maxFreq) {
    JNI_TRY
    (void)clazz;
    if (minFreq <= 0 || maxFreq <= 0 || minFreq > maxFreq) {
        LOGW("Rejected invalid CPU freq range: %d - %d", minFreq, maxFreq);
        return;
    }
    char minBuf[32], maxBuf[32];
    snprintf(minBuf, sizeof(minBuf), "%d", minFreq);
    snprintf(maxBuf, sizeof(maxBuf), "%d", maxFreq);

    bool applied = false;
    int maxCores = getMaxCpuCores();
    for (int i = 0; i < maxCores; i++) {
        char availPath[128], minPath[128], maxPath[128];
        snprintf(availPath, sizeof(availPath), "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_available_frequencies", i);
        snprintf(minPath, sizeof(minPath), "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_min_freq", i);
        snprintf(maxPath, sizeof(maxPath), "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_max_freq", i);
        bool hasMin = fileExists(minPath);
        bool hasMax = fileExists(maxPath);
        if (!hasMin && !hasMax) continue;

        if (fileExists(availPath)) {
            if ((hasMin && !isAllowedSysToken(availPath, minBuf, false)) ||
                (hasMax && !isAllowedSysToken(availPath, maxBuf, false))) {
                continue;
            }
        }

        int curMax = hasMax ? readIntFromFile(maxPath) : -1;
        if (curMax > 0 && minFreq > curMax) {
            if (hasMax) writeSys(maxPath, maxBuf);
            if (hasMin) writeSys(minPath, minBuf);
        } else {
            if (hasMin) writeSys(minPath, minBuf);
            if (hasMax) writeSys(maxPath, maxBuf);
        }
        applied = true;
    }
    if (applied) {
        LOGI("CPU freq set: %d - %d kHz", minFreq, maxFreq);
    } else {
        LOGW("CPU freq range %d - %d not permitted by scaling_available_frequencies", minFreq, maxFreq);
    }
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanSetGpuFreq(JNIEnv *env, jclass, jint minFreq, jint maxFreq) {
    JNI_TRY
    if (minFreq <= 0 || maxFreq <= 0 || minFreq > maxFreq) {
        LOGW("Rejected invalid GPU freq range: %d - %d", minFreq, maxFreq);
        return;
    }
    const char* adrenoAvail = "/sys/class/kgsl/kgsl-3d0/gpu_available_frequencies";
    const char* adrenoMin = "/sys/class/kgsl/kgsl-3d0/min_gpuclk";
    const char* adrenoMax = "/sys/class/kgsl/kgsl-3d0/max_gpuclk";
    const char* maliClock = "/sys/class/misc/mali0/device/clock";

    char minBuf[32], maxBuf[32];
    snprintf(minBuf, sizeof(minBuf), "%d", minFreq);
    snprintf(maxBuf, sizeof(maxBuf), "%d", maxFreq);

    bool hasAdrenoMin = fileExists(adrenoMin);
    bool hasAdrenoMax = fileExists(adrenoMax);
    bool applied = false;
    if (hasAdrenoMin || hasAdrenoMax) {
        if (fileExists(adrenoAvail)) {
            if ((hasAdrenoMin && !isAllowedSysToken(adrenoAvail, minBuf, false)) ||
                (hasAdrenoMax && !isAllowedSysToken(adrenoAvail, maxBuf, false))) {
                LOGW("GPU freq range %d - %d not permitted by gpu_available_frequencies", minFreq, maxFreq);
                return;
            }
        }
        int curMax = hasAdrenoMax ? readIntFromFile(adrenoMax) : -1;
        if (curMax > 0 && minFreq > curMax) {
            if (hasAdrenoMax) { writeSys(adrenoMax, maxBuf); applied = true; }
            if (hasAdrenoMin) { writeSys(adrenoMin, minBuf); applied = true; }
        } else {
            if (hasAdrenoMin) { writeSys(adrenoMin, minBuf); applied = true; }
            if (hasAdrenoMax) { writeSys(adrenoMax, maxBuf); applied = true; }
        }
    } else if (fileExists(maliClock)) {
        const char* maliAvail = "/sys/class/misc/mali0/device/available_frequencies";
        if (fileExists(maliAvail) && !isAllowedSysToken(maliAvail, maxBuf, false)) {
            LOGW("GPU freq %d not permitted by mali available_frequencies", maxFreq);
            return;
        }
        writeSys(maliClock, maxBuf);
        applied = true;
    }
    if (applied) {
        LOGI("GPU freq set: %d - %d Hz", minFreq, maxFreq);
    }
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanSetIoScheduler(JNIEnv *env, jclass, jstring scheduler) {
    JNI_TRY
    if (!scheduler) return;
    jni_utils::ScopedUtfChars sched(env, scheduler);
    if (!sched || env->ExceptionCheck()) return;
    if (!isSafeSysNodeName(sched.c_str())) {
        LOGW("Rejected invalid IO scheduler name");
        return;
    }
    const char* blockPaths[] = {
        "/sys/block/mmcblk0/queue/scheduler",
        "/sys/block/sda/queue/scheduler",
        nullptr
    };
    bool applied = false;
    for (int i = 0; blockPaths[i]; i++) {
        if (fileExists(blockPaths[i]) && isAllowedSysToken(blockPaths[i], sched.c_str(), true)) {
            writeSys(blockPaths[i], sched.c_str());
            applied = true;
        }
    }
    if (applied) {
        LOGI("IO scheduler set to %s", sched.c_str());
    } else {
        LOGW("IO scheduler %s not permitted by queue/scheduler", sched.c_str());
    }
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanSetVmParams(JNIEnv *env, jclass, jstring param, jstring value) {
    JNI_TRY
    if (!param || !value) return;
    jni_utils::ScopedUtfChars p(env, param);
    if (!p || env->ExceptionCheck()) return;
    jni_utils::ScopedUtfChars v(env, value);
    if (!v || env->ExceptionCheck()) return;
    bool allowedVm = (strcmp(p.c_str(), "swappiness") == 0 || strcmp(p.c_str(), "vfs_cache_pressure") == 0
        || strcmp(p.c_str(), "dirty_ratio") == 0 || strcmp(p.c_str(), "dirty_background_ratio") == 0
        || strcmp(p.c_str(), "page-cluster") == 0 || strcmp(p.c_str(), "stat_interval") == 0
        || strcmp(p.c_str(), "watermark_scale_factor") == 0 || strcmp(p.c_str(), "min_free_kbytes") == 0);
    if (!allowedVm || !isSafeSysNodeName(v.c_str())) {
        return;
    }
    char path[128];
    snprintf(path, sizeof(path), "/proc/sys/vm/%s", p.c_str());
    if (fileExists(path)) {
        writeSys(path, v.c_str());
        LOGI("VM param %s set to %s", p.c_str(), v.c_str());
    }
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanSetTcpParams(JNIEnv *env, jclass, jstring param, jstring value) {
    JNI_TRY
    if (!param || !value) return;
    jni_utils::ScopedUtfChars p(env, param);
    if (!p || env->ExceptionCheck()) return;
    jni_utils::ScopedUtfChars v(env, value);
    if (!v || env->ExceptionCheck()) return;
    bool allowedTcp = (strcmp(p.c_str(), "tcp_congestion_control") == 0 || strcmp(p.c_str(), "tcp_fastopen") == 0
        || strcmp(p.c_str(), "tcp_low_latency") == 0 || strcmp(p.c_str(), "tcp_nodelay") == 0
        || strcmp(p.c_str(), "tcp_ecn") == 0 || strcmp(p.c_str(), "tcp_sack") == 0
        || strcmp(p.c_str(), "tcp_timestamps") == 0 || strcmp(p.c_str(), "tcp_window_scaling") == 0);
    if (!allowedTcp || !isSafeSysNodeName(v.c_str())) {
        return;
    }
    char path[128];
    snprintf(path, sizeof(path), "/proc/sys/net/ipv4/%s", p.c_str());
    if (fileExists(path)) {
        writeSys(path, v.c_str());
        LOGI("TCP param %s set to %s", p.c_str(), v.c_str());
    }
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanDisableCpuCore(JNIEnv *env, jclass, jint core) {
    JNI_TRY
    int maxCores = getMaxCpuCores();
    if (core <= 0 || core >= maxCores) return;
    char path[64];
    snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/online", core);
    if (fileExists(path)) {
        writeSys(path, "0");
        LOGI("CPU core %d disabled", core);
    }
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanEnableCpuCore(JNIEnv *env, jclass, jint core) {
    JNI_TRY
    int maxCores = getMaxCpuCores();
    if (core <= 0 || core >= maxCores) return;
    char path[64];
    snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/online", core);
    if (fileExists(path)) {
        writeSys(path, "1");
        LOGI("CPU core %d enabled", core);
    }
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanSetCpuset(JNIEnv *env, jclass, jint pid, jstring cpuset) {
    JNI_TRY
    if (!cpuset || pid <= 1 || pid == getpid()) return;
    jni_utils::ScopedUtfChars cs(env, cpuset);
    if (!cs || env->ExceptionCheck()) return;
    if (!isSafeSysNodeName(cs.c_str())) {
        return;
    }
    char path[128];
    snprintf(path, sizeof(path), "/dev/cpuset/%s/tasks", cs.c_str());
    if (fileExists(path)) {
        char pidBuf[32];
        snprintf(pidBuf, sizeof(pidBuf), "%d", pid);
        writeSys(path, pidBuf);
        LOGI("PID %d moved to cpuset %s", pid, cs.c_str());
    }
    JNI_CATCH_VOID(env)
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanGetCpuInfo(JNIEnv *env, jclass) {
    JNI_TRY
    std::string info = "";
    int maxCores = getMaxCpuCores();
    for (int i = 0; i < maxCores; i++) {
        char path[128];
        snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_cur_freq", i);
        int freq = readIntFromFile(path);
        if (freq > 0) {
            char buf[64];
            snprintf(buf, sizeof(buf), "CPU%d: %d MHz\n", i, freq / 1000);
            info += buf;
        }
    }
    return jni_utils::newSafeStringUTF(env, info);
    JNI_CATCH_RET(env, nullptr)
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanGetGpuInfo(JNIEnv *env, jclass) {
    JNI_TRY
    const char* paths[] = {
        "/sys/class/kgsl/kgsl-3d0/gpuclk",
        "/sys/class/kgsl/kgsl-3d0/max_gpuclk",
        "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage",
        nullptr
    };
    std::string info = "";
    const char* names[] = {"Current: ", "Max: ", "Busy: ", nullptr};
    for (int i = 0; paths[i]; i++) {
        std::string val = readStringFromFile(paths[i]);
        if (!val.empty()) {
            info += names[i];
            info += val;
            info += "\n";
        }
    }
    return jni_utils::newSafeStringUTF(env, info);
    JNI_CATCH_RET(env, nullptr)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanOptimizeNetwork(JNIEnv *env, jclass) {
    JNI_TRY
    writeSys("/proc/sys/net/ipv4/tcp_window_scaling", "1");
    writeSys("/proc/sys/net/ipv4/tcp_timestamps", "1");
    writeSys("/proc/sys/net/ipv4/tcp_sack", "1");
    writeSys("/proc/sys/net/core/rmem_max", "16777216");
    writeSys("/proc/sys/net/core/wmem_max", "16777216");
    writeSys("/proc/sys/net/ipv4/tcp_rmem", "4096 87380 16777216");
    writeSys("/proc/sys/net/ipv4/tcp_wmem", "4096 65536 16777216");
    LOGI("Network optimized");
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanOptimizeIO(JNIEnv *env, jclass) {
    JNI_TRY
    writeSys("/proc/sys/vm/dirty_ratio", "10");
    writeSys("/proc/sys/vm/dirty_background_ratio", "5");
    writeSys("/proc/sys/vm/dirty_expire_centisecs", "1000");
    writeSys("/proc/sys/vm/dirty_writeback_centisecs", "500");
    LOGI("IO optimized");
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanFullOptimization(JNIEnv *env, jclass clazz) {
    JNI_TRY
    Java_com_ilmi_termon_NativeBridge_sysmanOptimizeNetwork(env, clazz);
    Java_com_ilmi_termon_NativeBridge_sysmanOptimizeIO(env, clazz);
    writeSys("/proc/sys/vm/swappiness", "10");
    writeSys("/proc/sys/vm/vfs_cache_pressure", "50");
    writeSys("/proc/sys/vm/min_free_kbytes", "8192");
    LOGI("Full optimization applied");
    JNI_CATCH_VOID(env)
}

}
