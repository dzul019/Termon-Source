#ifndef SECURE_H
#define SECURE_H

#include <jni.h>
#include <string>

namespace anti {

int checkIntegrity();
bool verifySignature();
bool verifyLibraryCRC();
bool verifyApkHash(const char* apkPath);

std::string getConfigValue(int keyIndex);
void initConfig();

void runVerifiedInit();
bool runVerifiedIntegrityCheck();

}

#endif
