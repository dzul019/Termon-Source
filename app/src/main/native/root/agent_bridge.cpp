#include <jni.h>
#include <string>
#include <cstdio>
#include <cstring>
#include <cstdint>
#include <cinttypes>
#include <ctime>
#include <vector>
#include <map>
#include <pthread.h>
#include <unistd.h>
#include <android/log.h>
#include "jni_utils.h"

#define LOG_TAG "AgentBridge"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static pthread_mutex_t g_agent_mutex = PTHREAD_MUTEX_INITIALIZER;
static bool g_agent_initialized = false;
static std::map<std::string, std::string> g_agent_config;
static std::vector<std::string> g_action_log;
static int g_action_count = 0;
static int g_error_count = 0;
static int64_t g_start_time = 0;

static void addToActionLog(const char* action) {
    pthread_mutex_lock(&g_agent_mutex);
    g_action_log.push_back(action);
    g_action_count++;
    if (g_action_log.size() > 100) {
        g_action_log.erase(g_action_log.begin());
    }
    pthread_mutex_unlock(&g_agent_mutex);
}

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_ilmi_termon_NativeBridge_agentInit(JNIEnv *env, jobject obj, jstring config_json) {
    if (g_agent_initialized) return JNI_TRUE;
    if (config_json != nullptr) {
        const char* json = env->GetStringUTFChars(config_json, nullptr);
        if (json != nullptr) {
            LOGI("Agent bridge initialized (%zu bytes)", strlen(json));
            env->ReleaseStringUTFChars(config_json, json);
        }
    }

    pthread_mutex_lock(&g_agent_mutex);
    g_agent_config["version"] = "1.0.0";
    g_agent_config["state"] = "idle";
    g_agent_config["max_actions"] = "1000";
    g_agent_config["rate_limit"] = "8000";
    g_start_time = static_cast<int64_t>(time(nullptr));
    g_agent_initialized = true;
    pthread_mutex_unlock(&g_agent_mutex);

    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_agentSetConfig(JNIEnv *env, jobject obj, jstring key, jstring value) {
    if (key == nullptr || value == nullptr) return;
    const char* k = env->GetStringUTFChars(key, nullptr);
    const char* v = env->GetStringUTFChars(value, nullptr);
    if (k != nullptr && v != nullptr) {
        pthread_mutex_lock(&g_agent_mutex);
        g_agent_config[k] = v;
        pthread_mutex_unlock(&g_agent_mutex);
        LOGI("Agent config updated: %s", k);
    }
    if (k != nullptr) env->ReleaseStringUTFChars(key, k);
    if (v != nullptr) env->ReleaseStringUTFChars(value, v);
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_agentGetConfig(JNIEnv *env, jobject obj, jstring key) {
    if (key == nullptr) return env->NewStringUTF("");
    const char* k = env->GetStringUTFChars(key, nullptr);
    std::string value;
    if (k != nullptr) {
        pthread_mutex_lock(&g_agent_mutex);
        auto it = g_agent_config.find(k);
        if (it != g_agent_config.end()) {
            value = it->second;
        }
        pthread_mutex_unlock(&g_agent_mutex);
        env->ReleaseStringUTFChars(key, k);
    }
    return jni_utils::newSafeStringUTF(env, value);
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_agentLogAction(JNIEnv *env, jobject obj, jstring action) {
    if (action == nullptr) return;
    const char* a = env->GetStringUTFChars(action, nullptr);
    if (a != nullptr) {
        addToActionLog(a);
        env->ReleaseStringUTFChars(action, a);
    }
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_agentLogError(JNIEnv *env, jobject obj, jstring error) {
    if (error == nullptr) return;
    const char* e = env->GetStringUTFChars(error, nullptr);
    if (e != nullptr) {
        pthread_mutex_lock(&g_agent_mutex);
        g_error_count++;
        pthread_mutex_unlock(&g_agent_mutex);
        addToActionLog(e);
        LOGE("Agent error logged (%zu bytes)", strlen(e));
        env->ReleaseStringUTFChars(error, e);
    }
}

JNIEXPORT jint JNICALL
Java_com_ilmi_termon_NativeBridge_agentGetActionCount(JNIEnv *env, jobject obj) {
    pthread_mutex_lock(&g_agent_mutex);
    int count = g_action_count;
    pthread_mutex_unlock(&g_agent_mutex);
    return count;
}

JNIEXPORT jint JNICALL
Java_com_ilmi_termon_NativeBridge_agentGetErrorCount(JNIEnv *env, jobject obj) {
    pthread_mutex_lock(&g_agent_mutex);
    int count = g_error_count;
    pthread_mutex_unlock(&g_agent_mutex);
    return count;
}

JNIEXPORT jlong JNICALL
Java_com_ilmi_termon_NativeBridge_agentGetUptime(JNIEnv *env, jobject obj) {
    pthread_mutex_lock(&g_agent_mutex);
    int64_t start = g_start_time;
    pthread_mutex_unlock(&g_agent_mutex);
    if (start == 0) return 0;
    return static_cast<jlong>(static_cast<int64_t>(time(nullptr)) - start);
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_agentGetActionLog(JNIEnv *env, jobject obj, jint limit) {
    pthread_mutex_lock(&g_agent_mutex);
    std::string json = "[";
    size_t lim = limit > 0 ? static_cast<size_t>(limit) : 0;
    size_t start = (lim > 0 && g_action_log.size() > lim) ? (g_action_log.size() - lim) : 0;
    for (size_t i = start; i < g_action_log.size(); i++) {
        if (i > start) json += ",";
        json += "\"" + jni_utils::escapeJsonString(g_action_log[i]) + "\"";
    }
    json += "]";
    pthread_mutex_unlock(&g_agent_mutex);
    return jni_utils::newSafeStringUTF(env, json);
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_agentGetStatus(JNIEnv *env, jobject obj) {
    pthread_mutex_lock(&g_agent_mutex);
    int64_t uptime = g_start_time > 0 ? (static_cast<int64_t>(time(nullptr)) - g_start_time) : 0;
    char status[1024];
    snprintf(status, sizeof(status),
        "{\"initialized\":%s,\"actionCount\":%d,\"errorCount\":%d,\"uptime\":%" PRId64 ",\"logSize\":%zu}",
        g_agent_initialized ? "true" : "false",
        g_action_count,
        g_error_count,
        uptime,
        g_action_log.size());
    pthread_mutex_unlock(&g_agent_mutex);
    return jni_utils::newSafeStringUTF(env, status);
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_agentReset(JNIEnv *env, jobject obj) {
    pthread_mutex_lock(&g_agent_mutex);
    g_action_log.clear();
    g_action_count = 0;
    g_error_count = 0;
    g_start_time = static_cast<int64_t>(time(nullptr));
    pthread_mutex_unlock(&g_agent_mutex);
    LOGI("Agent bridge reset");
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_agentDestroy(JNIEnv *env, jobject obj) {
    pthread_mutex_lock(&g_agent_mutex);
    g_agent_config.clear();
    g_action_log.clear();
    g_action_count = 0;
    g_error_count = 0;
    g_agent_initialized = false;
    pthread_mutex_unlock(&g_agent_mutex);
    LOGI("Agent bridge destroyed");
}

}
