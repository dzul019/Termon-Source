#ifndef SECURE_H
#define SECURE_H

#include <jni.h>
#include <string>

#ifdef OLLVM_OBFUSCATE_ENABLED
#define OLLVM_OBFUSCATE __attribute__((__annotate__(("flatten,obfuscate"))))
#else
#define OLLVM_OBFUSCATE
#endif

namespace anti {

int checkIntegrity();
bool verifySignature();
bool verifyLibraryCRC();
bool verifyApkHash(const char* apkPath);

bool detectDebug();
bool detectDebugByFork();
bool detectDebugByProc();
void startAntiDebugLoop();

bool detectFrida();
bool detectFridaPorts();
bool detectFridaFiles();
bool detectFridaDBus();
bool detectFridaPipe();
bool detectFridaMaps();
void startAntiFridaLoop();

bool detectHook();
bool checkLoadedLibs();
bool checkFunctionPrologue(void* func, const unsigned char* expected);

bool detectPtrace();
void preventPtrace();

void triggerSelfDestruct(const char* reason);
void wipeAppData();
bool wasTampered();

std::string getConfigValue(int keyIndex);
void initConfig();

void runVerifiedInit();
bool runVerifiedIntegrityCheck();

}

#endif
