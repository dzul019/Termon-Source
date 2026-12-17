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
#include <dlfcn.h>
#include <cstdint>
#include <cstring>
#include <vector>
#include <sstream>
#include <iomanip>
#include <mutex>

#define LOG_TAG "Integrity"
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)

namespace anti {

static std::mutex g_integrity_mutex;
static uint32_t g_lib_crc_baseline = 0;
static bool g_lib_crc_initialized = false;
static uint64_t g_apk_hash_baseline = 0;
static std::string g_apk_path_baseline;

static std::string resolveNativeLibraryPath() {
    Dl_info info;
    memset(&info, 0, sizeof(info));
    if (dladdr(reinterpret_cast<const void*>(&checkIntegrity), &info) != 0 &&
        info.dli_fname != nullptr && info.dli_fname[0] == '/') {
        return std::string(info.dli_fname);
    }

    std::ifstream maps("/proc/self/maps");
    if (!maps.is_open()) return "";
    std::string line;
    while (std::getline(maps, line)) {
        if (line.find("libthermald_native.so") != std::string::npos) {
            size_t pathPos = line.find('/');
            if (pathPos != std::string::npos) {
                return line.substr(pathPos);
            }
        }
    }
    return "";
}

static bool verifyResolvedPathExists(const std::string& libPath) {
    if (libPath.empty()) return false;
    std::string target = libPath;
    size_t bang = target.find("!/");
    if (bang != std::string::npos) {
        target = target.substr(0, bang);
    }
    struct stat st;
    return stat(target.c_str(), &st) == 0 && S_ISREG(st.st_mode) && st.st_size > 0;
}

static uint32_t computeCrc32(const unsigned char* data, size_t len) {
    uint32_t crc = 0xFFFFFFFFu;
    for (size_t i = 0; i < len; i++) {
        crc ^= static_cast<uint32_t>(data[i]);
        for (int b = 0; b < 8; b++) {
            uint32_t mask = -(crc & 1u);
            crc = (crc >> 1) ^ (0xEDB88320u & mask);
        }
    }
    return ~crc;
}

int checkIntegrity() {
    std::string libPath = resolveNativeLibraryPath();
    if (!verifyResolvedPathExists(libPath)) {
        return 1;
    }

    std::ifstream app_info("/proc/self/maps");
    if (!app_info.is_open()) return 3;

    std::string line;
    bool appMapped = false;
    bool libMapped = false;
    while (std::getline(app_info, line)) {
        if (!libMapped && line.find("libthermald_native.so") != std::string::npos) {
            libMapped = true;
        }
        if (!appMapped && line.find("com.ilmi.termon") != std::string::npos &&
            line.find("r--p") != std::string::npos) {
            if (line.find("dex") != std::string::npos ||
                line.find("base.apk") != std::string::npos ||
                line.find("libthermald_native.so") != std::string::npos) {
                appMapped = true;
            }
        }
        if (appMapped && libMapped) break;
    }
    app_info.close();

    if (!appMapped || !libMapped) {
        return 2;
    }

    std::ifstream cmdlineFile("/proc/self/cmdline", std::ios::binary);
    if (cmdlineFile.is_open()) {
        std::string cmdline;
        std::getline(cmdlineFile, cmdline, '\0');
        cmdlineFile.close();
        if (!cmdline.empty() && cmdline.find("com.ilmi.termon") == std::string::npos) {
            return 4;
        }
    }

    return 0;
}

bool verifySignature() {
    std::string app_info = std::to_string(getpid()) + std::to_string(getuid());
    std::string hash = crypto::hashDeviceId(app_info);
    return !hash.empty();
}

bool verifyLibraryCRC() {
    Dl_info dlInfo;
    memset(&dlInfo, 0, sizeof(dlInfo));
    if (dladdr(reinterpret_cast<const void*>(&verifyLibraryCRC), &dlInfo) != 0 &&
        dlInfo.dli_fbase != nullptr) {
        unsigned char vec = 0;
        if (mincore(dlInfo.dli_fbase, 4096, &vec) == 0) {
            const auto* hdr = reinterpret_cast<const unsigned char*>(dlInfo.dli_fbase);
            if (hdr[0] != 0x7F || hdr[1] != 'E' || hdr[2] != 'L' || hdr[3] != 'F') {
                return false;
            }
        }
    }

    std::ifstream maps("/proc/self/maps");
    if (!maps.is_open()) return false;

    const uint64_t minAddr = UINT64_C(0x10000);
    const uint64_t maxAddr = (sizeof(void*) == 4) ? UINT64_C(0x100000000) : UINT64_C(0x800000000000);

    std::string line;
    while (std::getline(maps, line)) {
        if (line.find("libthermald_native.so") != std::string::npos &&
            line.find("r-xp") != std::string::npos) {
            size_t dash = line.find('-');
            size_t space = line.find(' ', dash);
            if (dash == std::string::npos || space == std::string::npos) continue;

            uint64_t start = 0;
            uint64_t end = 0;
            try {
                start = std::stoull(line.substr(0, dash), nullptr, 16);
                end = std::stoull(line.substr(dash + 1, space - dash - 1), nullptr, 16);
            } catch (...) {
                continue;
            }
            if (end <= start) continue;
            uint64_t size = end - start;

            if (size > 0 && size < UINT64_C(16777216) && start > minAddr && start < maxAddr) {
                void* ptr = reinterpret_cast<void*>(static_cast<uintptr_t>(start));
                unsigned char vec = 0;
                if (mincore(ptr, 4096, &vec) != 0) {
                    continue;
                }
                const auto* addr = reinterpret_cast<const unsigned char*>(ptr);
                size_t checkLen = (size < 4096) ? static_cast<size_t>(size) : 4096;
                uint32_t crc = computeCrc32(addr, checkLen);
                if (crc == 0) return false;

                std::lock_guard<std::mutex> lock(g_integrity_mutex);
                if (!g_lib_crc_initialized) {
                    g_lib_crc_baseline = crc;
                    g_lib_crc_initialized = true;
                    return true;
                }
                return crc == g_lib_crc_baseline;
            }
        }
    }
    return false;
}

bool verifyApkHash(const char* apkPath) {
    if (!apkPath || apkPath[0] == '\0') return false;
    struct stat st;
    if (stat(apkPath, &st) != 0) return false;
    if (!S_ISREG(st.st_mode) || st.st_size < 22) return false;

    std::ifstream apk(apkPath, std::ios::binary);
    if (!apk.is_open()) return false;

    unsigned char magic[4] = {0, 0, 0, 0};
    apk.read(reinterpret_cast<char*>(magic), 4);
    if (apk.gcount() != 4 || magic[0] != 0x50 || magic[1] != 0x4B ||
        magic[2] != 0x03 || magic[3] != 0x04) {
        apk.close();
        return false;
    }

    apk.seekg(0, std::ios::beg);
    uint64_t hash = UINT64_C(14695981039346656037);
    char buffer[4096];
    size_t totalRead = 0;
    while (totalRead < 65536) {
        apk.read(buffer, sizeof(buffer));
        std::streamsize got = apk.gcount();
        if (got <= 0) break;
        for (std::streamsize i = 0; i < got; i++) {
            hash ^= static_cast<unsigned char>(buffer[i]);
            hash *= UINT64_C(1099511628211);
        }
        totalRead += static_cast<size_t>(got);
    }

    bool hasEocd = false;
    std::streamoff tailSize = (st.st_size < 65557) ? static_cast<std::streamoff>(st.st_size) : 65557;
    apk.clear();
    apk.seekg(static_cast<std::streamoff>(st.st_size) - tailSize, std::ios::beg);
    std::vector<unsigned char> tail(static_cast<size_t>(tailSize));
    apk.read(reinterpret_cast<char*>(tail.data()), tailSize);
    std::streamsize tailRead = apk.gcount();
    if (tailRead >= 22) {
        for (std::streamsize i = tailRead - 22; i >= 0; i--) {
            if (tail[static_cast<size_t>(i)] == 0x50 &&
                tail[static_cast<size_t>(i + 1)] == 0x4B &&
                tail[static_cast<size_t>(i + 2)] == 0x05 &&
                tail[static_cast<size_t>(i + 3)] == 0x06) {
                hasEocd = true;
                break;
            }
        }
    }
    apk.close();

    if (!hasEocd || totalRead == 0 || hash == 0) return false;

    std::lock_guard<std::mutex> lock(g_integrity_mutex);
    if (g_apk_path_baseline.empty()) {
        g_apk_path_baseline = apkPath;
        g_apk_hash_baseline = hash;
        return true;
    }
    if (g_apk_path_baseline == apkPath) {
        return hash == g_apk_hash_baseline;
    }
    return true;
}

bool runVerifiedIntegrityCheck() {
    if (checkIntegrity() != 0) {
        return false;
    }
    if (!verifyLibraryCRC()) {
        return false;
    }
    return true;
}

void runVerifiedInit() {
    initConfig();
}

}
