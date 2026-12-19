package com.ilmi.termon.utils;

import android.os.Build;
import com.ilmi.termon.BuildConfig;
import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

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

    private static void closeProcessLocked() {
        if (os != null) {
            try { os.close(); } catch (Throwable ignored) {}
            os = null;
        }
        if (process != null) {
            try { process.getInputStream().close(); } catch (Throwable ignored) {}
            try { process.getErrorStream().close(); } catch (Throwable ignored) {}
            try { process.destroy(); } catch (Throwable ignored) {}
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && process.isAlive()) {
                    process.destroyForcibly();
                }
            } catch (Throwable ignored) {}
            process = null;
        }
    }

    public static synchronized void connect() {
        if (!BuildConfig.ENABLE_ROOT) return;
        if (rootAvailable && process != null && alive()) return;
        try {
            closeProcessLocked();
            process = Runtime.getRuntime().exec("su");
            os = new DataOutputStream(process.getOutputStream());
            drain(process.getErrorStream());
            final InputStream stdout = process.getInputStream();
            final CountDownLatch uidLatch = new CountDownLatch(1);
            final AtomicBoolean verifiedRoot = new AtomicBoolean(false);
            Thread outReader = new Thread(() -> {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(stdout, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        if (!verifiedRoot.get()) {
                            if (line.contains("uid=0")) {
                                verifiedRoot.set(true);
                                uidLatch.countDown();
                            } else if (line.contains("__TM_RS_END__")) {
                                uidLatch.countDown();
                            }
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    uidLatch.countDown();
                }
            }, "rootsess-stdout");
            outReader.setDaemon(true);
            outReader.start();
            os.write("id; echo __TM_RS_END__\n".getBytes(StandardCharsets.UTF_8));
            os.flush();
            try {
                uidLatch.await(10000L, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }
            if (verifiedRoot.get() && alive()) {
                rootAvailable = true;
                lastHeartbeat = System.currentTimeMillis();
            } else {
                rootAvailable = false;
                closeProcessLocked();
            }
        } catch (Exception e) {
            rootAvailable = false;
            closeProcessLocked();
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
                closeProcessLocked();
            }
        } catch (Exception e) {
            rootAvailable = false;
            closeProcessLocked();
        }
    }

    public static synchronized void restart() {
        closeProcessLocked();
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
            closeProcessLocked();
        }
    }

    public static boolean isRootAvailable() {
        return rootAvailable;
    }
}
