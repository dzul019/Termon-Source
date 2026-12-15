#include "../include/root.h"
#include "../include/crypto.h"
#include <unistd.h>
#include <sys/wait.h>
#include <cstring>
#include <android/log.h>

#define LOG_TAG "ShellBridge"
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)

namespace root {

static bool rootInitialized = false;
static std::string deviceToken = "";

bool initRootBridge(const char* device_id) {
    if(rootInitialized) return true;

    deviceToken = crypto::hashDeviceId(device_id);
    rootInitialized = true;
    LOGD("Root bridge initialized with token: %s", deviceToken.substr(0, 8).c_str());
    return true;
}

int executeSecureCommand(jint cmd_id, jstring payload, JNIEnv* env) {
    if(!rootInitialized) return -1;

    std::string cmd = root::mapCommand((int)cmd_id);
    if(cmd.empty()) return -2;

    std::string fullCmd = cmd;
    if(payload != nullptr) {
        const char* payloadStr = env->GetStringUTFChars(payload, nullptr);
        if(payloadStr != nullptr) {
            for(int i = 0; payloadStr[i]; i++) {
                char c = payloadStr[i];
                if(c < 32 || c > 126 || c == '\'' || c == '\\' || c == ';' ||
                   c == '|' || c == '&' || c == '$' || c == '`' || c == '"' ||
                   c == '(' || c == ')' || c == '{' || c == '}' || c == '<' ||
                   c == '>' || c == '!' || c == '#' || c == '[' || c == ']') {
                    env->ReleaseStringUTFChars(payload, payloadStr);
                    return -3;
                }
            }
            fullCmd = cmd + " " + payloadStr;
            env->ReleaseStringUTFChars(payload, payloadStr);
        }
    }

    if(!root::validateCommand(fullCmd)) return -3;

    pid_t pid = fork();
    if(pid == 0) {
        close(STDIN_FILENO);
        execl("/system/bin/sh", "sh", "-c", fullCmd.c_str(), nullptr);
        _exit(1);
    } else if(pid > 0) {
        int status;
        waitpid(pid, &status, 0);
        return WEXITSTATUS(status) == 0 ? 0 : -4;
    }
    return -5;
}

}
