#include <jni.h>
#include <string>
#include <sstream>
#include "secure.h"
#include "root.h"
#include "crypto.h"
#include "security_scanner.h"
#include "sysman.h"
#include "jni_utils.h"

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_ilmi_termon_NativeBridge_initNative(
        JNIEnv *env,
        jobject obj,
        jstring device_id) {
    anti::initConfig();
    if (!device_id) return JNI_FALSE;
    const char* id = env->GetStringUTFChars(device_id, nullptr);
    if (!id) return JNI_FALSE;
    bool result = root::initRootBridge(id);
    env->ReleaseStringUTFChars(device_id, id);
    return result ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_ilmi_termon_NativeBridge_executeRoot(
        JNIEnv *env,
        jobject obj,
        jint command_id,
        jstring payload) {
    return root::executeSecureCommand(command_id, payload, env);
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_encryptData(
        JNIEnv *env,
        jobject obj,
        jstring data) {
    if (!data) return env->NewStringUTF("");
    const char* input = env->GetStringUTFChars(data, nullptr);
    if (!input) return env->NewStringUTF("");
    std::string encrypted = crypto::encryptString(input);
    env->ReleaseStringUTFChars(data, input);
    return jni_utils::newSafeStringUTF(env, encrypted);
}

JNIEXPORT jboolean JNICALL
Java_com_ilmi_termon_NativeBridge_verifyIntegrity(
        JNIEnv *env,
        jobject obj) {
    return anti::checkIntegrity() == 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_getThermalStatus(
        JNIEnv *env,
        jobject obj) {
    std::string status = getThermalNative();
    return jni_utils::newSafeStringUTF(env, status);
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_getGpuStatus(
        JNIEnv *env,
        jobject obj) {
    std::string status = getGpuNative();
    return jni_utils::newSafeStringUTF(env, status);
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_scanMalwareNative(
        JNIEnv *env, jobject obj) {
    auto results = security::scanMalware();
    std::string json = "[";
    for (size_t i = 0; i < results.size(); i++) {
        if (i > 0) json += ",";
        json += "{\"name\":\"" + jni_utils::escapeJsonString(results[i].threat_name) +
                "\",\"path\":\"" + jni_utils::escapeJsonString(results[i].threat_path) +
                "\",\"severity\":" + std::to_string(results[i].severity) + "}";
    }
    json += "]";
    return jni_utils::newSafeStringUTF(env, json);
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_scanPortsNative(
        JNIEnv *env, jobject obj) {
    auto results = security::scanPorts();
    std::string json = "[";
    for (size_t i = 0; i < results.size(); i++) {
        if (i > 0) json += ",";
        json += "{\"port\":" + std::to_string(results[i].port) +
                ",\"service\":\"" + jni_utils::escapeJsonString(results[i].service) +
                "\",\"safe\":" + std::string(results[i].is_safe ? "true" : "false") + "}";
    }
    json += "]";
    return jni_utils::newSafeStringUTF(env, json);
}

JNIEXPORT jboolean JNICALL
Java_com_ilmi_termon_NativeBridge_checkNetworkIntrusionNative(
        JNIEnv *env, jobject obj) {
    return security::checkNetworkIntrusion() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_ilmi_termon_NativeBridge_isPortSafeNative(
        JNIEnv *env, jobject obj, jint port) {
    return security::isPortSafe(port) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_generateSecurityReportNative(
        JNIEnv *env, jobject obj) {
    std::string report = security::generateSecurityReport();
    return jni_utils::newSafeStringUTF(env, report);
}

JNIEXPORT jboolean JNICALL
Java_com_ilmi_termon_NativeBridge_verifyLibraryCRC(
        JNIEnv *env, jobject obj) {
    return anti::verifyLibraryCRC() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_ilmi_termon_NativeBridge_verifyApkHash(
        JNIEnv *env, jobject obj, jstring apkPath) {
    if (!apkPath) return JNI_FALSE;
    const char* path = env->GetStringUTFChars(apkPath, nullptr);
    if (!path) return JNI_FALSE;
    bool result = anti::verifyApkHash(path);
    env->ReleaseStringUTFChars(apkPath, path);
    return result ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_getNativeConfig(
        JNIEnv *env, jobject obj, jint keyIndex) {
    std::string value = anti::getConfigValue(keyIndex);
    return jni_utils::newSafeStringUTF(env, value);
}

JNIEXPORT jboolean JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanInit(
        JNIEnv *env,
        jobject obj,
        jstring device_id) {
    if (!device_id) return JNI_FALSE;
    const char* id = env->GetStringUTFChars(device_id, nullptr);
    if (!id) return JNI_FALSE;
    bool result = sysman::init(id);
    env->ReleaseStringUTFChars(device_id, id);
    return result ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanStartAll(JNIEnv *env, jobject obj) {
    sysman::startAll();
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanStopAll(JNIEnv *env, jobject obj) {
    sysman::stopAll();
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanFreezeBackground(JNIEnv *env, jobject obj) {
    sysman::freezeBackground();
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanThawAll(JNIEnv *env, jobject obj) {
    sysman::thawAll();
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanOptimizeRAM(JNIEnv *env, jobject obj) {
    sysman::optimizeRAM();
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanFocusForeground(JNIEnv *env, jobject obj) {
    sysman::focusForeground();
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanAutoThermal(JNIEnv *env, jobject obj) {
    sysman::autoThermalControl();
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanEmergencyThrottle(JNIEnv *env, jobject obj) {
    sysman::emergencyThrottle();
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanProtectSelf(JNIEnv *env, jobject obj) {
    sysman::protectSelf();
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanAddWhitelist(
        JNIEnv *env,
        jobject obj,
        jstring pkg) {
    if (!pkg) return;
    const char* package = env->GetStringUTFChars(pkg, nullptr);
    if (!package) return;
    sysman::addWhitelist(package);
    env->ReleaseStringUTFChars(pkg, package);
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanRemoveWhitelist(
        JNIEnv *env,
        jobject obj,
        jstring pkg) {
    if (!pkg) return;
    const char* package = env->GetStringUTFChars(pkg, nullptr);
    if (!package) return;
    sysman::removeWhitelist(package);
    env->ReleaseStringUTFChars(pkg, package);
}

JNIEXPORT jint JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanGetCPUTemp(JNIEnv *env, jobject obj) {
    return sysman::readCPUTemp();
}

JNIEXPORT jint JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanGetGPUTemp(JNIEnv *env, jobject obj) {
    return sysman::readGPUTemp();
}

JNIEXPORT jint JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanGetBatteryTemp(JNIEnv *env, jobject obj) {
    return sysman::readBatteryTemp();
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanInjectTap(
        JNIEnv *env, jobject obj, jint x, jint y) {
    sysman::injectTap(x, y);
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanInjectSwipe(
        JNIEnv *env, jobject obj,
        jint x1, jint y1, jint x2, jint y2, jint dur) {
    sysman::injectSwipe(x1, y1, x2, y2, dur);
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanInjectKey(
        JNIEnv *env, jobject obj, jint keycode) {
    sysman::injectKey(keycode);
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanInjectText(
        JNIEnv *env, jobject obj, jstring text) {
    if (!text) return;
    const char* t = env->GetStringUTFChars(text, nullptr);
    if (!t) return;
    sysman::injectText(t);
    env->ReleaseStringUTFChars(text, t);
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanOpenApp(
        JNIEnv *env, jobject obj, jstring pkg) {
    if (!pkg) return;
    const char* p = env->GetStringUTFChars(pkg, nullptr);
    if (!p) return;
    sysman::openApp(p);
    env->ReleaseStringUTFChars(pkg, p);
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanOpenUrl(
        JNIEnv *env, jobject obj, jstring url) {
    if (!url) return;
    const char* u = env->GetStringUTFChars(url, nullptr);
    if (!u) return;
    sysman::openUrl(u);
    env->ReleaseStringUTFChars(url, u);
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanExecShell(
        JNIEnv *env, jobject obj, jstring cmd) {
    if (!cmd) return;
    const char* c = env->GetStringUTFChars(cmd, nullptr);
    if (!c) return;
    sysman::executeShell(c);
    env->ReleaseStringUTFChars(cmd, c);
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanGetStats(
        JNIEnv *env, jobject obj) {
    std::string stats = sysman::getSystemStats();
    return jni_utils::newSafeStringUTF(env, stats);
}

JNIEXPORT jint JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanGetProcessCount(
        JNIEnv *env, jobject obj) {
    return sysman::getProcessCount();
}

JNIEXPORT jint JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanGetTotalRAM(
        JNIEnv *env, jobject obj) {
    return sysman::getTotalRAM();
}

JNIEXPORT jint JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanGetAvailRAM(
        JNIEnv *env, jobject obj) {
    return sysman::getAvailRAM();
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_analyzeScreenImage(
        JNIEnv *env, jobject obj, jbyteArray rgba, jstring goal) {
    if (!rgba || !goal) return env->NewStringUTF("");
    const char *g = env->GetStringUTFChars(goal, nullptr);
    if (!g) return env->NewStringUTF("");
    jbyte *bytes = env->GetByteArrayElements(rgba, nullptr);
    std::string result = "{\"action\":\"wait\",\"reason\":\"vision analysis mode\"}";
    if (bytes) env->ReleaseByteArrayElements(rgba, bytes, JNI_ABORT);
    env->ReleaseStringUTFChars(goal, g);
    return jni_utils::newSafeStringUTF(env, result);
}

}
