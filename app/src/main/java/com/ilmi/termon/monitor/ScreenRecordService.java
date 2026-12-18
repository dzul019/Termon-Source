package com.ilmi.termon.monitor;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.app.NotificationCompat;
import com.ilmi.termon.Logger;
import com.ilmi.termon.R;
import com.ilmi.termon.core.RootHandler;
import com.ilmi.termon.utils.HapticFeedback;
import com.ilmi.termon.utils.Lang;
import java.io.File;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public class ScreenRecordService extends Service {
    public static final String ACTION_START = "com.ilmi.termon.ACTION_REC_START";
    public static final String ACTION_STOP = "com.ilmi.termon.ACTION_REC_STOP";
    public static final String ACTION_PAUSE_RESUME = "com.ilmi.termon.ACTION_REC_PAUSE_RESUME";
    public static final String EXTRA_RESULT_CODE = "rec_result_code";
    public static final String EXTRA_RESULT_DATA = "rec_result_data";
    public static final String EXTRA_AUDIO_MODE = "rec_audio_mode";

    public static final int AUDIO_INTERNAL = 0;
    public static final int AUDIO_MIC = 1;
    public static final int AUDIO_OFF = 2;

    private static final String CHANNEL_ID = "termon_screen_record";
    private static final int NOTIF_ID = 8612;
    private static final int AUDIO_SAMPLE_RATE = 48000;
    private static final int AUDIO_BIT_RATE = 192000;
    private volatile int activeAudioChannels = 2;
    private volatile int activeAudioMode = AUDIO_INTERNAL;

    private static final Object TIMER_LOCK = new Object();
    public static volatile boolean isRecording = false;
    public static volatile boolean isPaused = false;
    public static volatile long activeElapsedMs = 0L;
    private static volatile long segmentStartMs = 0L;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final java.util.concurrent.ExecutorService pipelineExec =
        java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "termon-rec-pipeline");
            t.setDaemon(true);
            return t;
        });
    private final Object muxLock = new Object();
    private final AtomicLong recordGen = new AtomicLong(0L);
    private final AtomicBoolean errorStopTriggered = new AtomicBoolean(false);
    private final AtomicBoolean videoEncoderReleased = new AtomicBoolean(false);
    private final AtomicBoolean audioEncoderReleased = new AtomicBoolean(false);
    private final AtomicBoolean audioRecordReleased = new AtomicBoolean(false);

    private volatile MediaProjection mediaProjection;
    private volatile MediaProjection.Callback projectionCallback;
    private volatile VirtualDisplay virtualDisplay;
    private volatile MediaCodec videoEncoder;
    private volatile MediaCodec audioEncoder;
    private volatile AudioRecord audioRecord;
    private volatile MediaMuxer muxer;
    private volatile Surface inputSurface;
    private volatile ParcelFileDescriptor outputPfd;
    private volatile Uri outputUri;
    private volatile Thread videoDrainThread;
    private volatile Thread audioThread;

    private volatile boolean starting = false;
    private volatile boolean running = false;
    private volatile boolean stopping = false;
    private volatile boolean foregroundStarted = false;
    private volatile boolean wantAudioTrack = false;
    private volatile boolean audioFailed = false;
    private volatile boolean wroteAnySample = false;
    private volatile int videoTrackIndex = -1;
    private volatile int audioTrackIndex = -1;
    private volatile boolean muxerStarted = false;
    private volatile long pipelineStartMs = 0L;
    private volatile long pauseStartedUs = 0L;
    private volatile long pausedAccumUs = 0L;

    private WindowManager wm;
    private WindowManager.LayoutParams pillLp;
    private View pillView;
    private TextView pillTimerTv;
    private View pillDot;
    private View pillDiv;
    private PausePlayIconView pillPauseBtn;
    private StopIconView pillStopBtn;
    private boolean pillCollapsed = true;
    private static volatile int cachedResultCode = 0;
    private static volatile Intent cachedResultData = null;

    public static void cacheProjectionToken(int resultCode, Intent data) {
        if (Build.VERSION.SDK_INT < 34 && resultCode == android.app.Activity.RESULT_OK && data != null) {
            cachedResultCode = resultCode;
            cachedResultData = new Intent(data);
        }
    }

    public static boolean hasCachedProjectionToken() {
        return Build.VERSION.SDK_INT < 34 && cachedResultCode == android.app.Activity.RESULT_OK && cachedResultData != null;
    }

    public static void startWithCachedToken(Context ctx, int audioMode) {
        if (ctx == null || !hasCachedProjectionToken()) return;
        Intent svc = new Intent(ctx, ScreenRecordService.class);
        svc.setAction(ACTION_START);
        svc.putExtra(EXTRA_RESULT_CODE, cachedResultCode);
        svc.putExtra(EXTRA_RESULT_DATA, new Intent(cachedResultData));
        svc.putExtra(EXTRA_AUDIO_MODE, audioMode);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(svc);
            } else {
                ctx.startService(svc);
            }
        } catch (Throwable ignored) {}
    }

    private final Runnable timerTick = new Runnable() {
        @Override
        public void run() {
            if (!isRecording) return;
            final long totalMs;
            final boolean pausedSnapshot;
            synchronized (TIMER_LOCK) {
                pausedSnapshot = isPaused;
                totalMs = activeElapsedMs + (pausedSnapshot ? 0L : Math.max(0L, SystemClock.elapsedRealtime() - segmentStartMs));
            }
            long sec = Math.max(0L, totalMs / 1000L);
            if (pillTimerTv != null) {
                pillTimerTv.setText(String.format(Locale.US, "%02d:%02d", sec / 60L, sec % 60L));
            }
            if (pillDot != null) {
                if (pausedSnapshot) {
                    pillDot.setAlpha(0.4f);
                } else {
                    pillDot.setAlpha((sec % 2L == 0L) ? 1f : 0.35f);
                }
            }
            mainHandler.postDelayed(this, 450L);
        }
    };

    public static String getElapsedFormatted() {
        if (!isRecording) return "";
        final long totalMs;
        synchronized (TIMER_LOCK) {
            totalMs = activeElapsedMs + (isPaused ? 0L : Math.max(0L, SystemClock.elapsedRealtime() - segmentStartMs));
        }
        long sec = Math.max(0L, totalMs / 1000L);
        return String.format(Locale.US, "%02d:%02d", sec / 60L, sec % 60L);
    }

    public static void stopRecording(Context ctx) {
        cachedResultCode = 0;
        cachedResultData = null;
        if (ctx == null) return;
        try {
            Intent i = new Intent(ctx, ScreenRecordService.class);
            i.setAction(ACTION_STOP);
            ctx.startService(i);
        } catch (Throwable ignored) {}
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            if (Build.VERSION.SDK_INT < 34 && !foregroundStarted) startForegroundSafely(false);
            stopSelf();
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopPipelineAndSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_PAUSE_RESUME.equals(action)) {
            togglePauseResume();
            return START_NOT_STICKY;
        }
        if (ACTION_START.equals(action)) {
            if (starting || running || isRecording) {
                if (!foregroundStarted) startForegroundSafely(false);
                return START_NOT_STICKY;
            }
            int resCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
            Intent resData = intent.getParcelableExtra(EXTRA_RESULT_DATA);
            int audioMode = intent.getIntExtra(EXTRA_AUDIO_MODE, AUDIO_INTERNAL);
            if (resCode != android.app.Activity.RESULT_OK || resData == null) {
                if (Build.VERSION.SDK_INT < 34 && !foregroundStarted) startForegroundSafely(false);
                stopSelf();
                return START_NOT_STICKY;
            }
            if (!startForegroundSafely(audioMode != AUDIO_OFF)) {
                stopSelf();
                return START_NOT_STICKY;
            }
            starting = true;
            final long myGen = recordGen.incrementAndGet();
            if (stopping) {
                final int fResCode = resCode;
                final Intent fResData = resData;
                final int fAudioMode = audioMode;
                if (!pipelineExec.isShutdown()) {
                    try {
                        pipelineExec.execute(() -> mainHandler.post(() -> {
                            if (recordGen.get() == myGen && !running && !isRecording) {
                                startPipeline(fResCode, fResData, fAudioMode, myGen);
                            } else if (recordGen.get() == myGen) {
                                starting = false;
                            }
                        }));
                    } catch (java.util.concurrent.RejectedExecutionException ignored) {
                        starting = false;
                        stopSelf();
                    }
                } else {
                    starting = false;
                    stopSelf();
                }
                return START_NOT_STICKY;
            }
            startPipeline(resCode, resData, audioMode, myGen);
            return START_NOT_STICKY;
        }
        if (Build.VERSION.SDK_INT < 34 && !foregroundStarted) startForegroundSafely(false);
        stopSelf();
        return START_NOT_STICKY;
    }

    private void togglePauseResume() {
        if (!isRecording || !running) return;
        final long nowUs = SystemClock.elapsedRealtimeNanos() / 1000L;
        final long nowMs = SystemClock.elapsedRealtime();
        Runnable task = () -> {
            final boolean nextPaused;
            synchronized (muxLock) {
                if (!isRecording || !running) return;
                synchronized (TIMER_LOCK) {
                    if (!isPaused) {
                        activeElapsedMs += Math.max(0L, nowMs - segmentStartMs);
                        pauseStartedUs = nowUs;
                        isPaused = true;
                        nextPaused = true;
                    } else {
                        if (pauseStartedUs > 0L && nowUs > pauseStartedUs) {
                            pausedAccumUs += (nowUs - pauseStartedUs);
                        }
                        pauseStartedUs = 0L;
                        segmentStartMs = nowMs;
                        isPaused = false;
                        nextPaused = false;
                    }
                }
            }
            mainHandler.post(() -> {
                if (pillPauseBtn != null) pillPauseBtn.setPaused(nextPaused);
            });
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (!pipelineExec.isShutdown()) {
                try {
                    pipelineExec.execute(task);
                } catch (java.util.concurrent.RejectedExecutionException ignored) {}
            }
        } else {
            task.run();
        }
    }

    private Notification buildRecordNotification() {
        createChannel();
        Intent stopI = new Intent(this, ScreenRecordService.class);
        stopI.setAction(ACTION_STOP);
        int pFlags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent stopPi = PendingIntent.getService(this, 8613, stopI, pFlags);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_gs_rec)
            .setContentTitle(Lang.t(this, "Screen Recording", "Rekam Layar"))
            .setContentText(Lang.t(this, "Tap to stop", "Ketuk untuk berhenti"))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(stopPi)
            .build();
    }

    private boolean startForegroundSafely(boolean includeMic) {
        Notification notif = buildRecordNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            int fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
            if (includeMic && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                fgsType |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
            }
            try {
                startForeground(NOTIF_ID, notif, fgsType);
                foregroundStarted = true;
                return true;
            } catch (Throwable e) {
                Logger.add("ScreenRecord FGS error: " + e.getMessage());
            }
            if (fgsType != ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) {
                try {
                    startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
                    foregroundStarted = true;
                    return true;
                } catch (Throwable e) {
                    Logger.add("ScreenRecord FGS fallback error: " + e.getMessage());
                }
            }
            return false;
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
                foregroundStarted = true;
                return true;
            } catch (Throwable e) {
                Logger.add("ScreenRecord FGS Q error: " + e.getMessage());
                try {
                    startForeground(NOTIF_ID, notif);
                    foregroundStarted = true;
                    return true;
                } catch (Throwable e2) {
                    Logger.add("ScreenRecord FGS Q fallback error: " + e2.getMessage());
                }
            }
            return false;
        } else {
            try {
                startForeground(NOTIF_ID, notif);
                foregroundStarted = true;
                return true;
            } catch (Throwable e) {
                Logger.add("ScreenRecord FGS legacy error: " + e.getMessage());
            }
            return false;
        }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, Lang.t(this, "Screen Recording", "Rekam Layar"), NotificationManager.IMPORTANCE_LOW);
            ch.setSound(null, null);
            ch.enableVibration(false);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    private void relaunchPermissionActivity(int audioMode) {
        try {
            Intent i = new Intent(this, ScreenRecordPermissionActivity.class);
            i.putExtra(EXTRA_AUDIO_MODE, audioMode);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            startActivity(i);
        } catch (Throwable ignored) {}
    }

    private void triggerErrorStopOnce() {
        running = false;
        if (errorStopTriggered.compareAndSet(false, true)) {
            mainHandler.post(this::stopPipelineAndSelf);
        }
    }

    private void releaseLocalStartupResources(
        VirtualDisplay localVirtualDisplay,
        Surface localInputSurface,
        MediaCodec localVideoEncoder,
        MediaMuxer localMuxer,
        ParcelFileDescriptor localOutputPfd,
        Uri localOutputUri,
        MediaProjection localProj,
        MediaProjection.Callback localProjCb,
        AudioRecord localAudioRecord,
        MediaCodec localAudioEncoder
    ) {
        if (localAudioRecord != null) {
            try { localAudioRecord.stop(); } catch (Throwable ignored) {}
            try { localAudioRecord.release(); } catch (Throwable ignored) {}
            if (audioRecord == localAudioRecord) audioRecord = null;
        }
        if (localAudioEncoder != null) {
            try { localAudioEncoder.stop(); } catch (Throwable ignored) {}
            try { localAudioEncoder.release(); } catch (Throwable ignored) {}
            if (audioEncoder == localAudioEncoder) audioEncoder = null;
        }
        if (localVirtualDisplay != null) {
            try { localVirtualDisplay.release(); } catch (Throwable ignored) {}
            if (virtualDisplay == localVirtualDisplay) virtualDisplay = null;
        }
        if (localInputSurface != null) {
            try { localInputSurface.release(); } catch (Throwable ignored) {}
            if (inputSurface == localInputSurface) inputSurface = null;
        }
        if (localVideoEncoder != null) {
            try { localVideoEncoder.stop(); } catch (Throwable ignored) {}
            try { localVideoEncoder.release(); } catch (Throwable ignored) {}
            if (videoEncoder == localVideoEncoder) videoEncoder = null;
        }
        if (localMuxer != null) {
            synchronized (muxLock) {
                if (muxer == localMuxer) muxer = null;
            }
            try { localMuxer.release(); } catch (Throwable ignored) {}
        }
        if (localOutputPfd != null) {
            try { localOutputPfd.close(); } catch (Throwable ignored) {}
            if (outputPfd == localOutputPfd) outputPfd = null;
        }
        if (localOutputUri != null) {
            if (outputUri == localOutputUri) outputUri = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try { getContentResolver().delete(localOutputUri, null, null); } catch (Throwable ignored) {}
            }
        }
        if (localProj != null) {
            if (localProjCb != null) {
                try { localProj.unregisterCallback(localProjCb); } catch (Throwable ignored) {}
            }
            try { localProj.stop(); } catch (Throwable ignored) {}
            if (projectionCallback == localProjCb) projectionCallback = null;
            if (mediaProjection == localProj) mediaProjection = null;
        }
    }

    private void startPipeline(int resCode, Intent resData, int audioMode, final long myGen) {
        errorStopTriggered.set(false);
        videoEncoderReleased.set(false);
        audioEncoderReleased.set(false);
        audioRecordReleased.set(false);
        final boolean hadCachedToken = cachedResultData != null;
        try {
            MediaProjectionManager mpm = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            if (mpm == null) {
                starting = false;
                stopSelf();
                return;
            }
            cachedResultCode = 0;
            cachedResultData = null;
            mediaProjection = mpm.getMediaProjection(resCode, resData);
            if (mediaProjection == null) {
                starting = false;
                relaunchPermissionActivity(audioMode);
                stopSelf();
                return;
            }
            final MediaProjection.Callback localProjCb = new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    if (recordGen.get() == myGen) {
                        stopPipelineAndSelf();
                    }
                }
            };
            projectionCallback = localProjCb;
            mediaProjection.registerCallback(localProjCb, mainHandler);

            wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            DisplayMetrics dm = new DisplayMetrics();
            if (wm != null && wm.getDefaultDisplay() != null) {
                wm.getDefaultDisplay().getRealMetrics(dm);
            } else {
                dm = getResources().getDisplayMetrics();
            }

            int srcW = Math.max(480, dm.widthPixels);
            int srcH = Math.max(480, dm.heightPixels);
            int maxSide = Math.max(srcW, srcH);
            float scale = maxSide > 1280 ? (1280f / maxSide) : 1f;
            final int encW = Math.max(360, ((Math.round(srcW * scale)) / 16) * 16);
            final int encH = Math.max(360, ((Math.round(srcH * scale)) / 16) * 16);
            final int dpi = Math.max(160, dm.densityDpi);

            int detectedFps = 60;
            try {
                if (wm != null && wm.getDefaultDisplay() != null) {
                    float panelHz = wm.getDefaultDisplay().getRefreshRate();
                    if (panelHz > 10f && panelHz < 52f) detectedFps = 30;
                }
            } catch (Throwable ignored) {}
            final int targetFps = detectedFps;
            final int fAudioMode = audioMode;
            final MediaProjection proj = mediaProjection;
            if (pipelineExec.isShutdown()) {
                starting = false;
                stopPipelineAndSelf();
                return;
            }
            pipelineExec.execute(() -> {
                MediaCodec localVideoEncoder = null;
                Surface localInputSurface = null;
                MediaMuxer localMuxer = null;
                ParcelFileDescriptor localOutputPfd = null;
                Uri localOutputUri = null;
                VirtualDisplay localVirtualDisplay = null;
                AudioRecord localAudioRecord = null;
                MediaCodec localAudioEncoder = null;
                if (recordGen.get() != myGen) {
                    releaseLocalStartupResources(null, null, null, null, null, null, proj, localProjCb, null, null);
                    return;
                }
                if (stopping || proj == null) {
                    starting = false;
                    stopPipelineAndSelf();
                    return;
                }
                try {
                    MediaFormat vFmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, encW, encH);
                    vFmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
                    vFmt.setInteger(MediaFormat.KEY_BIT_RATE, targetFps >= 60 ? 10_000_000 : 6_000_000);
                    vFmt.setInteger(MediaFormat.KEY_FRAME_RATE, targetFps);
                    vFmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
                    vFmt.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 1_000_000L / targetFps);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        vFmt.setInteger(MediaFormat.KEY_PRIORITY, 0);
                        vFmt.setInteger(MediaFormat.KEY_OPERATING_RATE, targetFps);
                    }

                    localVideoEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
                    try {
                        localVideoEncoder.configure(vFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                    } catch (Throwable highCfgErr) {
                        try { localVideoEncoder.release(); } catch (Throwable ignored) {}
                        MediaFormat safeFmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, encW, encH);
                        safeFmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
                        safeFmt.setInteger(MediaFormat.KEY_BIT_RATE, 6_000_000);
                        safeFmt.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
                        safeFmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
                        safeFmt.setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 33_333L);
                        localVideoEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
                        localVideoEncoder.configure(safeFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                    }
                    localInputSurface = localVideoEncoder.createInputSurface();
                    localVideoEncoder.start();

                    if (recordGen.get() != myGen) {
                        releaseLocalStartupResources(null, localInputSurface, localVideoEncoder, null, null, null, proj, localProjCb, null, null);
                        return;
                    }
                    videoEncoder = localVideoEncoder;
                    inputSurface = localInputSurface;
                    if (stopping) {
                        starting = false;
                        stopPipelineAndSelf();
                        return;
                    }

                    wantAudioTrack = setupAudioPipeline(fAudioMode);
                    localAudioRecord = audioRecord;
                    localAudioEncoder = audioEncoder;

                    if (recordGen.get() != myGen) {
                        releaseLocalStartupResources(null, localInputSurface, localVideoEncoder, null, null, null, proj, localProjCb, localAudioRecord, localAudioEncoder);
                        return;
                    }
                    if (stopping) {
                        starting = false;
                        stopPipelineAndSelf();
                        return;
                    }

                    String fname = "Termon_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".mp4";
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ContentValues cv = new ContentValues();
                        cv.put(MediaStore.Video.Media.DISPLAY_NAME, fname);
                        cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                        cv.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Termon");
                        cv.put(MediaStore.Video.Media.IS_PENDING, 1);
                        ContentResolver cr = getContentResolver();
                        localOutputUri = cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv);
                        if (localOutputUri == null) {
                            starting = false;
                            stopPipelineAndSelf();
                            return;
                        }
                        localOutputPfd = cr.openFileDescriptor(localOutputUri, "rw");
                        if (localOutputPfd == null) {
                            if (recordGen.get() != myGen) {
                                releaseLocalStartupResources(null, localInputSurface, localVideoEncoder, null, null, localOutputUri, proj, localProjCb, localAudioRecord, localAudioEncoder);
                                return;
                            }
                            outputUri = localOutputUri;
                            starting = false;
                            stopPipelineAndSelf();
                            return;
                        }
                        localMuxer = new MediaMuxer(localOutputPfd.getFileDescriptor(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                    } else {
                        boolean hasStoragePerm = checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
                        File baseDir = hasStoragePerm
                            ? Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
                            : getExternalFilesDir(Environment.DIRECTORY_MOVIES);
                        if (baseDir == null) baseDir = getFilesDir();
                        File dir = new File(baseDir, "Termon");
                        if (!dir.exists()) dir.mkdirs();
                        File out = new File(dir, fname);
                        localMuxer = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                    }

                    if (recordGen.get() != myGen) {
                        releaseLocalStartupResources(null, localInputSurface, localVideoEncoder, localMuxer, localOutputPfd, localOutputUri, proj, localProjCb, localAudioRecord, localAudioEncoder);
                        return;
                    }
                    outputUri = localOutputUri;
                    outputPfd = localOutputPfd;
                    synchronized (muxLock) {
                        muxer = localMuxer;
                    }
                    if (stopping) {
                        starting = false;
                        stopPipelineAndSelf();
                        return;
                    }

                    localVirtualDisplay = proj.createVirtualDisplay(
                        "TermonRec",
                        encW, encH, dpi,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                        localInputSurface, null, null
                    );

                    if (recordGen.get() != myGen) {
                        releaseLocalStartupResources(localVirtualDisplay, localInputSurface, localVideoEncoder, localMuxer, localOutputPfd, localOutputUri, proj, localProjCb, localAudioRecord, localAudioEncoder);
                        return;
                    }
                    virtualDisplay = localVirtualDisplay;
                    if (stopping) {
                        starting = false;
                        stopPipelineAndSelf();
                        return;
                    }

                    running = true;
                    starting = false;
                    isRecording = true;
                    audioFailed = false;
                    wroteAnySample = false;
                    long startNowMs = SystemClock.elapsedRealtime();
                    synchronized (TIMER_LOCK) {
                        isPaused = false;
                        activeElapsedMs = 0L;
                        segmentStartMs = startNowMs;
                    }
                    pipelineStartMs = startNowMs;
                    pauseStartedUs = 0L;
                    pausedAccumUs = 0L;
                    videoTrackIndex = -1;
                    audioTrackIndex = -1;
                    muxerStarted = false;

                    mainHandler.post(() -> {
                        if (recordGen.get() == myGen && running && !stopping) {
                            showControlsPill();
                            mainHandler.post(timerTick);
                        }
                    });

                    videoDrainThread = new Thread(this::videoDrainLoop, "termon-rec-video");
                    videoDrainThread.setPriority(Thread.MAX_PRIORITY - 1);
                    videoDrainThread.start();

                    if (wantAudioTrack && audioRecord != null && audioEncoder != null) {
                        audioThread = new Thread(this::audioLoop, "termon-rec-audio");
                        audioThread.setPriority(Thread.MAX_PRIORITY);
                        audioThread.start();
                    }
                } catch (Throwable t) {
                    if (recordGen.get() != myGen) {
                        releaseLocalStartupResources(localVirtualDisplay, localInputSurface, localVideoEncoder, localMuxer, localOutputPfd, localOutputUri, proj, localProjCb, localAudioRecord, localAudioEncoder);
                        return;
                    }
                    starting = false;
                    cachedResultCode = 0;
                    cachedResultData = null;
                    stopPipelineAndSelf();
                }
            });
        } catch (Throwable t) {
            starting = false;
            cachedResultCode = 0;
            cachedResultData = null;
            if (mediaProjection == null && hadCachedToken) {
                relaunchPermissionActivity(audioMode);
            }
            stopPipelineAndSelf();
        }
    }

    @SuppressLint("MissingPermission")
    private boolean setupAudioPipeline(int audioMode) {
        activeAudioMode = audioMode;
        if (audioMode == AUDIO_OFF) return false;
        boolean hasMicPerm = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        if (!hasMicPerm) return false;
        AudioRecord rec = null;
        MediaCodec aEnc = null;
        try {
            int chMask = AudioFormat.CHANNEL_IN_STEREO;
            int chCount = 2;
            int minBuf = AudioRecord.getMinBufferSize(AUDIO_SAMPLE_RATE, chMask, AudioFormat.ENCODING_PCM_16BIT);
            if (minBuf <= 0) {
                chMask = AudioFormat.CHANNEL_IN_MONO;
                chCount = 1;
                minBuf = AudioRecord.getMinBufferSize(AUDIO_SAMPLE_RATE, chMask, AudioFormat.ENCODING_PCM_16BIT);
            }
            if (minBuf <= 0) minBuf = 4096;
            int bufSize = Math.max(minBuf * 4, 16384);

            if (audioMode == AUDIO_INTERNAL && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && mediaProjection != null) {
                try {
                    AudioPlaybackCaptureConfiguration cfg = new AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                        .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                        .addMatchingUsage(AudioAttributes.USAGE_GAME)
                        .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                        .build();
                    AudioFormat af = new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(AUDIO_SAMPLE_RATE)
                        .setChannelMask(chMask)
                        .build();
                    rec = new AudioRecord.Builder()
                        .setAudioFormat(af)
                        .setBufferSizeInBytes(bufSize)
                        .setAudioPlaybackCaptureConfig(cfg)
                        .build();
                    if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                        rec.release();
                        rec = null;
                    }
                } catch (Throwable ignored) {
                    if (rec != null) {
                        try { rec.release(); } catch (Throwable ignored2) {}
                        rec = null;
                    }
                }
                if (rec == null && chCount == 2) {
                    try {
                        chMask = AudioFormat.CHANNEL_IN_MONO;
                        chCount = 1;
                        int mBuf = AudioRecord.getMinBufferSize(AUDIO_SAMPLE_RATE, chMask, AudioFormat.ENCODING_PCM_16BIT);
                        bufSize = Math.max(Math.max(mBuf, 4096) * 4, 16384);
                        AudioPlaybackCaptureConfiguration cfg = new AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                            .addMatchingUsage(AudioAttributes.USAGE_GAME)
                            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                            .build();
                        AudioFormat af = new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(AUDIO_SAMPLE_RATE)
                            .setChannelMask(chMask)
                            .build();
                        rec = new AudioRecord.Builder()
                            .setAudioFormat(af)
                            .setBufferSizeInBytes(bufSize)
                            .setAudioPlaybackCaptureConfig(cfg)
                            .build();
                        if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                            rec.release();
                            rec = null;
                        }
                    } catch (Throwable ignored) {
                        if (rec != null) {
                            try { rec.release(); } catch (Throwable ignored2) {}
                            rec = null;
                        }
                    }
                }
            }

            if (rec == null && audioMode == AUDIO_MIC) {
                int source = MediaRecorder.AudioSource.MIC;
                rec = new AudioRecord(source, AUDIO_SAMPLE_RATE, chMask, AudioFormat.ENCODING_PCM_16BIT, bufSize);
                if (rec.getState() != AudioRecord.STATE_INITIALIZED && chCount == 2) {
                    rec.release();
                    chMask = AudioFormat.CHANNEL_IN_MONO;
                    chCount = 1;
                    rec = new AudioRecord(source, AUDIO_SAMPLE_RATE, chMask, AudioFormat.ENCODING_PCM_16BIT, bufSize);
                }
                if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                    rec.release();
                    rec = null;
                }
            }

            if (rec == null) return false;
            activeAudioChannels = chCount;

            MediaFormat aFmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, AUDIO_SAMPLE_RATE, chCount);
            aFmt.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            aFmt.setInteger(MediaFormat.KEY_BIT_RATE, chCount >= 2 ? AUDIO_BIT_RATE : 128000);
            aFmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, bufSize);

            aEnc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            aEnc.configure(aFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            aEnc.start();
            rec.startRecording();

            audioRecord = rec;
            audioEncoder = aEnc;
            rec = null;
            aEnc = null;
            return true;
        } catch (Throwable ignored) {
            if (rec != null) {
                try { rec.stop(); } catch (Throwable ignored2) {}
                try { rec.release(); } catch (Throwable ignored2) {}
            }
            if (aEnc != null) {
                try { aEnc.stop(); } catch (Throwable ignored2) {}
                try { aEnc.release(); } catch (Throwable ignored2) {}
            }
            if (audioRecord != null) {
                try { audioRecord.stop(); } catch (Throwable ignored2) {}
                try { audioRecord.release(); } catch (Throwable ignored2) {}
            }
            audioRecord = null;
            if (audioEncoder != null) {
                try { audioEncoder.stop(); } catch (Throwable ignored2) {}
                try { audioEncoder.release(); } catch (Throwable ignored2) {}
            }
            audioEncoder = null;
            return false;
        }
    }

    private void tryStartMuxerLocked() {
        if (muxerStarted || muxer == null) return;
        boolean videoReady = videoTrackIndex >= 0;
        boolean audioTimedOut = wantAudioTrack && audioTrackIndex < 0
            && (audioFailed || (pipelineStartMs > 0L && (SystemClock.elapsedRealtime() - pipelineStartMs) >= 1500L));
        if (audioTimedOut) {
            wantAudioTrack = false;
        }
        boolean audioReady = !wantAudioTrack || audioTrackIndex >= 0;
        if (videoReady && audioReady) {
            muxer.start();
            muxerStarted = true;
        }
    }

    private void videoDrainLoop() {
        final MediaCodec localVideoEncoder = videoEncoder;
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        long basePtsUs = -1L;
        long lastPtsUs = -1L;
        try {
            while (running) {
                try {
                    if (localVideoEncoder == null) break;
                    int idx = localVideoEncoder.dequeueOutputBuffer(info, 25000L);
                    if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        synchronized (muxLock) {
                            if (!muxerStarted && videoTrackIndex < 0 && muxer != null) {
                                videoTrackIndex = muxer.addTrack(localVideoEncoder.getOutputFormat());
                                tryStartMuxerLocked();
                            }
                        }
                    } else if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (!muxerStarted && videoTrackIndex >= 0) {
                            synchronized (muxLock) {
                                tryStartMuxerLocked();
                            }
                        }
                    } else if (idx >= 0) {
                        ByteBuffer buf = localVideoEncoder.getOutputBuffer(idx);
                        if (buf != null && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                            synchronized (muxLock) {
                                if (!muxerStarted) {
                                    tryStartMuxerLocked();
                                }
                                if (!isPaused && muxerStarted && muxer != null && videoTrackIndex >= 0) {
                                    if (basePtsUs < 0L) basePtsUs = info.presentationTimeUs - pausedAccumUs;
                                    long pts = Math.max(0L, info.presentationTimeUs - basePtsUs - pausedAccumUs);
                                    if (pts <= lastPtsUs) pts = lastPtsUs + 1000L;
                                    lastPtsUs = pts;
                                    info.presentationTimeUs = pts;
                                    buf.position(info.offset);
                                    buf.limit(info.offset + info.size);
                                    muxer.writeSampleData(videoTrackIndex, buf, info);
                                    wroteAnySample = true;
                                }
                            }
                        }
                        localVideoEncoder.releaseOutputBuffer(idx, false);
                    }
                } catch (Throwable ignored) {
                    if (running) {
                        triggerErrorStopOnce();
                    }
                    break;
                }
            }
        } finally {
            if (stopping && localVideoEncoder != null && videoEncoderReleased.compareAndSet(false, true)) {
                try { localVideoEncoder.stop(); } catch (Throwable ignored) {}
                try { localVideoEncoder.release(); } catch (Throwable ignored) {}
            }
        }
    }

    private void audioLoop() {
        try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO); } catch (Throwable ignored) {}
        final AudioRecord localAudioRecord = audioRecord;
        final MediaCodec localAudioEncoder = audioEncoder;
        byte[] pcm = new byte[4096];
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        long audioBasePtsUs = -1L;
        long lastAudioPtsUs = -1L;
        try {
            while (running) {
                if (localAudioRecord == null || localAudioEncoder == null) break;
                int read = localAudioRecord.read(pcm, 0, pcm.length);
                if (read < 0) {
                    audioFailed = true;
                    synchronized (muxLock) {
                        tryStartMuxerLocked();
                    }
                    break;
                }
                if (read > 0 && (!isPaused || audioTrackIndex < 0)) {
                    int offset = 0;
                    while (offset < read && running) {
                        int inIdx = localAudioEncoder.dequeueInputBuffer(10000L);
                        if (inIdx < 0) break;
                        ByteBuffer inBuf = localAudioEncoder.getInputBuffer(inIdx);
                        if (inBuf == null) break;
                        inBuf.clear();
                        int toPut = Math.min(read - offset, inBuf.remaining());
                        inBuf.put(pcm, offset, toPut);
                        long inPtsUs = SystemClock.elapsedRealtimeNanos() / 1000L;
                        offset += toPut;
                        localAudioEncoder.queueInputBuffer(inIdx, 0, toPut, inPtsUs, 0);
                    }
                }
                int outIdx = localAudioEncoder.dequeueOutputBuffer(info, 2000L);
                while (outIdx >= 0 || outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        synchronized (muxLock) {
                            if (!muxerStarted && wantAudioTrack && audioTrackIndex < 0 && muxer != null) {
                                audioTrackIndex = muxer.addTrack(localAudioEncoder.getOutputFormat());
                                tryStartMuxerLocked();
                            }
                        }
                    } else if (outIdx >= 0) {
                        ByteBuffer outBuf = localAudioEncoder.getOutputBuffer(outIdx);
                        if (outBuf != null && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                            synchronized (muxLock) {
                                if (!isPaused && muxerStarted && muxer != null && audioTrackIndex >= 0) {
                                    if (audioBasePtsUs < 0L) audioBasePtsUs = info.presentationTimeUs - pausedAccumUs;
                                    long pts = Math.max(0L, info.presentationTimeUs - audioBasePtsUs - pausedAccumUs);
                                    if (pts <= lastAudioPtsUs) pts = lastAudioPtsUs + 1000L;
                                    lastAudioPtsUs = pts;
                                    info.presentationTimeUs = pts;
                                    outBuf.position(info.offset);
                                    outBuf.limit(info.offset + info.size);
                                    muxer.writeSampleData(audioTrackIndex, outBuf, info);
                                    wroteAnySample = true;
                                }
                            }
                        }
                        localAudioEncoder.releaseOutputBuffer(outIdx, false);
                    }
                    outIdx = localAudioEncoder.dequeueOutputBuffer(info, 0L);
                }
            }
        } catch (Throwable ignored) {
            audioFailed = true;
            if (running) {
                triggerErrorStopOnce();
            }
        } finally {
            if (audioTrackIndex < 0) {
                audioFailed = true;
                synchronized (muxLock) {
                    tryStartMuxerLocked();
                }
            }
            if (stopping) {
                if (localAudioRecord != null && audioRecordReleased.compareAndSet(false, true)) {
                    try { localAudioRecord.stop(); } catch (Throwable ignored) {}
                    try { localAudioRecord.release(); } catch (Throwable ignored) {}
                }
                if (localAudioEncoder != null && audioEncoderReleased.compareAndSet(false, true)) {
                    try { localAudioEncoder.stop(); } catch (Throwable ignored) {}
                    try { localAudioEncoder.release(); } catch (Throwable ignored) {}
                }
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private void showControlsPill() {
        if (wm == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) return;
        try {
            float d = getResources().getDisplayMetrics().density;
            LinearLayout pill = new LinearLayout(this);
            pill.setOrientation(LinearLayout.HORIZONTAL);
            pill.setGravity(Gravity.CENTER_VERTICAL);
            int px = Math.round(10 * d);
            int py = Math.round(6 * d);
            pillCollapsed = true;
            pill.setPadding(px, py, px, py);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xF00B0B0F);
            bg.setStroke(Math.round(1f * d), 0xFF282832);
            bg.setCornerRadius(14f * d);
            pill.setBackground(bg);

            LinearLayout dragZone = new LinearLayout(this);
            dragZone.setOrientation(LinearLayout.HORIZONTAL);
            dragZone.setGravity(Gravity.CENTER_VERTICAL);

            pillDot = new View(this);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(0xFFEF4444);
            pillDot.setBackground(dotBg);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Math.round(7 * d), Math.round(7 * d));
            dlp.rightMargin = Math.round(5 * d);
            pillDot.setLayoutParams(dlp);
            dragZone.addView(pillDot);

            pillTimerTv = new TextView(this);
            pillTimerTv.setText("00:00");
            pillTimerTv.setTextColor(Color.WHITE);
            pillTimerTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f);
            pillTimerTv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            dragZone.addView(pillTimerTv);
            pill.addView(dragZone);

            pillDiv = new View(this);
            pillDiv.setBackgroundColor(0x2EFFFFFF);
            LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(Math.round(1 * d), Math.round(14 * d));
            divLp.leftMargin = Math.round(8 * d);
            divLp.rightMargin = Math.round(6 * d);
            pillDiv.setLayoutParams(divLp);
            pill.addView(pillDiv);

            pillPauseBtn = new PausePlayIconView(this);
            GradientDrawable pBg = new GradientDrawable();
            pBg.setColor(0xFF1C1C24);
            pBg.setStroke(Math.round(1f * d), 0xFF2E2E3A);
            pBg.setCornerRadius(9f * d);
            pillPauseBtn.setBackground(pBg);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(Math.round(28 * d), Math.round(26 * d));
            plp.rightMargin = Math.round(6 * d);
            pillPauseBtn.setLayoutParams(plp);
            pillPauseBtn.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(70L).withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(110L).start()).start();
                togglePauseResume();
            });
            pill.addView(pillPauseBtn);

            pillStopBtn = new StopIconView(this);
            GradientDrawable sBg = new GradientDrawable();
            sBg.setColor(0xFFE11D48);
            sBg.setCornerRadius(9f * d);
            pillStopBtn.setBackground(sBg);
            pillStopBtn.setLayoutParams(new LinearLayout.LayoutParams(Math.round(28 * d), Math.round(26 * d)));
            pillStopBtn.setOnClickListener(v -> {
                HapticFeedback.tap(v);
                v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(70L).start();
                stopPipelineAndSelf();
            });
            pill.addView(pillStopBtn);
            if (pillCollapsed) {
                if (pillDiv != null) pillDiv.setVisibility(View.GONE);
                if (pillPauseBtn != null) pillPauseBtn.setVisibility(View.GONE);
                if (pillStopBtn != null) pillStopBtn.setVisibility(View.GONE);
            }

            int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
            pillLp = new WindowManager.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            );
            pillLp.gravity = Gravity.TOP | Gravity.END;
            pillLp.x = Math.round(12 * d);
            pillLp.y = Math.round(42 * d);

            dragZone.setOnTouchListener(new View.OnTouchListener() {
                private int startX, startY;
                private float touchX, touchY;
                private boolean moved = false;
                @Override
                public boolean onTouch(View v, MotionEvent e) {
                    if (pillLp == null || wm == null || pillView == null) return false;
                    int act = e.getActionMasked();
                    if (act == MotionEvent.ACTION_DOWN) {
                        startX = pillLp.x;
                        startY = pillLp.y;
                        touchX = e.getRawX();
                        touchY = e.getRawY();
                        moved = false;
                        return true;
                    } else if (act == MotionEvent.ACTION_MOVE) {
                        float dx = e.getRawX() - touchX;
                        float dy = e.getRawY() - touchY;
                        if (Math.abs(dx) > 8f || Math.abs(dy) > 8f) moved = true;
                        if (moved) {
                            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
                            int pillW = pillView.getWidth() > 0 ? pillView.getWidth() : Math.round(64 * d);
                            int pillH = pillView.getHeight() > 0 ? pillView.getHeight() : Math.round(28 * d);
                            int maxX = Math.max(0, dm.widthPixels - pillW);
                            int maxY = Math.max(0, dm.heightPixels - pillH);
                            pillLp.x = Math.max(0, Math.min(maxX, startX - Math.round(dx)));
                            pillLp.y = Math.max(0, Math.min(maxY, startY + Math.round(dy)));
                            try { wm.updateViewLayout(pillView, pillLp); } catch (Throwable ignored) {}
                        }
                        return true;
                    } else if (act == MotionEvent.ACTION_UP && !moved) {
                        HapticFeedback.tap(v);
                        pillCollapsed = !pillCollapsed;
                        int vis = pillCollapsed ? View.GONE : View.VISIBLE;
                        if (pillDiv != null) pillDiv.setVisibility(vis);
                        if (pillPauseBtn != null) pillPauseBtn.setVisibility(vis);
                        if (pillStopBtn != null) pillStopBtn.setVisibility(vis);
                        int rightPad = pillCollapsed ? Math.round(9 * d) : Math.round(7 * d);
                        pill.setPadding(px, py, rightPad, py);
                        return true;
                    }
                    return false;
                }
            });

            wm.addView(pill, pillLp);
            pillView = pill;
        } catch (Throwable ignored) {}
    }

    private void removeControlsPill() {
        if (pillPauseBtn != null) {
            try { pillPauseBtn.animate().cancel(); } catch (Throwable ignored) {}
        }
        if (pillStopBtn != null) {
            try { pillStopBtn.animate().cancel(); } catch (Throwable ignored) {}
        }
        if (pillView != null) {
            try { pillView.animate().cancel(); } catch (Throwable ignored) {}
        }
        if (pillView != null && wm != null) {
            try { wm.removeView(pillView); } catch (Throwable ignored) {}
            pillView = null;
            pillTimerTv = null;
            pillDot = null;
            pillDiv = null;
            pillPauseBtn = null;
            pillStopBtn = null;
            pillCollapsed = true;
        }
    }

    private void stopPipelineAndSelf() {
        cachedResultCode = 0;
        cachedResultData = null;
        mainHandler.removeCallbacks(timerTick);
        running = false;
        isRecording = false;
        stopping = true;
        final long myGen = recordGen.incrementAndGet();
        if (Looper.myLooper() == Looper.getMainLooper()) {
            removeControlsPill();
            if (!pipelineExec.isShutdown()) {
                try {
                    pipelineExec.execute(() -> stopPipelineResourcesSync(myGen));
                } catch (java.util.concurrent.RejectedExecutionException ignored) {}
            }
            return;
        }
        mainHandler.post(this::removeControlsPill);
        stopPipelineResourcesSync(myGen);
    }

    private synchronized void stopPipelineResourcesSync(final long myGen) {
        boolean hasResources = running || isRecording || mediaProjection != null || virtualDisplay != null
            || videoEncoder != null || audioEncoder != null || audioRecord != null || muxer != null
            || inputSurface != null || outputPfd != null || outputUri != null || pillView != null;
        if (!hasResources) {
            mainHandler.post(() -> {
                if (recordGen.get() == myGen) {
                    if (foregroundStarted) {
                        try { stopForeground(true); } catch (Throwable ignored) {}
                        foregroundStarted = false;
                    }
                    starting = false;
                    stopping = false;
                    stopSelf();
                } else {
                    stopping = false;
                }
            });
            return;
        }
        try {
            running = false;
            isRecording = false;
            synchronized (TIMER_LOCK) {
                isPaused = false;
                activeElapsedMs = 0L;
                segmentStartMs = 0L;
            }
            pipelineStartMs = 0L;
            mainHandler.removeCallbacks(timerTick);

            try {
                if (audioRecord != null) {
                    audioRecord.stop();
                }
            } catch (Throwable ignored) {}

            boolean videoStopped = true;
            try {
                if (videoDrainThread != null) {
                    videoDrainThread.join(1200L);
                    if (videoDrainThread.isAlive()) {
                        videoDrainThread.interrupt();
                        videoDrainThread.join(300L);
                    }
                    videoStopped = !videoDrainThread.isAlive();
                }
            } catch (Throwable ignored) {
                videoStopped = (videoDrainThread == null || !videoDrainThread.isAlive());
            } finally {
                videoDrainThread = null;
            }
            if (!videoStopped) {
                Logger.add("ScreenRecord: videoDrainThread timed out; skipping videoEncoder release");
            }
            boolean audioStopped = true;
            try {
                if (audioThread != null) {
                    audioThread.join(1200L);
                    if (audioThread.isAlive()) {
                        audioThread.interrupt();
                        audioThread.join(300L);
                    }
                    audioStopped = !audioThread.isAlive();
                }
            } catch (Throwable ignored) {
                audioStopped = (audioThread == null || !audioThread.isAlive());
            } finally {
                audioThread = null;
            }
            if (!audioStopped) {
                Logger.add("ScreenRecord: audioThread timed out; skipping audio release");
            }

            try {
                AudioRecord aRec = audioRecord;
                if (audioStopped && aRec != null && audioRecordReleased.compareAndSet(false, true)) {
                    aRec.release();
                }
            } catch (Throwable ignored) {
            } finally {
                audioRecord = null;
            }
            try {
                MediaCodec aEnc = audioEncoder;
                if (audioStopped && aEnc != null && audioEncoderReleased.compareAndSet(false, true)) {
                    try { aEnc.stop(); } catch (Throwable ignored2) {}
                    aEnc.release();
                }
            } catch (Throwable ignored) {
            } finally {
                audioEncoder = null;
            }
            try {
                if (virtualDisplay != null) virtualDisplay.release();
            } catch (Throwable ignored) {
            } finally {
                virtualDisplay = null;
            }
            try {
                if (inputSurface != null) inputSurface.release();
            } catch (Throwable ignored) {
            } finally {
                inputSurface = null;
            }
            try {
                MediaCodec vEnc = videoEncoder;
                if (videoStopped && vEnc != null && videoEncoderReleased.compareAndSet(false, true)) {
                    try { vEnc.stop(); } catch (Throwable ignored2) {}
                    vEnc.release();
                }
            } catch (Throwable ignored) {
            } finally {
                videoEncoder = null;
            }
            boolean muxerStoppedOk = false;
            synchronized (muxLock) {
                try {
                    if (muxer != null) {
                        if (muxerStarted) {
                            try {
                                muxer.stop();
                                muxerStoppedOk = true;
                            } catch (Throwable ignored2) {
                                muxerStoppedOk = false;
                            }
                        }
                        muxer.release();
                    }
                } catch (Throwable ignored) {
                } finally {
                    muxer = null;
                    muxerStarted = false;
                    videoTrackIndex = -1;
                    audioTrackIndex = -1;
                }
            }
            try {
                if (outputPfd != null) outputPfd.close();
            } catch (Throwable ignored) {
            } finally {
                outputPfd = null;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && outputUri != null) {
                Uri finalizeUri = outputUri;
                outputUri = null;
                try {
                    if (wroteAnySample && muxerStoppedOk) {
                        ContentValues doneCv = new ContentValues();
                        doneCv.put(MediaStore.Video.Media.IS_PENDING, 0);
                        getContentResolver().update(finalizeUri, doneCv, null, null);
                    } else {
                        getContentResolver().delete(finalizeUri, null, null);
                    }
                } catch (Throwable ignored) {}
            } else {
                outputUri = null;
            }
            wroteAnySample = false;
            audioFailed = false;
            try {
                if (mediaProjection != null && projectionCallback != null) {
                    try { mediaProjection.unregisterCallback(projectionCallback); } catch (Throwable ignored) {}
                }
                if (mediaProjection != null) mediaProjection.stop();
            } catch (Throwable ignored) {
            } finally {
                projectionCallback = null;
                mediaProjection = null;
            }
        } finally {
            mainHandler.post(() -> {
                if (recordGen.get() == myGen) {
                    try { stopForeground(true); } catch (Throwable ignored) {}
                    foregroundStarted = false;
                    starting = false;
                    stopping = false;
                    stopSelf();
                } else {
                    stopping = false;
                }
            });
        }
    }

    @Override
    public void onDestroy() {
        cachedResultCode = 0;
        cachedResultData = null;
        mainHandler.removeCallbacks(timerTick);
        removeControlsPill();
        starting = false;
        stopping = true;
        running = false;
        isRecording = false;
        isPaused = false;
        if (!pipelineExec.isShutdown()) {
            try {
                final long destroyGen = recordGen.incrementAndGet();
                pipelineExec.execute(() -> stopPipelineResourcesSync(destroyGen));
            } catch (java.util.concurrent.RejectedExecutionException ignored) {}
            try { pipelineExec.shutdown(); } catch (Throwable ignored) {}
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private static class PausePlayIconView extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path tri = new android.graphics.Path();
        private boolean paused = false;

        PausePlayIconView(Context ctx) {
            super(ctx);
            p.setColor(Color.WHITE);
            p.setStyle(android.graphics.Paint.Style.FILL);
        }

        void setPaused(boolean paused) {
            this.paused = paused;
            invalidate();
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return;
            if (!paused) {
                float bw = w * 0.13f;
                float bh = h * 0.44f;
                float top = (h - bh) * 0.5f;
                float gap = w * 0.12f;
                float cx = w * 0.5f;
                c.drawRoundRect(cx - gap * 0.5f - bw, top, cx - gap * 0.5f, top + bh, bw * 0.35f, bw * 0.35f, p);
                c.drawRoundRect(cx + gap * 0.5f, top, cx + gap * 0.5f + bw, top + bh, bw * 0.35f, bw * 0.35f, p);
            } else {
                float sz = Math.min(w, h) * 0.44f;
                float cx = w * 0.52f;
                float cy = h * 0.5f;
                tri.reset();
                tri.moveTo(cx - sz * 0.42f, cy - sz * 0.5f);
                tri.lineTo(cx + sz * 0.52f, cy);
                tri.lineTo(cx - sz * 0.42f, cy + sz * 0.5f);
                tri.close();
                c.drawPath(tri, p);
            }
        }
    }

    private static class StopIconView extends View {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        StopIconView(Context ctx) {
            super(ctx);
            p.setColor(Color.WHITE);
            p.setStyle(android.graphics.Paint.Style.FILL);
        }

        @Override
        protected void onDraw(android.graphics.Canvas c) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) return;
            float sz = Math.min(w, h) * 0.38f;
            float l = (w - sz) * 0.5f;
            float t = (h - sz) * 0.5f;
            c.drawRoundRect(l, t, l + sz, t + sz, sz * 0.18f, sz * 0.18f, p);
        }
    }
}
