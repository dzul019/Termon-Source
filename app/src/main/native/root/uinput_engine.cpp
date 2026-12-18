#include <jni.h>
#include <string>
#include <vector>
#include <mutex>
#include <algorithm>
#include <cerrno>
#include <cstdio>
#include <cstring>
#include <fcntl.h>
#include <unistd.h>
#include <linux/uinput.h>
#include <sys/ioctl.h>
#include <android/log.h>
#include "jni_utils.h"

#define LOG_TAG "UInputEngine"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static constexpr int kMaxScreenX = 1080;
static constexpr int kMaxScreenY = 2400;

static std::mutex g_uinput_mutex;
static std::mutex g_gesture_mutex;
static int g_uinput_fd = -1;
static bool g_initialized = false;

static inline int clampCoord(int val, int maxVal) {
    if (val < 0) return 0;
    if (val > maxVal) return maxVal;
    return val;
}

static bool writeAll(int fd, const void* buf, size_t len) {
    const uint8_t* ptr = static_cast<const uint8_t*>(buf);
    size_t written = 0;
    while (written < len) {
        ssize_t n = write(fd, ptr + written, len - written);
        if (n < 0) {
            if (errno == EINTR || errno == EAGAIN) continue;
            return false;
        }
        if (n == 0) return false;
        written += static_cast<size_t>(n);
    }
    return true;
}

static int openUinput() {
    const char* paths[] = {"/dev/uinput", "/dev/input/uinput", nullptr};
    for (int i = 0; paths[i]; i++) {
        int fd = open(paths[i], O_WRONLY | O_CLOEXEC);
        if (fd >= 0) return fd;
    }
    return -1;
}

static bool setupUinputDevice(int fd) {
    struct uinput_user_dev uidev;
    memset(&uidev, 0, sizeof(uidev));
    snprintf(uidev.name, UINPUT_MAX_NAME_SIZE, "Termon Virtual Input");
    uidev.id.bustype = BUS_VIRTUAL;
    uidev.id.vendor = 0x0001;
    uidev.id.product = 0x0001;
    uidev.id.version = 1;

    if (ioctl(fd, UI_SET_EVBIT, EV_KEY) < 0 ||
        ioctl(fd, UI_SET_EVBIT, EV_ABS) < 0 ||
        ioctl(fd, UI_SET_EVBIT, EV_REL) < 0 ||
        ioctl(fd, UI_SET_EVBIT, EV_SYN) < 0) {
        LOGE("Failed to set uinput EVBIT");
        return false;
    }

    for (int i = 0; i <= 0x2ff; i++) {
        if (ioctl(fd, UI_SET_KEYBIT, i) < 0) {
            LOGE("Failed to set uinput KEYBIT %d", i);
            return false;
        }
    }

    if (ioctl(fd, UI_SET_ABSBIT, ABS_X) < 0 ||
        ioctl(fd, UI_SET_ABSBIT, ABS_Y) < 0 ||
        ioctl(fd, UI_SET_ABSBIT, ABS_MT_SLOT) < 0 ||
        ioctl(fd, UI_SET_ABSBIT, ABS_MT_POSITION_X) < 0 ||
        ioctl(fd, UI_SET_ABSBIT, ABS_MT_POSITION_Y) < 0 ||
        ioctl(fd, UI_SET_ABSBIT, ABS_MT_TRACKING_ID) < 0 ||
        ioctl(fd, UI_SET_ABSBIT, ABS_MT_TOUCH_MAJOR) < 0) {
        LOGE("Failed to set uinput ABSBIT");
        return false;
    }

    uidev.absmax[ABS_X] = kMaxScreenX;
    uidev.absmax[ABS_Y] = kMaxScreenY;
    uidev.absmax[ABS_MT_POSITION_X] = kMaxScreenX;
    uidev.absmax[ABS_MT_POSITION_Y] = kMaxScreenY;
    uidev.absmax[ABS_MT_SLOT] = 9;

    ssize_t wrote = write(fd, &uidev, sizeof(uidev));
    if (wrote != static_cast<ssize_t>(sizeof(uidev))) {
        LOGE("Failed to write uinput device");
        return false;
    }

    if (ioctl(fd, UI_DEV_CREATE) < 0) {
        LOGE("Failed to create uinput device");
        return false;
    }

    return true;
}

static void emitEvent(int fd, uint16_t type, uint16_t code, int32_t value) {
    struct input_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = type;
    ev.code = code;
    ev.value = value;
    writeAll(fd, &ev, sizeof(ev));
}

static void sync(int fd) {
    emitEvent(fd, EV_SYN, SYN_REPORT, 0);
}

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_ilmi_termon_NativeBridge_uinputInit(JNIEnv *env, jclass) {
    JNI_TRY
    std::lock_guard<std::mutex> lock(g_uinput_mutex);
    if (g_initialized) return JNI_TRUE;

    g_uinput_fd = openUinput();
    if (g_uinput_fd < 0) {
        LOGE("Failed to open uinput");
        return JNI_FALSE;
    }

    if (!setupUinputDevice(g_uinput_fd)) {
        close(g_uinput_fd);
        g_uinput_fd = -1;
        return JNI_FALSE;
    }

    g_initialized = true;
    LOGI("UInput engine initialized");
    return JNI_TRUE;
    JNI_CATCH_RET(env, JNI_FALSE)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_uinputTap(JNIEnv *env, jclass, jint x, jint y) {
    JNI_TRY
    std::lock_guard<std::mutex> gestureLock(g_gesture_mutex);
    int cx = clampCoord(x, kMaxScreenX);
    int cy = clampCoord(y, kMaxScreenY);

    {
        std::lock_guard<std::mutex> lock(g_uinput_mutex);
        if (!g_initialized || g_uinput_fd < 0) return;

        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 0);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, 1);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_X, cx);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_Y, cy);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TOUCH_MAJOR, 10);
        sync(g_uinput_fd);
    }

    usleep(50000);

    {
        std::lock_guard<std::mutex> lock(g_uinput_mutex);
        if (!g_initialized || g_uinput_fd < 0) return;

        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 0);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, -1);
        sync(g_uinput_fd);
    }

    LOGI("Tap: %d,%d", cx, cy);
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_uinputSwipe(JNIEnv *env, jclass, jint x1, jint y1, jint x2, jint y2, jint duration) {
    JNI_TRY
    std::lock_guard<std::mutex> gestureLock(g_gesture_mutex);
    int cx1 = clampCoord(x1, kMaxScreenX);
    int cy1 = clampCoord(y1, kMaxScreenY);
    int cx2 = clampCoord(x2, kMaxScreenX);
    int cy2 = clampCoord(y2, kMaxScreenY);
    int clampedDur = duration < 16 ? 16 : (duration > 60000 ? 60000 : duration);
    int steps = clampedDur / 16;
    if (steps < 1) steps = 1;

    {
        std::lock_guard<std::mutex> lock(g_uinput_mutex);
        if (!g_initialized || g_uinput_fd < 0) return;

        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 0);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, 1);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_X, cx1);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_Y, cy1);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TOUCH_MAJOR, 10);
        sync(g_uinput_fd);
    }

    for (int i = 1; i <= steps; i++) {
        usleep(16000);
        int x = clampCoord(cx1 + (cx2 - cx1) * i / steps, kMaxScreenX);
        int y = clampCoord(cy1 + (cy2 - cy1) * i / steps, kMaxScreenY);
        std::lock_guard<std::mutex> lock(g_uinput_mutex);
        if (!g_initialized || g_uinput_fd < 0) return;
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 0);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_X, x);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_Y, y);
        sync(g_uinput_fd);
    }

    {
        std::lock_guard<std::mutex> lock(g_uinput_mutex);
        if (!g_initialized || g_uinput_fd < 0) return;
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 0);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, -1);
        sync(g_uinput_fd);
    }

    LOGI("Swipe: %d,%d -> %d,%d (%dms)", cx1, cy1, cx2, cy2, clampedDur);
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_uinputKey(JNIEnv *env, jclass, jint keycode) {
    JNI_TRY
    std::lock_guard<std::mutex> gestureLock(g_gesture_mutex);
    if (keycode < 0 || keycode > 0x2ff) return;

    {
        std::lock_guard<std::mutex> lock(g_uinput_mutex);
        if (!g_initialized || g_uinput_fd < 0) return;
        emitEvent(g_uinput_fd, EV_KEY, static_cast<uint16_t>(keycode), 1);
        sync(g_uinput_fd);
    }

    usleep(50000);

    {
        std::lock_guard<std::mutex> lock(g_uinput_mutex);
        if (!g_initialized || g_uinput_fd < 0) return;
        emitEvent(g_uinput_fd, EV_KEY, static_cast<uint16_t>(keycode), 0);
        sync(g_uinput_fd);
    }

    LOGI("Key: %d", keycode);
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_uinputMultiTap(JNIEnv *env, jclass, jintArray points, jint count) {
    JNI_TRY
    std::lock_guard<std::mutex> gestureLock(g_gesture_mutex);
    if (points == nullptr || count <= 0) return;
    jsize len = env->GetArrayLength(points);
    int maxCount = len / 2;
    if (count > maxCount) count = maxCount;
    if (count > 10) count = 10;
    if (count <= 0) return;

    jint* coords = env->GetIntArrayElements(points, nullptr);
    if (coords == nullptr) return;
    std::vector<int> clampedCoords;
    try {
        clampedCoords.resize(static_cast<size_t>(count) * 2);
    } catch (...) {
        env->ReleaseIntArrayElements(points, coords, JNI_ABORT);
        throw;
    }
    for (int i = 0; i < count; i++) {
        clampedCoords[static_cast<size_t>(i) * 2] = clampCoord(coords[i * 2], kMaxScreenX);
        clampedCoords[static_cast<size_t>(i) * 2 + 1] = clampCoord(coords[i * 2 + 1], kMaxScreenY);
    }
    env->ReleaseIntArrayElements(points, coords, JNI_ABORT);

    {
        std::lock_guard<std::mutex> lock(g_uinput_mutex);
        if (!g_initialized || g_uinput_fd < 0) return;

        for (int i = 0; i < count; i++) {
            int x = clampedCoords[static_cast<size_t>(i) * 2];
            int y = clampedCoords[static_cast<size_t>(i) * 2 + 1];

            emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, i % 10);
            emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, i + 1);
            emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_X, x);
            emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_Y, y);
            emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TOUCH_MAJOR, 10);
            sync(g_uinput_fd);
        }
    }

    usleep(100000);

    {
        std::lock_guard<std::mutex> lock(g_uinput_mutex);
        if (!g_initialized || g_uinput_fd < 0) return;

        for (int i = 0; i < count; i++) {
            emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, i % 10);
            emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, -1);
            sync(g_uinput_fd);
        }
    }

    LOGI("Multi-tap: %d points", count);
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_uinputPinch(JNIEnv *env, jclass, jint cx, jint cy, jint distance, jboolean zoomIn) {
    JNI_TRY
    std::lock_guard<std::mutex> gestureLock(g_gesture_mutex);
    int clampedCx = clampCoord(cx, kMaxScreenX);
    int clampedCy = clampCoord(cy, kMaxScreenY);
    int clampedDist = distance < 0 ? 0 : (distance > kMaxScreenX ? kMaxScreenX : distance);
    int innerOffset = std::min(20, clampedDist / 4);

    int startX1 = clampCoord(zoomIn ? clampedCx - innerOffset : clampedCx - clampedDist, kMaxScreenX);
    int startX2 = clampCoord(zoomIn ? clampedCx + innerOffset : clampedCx + clampedDist, kMaxScreenX);
    int endX1 = clampCoord(zoomIn ? clampedCx - clampedDist : clampedCx - innerOffset, kMaxScreenX);
    int endX2 = clampCoord(zoomIn ? clampedCx + clampedDist : clampedCx + innerOffset, kMaxScreenX);

    {
        std::lock_guard<std::mutex> lock(g_uinput_mutex);
        if (!g_initialized || g_uinput_fd < 0) return;

        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 0);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, 1);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_X, startX1);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_Y, clampedCy);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TOUCH_MAJOR, 10);

        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 1);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, 2);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_X, startX2);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_Y, clampedCy);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TOUCH_MAJOR, 10);
        sync(g_uinput_fd);
    }

    const int steps = 10;
    for (int i = 1; i <= steps; i++) {
        usleep(16000);
        int curX1 = clampCoord(startX1 + (endX1 - startX1) * i / steps, kMaxScreenX);
        int curX2 = clampCoord(startX2 + (endX2 - startX2) * i / steps, kMaxScreenX);
        std::lock_guard<std::mutex> lock(g_uinput_mutex);
        if (!g_initialized || g_uinput_fd < 0) return;

        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 0);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_X, curX1);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_Y, clampedCy);

        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 1);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_X, curX2);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_Y, clampedCy);
        sync(g_uinput_fd);
    }

    {
        std::lock_guard<std::mutex> lock(g_uinput_mutex);
        if (!g_initialized || g_uinput_fd < 0) return;

        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 0);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, -1);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 1);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, -1);
        sync(g_uinput_fd);
    }

    LOGI("Pinch: zoom=%d, center=%d,%d, distance=%d", zoomIn, clampedCx, clampedCy, clampedDist);
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_uinputLongPress(JNIEnv *env, jclass, jint x, jint y, jint duration) {
    JNI_TRY
    std::lock_guard<std::mutex> gestureLock(g_gesture_mutex);
    int cx = clampCoord(x, kMaxScreenX);
    int cy = clampCoord(y, kMaxScreenY);
    int clamped = duration < 0 ? 0 : (duration > 60000 ? 60000 : duration);

    {
        std::lock_guard<std::mutex> lock(g_uinput_mutex);
        if (!g_initialized || g_uinput_fd < 0) return;

        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 0);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, 1);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_X, cx);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_Y, cy);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TOUCH_MAJOR, 10);
        sync(g_uinput_fd);
    }

    usleep((useconds_t)clamped * 1000);

    {
        std::lock_guard<std::mutex> lock(g_uinput_mutex);
        if (!g_initialized || g_uinput_fd < 0) return;

        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 0);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, -1);
        sync(g_uinput_fd);
    }

    LOGI("Long press: %d,%d (%dms)", cx, cy, clamped);
    JNI_CATCH_VOID(env)
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_uinputDestroy(JNIEnv *env, jclass) {
    JNI_TRY
    std::lock_guard<std::mutex> lock(g_uinput_mutex);
    if (g_uinput_fd >= 0) {
        ioctl(g_uinput_fd, UI_DEV_DESTROY);
        close(g_uinput_fd);
        g_uinput_fd = -1;
        g_initialized = false;
        LOGI("UInput engine destroyed");
    }
    JNI_CATCH_VOID(env)
}

}
