package com.ilmi.termon.core;

import android.os.Build;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public class ShellUserService extends IShellUserService.Stub {
    private static final Object LOCK = new Object();
    private static final AtomicLong SEQ = new AtomicLong(0L);
    private static final ScheduledExecutorService WATCHDOG = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "termon-shz-svc-wd");
        t.setDaemon(true);
        return t;
    });
    private static final ExecutorService ERR_DRAIN = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "termon-shz-svc-err");
        t.setDaemon(true);
        return t;
    });

    private Process proc;
    private BufferedWriter out;
    private BufferedReader in;

    private void closeShellLocked() {
        try { if (out != null) out.close(); } catch (Throwable ignored) {}
        try { if (in != null) in.close(); } catch (Throwable ignored) {}
        if (proc != null) {
            try { proc.destroy(); } catch (Throwable ignored) {}
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && proc.isAlive()) {
                    proc.destroyForcibly();
                }
            } catch (Throwable ignored) {}
        }
        out = null;
        in = null;
        proc = null;
    }

    private boolean ensureShellLocked() throws Exception {
        if (proc != null && out != null && in != null) {
            boolean alive = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || proc.isAlive();
            if (alive) return true;
            closeShellLocked();
        }
        Process p = new ProcessBuilder("sh").start();
        proc = p;
        out = new BufferedWriter(new OutputStreamWriter(p.getOutputStream(), StandardCharsets.UTF_8));
        in = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
        final Process ref = p;
        ERR_DRAIN.execute(() -> {
            try (InputStream es = ref.getErrorStream()) {
                byte[] buf = new byte[512];
                while (es.read(buf) != -1) {}
            } catch (Throwable ignored) {}
        });
        return true;
    }

    @Override
    public String exec(String command, long timeoutMs) {
        if (command == null || command.trim().isEmpty()) return "";
        long waitMs = Math.max(1000L, Math.min(15000L, timeoutMs));
        synchronized (LOCK) {
            ScheduledFuture<?> killer = null;
            try {
                if (!ensureShellLocked()) return null;
                final Process ref = proc;
                final long id = SEQ.incrementAndGet();
                final String marker = "__TM_SHZ_SVC_DONE_" + id + "__";
                killer = WATCHDOG.schedule(() -> {
                    try { if (ref != null) ref.destroy(); } catch (Throwable ignored) {}
                    try {
                        if (ref != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && ref.isAlive()) {
                            ref.destroyForcibly();
                        }
                    } catch (Throwable ignored) {}
                }, waitMs, TimeUnit.MILLISECONDS);
                out.write(command);
                out.write("\necho " + marker + "\n");
                out.flush();
                StringBuilder sb = new StringBuilder();
                String line;
                boolean sawMarker = false;
                while ((line = in.readLine()) != null) {
                    if (line.equals(marker)) {
                        sawMarker = true;
                        break;
                    }
                    if (sb.length() < 65536) {
                        sb.append(line).append('\n');
                    }
                }
                if (!sawMarker) {
                    closeShellLocked();
                    return null;
                }
                return sb.toString().trim();
            } catch (Throwable t) {
                closeShellLocked();
                return null;
            } finally {
                if (killer != null) killer.cancel(false);
            }
        }
    }

    @Override
    public void destroy() {
        synchronized (LOCK) {
            closeShellLocked();
        }
        try { WATCHDOG.shutdownNow(); } catch (Throwable ignored) {}
        try { ERR_DRAIN.shutdownNow(); } catch (Throwable ignored) {}
        System.exit(0);
    }
}
