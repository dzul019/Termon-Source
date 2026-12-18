#ifndef ROOT_H
#define ROOT_H

#include <jni.h>
#include <string>
#include <vector>

namespace root {

bool initRootBridge(const char* device_id);
int executeSecureCommand(jint cmd_id, jstring payload, JNIEnv* env);
std::string mapCommand(int cmd_id);
bool validateCommand(const std::string& cmd);

}

std::string getThermalNative();
std::string getGpuNative();

#endif
