package com.ilmi.termon.monitor;

import android.view.Surface;

interface IPopupUserService {
    int createDisplay(in Surface surface, int width, int height, int dpi) = 1;
    boolean launchApp(int displayId, String component) = 2;
    void injectMotion(int displayId, int action, float x, float y, long downTime, long eventTime) = 3;
    void injectKey(int displayId, int keyCode) = 4;
    void releaseDisplay() = 5;
    void destroy() = 16777114;
}
