package com.ilmi.termon;

import java.io.Closeable;
import java.io.DataOutputStream;
import java.io.InputStream;

public class RootShell {
    private static Process process;
    private static DataOutputStream os;
    private static volatile boolean rootAvailable = false;

    private static void closeQuietly(Closeable c) {
        if (c == null) return;
        try { c.close(); } catch (Throwable ignored) {}
    }

    private static void closeProcessLocked() {
        closeQuietly(os);
        os = null;
        if (process != null) {
            try { closeQuietly(process.getInputStream()); } catch (Throwable ignored) {}
            try { closeQuietly(process.getErrorStream()); } catch (Throwable ignored) {}
            try { process.destroy(); } catch (Throwable ignored) {}
            process = null;
        }
    }

    private static void drainStream(final InputStream stream) {
        Thread t = new Thread(() -> {
            byte[] buffer = new byte[1024];
            try {
                while (stream.read(buffer) != -1) {
                }
            } catch (Exception ignored) {
            } finally {
                closeQuietly(stream);
            }
        }, "termon-root-drain");
        t.setDaemon(true);
        t.start();
    }

    public static synchronized void init() {
        if (!BuildConfig.ENABLE_ROOT) return;
        if (rootAvailable && process != null && process.isAlive()) return;
        try {
            closeProcessLocked();
            process = Runtime.getRuntime().exec("su");
            os = new DataOutputStream(process.getOutputStream());
            drainStream(process.getInputStream());
            drainStream(process.getErrorStream());
            os.write("id\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            os.flush();
            try { Thread.sleep(80L); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
            if (process.isAlive()) {
                rootAvailable = true;
            } else {
                rootAvailable = false;
                closeProcessLocked();
            }
        } catch (Exception e) {
            rootAvailable = false;
            closeProcessLocked();
        }
    }

    public static synchronized void cmd(String command) {
        if (!rootAvailable) {
            init();
            if (!rootAvailable) return;
        }
        try {
            if (process == null || !process.isAlive()) {
                init();
            }
            if (os == null || command == null || command.trim().isEmpty()) return;
            os.write((command + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            os.flush();
        } catch (Exception e) {
            rootAvailable = false;
            closeProcessLocked();
        }
    }

    public static boolean isRootAvailable() {
        return rootAvailable;
    }
}
