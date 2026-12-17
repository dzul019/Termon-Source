#include <unistd.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/un.h>
#include <cstring>
#include <android/log.h>
#include "../include/sysman.h"

#define LOG_TAG "RootDaemon"
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)

static const char* SOCKET_PATH = "/dev/socket/thermald_root";
static int g_daemon_sock = -1;

namespace root {

bool startDaemon() {
    if (g_daemon_sock >= 0) {
        close(g_daemon_sock);
        g_daemon_sock = -1;
    }
    int sock = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (sock < 0) return false;

    struct sockaddr_un addr;
    memset(&addr, 0, sizeof(addr));
    addr.sun_family = AF_UNIX;
    strncpy(addr.sun_path, SOCKET_PATH, sizeof(addr.sun_path) - 1);

    unlink(SOCKET_PATH);
    if (bind(sock, (struct sockaddr*)&addr, sizeof(addr)) < 0) {
        close(sock);
        return false;
    }

    chmod(SOCKET_PATH, 0600);
    if (listen(sock, 5) < 0) {
        close(sock);
        unlink(SOCKET_PATH);
        return false;
    }
    g_daemon_sock = sock;
    LOGD("Root daemon started");
    return true;
}

void stopDaemon() {
    if (g_daemon_sock >= 0) {
        close(g_daemon_sock);
        g_daemon_sock = -1;
    }
    unlink(SOCKET_PATH);
    LOGD("Root daemon stopped");
}

int sysmanStart() {
    sysman::startAll();
    return 0;
}

int sysmanStop() {
    sysman::stopAll();
    return 0;
}

int sysmanFreeze() {
    sysman::freezeBackground();
    return 0;
}

int sysmanThaw() {
    sysman::thawAll();
    return 0;
}

int sysmanOptimizeRAM() {
    sysman::optimizeRAM();
    return 0;
}

int sysmanFocusForeground() {
    sysman::focusForeground();
    return 0;
}

int sysmanAutoThermal() {
    sysman::autoThermalControl();
    return 0;
}

int sysmanEmergencyThrottle() {
    sysman::emergencyThrottle();
    return 0;
}

int sysmanProtectSelf() {
    sysman::protectSelf();
    return 0;
}

int sysmanAddWhitelist(const char* pkg) {
    sysman::addWhitelist(pkg);
    return 0;
}

int sysmanRemoveWhitelist(const char* pkg) {
    sysman::removeWhitelist(pkg);
    return 0;
}

int sysmanGetCPUTemp() {
    return sysman::readCPUTemp();
}

int sysmanGetGPUTemp() {
    return sysman::readGPUTemp();
}

int sysmanGetBatteryTemp() {
    return sysman::readBatteryTemp();
}

}
