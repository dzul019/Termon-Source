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

int sysmanStart();
int sysmanStop();
int sysmanFreeze();
int sysmanThaw();
int sysmanOptimizeRAM();
int sysmanFocusForeground();
int sysmanAutoThermal();
int sysmanEmergencyThrottle();
int sysmanProtectSelf();
int sysmanAddWhitelist(const char* pkg);
int sysmanRemoveWhitelist(const char* pkg);
int sysmanGetCPUTemp();
int sysmanGetGPUTemp();
int sysmanGetBatteryTemp();

}

std::string getThermalNative();
std::string getGpuNative();

#endif
