package com.ilmi.termon.core;

import android.content.Context;
import com.ilmi.termon.Logger;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public class RootHandler {
    private static final int MAX_STDOUT_CHARS = 262144;
    private static volatile boolean isRootAvailable = false;
    private static final ExecutorService ERR_EXEC = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "root-err-drain");
        t.setDaemon(true);
        return t;
    });
    private static final ScheduledExecutorService WATCHDOG =
        Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "root-watchdog");
            t.setDaemon(true);
            return t;
        });

    public static void init(Context context) {
        Process proc = null;
        try {
            proc = Runtime.getRuntime().exec(new String[]{"su", "-c", "id"});
            try { proc.getOutputStream().close(); } catch (Throwable ignored) {}
            StringBuilder out = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                int lines = 0;
                while ((line = br.readLine()) != null && lines < 8) {
                    out.append(line).append('\n');
                    lines++;
                }
            }
            boolean ok = proc.waitFor(4L, TimeUnit.SECONDS)
                && proc.exitValue() == 0
                && out.toString().contains("uid=0");
            isRootAvailable = ok;
            Logger.add("Root available: " + isRootAvailable);
        } catch (Exception e) {
            isRootAvailable = false;
            Logger.add("Root not available: " + e.getMessage());
        } finally {
            if (proc != null) {
                try { proc.destroy(); } catch (Throwable ignored) {}
                try {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && proc.isAlive()) {
                        proc.destroyForcibly();
                    }
                } catch (Throwable ignored) {}
            }
        }
    }

    public static boolean isRooted() {
        return isRootAvailable;
    }

    public static String executeCommand(String command) {
        if (!isRootAvailable || command == null || command.trim().isEmpty()) {
            return "Root not available";
        }
        Process process = null;
        ScheduledFuture<?> killer = null;
        try {
            process = Runtime.getRuntime().exec(new String[]{"su", "-c", command});
            try { process.getOutputStream().close(); } catch (Throwable ignored) {}
            final Process pRef = process;
            killer = WATCHDOG.schedule(() -> {
                try { pRef.destroy(); } catch (Throwable ignored) {}
                try {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && pRef.isAlive()) {
                        pRef.destroyForcibly();
                    }
                } catch (Throwable ignored) {}
            }, 6000L, TimeUnit.MILLISECONDS);
            ERR_EXEC.execute(() -> {
                try (BufferedReader err = new BufferedReader(new InputStreamReader(pRef.getErrorStream(), StandardCharsets.UTF_8))) {
                    while (err.readLine() != null) {}
                } catch (Throwable ignored) {}
            });
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder output = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    if (output.length() < MAX_STDOUT_CHARS) {
                        int remaining = MAX_STDOUT_CHARS - output.length();
                        if (line.length() + 1 <= remaining) {
                            output.append(line).append('\n');
                        } else {
                            output.append(line, 0, Math.max(0, remaining));
                        }
                    }
                }
                process.waitFor(5L, TimeUnit.SECONDS);
                return output.toString();
            }
        } catch (Exception e) {
            return "Error: " + e.getMessage();
        } finally {
            if (killer != null) {
                try { killer.cancel(false); } catch (Throwable ignored) {}
            }
            if (process != null) {
                try { process.destroy(); } catch (Throwable ignored) {}
                try {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && process.isAlive()) {
                        process.destroyForcibly();
                    }
                } catch (Throwable ignored) {}
            }
        }
    }

    public static void executeAsync(String command) {
        new Thread(() -> executeCommand(command)).start();
    }

    public static boolean checkFileExists(String path) {
        if (path == null || path.isEmpty()) return false;
        if (new File(path).exists()) return true;
        if (isRootAvailable && path.matches("^[a-zA-Z0-9._/\\-]+$")) {
            String out = executeCommand("[ -e '" + path + "' ] && echo 1");
            return out != null && out.trim().equals("1");
        }
        return false;
    }

    public static String readThermalNode(String path) {
        try (BufferedReader reader = new BufferedReader(
                new java.io.FileReader(path))) {
            String value = reader.readLine();
            return value != null ? value : "N/A";
        } catch (Exception e) {
            return "N/A";
        }
    }

    public static void writeThermalNode(String path, String value) {
        if (!isRootAvailable) return;
        try {
            try (java.io.FileWriter writer = new java.io.FileWriter(path)) {
                writer.write(value);
            }
        } catch (Exception e) {
            Logger.add("Write failed: " + path + " - " + e.getMessage());
        }
    }
}
