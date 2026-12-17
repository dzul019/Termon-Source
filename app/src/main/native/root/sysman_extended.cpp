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
        write(fd, val, strlen(val));
        close(fd);
    }
}

static int readIntFromFile(const char* path) {
    FILE* f = fopen(path, "r");
    if (!f) return -1;
    int val = -1;
    fscanf(f, "%d", &val);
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

static void execShell(const char* cmd) {
    pid_t pid = fork();
    if (pid == 0) {
        execl("/system/bin/sh", "sh", "-c", cmd, NULL);
        _exit(1);
    } else if (pid > 0) {
        waitpid(pid, nullptr, 0);
    }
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
Java_com_ilmi_termon_NativeBridge_sysmanSetCpuGovernor(JNIEnv *env, jobject obj, jstring governor) {
    if (!governor) return;
    const char* gov = env->GetStringUTFChars(governor, nullptr);
    if (!gov) return;
    if (!isSafeSysNodeName(gov)) {
        LOGW("Rejected invalid CPU governor name");
        env->ReleaseStringUTFChars(governor, gov);
        return;
    }
    bool applied = false;
    for (int i = 0; i < 8; i++) {
        char availPath[128];
        char govPath[128];
        snprintf(availPath, sizeof(availPath), "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_available_governors", i);
        snprintf(govPath, sizeof(govPath), "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_governor", i);
        if (fileExists(govPath) && isAllowedSysToken(availPath, gov, false)) {
            writeSys(govPath, gov);
            applied = true;
        }
    }
    if (applied) {
        LOGI("CPU governor set to %s", gov);
    } else {
        LOGW("CPU governor %s not permitted by scaling_available_governors", gov);
    }
    env->ReleaseStringUTFChars(governor, gov);
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanSetCpuFreq(JNIEnv *env, jobject obj, jint minFreq, jint maxFreq) {
    char minBuf[32], maxBuf[32];
    snprintf(minBuf, sizeof(minBuf), "%d", minFreq);
    snprintf(maxBuf, sizeof(maxBuf), "%d", maxFreq);

    for (int i = 0; i < 8; i++) {
        char minPath[128], maxPath[128];
        snprintf(minPath, sizeof(minPath), "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_min_freq", i);
        snprintf(maxPath, sizeof(maxPath), "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_max_freq", i);
        if (fileExists(minPath)) writeSys(minPath, minBuf);
        if (fileExists(maxPath)) writeSys(maxPath, maxBuf);
    }
    LOGI("CPU freq set: %d - %d kHz", minFreq, maxFreq);
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanSetGpuFreq(JNIEnv *env, jobject obj, jint minFreq, jint maxFreq) {
    const char* gpuPaths[] = {
        "/sys/class/kgsl/kgsl-3d0/min_gpuclk",
        "/sys/class/kgsl/kgsl-3d0/max_gpuclk",
        "/sys/class/misc/mali0/device/clock",
        nullptr
    };

    char minBuf[32], maxBuf[32];
    snprintf(minBuf, sizeof(minBuf), "%d", minFreq);
    snprintf(maxBuf, sizeof(maxBuf), "%d", maxFreq);

    if (fileExists(gpuPaths[0])) writeSys(gpuPaths[0], minBuf);
    if (fileExists(gpuPaths[1])) writeSys(gpuPaths[1], maxBuf);
    LOGI("GPU freq set: %d - %d Hz", minFreq, maxFreq);
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanSetIoScheduler(JNIEnv *env, jobject obj, jstring scheduler) {
    if (!scheduler) return;
    const char* sched = env->GetStringUTFChars(scheduler, nullptr);
    if (!sched) return;
    if (!isSafeSysNodeName(sched)) {
        LOGW("Rejected invalid IO scheduler name");
        env->ReleaseStringUTFChars(scheduler, sched);
        return;
    }
    const char* blockPaths[] = {
        "/sys/block/mmcblk0/queue/scheduler",
        "/sys/block/sda/queue/scheduler",
        nullptr
    };
    bool applied = false;
    for (int i = 0; blockPaths[i]; i++) {
        if (fileExists(blockPaths[i]) && isAllowedSysToken(blockPaths[i], sched, true)) {
            writeSys(blockPaths[i], sched);
            applied = true;
        }
    }
    if (applied) {
        LOGI("IO scheduler set to %s", sched);
    } else {
        LOGW("IO scheduler %s not permitted by queue/scheduler", sched);
    }
    env->ReleaseStringUTFChars(scheduler, sched);
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanSetVmParams(JNIEnv *env, jobject obj, jstring param, jstring value) {
    if (!param || !value) return;
    const char* p = env->GetStringUTFChars(param, nullptr);
    if (!p) return;
    const char* v = env->GetStringUTFChars(value, nullptr);
    if (!v) { env->ReleaseStringUTFChars(param, p); return; }
    if (!isSafeSysNodeName(p)) {
        env->ReleaseStringUTFChars(param, p);
        env->ReleaseStringUTFChars(value, v);
        return;
    }
    char path[128];
    snprintf(path, sizeof(path), "/proc/sys/vm/%s", p);
    if (fileExists(path)) {
        writeSys(path, v);
        LOGI("VM param %s set to %s", p, v);
    }
    env->ReleaseStringUTFChars(param, p);
    env->ReleaseStringUTFChars(value, v);
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanSetTcpParams(JNIEnv *env, jobject obj, jstring param, jstring value) {
    if (!param || !value) return;
    const char* p = env->GetStringUTFChars(param, nullptr);
    if (!p) return;
    const char* v = env->GetStringUTFChars(value, nullptr);
    if (!v) { env->ReleaseStringUTFChars(param, p); return; }
    if (!isSafeSysNodeName(p)) {
        env->ReleaseStringUTFChars(param, p);
        env->ReleaseStringUTFChars(value, v);
        return;
    }
    char path[128];
    snprintf(path, sizeof(path), "/proc/sys/net/ipv4/%s", p);
    if (fileExists(path)) {
        writeSys(path, v);
        LOGI("TCP param %s set to %s", p, v);
    }
    env->ReleaseStringUTFChars(param, p);
    env->ReleaseStringUTFChars(value, v);
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanDisableCpuCore(JNIEnv *env, jobject obj, jint core) {
    char path[64];
    snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/online", core);
    if (fileExists(path)) {
        writeSys(path, "0");
        LOGI("CPU core %d disabled", core);
    }
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanEnableCpuCore(JNIEnv *env, jobject obj, jint core) {
    char path[64];
    snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/online", core);
    if (fileExists(path)) {
        writeSys(path, "1");
        LOGI("CPU core %d enabled", core);
    }
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanSetCpuset(JNIEnv *env, jobject obj, jint pid, jstring cpuset) {
    if (!cpuset) return;
    const char* cs = env->GetStringUTFChars(cpuset, nullptr);
    if (!cs) return;
    if (!isSafeSysNodeName(cs)) {
        env->ReleaseStringUTFChars(cpuset, cs);
        return;
    }
    char path[128];
    snprintf(path, sizeof(path), "/dev/cpuset/%s/tasks", cs);
    if (fileExists(path)) {
        char pidBuf[32];
        snprintf(pidBuf, sizeof(pidBuf), "%d", pid);
        writeSys(path, pidBuf);
        LOGI("PID %d moved to cpuset %s", pid, cs);
    }
    env->ReleaseStringUTFChars(cpuset, cs);
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanGetCpuInfo(JNIEnv *env, jobject obj) {
    std::string info = "";
    for (int i = 0; i < 8; i++) {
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
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanGetGpuInfo(JNIEnv *env, jobject obj) {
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
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanOptimizeNetwork(JNIEnv *env, jobject obj) {
    writeSys("/proc/sys/net/ipv4/tcp_window_scaling", "1");
    writeSys("/proc/sys/net/ipv4/tcp_timestamps", "1");
    writeSys("/proc/sys/net/ipv4/tcp_sack", "1");
    writeSys("/proc/sys/net/core/rmem_max", "16777216");
    writeSys("/proc/sys/net/core/wmem_max", "16777216");
    writeSys("/proc/sys/net/ipv4/tcp_rmem", "4096 87380 16777216");
    writeSys("/proc/sys/net/ipv4/tcp_wmem", "4096 65536 16777216");
    LOGI("Network optimized");
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanOptimizeIO(JNIEnv *env, jobject obj) {
    writeSys("/proc/sys/vm/dirty_ratio", "10");
    writeSys("/proc/sys/vm/dirty_background_ratio", "5");
    writeSys("/proc/sys/vm/dirty_expire_centisecs", "1000");
    writeSys("/proc/sys/vm/dirty_writeback_centisecs", "500");
    LOGI("IO optimized");
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanFullOptimization(JNIEnv *env, jobject obj) {
    Java_com_ilmi_termon_NativeBridge_sysmanOptimizeNetwork(env, obj);
    Java_com_ilmi_termon_NativeBridge_sysmanOptimizeIO(env, obj);
    writeSys("/proc/sys/vm/swappiness", "10");
    writeSys("/proc/sys/vm/vfs_cache_pressure", "50");
    writeSys("/proc/sys/vm/min_free_kbytes", "8192");
    LOGI("Full optimization applied");
}

}
