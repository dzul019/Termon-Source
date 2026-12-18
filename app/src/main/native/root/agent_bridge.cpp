#include <jni.h>
#include <string>
#include <cstdio>
#include <cstring>
#include <cstdint>
#include <cinttypes>
#include <ctime>
#include <vector>
#include <map>
#include <mutex>
#include <unistd.h>
#include <android/log.h>
#include "jni_utils.h"

#define LOG_TAG "AgentBridge"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static std::mutex g_agent_mutex;
static bool g_agent_initialized = false;
static std::map<std::string, std::string> g_agent_config;
static std::vector<std::string> g_action_log;
static int g_action_count = 0;
static int g_error_count = 0;
static int64_t g_start_time = 0;

static void addToActionLogLocked(const char* action) {
    g_action_log.push_back(action);
    g_action_count++;
    if (g_action_log.size() > 100) {
        g_action_log.erase(g_action_log.begin());
    }
}

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_ilmi_termon_NativeBridge_agentInit(JNIEnv *env, jclass, jstring config_json) {
    JNI_TRY
    {
        std::lock_guard<std::mutex> lock(g_agent_mutex);
        if (g_agent_initialized) {
            return JNI_TRUE;
        }
        g_agent_config["version"] = "1.0.0";
        g_agent_config["state"] = "idle";
        g_agent_config["max_actions"] = "1000";
        g_agent_config["rate_limit"] = "8000";
        g_start_time = static_cast<int64_t>(time(nullptr));
        g_agent_initialized = true;
    }

    if (config_json != nullptr) {
        jni_utils::ScopedUtfChars json(env, config_json);
        if (!json || env->ExceptionCheck()) {
            return JNI_FALSE;
        }
        LOGI("Agent bridge initialized (%zu bytes)", strlen(json.c_str()));
    }

    return JNI_TRUE;
    JNI_CATCH_RET(env, JNI_FALSE)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_agentSetConfig(JNIEnv *env, jclass, jstring key, jstring value) {
    JNI_TRY
    if (key == nullptr || value == nullptr) return;
    jni_utils::ScopedUtfChars k(env, key);
    if (!k || env->ExceptionCheck()) return;
    jni_utils::ScopedUtfChars v(env, value);
    if (!v || env->ExceptionCheck()) return;
    std::string kStr(k.c_str());
    std::string vStr(v.c_str());
    {
        std::lock_guard<std::mutex> lock(g_agent_mutex);
        g_agent_config[kStr] = vStr;
    }
    LOGI("Agent config updated: %s", kStr.c_str());
    JNI_CATCH_VOID(env)
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_agentGetConfig(JNIEnv *env, jclass, jstring key) {
    JNI_TRY
    if (key == nullptr) return env->NewStringUTF("");
    jni_utils::ScopedUtfChars k(env, key);
    if (!k || env->ExceptionCheck()) return nullptr;
    std::string kStr(k.c_str());
    std::string value;
    {
        std::lock_guard<std::mutex> lock(g_agent_mutex);
        auto it = g_agent_config.find(kStr);
        if (it != g_agent_config.end()) {
            value = it->second;
        }
    }
    return jni_utils::newSafeStringUTF(env, value);
    JNI_CATCH_RET(env, nullptr)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_agentLogAction(JNIEnv *env, jclass, jstring action) {
    JNI_TRY
    if (action == nullptr) return;
    jni_utils::ScopedUtfChars a(env, action);
    if (!a || env->ExceptionCheck()) return;
    std::lock_guard<std::mutex> lock(g_agent_mutex);
    addToActionLogLocked(a.c_str());
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_agentLogError(JNIEnv *env, jclass, jstring error) {
    JNI_TRY
    if (error == nullptr) return;
    jni_utils::ScopedUtfChars e(env, error);
    if (!e || env->ExceptionCheck()) return;
    size_t len = strlen(e.c_str());
    {
        std::lock_guard<std::mutex> lock(g_agent_mutex);
        g_error_count++;
        addToActionLogLocked(e.c_str());
    }
    LOGE("Agent error logged (%zu bytes)", len);
    JNI_CATCH_VOID(env)
}

JNIEXPORT jint JNICALL
Java_com_ilmi_termon_NativeBridge_agentGetActionCount(JNIEnv *env, jclass) {
    JNI_TRY
    std::lock_guard<std::mutex> lock(g_agent_mutex);
    return g_action_count;
    JNI_CATCH_RET(env, 0)
}

JNIEXPORT jint JNICALL
Java_com_ilmi_termon_NativeBridge_agentGetErrorCount(JNIEnv *env, jclass) {
    JNI_TRY
    std::lock_guard<std::mutex> lock(g_agent_mutex);
    return g_error_count;
    JNI_CATCH_RET(env, 0)
}

JNIEXPORT jlong JNICALL
Java_com_ilmi_termon_NativeBridge_agentGetUptime(JNIEnv *env, jclass) {
    JNI_TRY
    int64_t start = 0;
    {
        std::lock_guard<std::mutex> lock(g_agent_mutex);
        start = g_start_time;
    }
    if (start == 0) return 0;
    return static_cast<jlong>(static_cast<int64_t>(time(nullptr)) - start);
    JNI_CATCH_RET(env, 0)
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_agentGetActionLog(JNIEnv *env, jclass, jint limit) {
    JNI_TRY
    std::string json = "[";
    {
        std::lock_guard<std::mutex> lock(g_agent_mutex);
        size_t lim = limit > 0 ? static_cast<size_t>(limit) : 0;
        size_t start = (lim > 0 && g_action_log.size() > lim) ? (g_action_log.size() - lim) : 0;
        for (size_t i = start; i < g_action_log.size(); i++) {
            if (i > start) json += ",";
            json += "\"" + jni_utils::escapeJsonString(g_action_log[i]) + "\"";
        }
    }
    json += "]";
    return jni_utils::newSafeStringUTF(env, json);
    JNI_CATCH_RET(env, nullptr)
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_agentGetStatus(JNIEnv *env, jclass) {
    JNI_TRY
    char status[1024];
    {
        std::lock_guard<std::mutex> lock(g_agent_mutex);
        int64_t uptime = g_start_time > 0 ? (static_cast<int64_t>(time(nullptr)) - g_start_time) : 0;
        snprintf(status, sizeof(status),
            "{\"initialized\":%s,\"actionCount\":%d,\"errorCount\":%d,\"uptime\":%" PRId64 ",\"logSize\":%zu}",
            g_agent_initialized ? "true" : "false",
            g_action_count,
            g_error_count,
            uptime,
            g_action_log.size());
    }
    return jni_utils::newSafeStringUTF(env, status);
    JNI_CATCH_RET(env, nullptr)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_agentReset(JNIEnv *env, jclass) {
    JNI_TRY
    {
        std::lock_guard<std::mutex> lock(g_agent_mutex);
        g_action_log.clear();
        g_action_count = 0;
        g_error_count = 0;
        g_start_time = static_cast<int64_t>(time(nullptr));
    }
    LOGI("Agent bridge reset");
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_agentDestroy(JNIEnv *env, jclass) {
    JNI_TRY
    {
        std::lock_guard<std::mutex> lock(g_agent_mutex);
        g_agent_config.clear();
        g_action_log.clear();
        g_action_count = 0;
        g_error_count = 0;
        g_start_time = 0;
        g_agent_initialized = false;
    }
    LOGI("Agent bridge destroyed");
    JNI_CATCH_VOID(env)
}

}
