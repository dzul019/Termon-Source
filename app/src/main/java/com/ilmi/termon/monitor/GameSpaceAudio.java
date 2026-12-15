package com.ilmi.termon.monitor;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.SoundPool;
import android.os.Build;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import com.ilmi.termon.R;

public class GameSpaceAudio {
    private static final String PREFS = "termon_gs_audio_prefs";
    private static final String KEY_MUTED = "gs_sfx_muted";
    private static final Object LOCK = new Object();

    private static SoundPool soundPool;
    private static int idTick = 0;
    private static int idClickOn = 0;
    private static int idClickOff = 0;
    private static volatile boolean tickLoaded = false;
    private static volatile boolean clickOnLoaded = false;
    private static volatile boolean clickOffLoaded = false;
    private static volatile long lastTickMs = 0L;
    private static volatile boolean playingIntro = false;
    private static volatile long lastIntroStartMs = 0L;
    private static volatile boolean playingLaunch = false;
    private static volatile long lastLaunchStartMs = 0L;

    public static boolean isMuted(Context ctx) {
        if (ctx == null) return false;
        try {
            return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_MUTED, false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void setMuted(Context ctx, boolean muted) {
        if (ctx == null) return;
        try {
            SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            sp.edit().putBoolean(KEY_MUTED, muted).apply();
        } catch (Throwable ignored) {}
    }

    private static boolean canPlay(Context ctx) {
        if (ctx == null || isMuted(ctx)) return false;
        try {
            AudioManager am = (AudioManager) ctx.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
            if (am != null && am.getStreamVolume(AudioManager.STREAM_MUSIC) <= 0) return false;
        } catch (Throwable ignored) {}
        return true;
    }

    private static boolean canVibrate(Context ctx) {
        if (ctx == null) return false;
        try {
            AudioManager am = (AudioManager) ctx.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
            if (am != null && am.getRingerMode() == AudioManager.RINGER_MODE_SILENT) return false;
        } catch (Throwable ignored) {}
        return true;
    }

    public static void preload(Context ctx) {
        if (ctx == null) return;
        final Context app = ctx.getApplicationContext();
        synchronized (LOCK) {
            if (soundPool != null) return;
            try {
                AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
                soundPool = new SoundPool.Builder()
                    .setMaxStreams(4)
                    .setAudioAttributes(attrs)
                    .build();
                soundPool.setOnLoadCompleteListener((sp, sampleId, status) -> {
                    if (status == 0) {
                        if (sampleId == idTick) tickLoaded = true;
                        else if (sampleId == idClickOn) clickOnLoaded = true;
                        else if (sampleId == idClickOff) clickOffLoaded = true;
                    }
                });
                idTick = soundPool.load(app, R.raw.gs_tick, 1);
                idClickOn = soundPool.load(app, R.raw.gs_click_on, 1);
                idClickOff = soundPool.load(app, R.raw.gs_click_off, 1);
            } catch (Throwable ignored) {
                soundPool = null;
            }
        }
    }

    public static void playTick(Context ctx) {
        if (!canPlay(ctx)) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastTickMs < 28L) return;
        lastTickMs = now;
        preload(ctx);
        boolean played = false;
        synchronized (LOCK) {
            if (soundPool != null && idTick != 0 && tickLoaded) {
                try {
                    soundPool.play(idTick, 0.88f, 0.88f, 1, 0, 1.0f);
                    played = true;
                } catch (Throwable ignored) {}
            }
        }
        if (!played) {
            playRawAsync(ctx.getApplicationContext(), R.raw.gs_tick, 0.88f, null);
        }
    }

    public static void playUiClick(Context ctx, boolean active) {
        if (!canPlay(ctx)) return;
        preload(ctx);
        boolean played = false;
        synchronized (LOCK) {
            if (soundPool != null) {
                int id = active ? idClickOn : idClickOff;
                boolean loaded = active ? clickOnLoaded : clickOffLoaded;
                if (id != 0 && loaded) {
                    try {
                        soundPool.play(id, 0.85f, 0.85f, 1, 0, 1.0f);
                        played = true;
                    } catch (Throwable ignored) {}
                }
            }
        }
        if (!played) {
            playRawAsync(ctx.getApplicationContext(), active ? R.raw.gs_click_on : R.raw.gs_click_off, 0.85f, null);
        }
    }

    public static void playStartupChime(Context ctx) {
        long now = SystemClock.uptimeMillis();
        if (playingIntro && (now - lastIntroStartMs) < 2500L) return;
        if (canVibrate(ctx)) {
            vibrateWaveform(ctx, new long[]{0L, 28L, 380L, 65L, 70L, 32L}, new int[]{0, 90, 0, 235, 0, 120});
        }
        if (!canPlay(ctx)) return;
        playingIntro = true;
        lastIntroStartMs = now;
        playRawAsync(ctx.getApplicationContext(), R.raw.gs_intro, 0.92f, () -> playingIntro = false);
    }

    public static void playGameLaunchSound(Context ctx) {
        long now = SystemClock.uptimeMillis();
        if (playingLaunch && (now - lastLaunchStartMs) < 2500L) return;
        if (canVibrate(ctx)) {
            vibrateWaveform(ctx, new long[]{0L, 22L, 225L, 58L, 62L, 28L}, new int[]{0, 85, 0, 240, 0, 145});
        }
        if (!canPlay(ctx)) return;
        playingLaunch = true;
        lastLaunchStartMs = now;
        playRawAsync(ctx.getApplicationContext(), R.raw.gs_launch_race, 0.90f, () -> playingLaunch = false);
    }

    @SuppressWarnings("deprecation")
    private static void vibrateWaveform(Context ctx, long[] timings, int[] amplitudes) {
        try {
            Context app = ctx.getApplicationContext();
            Vibrator vib = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                VibratorManager vm = (VibratorManager) app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                if (vm != null) vib = vm.getDefaultVibrator();
            } else {
                vib = (Vibrator) app.getSystemService(Context.VIBRATOR_SERVICE);
            }
            if (vib == null || !vib.hasVibrator()) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                VibrationEffect eff = VibrationEffect.createWaveform(timings, amplitudes, -1);
                AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
                vib.vibrate(eff, attrs);
            } else {
                vib.vibrate(timings, -1);
            }
        } catch (Throwable ignored) {}
    }

    private static void playRawAsync(final Context app, final int rawRes, final float volume, final Runnable onDone) {
        Thread t = new Thread(() -> {
            MediaPlayer mp = null;
            AssetFileDescriptor afd = null;
            try {
                afd = app.getResources().openRawResourceFd(rawRes);
                if (afd == null) {
                    if (onDone != null) onDone.run();
                    return;
                }
                mp = new MediaPlayer();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    mp.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build());
                } else {
                    mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
                }
                mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
                try { afd.close(); } catch (Throwable ignored) {}
                afd = null;
                final MediaPlayer finalMp = mp;
                mp.setOnCompletionListener(player -> {
                    try { finalMp.release(); } catch (Throwable ignored) {}
                    if (onDone != null) onDone.run();
                });
                mp.setOnErrorListener((player, what, extra) -> {
                    try { finalMp.release(); } catch (Throwable ignored) {}
                    if (onDone != null) onDone.run();
                    return true;
                });
                mp.setVolume(volume, volume);
                mp.prepare();
                mp.start();
            } catch (Throwable ignored) {
                if (afd != null) {
                    try { afd.close(); } catch (Throwable ignored2) {}
                }
                if (mp != null) {
                    try { mp.release(); } catch (Throwable ignored2) {}
                }
                if (onDone != null) onDone.run();
            }
        }, "termon-gs-sfx");
        t.setDaemon(true);
        t.start();
    }
}
