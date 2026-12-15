#include <fstream>
#include <unistd.h>
#include <android/log.h>

#define LOG_TAG "ThermalNative"
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)

namespace thermal {

static const char* THERMAL_ZONE = "/sys/class/thermal/thermal_zone0/temp";
static const char* THROTTLE_CTRL = "/sys/class/thermal/thermal_zone0/cdev0/cur_state";

int getCurrentTemp() {
    std::ifstream file(THERMAL_ZONE);
    int temp = 0;
    if(file.is_open()) {
        file >> temp;
    }
    return temp / 1000;
}

void setThermalLimit(bool enable) {
    std::ofstream file(THROTTLE_CTRL);
    if(file.is_open()) {
        file << (enable ? "0" : "1");
        LOGD("Thermal limit set: %s", enable ? "disabled" : "enabled");
    }
}

bool isThrottling() {
    std::ifstream file(THROTTLE_CTRL);
    int state = 1;
    if(file.is_open()) {
        file >> state;
    }
    return state > 0;
}

}

std::string getThermalNative() {
    int temp = thermal::getCurrentTemp();
    bool throttling = thermal::isThrottling();
    std::string status = "temp:" + std::to_string(temp) + ",throttle:" + (throttling ? "1" : "0");
    return status;
}
