#include <fstream>
#include <android/log.h>

#define LOG_TAG "GPUNative"
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)

namespace gpu {

static const char* GPU_FREQ = "/proc/gpufreq/gpufreq_opp_freq";
static const char* GPU_POWER = "/proc/gpufreq/gpufreq_power_limited";

void setFrequency(int level) {
    std::ofstream file(GPU_FREQ);
    if(file.is_open()) {
        file << level;
        LOGD("GPU freq set to level: %d", level);
    }
}

void setPowerLimit(bool limited) {
    std::ofstream file(GPU_POWER);
    if(file.is_open()) {
        file << (limited ? "1" : "0");
        LOGD("GPU power limit: %s", limited ? "limited" : "full");
    }
}

int getCurrentFreq() {
    std::ifstream file(GPU_FREQ);
    int freq = 0;
    if(file.is_open()) {
        file >> freq;
    }
    return freq;
}

}

std::string getGpuNative() {
    int freq = gpu::getCurrentFreq();
    std::string status = "freq:" + std::to_string(freq);
    return status;
}
