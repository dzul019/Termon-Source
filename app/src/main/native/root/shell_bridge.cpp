#include "../include/root.h"
#include "../include/crypto.h"
#include "../include/sysman.h"
#include "../include/jni_utils.h"
#include <fcntl.h>
#include <unistd.h>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <mutex>
#include <android/log.h>

#define LOG_TAG "ShellBridge"
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

namespace root {

static std::mutex g_root_mutex;
static bool rootInitialized = false;
static std::string deviceToken = "";

static bool isValidPackageArg(const char* s) {
    if (!s || !s[0]) return false;
    size_t len = 0;
    for (size_t i = 0; s[i]; i++) {
        char c = s[i];
        bool ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
            || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-';
        if (!ok) return false;
        if (++len > 128) return false;
    }
    return len >= 3;
}

static bool writeCpuGovernorAll(const char* gov) {
    bool applied = false;
    long n = sysconf(_SC_NPROCESSORS_CONF);
    int maxCores = (n > 0 && n <= 128) ? static_cast<int>(n) : 8;
    for (int i = 0; i < maxCores; i++) {
        char availPath[128];
        char govPath[128];
        snprintf(availPath, sizeof(availPath), "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_available_governors", i);
        snprintf(govPath, sizeof(govPath), "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_governor", i);
        std::ifstream f(availPath);
        if (!f.is_open()) continue;
        std::string tok;
        bool allowed = false;
        while (f >> tok) {
            if (tok == gov) { allowed = true; break; }
        }
        if (!allowed) continue;
        int fd = open(govPath, O_WRONLY | O_CLOEXEC);
        if (fd >= 0) {
            ssize_t w = write(fd, gov, strlen(gov));
            close(fd);
            if (w > 0) applied = true;
        }
    }
    return applied;
}

bool initRootBridge(const char* device_id) {
    std::lock_guard<std::mutex> lock(g_root_mutex);
    if (rootInitialized) return true;
    if (!device_id) return false;
    deviceToken = crypto::hashDeviceId(device_id);
    rootInitialized = true;
    LOGD("Root bridge initialized");
    return true;
}

int executeSecureCommand(jint cmd_id, jstring payload, JNIEnv* env) {
    bool initialized = false;
    {
        std::lock_guard<std::mutex> lock(g_root_mutex);
        initialized = rootInitialized;
    }
    if (!initialized || !env) return -1;

    std::string mapped = root::mapCommand((int)cmd_id);
    if (mapped.empty() || !root::validateCommand(mapped)) return -2;

    std::string arg;
    if (payload != nullptr) {
        jni_utils::ScopedUtfChars payloadStr(env, payload);
        if (!payloadStr || env->ExceptionCheck()) {
            return -1;
        }
        arg.assign(payloadStr.c_str());
    }

    switch ((int)cmd_id) {
        case 1: return writeCpuGovernorAll("performance") ? 0 : -4;
        case 2: return writeCpuGovernorAll("powersave") ? 0 : -4;
        case 3: return writeCpuGovernorAll("schedutil") ? 0 : -4;
        case 14: sysman::optimizeRAM(); return 0;
        case 20: sysman::startAll(); return 0;
        case 21: sysman::stopAll(); return 0;
        case 22: sysman::freezeBackground(); return 0;
        case 23: sysman::thawAll(); return 0;
        case 24: sysman::optimizeRAM(); return 0;
        case 25: sysman::focusForeground(); return 0;
        case 26: sysman::autoThermalControl(); return 0;
        case 27: sysman::emergencyThrottle(); return 0;
        case 28: sysman::protectSelf(); return 0;
        case 29:
            if (!isValidPackageArg(arg.c_str())) return -3;
            sysman::addWhitelist(arg.c_str());
            return 0;
        case 30:
            if (!isValidPackageArg(arg.c_str())) return -3;
            sysman::removeWhitelist(arg.c_str());
            return 0;
        default:
            LOGW("Unsupported native command id: %d", (int)cmd_id);
            return -2;
    }
}

}
