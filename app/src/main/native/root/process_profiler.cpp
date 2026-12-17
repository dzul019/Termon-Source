#include <string>
#include <jni.h>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <cstdint>
#include <cinttypes>
#include <dirent.h>
#include <unistd.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <android/log.h>
#include "jni_utils.h"

#define LOG_TAG "ProcessProfiler"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

struct ProcessInfo {
    int pid;
    char name[256];
    int64_t rss_kb;
    int64_t vsize_kb;
    int threads;
    int uid;
    char state;
    uint64_t cpu_time;
    double cpu_percent;
};

static bool parseKbField(const char* line, const char* key, int64_t& out) {
    size_t klen = strlen(key);
    if (strncmp(line, key, klen) != 0) return false;
    const char* p = line + klen;
    while (*p == ' ' || *p == '\t') p++;
    char* endptr = nullptr;
    long long val = strtoll(p, &endptr, 10);
    if (endptr == p) return false;
    out = static_cast<int64_t>(val);
    return true;
}

static bool readProcFile(int pid, const char* file, char* buffer, size_t size) {
    char path[64];
    snprintf(path, sizeof(path), "/proc/%d/%s", pid, file);
    int fd = open(path, O_RDONLY | O_CLOEXEC);
    if (fd < 0) return false;
    ssize_t n = read(fd, buffer, size - 1);
    close(fd);
    if (n > 0) {
        buffer[n] = '\0';
        return true;
    }
    return false;
}

static ProcessInfo getProcessInfo(int pid) {
    ProcessInfo info;
    memset(&info, 0, sizeof(info));
    info.pid = pid;
    info.state = '?';

    char status[1024];
    if (readProcFile(pid, "status", status, sizeof(status))) {
        char* saveptr = nullptr;
        char* line = strtok_r(status, "\n", &saveptr);
        while (line) {
            if (sscanf(line, "Name: %255s", info.name) == 1) {}
            else if (sscanf(line, "Uid: %d", &info.uid) == 1) {}
            else if (sscanf(line, "State: %c", &info.state) == 1) {}
            else if (sscanf(line, "Threads: %d", &info.threads) == 1) {}
            else if (parseKbField(line, "VmRSS:", info.rss_kb)) {}
            else if (parseKbField(line, "VmSize:", info.vsize_kb)) {}
            line = strtok_r(nullptr, "\n", &saveptr);
        }
    }

    char stat[512];
    if (readProcFile(pid, "stat", stat, sizeof(stat))) {
        const char* rparen = strrchr(stat, ')');
        if (rparen != nullptr && rparen[1] == ' ') {
            char stChar = '?';
            unsigned long long utime = 0;
            unsigned long long stime = 0;
            if (sscanf(rparen + 2, "%c %*d %*d %*d %*d %*d %*u %*u %*u %*u %*u %llu %llu",
                       &stChar, &utime, &stime) == 3) {
                info.state = stChar;
                info.cpu_time = static_cast<uint64_t>(utime) + static_cast<uint64_t>(stime);
            }
        }
    }

    return info;
}

static uint64_t getTotalCpuTime() {
    char stat[512];
    int fd = open("/proc/stat", O_RDONLY | O_CLOEXEC);
    if (fd < 0) return 0;
    ssize_t n = read(fd, stat, sizeof(stat) - 1);
    close(fd);
    if (n <= 0) return 0;
    stat[n] = '\0';

    if (strncmp(stat, "cpu", 3) != 0) return 0;
    const char* p = stat + 3;
    uint64_t total = 0;
    int fields = 0;
    while (*p != '\0' && *p != '\n' && fields < 8) {
        while (*p == ' ' || *p == '\t') p++;
        if (*p == '\0' || *p == '\n') break;
        char* endptr = nullptr;
        unsigned long long val = strtoull(p, &endptr, 10);
        if (endptr == p) break;
        total += static_cast<uint64_t>(val);
        fields++;
        p = endptr;
    }
    return fields == 8 ? total : 0;
}

static std::string buildProcessJson(const ProcessInfo& p) {
    char stateStr[2] = { (p.state >= 32 && p.state <= 126) ? p.state : '?', '\0' };
    std::string escapedName = jni_utils::escapeJsonString(p.name);
    std::string escapedState = jni_utils::escapeJsonString(stateStr);
    char numBuf[256];
    snprintf(numBuf, sizeof(numBuf),
        "{\"pid\":%d,\"name\":\"", p.pid);
    std::string out(numBuf);
    out += escapedName;
    snprintf(numBuf, sizeof(numBuf),
        "\",\"rss_kb\":%" PRId64 ",\"vsize_kb\":%" PRId64 ",\"threads\":%d,\"uid\":%d,\"state\":\"",
        p.rss_kb, p.vsize_kb, p.threads, p.uid);
    out += numBuf;
    out += escapedState;
    out += "\"}";
    return out;
}

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_profilerGetTopProcesses(JNIEnv *env, jobject obj, jint limit) {
    ProcessInfo procs[256];
    int count = 0;

    DIR* dir = opendir("/proc");
    if (!dir) return env->NewStringUTF("[]");

    struct dirent* entry;
    while ((entry = readdir(dir)) && count < 256) {
        int pid = atoi(entry->d_name);
        if (pid <= 1) continue;
        procs[count++] = getProcessInfo(pid);
    }
    closedir(dir);

    for (int i = 0; i < count - 1; i++) {
        for (int j = i + 1; j < count; j++) {
            if (procs[j].rss_kb > procs[i].rss_kb) {
                ProcessInfo temp = procs[i];
                procs[i] = procs[j];
                procs[j] = temp;
            }
        }
    }

    int n = limit < count ? limit : count;
    if (n < 0) n = 0;
    std::string json = "[";
    for (int i = 0; i < n; i++) {
        if (i > 0) json += ",";
        json += buildProcessJson(procs[i]);
    }
    json += "]";

    return jni_utils::newSafeStringUTF(env, json);
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_profilerGetProcessByName(JNIEnv *env, jobject obj, jstring name) {
    if (name == nullptr) return env->NewStringUTF("[]");
    const char* search = env->GetStringUTFChars(name, nullptr);
    if (search == nullptr) return env->NewStringUTF("[]");
    ProcessInfo procs[64];
    int count = 0;

    DIR* dir = opendir("/proc");
    if (!dir) {
        env->ReleaseStringUTFChars(name, search);
        return env->NewStringUTF("[]");
    }

    struct dirent* entry;
    while ((entry = readdir(dir)) && count < 64) {
        int pid = atoi(entry->d_name);
        if (pid <= 0) continue;
        ProcessInfo info = getProcessInfo(pid);
        if (strstr(info.name, search)) {
            procs[count++] = info;
        }
    }
    closedir(dir);
    env->ReleaseStringUTFChars(name, search);

    std::string json = "[";
    for (int i = 0; i < count; i++) {
        if (i > 0) json += ",";
        json += buildProcessJson(procs[i]);
    }
    json += "]";

    return jni_utils::newSafeStringUTF(env, json);
}

JNIEXPORT jint JNICALL
Java_com_ilmi_termon_NativeBridge_profilerGetTotalProcesses(JNIEnv *env, jobject obj) {
    int count = 0;
    DIR* dir = opendir("/proc");
    if (!dir) return 0;
    struct dirent* entry;
    while ((entry = readdir(dir))) {
        if (atoi(entry->d_name) > 0) count++;
    }
    closedir(dir);
    return count;
}

JNIEXPORT jlong JNICALL
Java_com_ilmi_termon_NativeBridge_profilerGetTotalRss(JNIEnv *env, jobject obj) {
    int64_t total = 0;
    DIR* dir = opendir("/proc");
    if (!dir) return 0;
    struct dirent* entry;
    while ((entry = readdir(dir))) {
        int pid = atoi(entry->d_name);
        if (pid <= 0) continue;
        ProcessInfo info = getProcessInfo(pid);
        total += info.rss_kb;
    }
    closedir(dir);
    return static_cast<jlong>(total);
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_profilerGetSystemStats(JNIEnv *env, jobject obj) {
    uint64_t totalCpu = getTotalCpuTime();

    int64_t memTotal = 0, memFree = 0, memAvail = 0, cached = 0, buffers = 0;
    FILE* f = fopen("/proc/meminfo", "r");
    if (f) {
        char line[128];
        while (fgets(line, sizeof(line), f)) {
            parseKbField(line, "MemTotal:", memTotal);
            parseKbField(line, "MemFree:", memFree);
            parseKbField(line, "MemAvailable:", memAvail);
            parseKbField(line, "Cached:", cached);
            parseKbField(line, "Buffers:", buffers);
        }
        fclose(f);
    }

    int procs = 0;
    DIR* dir = opendir("/proc");
    if (dir) {
        struct dirent* entry;
        while ((entry = readdir(dir))) {
            if (atoi(entry->d_name) > 0) procs++;
        }
        closedir(dir);
    }

    char json[512];
    snprintf(json, sizeof(json),
        "{\"totalCpuTime\":%" PRIu64 ",\"memTotal_kb\":%" PRId64 ",\"memFree_kb\":%" PRId64 ",\"memAvail_kb\":%" PRId64 ","
        "\"cached_kb\":%" PRId64 ",\"buffers_kb\":%" PRId64 ",\"processCount\":%d}",
        totalCpu, memTotal, memFree, memAvail, cached, buffers, procs);

    return jni_utils::newSafeStringUTF(env, json);
}

}
