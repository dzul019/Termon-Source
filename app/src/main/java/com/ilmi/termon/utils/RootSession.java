package com.ilmi.termon.utils;

import com.ilmi.termon.BuildConfig;
import java.io.DataOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public class RootSession {
    private static Process process;
    private static DataOutputStream os;
    private static volatile long lastHeartbeat = 0L;
    private static volatile boolean rootAvailable = false;

    private static void drain(final InputStream in) {
        if (in == null) return;
        Thread t = new Thread(() -> {
            byte[] buf = new byte[1024];
            try (InputStream s = in) {
                while (s.read(buf) != -1) {}
            } catch (Throwable ignored) {}
        }, "rootsess-drain");
        t.setDaemon(true);
        t.start();
    }

    public static synchronized void connect() {
        if (!BuildConfig.ENABLE_ROOT) return;
        if (rootAvailable && process != null && alive()) return;
        try {
            if (process != null) {
                try { process.destroy(); } catch (Throwable ignored) {}
                process = null;
                os = null;
            }
            process = Runtime.getRuntime().exec("su");
            os = new DataOutputStream(process.getOutputStream());
            drain(process.getInputStream());
            drain(process.getErrorStream());
            os.write("echo alive\n".getBytes(StandardCharsets.UTF_8));
            os.flush();
            try { Thread.sleep(60L); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
            if (alive()) {
                rootAvailable = true;
                lastHeartbeat = System.currentTimeMillis();
            } else {
                rootAvailable = false;
                try { process.destroy(); } catch (Throwable ignored) {}
                process = null;
                os = null;
            }
        } catch (Exception e) {
            rootAvailable = false;
            process = null;
            os = null;
        }
    }

    public static synchronized boolean alive() {
        try {
            if (process == null) return false;
            process.exitValue();
            return false;
        } catch (IllegalThreadStateException e) {
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static synchronized void heartbeat() {
        try {
            if (os != null && alive()) {
                os.write("echo alive\n".getBytes(StandardCharsets.UTF_8));
                os.flush();
                lastHeartbeat = System.currentTimeMillis();
            } else {
                rootAvailable = false;
            }
        } catch (Exception e) {
            rootAvailable = false;
        }
    }

    public static synchronized void restart() {
        try {
            if (process != null) process.destroy();
        } catch (Exception ignored) {}
        process = null;
        os = null;
        rootAvailable = false;
        connect();
    }

    public static synchronized void exec(String command) {
        if (command == null || command.trim().isEmpty()) return;
        if (!rootAvailable || !alive()) {
            connect();
            if (!rootAvailable || os == null) return;
        }
        try {
            os.write((command + "\n").getBytes(StandardCharsets.UTF_8));
            os.flush();
        } catch (Exception e) {
            rootAvailable = false;
        }
    }

    public static boolean isRootAvailable() {
        return rootAvailable;
    }
}
