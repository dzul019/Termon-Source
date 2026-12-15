#include <jni.h>
#include <string>
#include <cstdio>
#include <cstring>
#include <fcntl.h>
#include <unistd.h>
#include <linux/uinput.h>
#include <sys/ioctl.h>
#include <android/log.h>

#define LOG_TAG "UInputEngine"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static int g_uinput_fd = -1;
static bool g_initialized = false;

static int openUinput() {
    const char* paths[] = {"/dev/uinput", "/dev/input/uinput", nullptr};
    for (int i = 0; paths[i]; i++) {
        int fd = open(paths[i], O_WRONLY | O_NONBLOCK);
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

    ioctl(fd, UI_SET_EVBIT, EV_KEY);
    ioctl(fd, UI_SET_EVBIT, EV_ABS);
    ioctl(fd, UI_SET_EVBIT, EV_REL);
    ioctl(fd, UI_SET_EVBIT, EV_SYN);

    for (int i = 0; i <= 0x2ff; i++) {
        ioctl(fd, UI_SET_KEYBIT, i);
    }

    ioctl(fd, UI_SET_ABSBIT, ABS_X);
    ioctl(fd, UI_SET_ABSBIT, ABS_Y);
    ioctl(fd, UI_SET_ABSBIT, ABS_MT_SLOT);
    ioctl(fd, UI_SET_ABSBIT, ABS_MT_POSITION_X);
    ioctl(fd, UI_SET_ABSBIT, ABS_MT_POSITION_Y);
    ioctl(fd, UI_SET_ABSBIT, ABS_MT_TRACKING_ID);
    ioctl(fd, UI_SET_ABSBIT, ABS_MT_TOUCH_MAJOR);

    uidev.absmax[ABS_X] = 1080;
    uidev.absmax[ABS_Y] = 2400;
    uidev.absmax[ABS_MT_POSITION_X] = 1080;
    uidev.absmax[ABS_MT_POSITION_Y] = 2400;
    uidev.absmax[ABS_MT_SLOT] = 9;

    if (write(fd, &uidev, sizeof(uidev)) < 0) {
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
    write(fd, &ev, sizeof(ev));
}

static void sync(int fd) {
    emitEvent(fd, EV_SYN, SYN_REPORT, 0);
}

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_ilmi_termon_NativeBridge_uinputInit(JNIEnv *env, jobject obj) {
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
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_uinputTap(JNIEnv *env, jobject obj, jint x, jint y) {
    if (!g_initialized || g_uinput_fd < 0) return;

    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 0);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, 1);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_X, x);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_Y, y);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TOUCH_MAJOR, 10);
    sync(g_uinput_fd);

    usleep(50000);

    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 0);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, -1);
    sync(g_uinput_fd);

    LOGI("Tap: %d,%d", x, y);
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_uinputSwipe(JNIEnv *env, jobject obj, jint x1, jint y1, jint x2, jint y2, jint duration) {
    if (!g_initialized || g_uinput_fd < 0) return;

    int steps = duration / 16;
    if (steps < 1) steps = 1;

    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 0);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, 1);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_X, x1);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_Y, y1);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TOUCH_MAJOR, 10);
    sync(g_uinput_fd);

    for (int i = 1; i <= steps; i++) {
        int x = x1 + (x2 - x1) * i / steps;
        int y = y1 + (y2 - y1) * i / steps;
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_X, x);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_Y, y);
        sync(g_uinput_fd);
        usleep(16000);
    }

    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 0);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, -1);
    sync(g_uinput_fd);

    LOGI("Swipe: %d,%d -> %d,%d (%dms)", x1, y1, x2, y2, duration);
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_uinputKey(JNIEnv *env, jobject obj, jint keycode) {
    if (!g_initialized || g_uinput_fd < 0) return;

    emitEvent(g_uinput_fd, EV_KEY, keycode, 1);
    sync(g_uinput_fd);
    usleep(50000);
    emitEvent(g_uinput_fd, EV_KEY, keycode, 0);
    sync(g_uinput_fd);

    LOGI("Key: %d", keycode);
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_uinputMultiTap(JNIEnv *env, jobject obj, jintArray points, jint count) {
    if (!g_initialized || g_uinput_fd < 0 || points == nullptr || count <= 0) return;
    jsize len = env->GetArrayLength(points);
    int maxCount = len / 2;
    if (count > maxCount) count = maxCount;
    if (count <= 0) return;

    jint* coords = env->GetIntArrayElements(points, nullptr);
    if (coords == nullptr) return;
    for (int i = 0; i < count; i++) {
        int x = coords[i * 2];
        int y = coords[i * 2 + 1];

        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, i % 10);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, i + 1);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_X, x);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_Y, y);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TOUCH_MAJOR, 10);
        sync(g_uinput_fd);
    }

    usleep(100000);

    for (int i = 0; i < count; i++) {
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, i % 10);
        emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, -1);
        sync(g_uinput_fd);
    }

    env->ReleaseIntArrayElements(points, coords, JNI_ABORT);
    LOGI("Multi-tap: %d points", count);
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_uinputPinch(JNIEnv *env, jobject obj, jint cx, jint cy, jint distance, jboolean zoomIn) {
    if (!g_initialized || g_uinput_fd < 0) return;

    int x1 = zoomIn ? cx - distance : cx;
    int y1 = cy;
    int x2 = zoomIn ? cx + distance : cx;
    int y2 = cy;

    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 0);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, 1);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_X, x1);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_Y, y1);
    sync(g_uinput_fd);

    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 1);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, 2);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_X, x2);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_Y, y2);
    sync(g_uinput_fd);

    usleep(50000);

    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 0);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, -1);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 1);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, -1);
    sync(g_uinput_fd);

    LOGI("Pinch: zoom=%d, center=%d,%d, distance=%d", zoomIn, cx, cy, distance);
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_uinputLongPress(JNIEnv *env, jobject obj, jint x, jint y, jint duration) {
    if (!g_initialized || g_uinput_fd < 0) return;

    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 0);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, 1);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_X, x);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_POSITION_Y, y);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TOUCH_MAJOR, 10);
    sync(g_uinput_fd);

    int clamped = duration < 0 ? 0 : (duration > 60000 ? 60000 : duration);
    usleep((useconds_t)clamped * 1000);

    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_SLOT, 0);
    emitEvent(g_uinput_fd, EV_ABS, ABS_MT_TRACKING_ID, -1);
    sync(g_uinput_fd);

    LOGI("Long press: %d,%d (%dms)", x, y, duration);
}

JNIEXPORT void JNICALL
Java_com_ilmi_termon_NativeBridge_uinputDestroy(JNIEnv *env, jobject obj) {
    if (g_uinput_fd >= 0) {
        ioctl(g_uinput_fd, UI_DEV_DESTROY);
        close(g_uinput_fd);
        g_uinput_fd = -1;
        g_initialized = false;
        LOGI("UInput engine destroyed");
    }
}

}
