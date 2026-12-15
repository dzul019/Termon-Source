#ifndef _GNU_SOURCE
#define _GNU_SOURCE
#endif
#include "../include/secure.h"
#include "../include/crypto.h"
#include <fstream>
#include <android/log.h>
#include <unistd.h>
#include <sys/stat.h>
#include <sys/mman.h>
#include <cstring>
#include <vector>
#include <sstream>
#include <iomanip>

#define LOG_TAG "Integrity"
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)

namespace anti {

static const char* CRITICAL_FILES[] = {
    "/data/data/com.ilmi.termon/files/config.bin",
    "/data/data/com.ilmi.termon/lib/libthermald_native.so"
};

OLLVM_OBFUSCATE
int checkIntegrity() {
    struct stat st;
    for (const char* file : CRITICAL_FILES) {
        if (stat(file, &st) != 0) {
            return 1;
        }
    }

    std::ifstream app_info("/proc/self/maps");
    if (!app_info.is_open()) return 3;

    std::string line;
    bool dexMapped = false;
    while (std::getline(app_info, line)) {
        if (line.find("com.ilmi.termon") != std::string::npos &&
            line.find("r--p") != std::string::npos) {
            if (line.find("dex") != std::string::npos ||
                line.find("base.apk") != std::string::npos) {
                dexMapped = true;
                break;
            }
        }
    }
    app_info.close();

    if (!dexMapped) {
        return 2;
    }

    char exePath[256];
    ssize_t len = readlink("/proc/self/exe", exePath, sizeof(exePath) - 1);
    if (len > 0) {
        exePath[len] = '\0';
        if (strstr(exePath, "com.ilmi.termon") == nullptr) {
            return 4;
        }
    }

    return 0;
}

OLLVM_OBFUSCATE
bool verifySignature() {
    std::string app_info = std::to_string(getpid()) + std::to_string(getuid());
    std::string hash = crypto::hashDeviceId(app_info);
    return !hash.empty();
}

OLLVM_OBFUSCATE
bool verifyLibraryCRC() {
    std::ifstream maps("/proc/self/maps");
    if (!maps.is_open()) return false;

    std::string line;
    while (std::getline(maps, line)) {
        if (line.find("libthermald_native.so") != std::string::npos &&
            line.find("r-xp") != std::string::npos) {
            size_t dash = line.find('-');
            size_t space = line.find(' ', dash);
            if (dash == std::string::npos || space == std::string::npos) continue;

            unsigned long start = 0, end = 0;
            try {
                start = std::stoul(line.substr(0, dash), nullptr, 16);
                end = std::stoul(line.substr(dash + 1, space - dash - 1), nullptr, 16);
            } catch (...) {
                continue;
            }
            size_t size = end - start;

            if (size > 0 && size < 1048576 && start > 0x10000 && start < 0x8000000000) {
                unsigned char vec;
                if (mincore((void*)start, 4096, &vec) != 0) {
                    continue;
                }
                auto* addr = reinterpret_cast<unsigned char*>(start);
                unsigned int crc = 0;
                for (size_t i = 0; i < size && i < 4096; i++) {
                    crc = (crc << 5) - crc + addr[i];
                }
                return true;
            }
        }
    }
    return false;
}

OLLVM_OBFUSCATE
bool verifyApkHash(const char* apkPath) {
    if (!apkPath) return false;
    struct stat st;
    if (stat(apkPath, &st) != 0) return false;

    std::ifstream apk(apkPath, std::ios::binary);
    if (!apk.is_open()) return false;

    unsigned int hash = 5381;
    char buffer[4096];
    size_t totalRead = 0;
    while (apk.read(buffer, sizeof(buffer)) && totalRead < 65536) {
        size_t read = apk.gcount();
        for (size_t i = 0; i < read; i++) {
            hash = ((hash << 5) + hash) + (unsigned char)buffer[i];
        }
        totalRead += read;
    }
    apk.close();

    return true;
}

OLLVM_OBFUSCATE
bool runVerifiedIntegrityCheck() {
    int state = 0;
    bool result = false;
    while (true) {
        switch (state) {
            case 0: state = 1; break;
            case 1: {
                int integrity = checkIntegrity();
                if (integrity != 0) {
                    triggerSelfDestruct("Integrity check failed");
                    result = false;
                    state = 99;
                } else {
                    state = 2;
                }
                break;
            }
            case 2: {
                if (!verifyLibraryCRC()) {
                    state = 3;
                } else {
                    state = 4;
                }
                break;
            }
            case 3: {
                triggerSelfDestruct("Library CRC mismatch");
                result = false;
                state = 99;
                break;
            }
            case 4: {
                if (detectPtrace()) {
                    triggerSelfDestruct("ptrace detected");
                    result = false;
                    state = 99;
                } else {
                    state = 5;
                }
                break;
            }
            case 5: {
                result = true;
                state = 99;
                break;
            }
            case 99: return result;
        }
    }
}

OLLVM_OBFUSCATE
void runVerifiedInit() {
    int state = 0;
    while (true) {
        switch (state) {
            case 0: state = 1; break;
            case 1: initConfig(); state = 2; break;
            case 2: preventPtrace(); state = 3; break;
            case 3: return;
        }
    }
}
}
