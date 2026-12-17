package com.ilmi.termon.core;

import android.content.Context;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

public final class ThermalHistoryStore {
    public static final class Sample {
        public final long timestampMs;
        public final float cpuTemp;
        public final float gpuTemp;
        public final float batTemp;

        public Sample(long timestampMs, float cpuTemp, float gpuTemp, float batTemp) {
            this.timestampMs = timestampMs;
            this.cpuTemp = cpuTemp;
            this.gpuTemp = gpuTemp;
            this.batTemp = batTemp;
        }
    }

    private static final String FILE_NAME = "thermal_history.csv";
    private static final int MAX_ENTRIES = 144;
    private static final long MAX_AGE_MS = 12L * 3600L * 1000L;
    private static final long MIN_WRITE_INTERVAL_MS = 60L * 1000L;
    private static final float TEMP_DELTA_THRESHOLD = 1.5f;

    private static final Object LOCK = new Object();
    private static final List<Sample> CACHE = new ArrayList<>();
    private static boolean loaded = false;

    private static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "termon-thermal-history");
            t.setDaemon(true);
            return t;
        }
    });

    private ThermalHistoryStore() {}

    public static void record(Context ctx, float cpuTemp, float batTemp) {
        record(ctx, cpuTemp, 0f, batTemp);
    }

    public static void record(Context ctx, float cpuTemp, float gpuTemp, float batTemp) {
        if (ctx == null) return;
        float safeCpu = sanitizeTemp(cpuTemp);
        float safeGpu = sanitizeTemp(gpuTemp);
        float safeBat = sanitizeTemp(batTemp);
        if (safeCpu <= 0f && safeGpu <= 0f && safeBat <= 0f) return;

        final Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        final long now = System.currentTimeMillis();
        final List<Sample> snapshot;

        synchronized (LOCK) {
            ensureLoadedLocked(appCtx, now);
            pruneLocked(now);
            if (!CACHE.isEmpty()) {
                Sample last = CACHE.get(CACHE.size() - 1);
                long elapsed = now - last.timestampMs;
                float cpuDelta = (safeCpu > 0f && last.cpuTemp > 0f) ? Math.abs(safeCpu - last.cpuTemp) : 0f;
                float gpuDelta = (safeGpu > 0f && last.gpuTemp > 0f) ? Math.abs(safeGpu - last.gpuTemp) : 0f;
                float batDelta = (safeBat > 0f && last.batTemp > 0f) ? Math.abs(safeBat - last.batTemp) : 0f;
                float maxDelta = Math.max(cpuDelta, Math.max(gpuDelta, batDelta));
                if (elapsed < MIN_WRITE_INTERVAL_MS && maxDelta < TEMP_DELTA_THRESHOLD) {
                    return;
                }
            }
            CACHE.add(new Sample(now, safeCpu, safeGpu, safeBat));
            while (CACHE.size() > MAX_ENTRIES) {
                CACHE.remove(0);
            }
            snapshot = new ArrayList<>(CACHE);
        }

        IO_EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                writeToDisk(appCtx, snapshot);
            }
        });
    }

    public static List<Sample> loadRecent(Context ctx, long maxAgeMs) {
        List<Sample> result = new ArrayList<>();
        if (ctx == null) return result;
        Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        long now = System.currentTimeMillis();
        long limitAge = maxAgeMs > 0L ? maxAgeMs : MAX_AGE_MS;

        synchronized (LOCK) {
            ensureLoadedLocked(appCtx, now);
            pruneLocked(now);
            for (int i = 0; i < CACHE.size(); i++) {
                Sample s = CACHE.get(i);
                long age = now - s.timestampMs;
                if (age >= 0L && age <= limitAge) {
                    result.add(s);
                }
            }
        }
        return result;
    }

    private static float sanitizeTemp(float value) {
        if (Float.isNaN(value) || Float.isInfinite(value)) return 0f;
        if (value <= 0f || value > 125f) return 0f;
        return value;
    }

    private static void ensureLoadedLocked(Context ctx, long now) {
        if (loaded) return;
        loaded = true;
        File file = new File(ctx.getFilesDir(), FILE_NAME);
        if (!file.exists() || !file.isFile()) return;
        BufferedReader br = null;
        try {
            br = new BufferedReader(new FileReader(file));
            String line;
            while ((line = br.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) continue;
                String[] parts = trimmed.split(",");
                if (parts.length < 3) continue;
                try {
                    long ts = Long.parseLong(parts[0].trim());
                    float cpu = sanitizeTemp(Float.parseFloat(parts[1].trim()));
                    float gpu;
                    float bat;
                    if (parts.length >= 4) {
                        gpu = sanitizeTemp(Float.parseFloat(parts[2].trim()));
                        bat = sanitizeTemp(Float.parseFloat(parts[3].trim()));
                    } else {
                        gpu = 0f;
                        bat = sanitizeTemp(Float.parseFloat(parts[2].trim()));
                    }
                    if (ts > 0L && (now - ts) <= MAX_AGE_MS && (cpu > 0f || gpu > 0f || bat > 0f)) {
                        CACHE.add(new Sample(ts, cpu, gpu, bat));
                    }
                } catch (NumberFormatException ignored) {}
            }
            while (CACHE.size() > MAX_ENTRIES) {
                CACHE.remove(0);
            }
        } catch (Throwable ignored) {
        } finally {
            if (br != null) {
                try { br.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private static void pruneLocked(long now) {
        int removeCount = 0;
        for (int i = 0; i < CACHE.size(); i++) {
            Sample s = CACHE.get(i);
            if ((now - s.timestampMs) > MAX_AGE_MS) {
                removeCount++;
            } else {
                break;
            }
        }
        if (removeCount > 0) {
            CACHE.subList(0, removeCount).clear();
        }
    }

    private static void writeToDisk(Context ctx, List<Sample> samples) {
        File dir = ctx.getFilesDir();
        if (dir == null) return;
        File target = new File(dir, FILE_NAME);
        File tmp = new File(dir, FILE_NAME + ".tmp");
        BufferedWriter bw = null;
        try {
            bw = new BufferedWriter(new FileWriter(tmp, false));
            for (int i = 0; i < samples.size(); i++) {
                Sample s = samples.get(i);
                bw.write(String.format(Locale.US, "%d,%.1f,%.1f,%.1f", s.timestampMs, s.cpuTemp, s.gpuTemp, s.batTemp));
                bw.newLine();
            }
            bw.flush();
            bw.close();
            bw = null;
            if (!tmp.renameTo(target)) {
                writeDirect(target, samples);
                tmp.delete();
            }
        } catch (Throwable ignored) {
            tmp.delete();
        } finally {
            if (bw != null) {
                try { bw.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private static void writeDirect(File target, List<Sample> samples) {
        BufferedWriter bw = null;
        try {
            bw = new BufferedWriter(new FileWriter(target, false));
            for (int i = 0; i < samples.size(); i++) {
                Sample s = samples.get(i);
                bw.write(String.format(Locale.US, "%d,%.1f,%.1f,%.1f", s.timestampMs, s.cpuTemp, s.gpuTemp, s.batTemp));
                bw.newLine();
            }
            bw.flush();
        } catch (Throwable ignored) {
        } finally {
            if (bw != null) {
                try { bw.close(); } catch (Throwable ignored) {}
            }
        }
    }
}
