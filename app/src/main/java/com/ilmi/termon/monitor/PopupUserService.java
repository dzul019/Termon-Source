package com.ilmi.termon.monitor;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.hardware.input.InputManager;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import androidx.annotation.Keep;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

@Keep
public class PopupUserService extends IPopupUserService.Stub {
    private Context serviceCtx;
    private VirtualDisplay virtualDisplay;
    private Object cachedInputManager;
    private Method cachedInjectMethod;
    private Method cachedMotionDisplayMethod;
    private Method cachedKeyDisplayMethod;

    @Keep
    public PopupUserService() {
        this.serviceCtx = resolveSystemContext();
    }

    @Keep
    public PopupUserService(Context context) {
        this.serviceCtx = context != null ? context : resolveSystemContext();
    }

    private static int waitForProcess(Process p, long timeoutSec) {
        if (p == null) return -1;
        try {
            boolean finished = p.waitFor(timeoutSec, TimeUnit.SECONDS);
            if (!finished) {
                p.destroyForcibly();
                return -1;
            }
            return p.exitValue();
        } catch (Throwable ignored) {
            try { p.destroyForcibly(); } catch (Throwable ignored2) {}
            return -1;
        }
    }

    private static Context resolveSystemContext() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Method cur = at.getMethod("currentActivityThread");
            Object thread = cur.invoke(null);
            if (thread == null) {
                Method sysMain = at.getMethod("systemMain");
                thread = sysMain.invoke(null);
            }
            if (thread != null) {
                Method getSys = at.getMethod("getSystemContext");
                return (Context) getSys.invoke(thread);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private void initInputReflection() {
        if (cachedInputManager != null && cachedInjectMethod != null) return;
        try {
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                Class<?> imgCls = Class.forName("android.hardware.input.InputManagerGlobal");
                Method getInst = imgCls.getMethod("getInstance");
                cachedInputManager = getInst.invoke(null);
                cachedInjectMethod = imgCls.getMethod("injectInputEvent", InputEvent.class, int.class);
            }
        } catch (Throwable ignored) {}
        if (cachedInputManager == null || cachedInjectMethod == null) {
            try {
                Method getInst = InputManager.class.getMethod("getInstance");
                cachedInputManager = getInst.invoke(null);
                cachedInjectMethod = InputManager.class.getMethod("injectInputEvent", InputEvent.class, int.class);
            } catch (Throwable ignored) {}
        }
        try {
            cachedMotionDisplayMethod = MotionEvent.class.getMethod("setDisplayId", int.class);
        } catch (Throwable ignored) {}
        try {
            cachedKeyDisplayMethod = KeyEvent.class.getMethod("setDisplayId", int.class);
        } catch (Throwable ignored) {}
    }

    @Override
    public int createDisplay(Surface surface, int width, int height, int dpi) {
        releaseDisplay();
        if (surface == null || width <= 0 || height <= 0) return -1;
        try {
            if (serviceCtx == null) serviceCtx = resolveSystemContext();
            if (serviceCtx == null) return -1;
            DisplayManager dm = (DisplayManager) serviceCtx.getSystemService(Context.DISPLAY_SERVICE);
            if (dm == null) return -1;
            int baseFlags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
                | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
                | (1 << 8);
            int trustedFlags = baseFlags | (1 << 10) | (1 << 6);
            try {
                virtualDisplay = dm.createVirtualDisplay("TermonShellVD", width, height, dpi, surface, trustedFlags);
            } catch (Throwable t1) {
                try {
                    virtualDisplay = dm.createVirtualDisplay("TermonShellVD", width, height, dpi, surface, baseFlags | (1 << 10));
                } catch (Throwable t2) {
                    virtualDisplay = dm.createVirtualDisplay("TermonShellVD", width, height, dpi, surface, baseFlags);
                }
            }
            if (virtualDisplay != null && virtualDisplay.getDisplay() != null) {
                return virtualDisplay.getDisplay().getDisplayId();
            }
        } catch (Throwable ignored) {}
        return -1;
    }

    @Override
    public boolean launchApp(int displayId, String component) {
        if (displayId <= 0 || component == null || !component.matches("^[a-zA-Z0-9._/$]+$")) return false;
        try {
            try {
                Process sp = new ProcessBuilder("settings", "put", "global", "enable_non_resizable_multi_window", "1")
                    .redirectErrorStream(true).start();
                waitForProcess(sp, 5L);
            } catch (Throwable ignored) {}
            String dStr = String.valueOf(displayId);
            Process p1 = new ProcessBuilder("am", "start", "--display", dStr, "-f", "0x18000000", "-n", component)
                .redirectErrorStream(true).start();
            if (waitForProcess(p1, 8L) != 0) {
                Process p2 = new ProcessBuilder("am", "start", "--display", dStr, "-n", component)
                    .redirectErrorStream(true).start();
                waitForProcess(p2, 8L);
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public void injectMotion(int displayId, int action, float x, float y, long downTime, long eventTime) {
        if (displayId <= 0) return;
        initInputReflection();
        if (cachedInputManager == null || cachedInjectMethod == null) return;
        MotionEvent ev = null;
        try {
            ev = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
            ev.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            if (cachedMotionDisplayMethod != null) {
                cachedMotionDisplayMethod.invoke(ev, displayId);
            }
            cachedInjectMethod.invoke(cachedInputManager, ev, 0);
        } catch (Throwable ignored) {
        } finally {
            if (ev != null) ev.recycle();
        }
    }

    @Override
    public void injectKey(int displayId, int keyCode) {
        if (displayId <= 0) return;
        initInputReflection();
        if (cachedInputManager == null || cachedInjectMethod == null) return;
        try {
            long now = SystemClock.uptimeMillis();
            KeyEvent down = new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0);
            KeyEvent up = new KeyEvent(now, now + 15L, KeyEvent.ACTION_UP, keyCode, 0);
            if (cachedKeyDisplayMethod != null) {
                cachedKeyDisplayMethod.invoke(down, displayId);
                cachedKeyDisplayMethod.invoke(up, displayId);
            }
            cachedInjectMethod.invoke(cachedInputManager, down, 0);
            cachedInjectMethod.invoke(cachedInputManager, up, 0);
        } catch (Throwable ignored) {}
    }

    private void clearTasksOnDisplay(int dId) {
        if (dId <= 0) return;
        try {
            String cmd = String.format(Locale.US,
                "dumpsys activity activities 2>/dev/null | awk -v d='displayId=%d' '/Display #/{inD=0} index($0,d)>0{inD=1} inD && /Task/{if(match($0,/#[0-9]+/)) print substr($0,RSTART+1,RLENGTH-1)}' | while read tid; do [ -n \"$tid\" ] && cmd activity task remove \"$tid\" 2>/dev/null || am task remove \"$tid\" 2>/dev/null; done; true",
                dId);
            Process p = new ProcessBuilder("sh", "-c", cmd).start();
            waitForProcess(p, 5L);
        } catch (Throwable ignored) {}
    }

    @Override
    public synchronized void releaseDisplay() {
        try {
            if (virtualDisplay != null) {
                int dId = -1;
                try {
                    if (virtualDisplay.getDisplay() != null) {
                        dId = virtualDisplay.getDisplay().getDisplayId();
                    }
                } catch (Throwable ignored2) {}
                virtualDisplay.setSurface(null);
                if (dId > 0) {
                    clearTasksOnDisplay(dId);
                    try { Thread.sleep(70L); } catch (Throwable ignored3) {}
                }
                virtualDisplay.release();
                virtualDisplay = null;
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public void destroy() {
        releaseDisplay();
        System.exit(0);
    }
}
