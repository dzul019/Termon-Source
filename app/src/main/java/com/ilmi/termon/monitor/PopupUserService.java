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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Keep
public class PopupUserService extends IPopupUserService.Stub {
    private Context serviceCtx;
    private VirtualDisplay virtualDisplay;
    private Surface activeSurface;
    private volatile Object cachedInputManager;
    private volatile Method cachedInjectMethod;
    private volatile Method cachedMotionDisplayMethod;
    private volatile Method cachedKeyDisplayMethod;
    private volatile boolean reflectionInitialized = false;
    private String savedNonResizableSetting = null;
    private boolean nonResizableSnapshotted = false;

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
        Thread drainOut = new Thread(() -> {
            byte[] buf = new byte[1024];
            try (java.io.InputStream is = p.getInputStream()) {
                while (is.read(buf) != -1) {}
            } catch (Throwable ignored) {}
        }, "popup-proc-drain");
        drainOut.setDaemon(true);
        drainOut.start();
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
        } finally {
            try { p.getInputStream().close(); } catch (Throwable ignored) {}
            try { p.getErrorStream().close(); } catch (Throwable ignored) {}
        }
    }

    private static String runCommandOutput(long timeoutSec, String... cmd) {
        Process p = null;
        try {
            p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            final java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
            final Process proc = p;
            Thread reader = new Thread(() -> {
                byte[] buf = new byte[1024];
                int total = 0;
                try (java.io.InputStream is = proc.getInputStream()) {
                    int n;
                    while ((n = is.read(buf)) != -1) {
                        if (total < 16384) {
                            int take = Math.min(n, 16384 - total);
                            baos.write(buf, 0, take);
                            total += take;
                        }
                    }
                } catch (Throwable ignored) {}
            }, "popup-proc-read");
            reader.setDaemon(true);
            reader.start();
            boolean finished = p.waitFor(timeoutSec, TimeUnit.SECONDS);
            if (!finished) {
                p.destroyForcibly();
                return null;
            }
            try { reader.join(500L); } catch (Throwable ignored) {}
            return baos.toString("UTF-8");
        } catch (Throwable ignored) {
            if (p != null) {
                try { p.destroyForcibly(); } catch (Throwable ignored2) {}
            }
            return null;
        } finally {
            if (p != null) {
                try { p.getInputStream().close(); } catch (Throwable ignored) {}
                try { p.getErrorStream().close(); } catch (Throwable ignored) {}
            }
        }
    }

    private synchronized void snapshotAndEnableNonResizable() {
        if (!nonResizableSnapshotted) {
            String prev = runCommandOutput(3L, "settings", "get", "global", "enable_non_resizable_multi_window");
            if (prev != null) {
                savedNonResizableSetting = prev.trim();
                nonResizableSnapshotted = true;
            }
        }
        try {
            Process sp = new ProcessBuilder("settings", "put", "global", "enable_non_resizable_multi_window", "1")
                .redirectErrorStream(true).start();
            waitForProcess(sp, 5L);
        } catch (Throwable ignored) {}
    }

    private synchronized void restoreNonResizableSetting() {
        if (!nonResizableSnapshotted) return;
        String prev = savedNonResizableSetting;
        nonResizableSnapshotted = false;
        savedNonResizableSetting = null;
        try {
            Process sp;
            if (prev == null || prev.isEmpty() || "null".equalsIgnoreCase(prev)) {
                sp = new ProcessBuilder("settings", "delete", "global", "enable_non_resizable_multi_window")
                    .redirectErrorStream(true).start();
            } else {
                sp = new ProcessBuilder("settings", "put", "global", "enable_non_resizable_multi_window", prev)
                    .redirectErrorStream(true).start();
            }
            waitForProcess(sp, 5L);
        } catch (Throwable ignored) {}
    }

    private boolean isComponentAllowed(String component) {
        if (component == null) return false;
        int slash = component.indexOf('/');
        if (slash <= 0 || slash >= component.length() - 1 || component.indexOf('/', slash + 1) != -1) {
            return false;
        }
        String out = runCommandOutput(4L, "cmd", "package", "resolve-activity", "-n", component);
        if (out == null || out.trim().isEmpty()) {
            out = runCommandOutput(4L, "pm", "resolve-activity", "-n", component);
        }
        if (out == null || out.trim().isEmpty()) {
            return false;
        }
        String lower = out.toLowerCase(Locale.US);
        if (Pattern.compile("\\bexported\\s*=\\s*false\\b").matcher(lower).find()) {
            return false;
        }
        if (!Pattern.compile("\\bexported\\s*=\\s*true\\b").matcher(lower).find()) {
            return false;
        }
        Matcher permMatcher = Pattern.compile("\\bpermission\\s*=\\s*([^\\s,)]+)").matcher(lower);
        while (permMatcher.find()) {
            String permVal = permMatcher.group(1);
            if (permVal != null) {
                permVal = permVal.trim();
                if (!permVal.isEmpty() && !"null".equals(permVal) && !"\"\"".equals(permVal) && !"''".equals(permVal)) {
                    return false;
                }
            }
        }
        return true;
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

    private synchronized void initInputReflection() {
        if (reflectionInitialized) return;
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
        reflectionInitialized = true;
    }

    @Override
    public synchronized int createDisplay(Surface surface, int width, int height, int dpi) {
        releaseDisplay();
        if (surface == null || width <= 0 || height <= 0) {
            if (surface != null) {
                try { surface.release(); } catch (Throwable ignored) {}
            }
            return -1;
        }
        try {
            if (serviceCtx == null) serviceCtx = resolveSystemContext();
            if (serviceCtx == null) {
                try { surface.release(); } catch (Throwable ignored) {}
                return -1;
            }
            DisplayManager dm = (DisplayManager) serviceCtx.getSystemService(Context.DISPLAY_SERVICE);
            if (dm == null) {
                try { surface.release(); } catch (Throwable ignored) {}
                return -1;
            }
            int baseFlags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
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
                activeSurface = surface;
                return virtualDisplay.getDisplay().getDisplayId();
            }
            if (virtualDisplay != null) {
                try { virtualDisplay.release(); } catch (Throwable ignored2) {}
                virtualDisplay = null;
            }
        } catch (Throwable ignored) {
            if (virtualDisplay != null) {
                try { virtualDisplay.release(); } catch (Throwable ignored2) {}
                virtualDisplay = null;
            }
        }
        try { surface.release(); } catch (Throwable ignored) {}
        return -1;
    }

    @Override
    public boolean launchApp(int displayId, String component) {
        if (displayId <= 0 || component == null || !component.matches("^[a-zA-Z0-9._/$]+$")) return false;
        if (!isComponentAllowed(component)) return false;
        try {
            snapshotAndEnableNonResizable();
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
        if (cachedInputManager == null || cachedInjectMethod == null || cachedMotionDisplayMethod == null) return;
        MotionEvent ev = null;
        try {
            ev = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
            ev.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            cachedMotionDisplayMethod.invoke(ev, displayId);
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
        if (cachedInputManager == null || cachedInjectMethod == null || cachedKeyDisplayMethod == null) return;
        try {
            long now = SystemClock.uptimeMillis();
            KeyEvent down = new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0);
            KeyEvent up = new KeyEvent(now, now + 15L, KeyEvent.ACTION_UP, keyCode, 0);
            cachedKeyDisplayMethod.invoke(down, displayId);
            cachedKeyDisplayMethod.invoke(up, displayId);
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
            Process p = new ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start();
            waitForProcess(p, 5L);
        } catch (Throwable ignored) {}
    }

    @Override
    public synchronized void releaseDisplay() {
        VirtualDisplay vd = virtualDisplay;
        virtualDisplay = null;
        if (vd != null) {
            int dId = -1;
            try {
                if (vd.getDisplay() != null) {
                    dId = vd.getDisplay().getDisplayId();
                }
            } catch (Throwable ignored2) {}
            try {
                vd.setSurface(null);
            } catch (Throwable ignored2) {}
            if (dId > 0) {
                try {
                    clearTasksOnDisplay(dId);
                    Thread.sleep(70L);
                } catch (Throwable ignored3) {}
            }
            try {
                vd.release();
            } catch (Throwable ignored2) {}
        }
        if (activeSurface != null) {
            try { activeSurface.release(); } catch (Throwable ignored) {}
            activeSurface = null;
        }
        restoreNonResizableSetting();
    }

    @Override
    public void destroy() {
        releaseDisplay();
        System.exit(0);
    }
}
