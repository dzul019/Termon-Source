#include <string>
#include <jni.h>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <dirent.h>
#include <unistd.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <android/log.h>

#define LOG_TAG "ProcessProfiler"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

struct ProcessInfo {
    int pid;
    char name[256];
    long rss_kb;
    long vsize_kb;
    int threads;
    int uid;
    char state;
    long cpu_time;
    double cpu_percent;
};

static bool readProcFile(int pid, const char* file, char* buffer, size_t size) {
    char path[64];
    snprintf(path, sizeof(path), "/proc/%d/%s", pid, file);
    int fd = open(path, O_RDONLY);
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
            else if (sscanf(line, "VmRSS: %ld kB", &info.rss_kb) == 1) {}
            else if (sscanf(line, "VmSize: %ld kB", &info.vsize_kb) == 1) {}
            line = strtok_r(nullptr, "\n", &saveptr);
        }
    }

    char stat[512];
    if (readProcFile(pid, "stat", stat, sizeof(stat))) {
        unsigned long utime, stime;
        if (sscanf(stat, "%*d %*s %c %*d %*d %*d %*d %*d %*u %*u %*u %*u %*u %lu %lu",
                   &info.state, &utime, &stime) >= 3) {
            info.cpu_time = utime + stime;
        }
    }

    return info;
}

static long getTotalCpuTime() {
    char stat[512];
    int fd = open("/proc/stat", O_RDONLY);
    if (fd < 0) return 0;
    ssize_t n = read(fd, stat, sizeof(stat) - 1);
    close(fd);
    if (n <= 0) return 0;
    stat[n] = '\0';

    unsigned long user, nice, system, idle, iowait, irq, softirq, steal;
    if (sscanf(stat, "cpu %lu %lu %lu %lu %lu %lu %lu %lu",
               &user, &nice, &system, &idle, &iowait, &irq, &softirq, &steal) == 8) {
        return user + nice + system + idle + iowait + irq + softirq + steal;
    }
    return 0;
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
    std::string json = "[";
    for (int i = 0; i < n; i++) {
        if (i > 0) json += ",";
        char buf[512];
        snprintf(buf, sizeof(buf),
            "{\"pid\":%d,\"name\":\"%s\",\"rss_kb\":%ld,\"vsize_kb\":%ld,\"threads\":%d,\"uid\":%d,\"state\":\"%c\"}",
            procs[i].pid, procs[i].name, procs[i].rss_kb, procs[i].vsize_kb,
            procs[i].threads, procs[i].uid, procs[i].state);
        json += buf;
    }
    json += "]";

    return env->NewStringUTF(json.c_str());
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
        char buf[512];
        snprintf(buf, sizeof(buf),
            "{\"pid\":%d,\"name\":\"%s\",\"rss_kb\":%ld,\"vsize_kb\":%ld,\"threads\":%d,\"uid\":%d,\"state\":\"%c\"}",
            procs[i].pid, procs[i].name, procs[i].rss_kb, procs[i].vsize_kb,
            procs[i].threads, procs[i].uid, procs[i].state);
        json += buf;
    }
    json += "]";

    return env->NewStringUTF(json.c_str());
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
    long total = 0;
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
    return total;
}

JNIEXPORT jstring JNICALL
Java_com_ilmi_termon_NativeBridge_profilerGetSystemStats(JNIEnv *env, jobject obj) {
    long totalCpu = getTotalCpuTime();

    long memTotal = 0, memFree = 0, memAvail = 0, cached = 0, buffers = 0;
    FILE* f = fopen("/proc/meminfo", "r");
    if (f) {
        char line[128];
        while (fgets(line, sizeof(line), f)) {
            sscanf(line, "MemTotal: %ld kB", &memTotal);
            sscanf(line, "MemFree: %ld kB", &memFree);
            sscanf(line, "MemAvailable: %ld kB", &memAvail);
            sscanf(line, "Cached: %ld kB", &cached);
            sscanf(line, "Buffers: %ld kB", &buffers);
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
        "{\"totalCpuTime\":%ld,\"memTotal_kb\":%ld,\"memFree_kb\":%ld,\"memAvail_kb\":%ld,"
        "\"cached_kb\":%ld,\"buffers_kb\":%ld,\"processCount\":%d}",
        totalCpu, memTotal, memFree, memAvail, cached, buffers, procs);

    return env->NewStringUTF(json);
}

}
