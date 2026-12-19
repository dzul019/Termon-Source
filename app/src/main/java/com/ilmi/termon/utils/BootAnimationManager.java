package com.ilmi.termon.utils;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import com.ilmi.termon.Logger;
import com.ilmi.termon.R;
import com.ilmi.termon.core.RootHandler;
import com.ilmi.termon.core.ShizukuBridge;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public class BootAnimationManager {
    private static final String PREFS = "termon_bootanim_prefs";
    private static final String KEY_USER_DISABLED = "user_disabled";
    private static final String KEY_INSTALLED_FPS = "installed_fps";
    private static final String KEY_INSTALLED_SOURCE = "installed_source";
    private static final String MODULE_DIR = "/data/adb/modules/termon_bootanim";
    private static final AtomicBoolean BUSY = new AtomicBoolean(false);

    public static boolean isUserDisabled(Context ctx) {
        if (ctx == null) return false;
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_USER_DISABLED, false);
    }

    public static void setUserDisabled(Context ctx, boolean disabled) {
        if (ctx == null) return;
        ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_USER_DISABLED, disabled).apply();
    }

    public static int getInstalledFps(Context ctx) {
        if (ctx == null) return 60;
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_INSTALLED_FPS, 60);
    }

    public static String getInstalledSource(Context ctx) {
        String def = Lang.t(ctx, "Termon Default", "Bawaan Termon");
        if (ctx == null) return def;
        String raw = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_INSTALLED_SOURCE, def);
        if ("Bawaan Termon".equals(raw) || "Termon Default".equals(raw)) return def;
        if ("Foto kustom".equals(raw) || "Custom Photo".equals(raw)) return Lang.t(ctx, "Custom Photo", "Foto kustom");
        if ("ZIP kustom".equals(raw) || "Custom ZIP".equals(raw)) return Lang.t(ctx, "Custom ZIP", "ZIP kustom");
        return raw;
    }

    public static int resolveTargetFps(Context ctx) {
        int maxHz = ShizukuBridge.getPanelMaxRefreshHz(ctx);
        if (maxHz >= 115) return 120;
        if (maxHz >= 85) return 90;
        return 60;
    }

    public static boolean isSamsungQmgDevice() {
        String brand = (Build.BRAND != null ? Build.BRAND : "").toLowerCase(Locale.US);
        String mfg = (Build.MANUFACTURER != null ? Build.MANUFACTURER : "").toLowerCase(Locale.US);
        if (brand.contains("samsung") || mfg.contains("samsung")) {
            return true;
        }
        String check = RootHandler.executeCommand("[ -f /system/media/bootsamsung.qmg ] && echo 1 || echo 0");
        return check != null && check.trim().equals("1");
    }

    public static boolean hasSystemlessModulesDir() {
        if (!RootHandler.isRooted()) return false;
        String out = RootHandler.executeCommand("[ -d /data/adb/modules ] && echo 1 || echo 0");
        return out != null && out.trim().equals("1");
    }

    public static boolean isInstalled() {
        if (!RootHandler.isRooted()) return false;
        String out = RootHandler.executeCommand("[ -d " + MODULE_DIR + " ] && [ ! -f " + MODULE_DIR + "/remove ] && echo 1 || echo 0");
        return out != null && out.trim().equals("1");
    }

    private static String detectModuleRelativeTarget() {
        String cmd = "if [ -f /product/media/bootanimation.zip ] || [ -f /system/product/media/bootanimation.zip ]; then echo system/product/media; "
            + "elif [ -f /system_ext/media/bootanimation.zip ] || [ -f /system/system_ext/media/bootanimation.zip ]; then echo system/system_ext/media; "
            + "elif [ -f /system/media/bootanimation.zip ]; then echo system/media; "
            + "else echo system/product/media; fi";
        String out = RootHandler.executeCommand(cmd);
        if (out == null) return "system/product/media";
        String t = out.trim();
        if (t.equals("system/media") || t.equals("system/product/media") || t.equals("system/system_ext/media")) {
            return t;
        }
        return "system/product/media";
    }

    public static void ensureAutoInstalled(Context ctx) {
        if (ctx == null) return;
        final Context app = ctx.getApplicationContext();
        if (isUserDisabled(app)) return;
        if (!BUSY.compareAndSet(false, true)) return;
        Thread t = new Thread(() -> {
            try {
                if (!RootHandler.isRooted()) {
                    RootHandler.init(app);
                }
                if (!RootHandler.isRooted()) return;
                if (!hasSystemlessModulesDir()) return;
                if (isSamsungQmgDevice()) return;
                if (isInstalled()) return;
                installInternal(app);
            } catch (Throwable ignored) {
            } finally {
                BUSY.set(false);
            }
        }, "termon-bootanim-auto");
        t.setDaemon(true);
        t.start();
    }

    public static String install(Context ctx) {
        String err = checkPrerequisites(ctx);
        if (err != null) return err;
        Context app = ctx.getApplicationContext();
        if (!BUSY.compareAndSet(false, true)) return Lang.t(ctx, "Processing Boot Animation...", "Sedang memproses Boot Animation...");
        try {
            setUserDisabled(app, false);
            return installInternal(app);
        } finally {
            BUSY.set(false);
        }
    }

    public static String installFromPhoto(Context ctx, Uri photoUri) {
        if (photoUri == null) return Lang.t(ctx, "No photo selected", "Foto tidak dipilih");
        String err = checkPrerequisites(ctx);
        if (err != null) return err;
        Context app = ctx.getApplicationContext();
        if (!BUSY.compareAndSet(false, true)) return Lang.t(ctx, "Processing Boot Animation...", "Sedang memproses Boot Animation...");
        File tmpZip = new File(app.getCacheDir(), "termon_bootanim_photo.zip");
        Bitmap userBmp = null;
        try {
            setUserDisabled(app, false);
            int fps = resolveTargetFps(app);
            int shortPx = ShizukuBridge.getShortSidePx(app);
            int size = shortPx >= 1000 ? 520 : 420;
            userBmp = decodeSampledBitmap(app, photoUri, size);
            if (userBmp == null) {
                return Lang.t(ctx, "Failed to read selected image", "Gagal membaca gambar yang dipilih");
            }
            generatePhotoBootAnimationZip(userBmp, tmpZip, size, fps);
            if (!tmpZip.exists() || tmpZip.length() < 4096L) {
                return Lang.t(ctx, "Failed to build animation archive from photo", "Gagal membuat arsip animasi dari foto");
            }
            return deployBootAnimZip(app, tmpZip, fps, Lang.t(app, "Custom Photo", "Foto kustom"));
        } catch (Throwable e) {
            Logger.add("[BootAnim] Photo error: " + e.getMessage());
            return Lang.t(ctx, "Failed to process photo: ", "Gagal memproses foto: ") + e.getMessage();
        } finally {
            if (userBmp != null) {
                try { userBmp.recycle(); } catch (Throwable ignored) {}
            }
            try { tmpZip.delete(); } catch (Throwable ignored) {}
            BUSY.set(false);
        }
    }

    public static String installFromZip(Context ctx, Uri zipUri) {
        if (zipUri == null) return Lang.t(ctx, "No ZIP file selected", "File ZIP tidak dipilih");
        String err = checkPrerequisites(ctx);
        if (err != null) return err;
        Context app = ctx.getApplicationContext();
        if (!BUSY.compareAndSet(false, true)) return Lang.t(ctx, "Processing Boot Animation...", "Sedang memproses Boot Animation...");
        File tmpZip = new File(app.getCacheDir(), "termon_bootanim_custom.zip");
        try {
            setUserDisabled(app, false);
            boolean hasDesc = repackZipAsStored(app, zipUri, tmpZip);
            if (!hasDesc || !tmpZip.exists() || tmpZip.length() < 512L) {
                return Lang.t(ctx, "Invalid ZIP file (desc.txt not found inside)", "File ZIP tidak valid (tidak ditemukan desc.txt di dalamnya)");
            }
            int fps = resolveTargetFps(app);
            return deployBootAnimZip(app, tmpZip, fps, Lang.t(app, "Custom ZIP", "ZIP kustom"));
        } catch (Throwable e) {
            Logger.add("[BootAnim] ZIP error: " + e.getMessage());
            return Lang.t(ctx, "Failed to process ZIP file: ", "Gagal memproses file ZIP: ") + e.getMessage();
        } finally {
            try { tmpZip.delete(); } catch (Throwable ignored) {}
            BUSY.set(false);
        }
    }

    public static String uninstall(Context ctx) {
        if (ctx == null) return Lang.t("Context unavailable", "Konteks tidak tersedia");
        if (!BUSY.compareAndSet(false, true)) return Lang.t(ctx, "Processing Boot Animation...", "Sedang memproses Boot Animation...");
        try {
            Context app = ctx.getApplicationContext();
            setUserDisabled(app, true);
            if (!RootHandler.isRooted()) return Lang.t(ctx, "Boot Animation disabled", "Boot Animation dinonaktifkan");
            RootHandler.executeCommand("if [ -d '" + MODULE_DIR + "' ]; then touch '" + MODULE_DIR + "/remove'; fi");
            return Lang.t(ctx, "Default Boot Animation restored (takes effect after reboot)", "Boot Animation bawaan dipulihkan (efektif setelah reboot)");
        } finally {
            BUSY.set(false);
        }
    }

    private static String checkPrerequisites(Context ctx) {
        if (ctx == null) return Lang.t("Context unavailable", "Konteks tidak tersedia");
        if (!RootHandler.isRooted()) return Lang.t(ctx, "Requires Root access (Magisk / KernelSU / APatch)", "Membutuhkan akses Root (Magisk / KernelSU / APatch)");
        if (!hasSystemlessModulesDir()) return Lang.t(ctx, "Systemless module folder (/data/adb/modules) not found", "Folder Module systemless (/data/adb/modules) tidak ditemukan");
        if (isSamsungQmgDevice()) return Lang.t(ctx, "Samsung devices use .qmg format (unsupported)", "Perangkat Samsung memakai format .qmg (tidak didukung)");
        return null;
    }

    private static String installInternal(Context app) {
        File tmpZip = new File(app.getCacheDir(), "termon_bootanim_build.zip");
        try {
            int fps = resolveTargetFps(app);
            int shortPx = ShizukuBridge.getShortSidePx(app);
            int size = shortPx >= 1000 ? 520 : 420;
            generateBootAnimationZip(app, tmpZip, size, fps);
            if (!tmpZip.exists() || tmpZip.length() < 4096L) {
                return Lang.t(app, "Failed to build Boot Animation archive", "Gagal membuat arsip Boot Animation");
            }
            return deployBootAnimZip(app, tmpZip, fps, Lang.t(app, "Termon Default", "Bawaan Termon"));
        } catch (Throwable e) {
            Logger.add("[BootAnim] Error: " + e.getMessage());
            return Lang.t(app, "Failed to process Boot Animation: ", "Gagal memproses Boot Animation: ") + e.getMessage();
        } finally {
            try { tmpZip.delete(); } catch (Throwable ignored) {}
        }
    }

    private static String deployBootAnimZip(Context app, File tmpZip, int fps, String sourceLabel) throws Exception {
        String relDir = detectModuleRelativeTarget();
        String dstDir = MODULE_DIR + "/" + relDir;
        String prop = "id=termon_bootanim\n"
            + "name=Termon Boot Animation\n"
            + "version=v1.1\n"
            + "versionCode=2\n"
            + "author=ilmi\n"
            + "description=Animasi boot systemless (" + sourceLabel + ")\n";
        File tmpProp = new File(app.getCacheDir(), "termon_bootanim_module.prop");
        try (FileOutputStream fos = new FileOutputStream(tmpProp)) {
            fos.write(prop.getBytes(StandardCharsets.UTF_8));
        }
        String cmd = "mkdir -p '" + dstDir + "' && "
            + "cp -f '" + tmpZip.getAbsolutePath() + "' '" + dstDir + "/bootanimation.zip' && "
            + "cp -f '" + tmpProp.getAbsolutePath() + "' '" + MODULE_DIR + "/module.prop' && "
            + "rm -f '" + MODULE_DIR + "/remove' '" + MODULE_DIR + "/disable' && "
            + "chmod 0755 '" + MODULE_DIR + "' '" + dstDir + "' && "
            + "(find '" + MODULE_DIR + "/system' -type d -exec chmod 0755 {} + 2>/dev/null || true) && "
            + "chmod 0644 '" + dstDir + "/bootanimation.zip' '" + MODULE_DIR + "/module.prop' && "
            + "(chcon -R u:object_r:system_file:s0 '" + MODULE_DIR + "/system' 2>/dev/null || true) && "
            + "echo OK";
        String res = RootHandler.executeCommand(cmd);
        try { tmpProp.delete(); } catch (Throwable ignored) {}
        if (res != null && res.contains("OK")) {
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_INSTALLED_FPS, fps)
                .putString(KEY_INSTALLED_SOURCE, sourceLabel)
                .apply();
            Logger.add("[BootAnim] Installed systemless (" + sourceLabel + ") -> " + dstDir);
            return Lang.t(app, "Boot Animation active (" + sourceLabel + "). Reboot to see changes.", "Boot Animation aktif (" + sourceLabel + "). Reboot untuk melihat hasil.");
        }
        return Lang.t(app, "Failed to install Boot Animation module", "Gagal memasang Module Boot Animation");
    }

    private static Bitmap decodeSampledBitmap(Context app, Uri uri, int targetSize) throws Exception {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        try (InputStream is = app.getContentResolver().openInputStream(uri)) {
            if (is == null) return null;
            BitmapFactory.decodeStream(is, null, opts);
        }
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null;
        int sample = 1;
        int maxSide = Math.max(opts.outWidth, opts.outHeight);
        while ((maxSide / sample) > targetSize * 2) {
            sample *= 2;
        }
        BitmapFactory.Options dec = new BitmapFactory.Options();
        dec.inSampleSize = sample;
        dec.inPreferredConfig = Bitmap.Config.ARGB_8888;
        try (InputStream is = app.getContentResolver().openInputStream(uri)) {
            if (is == null) return null;
            return BitmapFactory.decodeStream(is, null, dec);
        }
    }

    private static void generatePhotoBootAnimationZip(Bitmap srcBmp, File outFile, int size, int fps) throws Exception {
        int introFrames = Math.round(fps * 1.4f);
        int loopFrames = Math.round(fps * 2.0f);

        int sw = srcBmp.getWidth();
        int sh = srcBmp.getHeight();
        int cropDim = Math.min(sw, sh);
        int cxSrc = (sw - cropDim) / 2;
        int cySrc = (sh - cropDim) / 2;
        int drawDim = Math.round(size * 0.72f);

        Bitmap squareBmp = Bitmap.createBitmap(drawDim, drawDim, Bitmap.Config.ARGB_8888);
        Canvas sqCanvas = new Canvas(squareBmp);
        Path clipPath = new Path();
        float corner = drawDim * 0.14f;
        clipPath.addRoundRect(new RectF(0f, 0f, drawDim, drawDim), corner, corner, Path.Direction.CW);
        sqCanvas.clipPath(clipPath);
        Paint sqPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        sqCanvas.drawBitmap(srcBmp, new Rect(cxSrc, cySrc, cxSrc + cropDim, cySrc + cropDim), new RectF(0f, 0f, drawDim, drawDim), sqPaint);

        Bitmap frame = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(frame);
        Paint imgPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        String desc = size + " " + size + " " + fps + "\n"
            + "p 1 0 part0\n"
            + "p 0 0 part1\n";

        ByteArrayOutputStream pngBuf = new ByteArrayOutputStream(16384);
        try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(outFile)))) {
            zos.setLevel(0);
            writeStoredEntry(zos, "desc.txt", desc.getBytes(StandardCharsets.UTF_8));

            for (int i = 0; i < introFrames; i++) {
                float t = introFrames > 1 ? (i / (float) (introFrames - 1)) : 1f;
                float ease = easeOutCubic(clamp01(t));
                renderPhotoFrame(canvas, size, squareBmp, imgPaint, glowPaint, 0.88f + 0.12f * ease, ease, 0.30f * ease);
                pngBuf.reset();
                frame.compress(Bitmap.CompressFormat.PNG, 100, pngBuf);
                writeStoredEntry(zos, String.format(Locale.US, "part0/%04d.png", i), pngBuf.toByteArray());
            }

            for (int i = 0; i < loopFrames; i++) {
                double phase = (2.0 * Math.PI * i) / (double) loopFrames;
                float wave = (float) (0.5 - 0.5 * Math.cos(phase));
                renderPhotoFrame(canvas, size, squareBmp, imgPaint, glowPaint, 1.0f + 0.016f * wave, 1f, 0.30f + 0.35f * wave);
                pngBuf.reset();
                frame.compress(Bitmap.CompressFormat.PNG, 100, pngBuf);
                writeStoredEntry(zos, String.format(Locale.US, "part1/%04d.png", i), pngBuf.toByteArray());
            }
        } finally {
            frame.recycle();
            squareBmp.recycle();
        }
    }

    private static void renderPhotoFrame(
        Canvas canvas,
        int size,
        Bitmap photoBmp,
        Paint imgPaint,
        Paint glowPaint,
        float scale,
        float alpha,
        float glowStrength
    ) {
        canvas.drawColor(Color.BLACK);
        float cx = size * 0.5f;
        float cy = size * 0.5f;

        if (glowStrength > 0.01f) {
            int gAlpha = Math.round(clamp01(glowStrength) * 52f);
            float radius = size * (0.44f + 0.03f * glowStrength);
            glowPaint.setShader(new RadialGradient(
                cx, cy, radius,
                new int[]{Color.argb(gAlpha, 220, 228, 240), Color.argb(0, 0, 0, 0)},
                new float[]{0f, 1f},
                Shader.TileMode.CLAMP
            ));
            canvas.drawCircle(cx, cy, radius, glowPaint);
        }

        if (photoBmp != null && alpha > 0.01f) {
            float half = (photoBmp.getWidth() * scale) * 0.5f;
            imgPaint.setAlpha(Math.round(clamp01(alpha) * 255f));
            canvas.drawBitmap(photoBmp, null, new RectF(cx - half, cy - half, cx + half, cy + half), imgPaint);
        }
    }

    private static boolean repackZipAsStored(Context app, Uri srcUri, File outFile) throws Exception {
        boolean foundDesc = false;
        byte[] copyBuf = new byte[16384];
        ByteArrayOutputStream entryBuf = new ByteArrayOutputStream(32768);
        try (InputStream is = app.getContentResolver().openInputStream(srcUri)) {
            if (is == null) return false;
            try (ZipInputStream zis = new ZipInputStream(is);
                 ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(outFile)))) {
                zos.setLevel(0);
                ZipEntry entry;
                int entryCount = 0;
                long totalBytes = 0;
                while ((entry = zis.getNextEntry()) != null) {
                    if (++entryCount > 1000) throw new IllegalStateException(Lang.t(app, "ZIP has too many entries", "ZIP terlalu banyak entri"));
                    String name = entry.getName();
                    if (name == null || name.isEmpty() || name.contains("..") || name.startsWith("/")) {
                        zis.closeEntry();
                        continue;
                    }
                    if (entry.isDirectory()) {
                        zis.closeEntry();
                        continue;
                    }
                    if (name.equals("desc.txt")) {
                        foundDesc = true;
                    }
                    entryBuf.reset();
                    int r;
                    long entryBytes = 0;
                    while ((r = zis.read(copyBuf)) > 0) {
                        entryBytes += r;
                        totalBytes += r;
                        if (entryBytes > 10L * 1024L * 1024L || totalBytes > 100L * 1024L * 1024L) {
                            throw new IllegalStateException(Lang.t(app, "ZIP size exceeds safety limit", "Ukuran ZIP melebihi batas aman"));
                        }
                        entryBuf.write(copyBuf, 0, r);
                    }
                    zis.closeEntry();
                    writeStoredEntry(zos, name, entryBuf.toByteArray());
                }
            }
        }
        return foundDesc;
    }

    private static void generateBootAnimationZip(Context app, File outFile, int size, int fps) throws Exception {
        int introFrames = Math.round(fps * 1.5f);
        int loopFrames = Math.round(fps * 2.0f);

        Bitmap rawLogo = BitmapFactory.decodeResource(app.getResources(), R.drawable.ic_launcher_foreground);
        int logoDim = Math.round(size * 0.42f);
        Bitmap logoBmp = null;
        if (rawLogo != null) {
            logoBmp = Bitmap.createScaledBitmap(rawLogo, logoDim, logoDim, true);
            if (logoBmp != rawLogo) rawLogo.recycle();
        }

        Bitmap frame = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(frame);

        Paint logoPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        titlePaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titlePaint.setTextSize(size * 0.068f);
        titlePaint.setLetterSpacing(0.24f);
        titlePaint.setTextAlign(Paint.Align.CENTER);

        Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        subPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        subPaint.setTextSize(size * 0.036f);
        subPaint.setLetterSpacing(0.18f);
        subPaint.setTextAlign(Paint.Align.CENTER);

        Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        linePaint.setStrokeWidth(Math.max(1.5f, size * 0.003f));

        String desc = size + " " + size + " " + fps + "\n"
            + "p 1 0 part0\n"
            + "p 0 0 part1\n";

        ByteArrayOutputStream pngBuf = new ByteArrayOutputStream(8192);
        try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(outFile)))) {
            zos.setLevel(0);
            writeStoredEntry(zos, "desc.txt", desc.getBytes(StandardCharsets.UTF_8));

            for (int i = 0; i < introFrames; i++) {
                float t = introFrames > 1 ? (i / (float) (introFrames - 1)) : 1f;
                float easeLogo = easeOutCubic(clamp01(t / 0.65f));
                float easeTitle = easeOutCubic(clamp01((t - 0.30f) / 0.48f));
                float easeSub = easeOutCubic(clamp01((t - 0.52f) / 0.45f));
                renderFrame(canvas, size, logoBmp, logoPaint, glowPaint, titlePaint, subPaint, linePaint,
                    0.86f + 0.14f * easeLogo, easeLogo, easeTitle, easeSub, 0.35f * easeLogo);
                pngBuf.reset();
                frame.compress(Bitmap.CompressFormat.PNG, 100, pngBuf);
                writeStoredEntry(zos, String.format(Locale.US, "part0/%04d.png", i), pngBuf.toByteArray());
            }

            for (int i = 0; i < loopFrames; i++) {
                double phase = (2.0 * Math.PI * i) / (double) loopFrames;
                float wave = (float) (0.5 - 0.5 * Math.cos(phase));
                float scale = 1.0f + 0.018f * wave;
                float glow = 0.35f + 0.40f * wave;
                renderFrame(canvas, size, logoBmp, logoPaint, glowPaint, titlePaint, subPaint, linePaint,
                    scale, 1f, 1f, 1f, glow);
                pngBuf.reset();
                frame.compress(Bitmap.CompressFormat.PNG, 100, pngBuf);
                writeStoredEntry(zos, String.format(Locale.US, "part1/%04d.png", i), pngBuf.toByteArray());
            }
        } finally {
            frame.recycle();
            if (logoBmp != null) logoBmp.recycle();
        }
    }

    private static void renderFrame(
        Canvas canvas,
        int size,
        Bitmap logoBmp,
        Paint logoPaint,
        Paint glowPaint,
        Paint titlePaint,
        Paint subPaint,
        Paint linePaint,
        float logoScale,
        float logoAlpha,
        float titleAlpha,
        float subAlpha,
        float glowStrength
    ) {
        canvas.drawColor(Color.BLACK);
        float cx = size * 0.5f;
        float cy = size * 0.41f;

        if (glowStrength > 0.01f) {
            int gAlpha = Math.round(clamp01(glowStrength) * 58f);
            float radius = size * (0.28f + 0.03f * glowStrength);
            glowPaint.setShader(new RadialGradient(
                cx, cy, radius,
                new int[]{Color.argb(gAlpha, 212, 224, 240), Color.argb(0, 0, 0, 0)},
                new float[]{0f, 1f},
                Shader.TileMode.CLAMP
            ));
            canvas.drawCircle(cx, cy, radius, glowPaint);
        }

        if (logoBmp != null && logoAlpha > 0.01f) {
            float half = (logoBmp.getWidth() * logoScale) * 0.5f;
            logoPaint.setAlpha(Math.round(clamp01(logoAlpha) * 255f));
            RectF dst = new RectF(cx - half, cy - half, cx + half, cy + half);
            canvas.drawBitmap(logoBmp, null, dst, logoPaint);
        }

        if (titleAlpha > 0.01f) {
            float titleY = size * 0.72f + (1f - titleAlpha) * (size * 0.025f);
            titlePaint.setColor(Color.argb(Math.round(clamp01(titleAlpha) * 245f), 244, 244, 246));
            canvas.drawText("TERMON", cx, titleY, titlePaint);

            float lineHalf = size * 0.065f * titleAlpha;
            linePaint.setColor(Color.argb(Math.round(clamp01(titleAlpha) * 70f), 255, 255, 255));
            float lineY = titleY + size * 0.032f;
            canvas.drawLine(cx - lineHalf, lineY, cx + lineHalf, lineY, linePaint);
        }

        if (subAlpha > 0.01f) {
            float subY = size * 0.81f + (1f - subAlpha) * (size * 0.018f);
            subPaint.setColor(Color.argb(Math.round(clamp01(subAlpha) * 185f), 168, 174, 184));
            canvas.drawText("by ilmi", cx, subY, subPaint);
        }
    }

    private static void writeStoredEntry(ZipOutputStream zos, String name, byte[] data) throws Exception {
        ZipEntry entry = new ZipEntry(name);
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(data.length);
        entry.setCompressedSize(data.length);
        CRC32 crc = new CRC32();
        crc.update(data);
        entry.setCrc(crc.getValue());
        zos.putNextEntry(entry);
        zos.write(data);
        zos.closeEntry();
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private static float easeOutCubic(float t) {
        float inv = 1f - t;
        return 1f - inv * inv * inv;
    }
}
