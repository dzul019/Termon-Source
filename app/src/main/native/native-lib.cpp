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
        jclass,
        jstring device_id) {
    JNI_TRY
    anti::initConfig();
    if (!device_id) return JNI_FALSE;
    jni_utils::ScopedUtfChars id(env, device_id);
    if (!id || env->ExceptionCheck()) return JNI_FALSE;
    bool result = root::initRootBridge(id.c_str());
    return result ? JNI_TRUE : JNI_FALSE;
    JNI_CATCH_RET(env, JNI_FALSE)
}

JNIEXPORT jint JNICALL
Java_com_ilmi_termon_NativeBridge_executeRoot(
        JNIEnv *env,
        jclass,
        jint command_id,
        jstring payload) {
    JNI_TRY
    return root::executeSecureCommand(command_id, payload, env);
    JNI_CATCH_RET(env, -1)
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_encryptData(
        JNIEnv *env,
        jclass,
        jstring data) {
    JNI_TRY
    if (!data) return env->NewStringUTF("");
    jni_utils::ScopedUtfChars input(env, data);
    if (!input || env->ExceptionCheck()) return nullptr;
    std::string encrypted = crypto::encryptString(input.c_str());
    return jni_utils::newSafeStringUTF(env, encrypted);
    JNI_CATCH_RET(env, nullptr)
}

JNIEXPORT jboolean JNICALL
Java_com_ilmi_termon_NativeBridge_verifyIntegrity(
        JNIEnv *env,
        jclass) {
    JNI_TRY
    return anti::checkIntegrity() == 0 ? JNI_TRUE : JNI_FALSE;
    JNI_CATCH_RET(env, JNI_FALSE)
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_getThermalStatus(
        JNIEnv *env,
        jclass) {
    JNI_TRY
    std::string status = getThermalNative();
    return jni_utils::newSafeStringUTF(env, status);
    JNI_CATCH_RET(env, nullptr)
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_getGpuStatus(
        JNIEnv *env,
        jclass) {
    JNI_TRY
    std::string status = getGpuNative();
    return jni_utils::newSafeStringUTF(env, status);
    JNI_CATCH_RET(env, nullptr)
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_scanMalwareNative(
        JNIEnv *env, jclass) {
    JNI_TRY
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
    JNI_CATCH_RET(env, nullptr)
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_scanPortsNative(
        JNIEnv *env, jclass) {
    JNI_TRY
    auto results = security::scanPorts();
    std::string json = "[";
    bool first = true;
    for (size_t i = 0; i < results.size(); i++) {
        if (results[i].status != "open") continue;
        if (!first) json += ",";
        first = false;
        json += "{\"port\":" + std::to_string(results[i].port) +
                ",\"status\":\"" + jni_utils::escapeJsonString(results[i].status) +
                "\",\"service\":\"" + jni_utils::escapeJsonString(results[i].service) +
                "\",\"safe\":" + std::string(results[i].is_safe ? "true" : "false") + "}";
    }
    json += "]";
    return jni_utils::newSafeStringUTF(env, json);
    JNI_CATCH_RET(env, nullptr)
}

JNIEXPORT jboolean JNICALL
Java_com_ilmi_termon_NativeBridge_checkNetworkIntrusionNative(
        JNIEnv *env, jclass) {
    JNI_TRY
    return security::checkNetworkIntrusion() ? JNI_TRUE : JNI_FALSE;
    JNI_CATCH_RET(env, JNI_FALSE)
}

JNIEXPORT jboolean JNICALL
Java_com_ilmi_termon_NativeBridge_isPortSafeNative(
        JNIEnv *env, jclass, jint port) {
    JNI_TRY
    return security::isPortSafe(port) ? JNI_TRUE : JNI_FALSE;
    JNI_CATCH_RET(env, JNI_FALSE)
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_generateSecurityReportNative(
        JNIEnv *env, jclass) {
    JNI_TRY
    std::string report = security::generateSecurityReport();
    return jni_utils::newSafeStringUTF(env, report);
    JNI_CATCH_RET(env, nullptr)
}

JNIEXPORT jboolean JNICALL
Java_com_ilmi_termon_NativeBridge_verifyLibraryCRC(
        JNIEnv *env, jclass) {
    JNI_TRY
    return anti::verifyLibraryCRC() ? JNI_TRUE : JNI_FALSE;
    JNI_CATCH_RET(env, JNI_FALSE)
}

JNIEXPORT jboolean JNICALL
Java_com_ilmi_termon_NativeBridge_verifyApkHash(
        JNIEnv *env, jclass, jstring apkPath) {
    JNI_TRY
    if (!apkPath) return JNI_FALSE;
    jni_utils::ScopedUtfChars path(env, apkPath);
    if (!path || env->ExceptionCheck()) return JNI_FALSE;
    bool result = anti::verifyApkHash(path.c_str());
    return result ? JNI_TRUE : JNI_FALSE;
    JNI_CATCH_RET(env, JNI_FALSE)
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_getNativeConfig(
        JNIEnv *env, jclass, jint keyIndex) {
    JNI_TRY
    std::string value = anti::getConfigValue(keyIndex);
    return jni_utils::newSafeStringUTF(env, value);
    JNI_CATCH_RET(env, nullptr)
}

JNIEXPORT jboolean JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanInit(
        JNIEnv *env,
        jclass,
        jstring device_id) {
    JNI_TRY
    if (!device_id) return JNI_FALSE;
    jni_utils::ScopedUtfChars id(env, device_id);
    if (!id || env->ExceptionCheck()) return JNI_FALSE;
    bool result = sysman::init(id.c_str());
    return result ? JNI_TRUE : JNI_FALSE;
    JNI_CATCH_RET(env, JNI_FALSE)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanStartAll(JNIEnv *env, jclass) {
    JNI_TRY
    sysman::startAll();
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanStopAll(JNIEnv *env, jclass) {
    JNI_TRY
    sysman::stopAll();
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanFreezeBackground(JNIEnv *env, jclass) {
    JNI_TRY
    sysman::freezeBackground();
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanThawAll(JNIEnv *env, jclass) {
    JNI_TRY
    sysman::thawAll();
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanOptimizeRAM(JNIEnv *env, jclass) {
    JNI_TRY
    sysman::optimizeRAM();
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanFocusForeground(JNIEnv *env, jclass) {
    JNI_TRY
    sysman::focusForeground();
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanAutoThermal(JNIEnv *env, jclass) {
    JNI_TRY
    sysman::autoThermalControl();
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanEmergencyThrottle(JNIEnv *env, jclass) {
    JNI_TRY
    sysman::emergencyThrottle();
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanProtectSelf(JNIEnv *env, jclass) {
    JNI_TRY
    sysman::protectSelf();
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanAddWhitelist(
        JNIEnv *env,
        jclass,
        jstring pkg) {
    JNI_TRY
    if (!pkg) return;
    jni_utils::ScopedUtfChars package(env, pkg);
    if (!package || env->ExceptionCheck()) return;
    sysman::addWhitelist(package.c_str());
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanRemoveWhitelist(
        JNIEnv *env,
        jclass,
        jstring pkg) {
    JNI_TRY
    if (!pkg) return;
    jni_utils::ScopedUtfChars package(env, pkg);
    if (!package || env->ExceptionCheck()) return;
    sysman::removeWhitelist(package.c_str());
    JNI_CATCH_VOID(env)
}

JNIEXPORT jint JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanGetCPUTemp(JNIEnv *env, jclass) {
    JNI_TRY
    return sysman::readCPUTemp();
    JNI_CATCH_RET(env, 0)
}

JNIEXPORT jint JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanGetGPUTemp(JNIEnv *env, jclass) {
    JNI_TRY
    return sysman::readGPUTemp();
    JNI_CATCH_RET(env, 0)
}

JNIEXPORT jint JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanGetBatteryTemp(JNIEnv *env, jclass) {
    JNI_TRY
    return sysman::readBatteryTemp();
    JNI_CATCH_RET(env, 0)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanInjectTap(
        JNIEnv *env, jclass, jint x, jint y) {
    JNI_TRY
    sysman::injectTap(x, y);
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanInjectSwipe(
        JNIEnv *env, jclass,
        jint x1, jint y1, jint x2, jint y2, jint dur) {
    JNI_TRY
    sysman::injectSwipe(x1, y1, x2, y2, dur);
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanInjectKey(
        JNIEnv *env, jclass, jint keycode) {
    JNI_TRY
    sysman::injectKey(keycode);
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanInjectText(
        JNIEnv *env, jclass, jstring text) {
    JNI_TRY
    if (!text) return;
    jni_utils::ScopedUtfChars t(env, text);
    if (!t || env->ExceptionCheck()) return;
    sysman::injectText(t.c_str());
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanOpenApp(
        JNIEnv *env, jclass, jstring pkg) {
    JNI_TRY
    if (!pkg) return;
    jni_utils::ScopedUtfChars p(env, pkg);
    if (!p || env->ExceptionCheck()) return;
    sysman::openApp(p.c_str());
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanOpenUrl(
        JNIEnv *env, jclass, jstring url) {
    JNI_TRY
    if (!url) return;
    jni_utils::ScopedUtfChars u(env, url);
    if (!u || env->ExceptionCheck()) return;
    sysman::openUrl(u.c_str());
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanExecShell(
        JNIEnv *env, jclass, jstring cmd) {
    JNI_TRY
    if (!cmd) return;
    jni_utils::ScopedUtfChars c(env, cmd);
    if (!c || env->ExceptionCheck()) return;
    sysman::executeShell(c.c_str());
    JNI_CATCH_VOID(env)
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanGetStats(
        JNIEnv *env, jclass) {
    JNI_TRY
    std::string stats = sysman::getSystemStats();
    return jni_utils::newSafeStringUTF(env, stats);
    JNI_CATCH_RET(env, nullptr)
}

JNIEXPORT jint JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanGetProcessCount(
        JNIEnv *env, jclass) {
    JNI_TRY
    return sysman::getProcessCount();
    JNI_CATCH_RET(env, 0)
}

JNIEXPORT jint JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanGetTotalRAM(
        JNIEnv *env, jclass) {
    JNI_TRY
    return sysman::getTotalRAM();
    JNI_CATCH_RET(env, 0)
}

JNIEXPORT jint JNICALL
Java_com_ilmi_termon_NativeBridge_sysmanGetAvailRAM(
        JNIEnv *env, jclass) {
    JNI_TRY
    return sysman::getAvailRAM();
    JNI_CATCH_RET(env, 0)
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_analyzeScreenImage(
        JNIEnv *env, jclass, jbyteArray rgba, jstring goal) {
    JNI_TRY
    if (!rgba || !goal) return env->NewStringUTF("");
    jni_utils::ScopedUtfChars g(env, goal);
    if (!g || env->ExceptionCheck()) return nullptr;
    std::string result = "{\"action\":\"wait\",\"reason\":\"vision analysis mode\"}";
    return jni_utils::newSafeStringUTF(env, result);
    JNI_CATCH_RET(env, nullptr)
}

}
