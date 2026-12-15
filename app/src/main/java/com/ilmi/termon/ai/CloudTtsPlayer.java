package com.ilmi.termon.ai;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import com.ilmi.termon.config.AIConfig;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

public class CloudTtsPlayer {

    public static final String MODE_CLOUD_ID = "cloud_id";
    public static final String MODE_API_NOVA = "api_nova";
    public static final String MODE_API_SHIMMER = "api_shimmer";
    public static final String MODE_API_ONYX = "api_onyx";
    public static final String MODE_DEVICE = "device";

    private static final ExecutorService PLAY_EXEC = Executors.newSingleThreadExecutor();
    private static final ExecutorService FETCH_EXEC = Executors.newFixedThreadPool(3);
    private static final AtomicBoolean STOPPED = new AtomicBoolean(false);
    private static final java.util.concurrent.atomic.AtomicLong PLAY_GEN = new java.util.concurrent.atomic.AtomicLong(0L);
    private static final Object PLAYER_LOCK = new Object();
    private static volatile MediaPlayer activePlayer = null;
    private static volatile boolean playing = false;

    public interface Callback {
        void onStarted();
        void onCompleted();
        void onFallbackDevice();
    }

    public static boolean isPlaying() {
        return playing;
    }

    public static void stop() {
        PLAY_GEN.incrementAndGet();
        STOPPED.set(true);
        playing = false;
        synchronized (PLAYER_LOCK) {
            MediaPlayer mp = activePlayer;
            if (mp != null) {
                try { mp.stop(); } catch (Throwable ignored) {}
                try { mp.release(); } catch (Throwable ignored) {}
                activePlayer = null;
            }
        }
    }

    public static void speakAsync(Context ctx, String rawMarkdown, String mode, float speed, Callback cb) {
        if (ctx == null) return;
        stop();
        if ("device".equalsIgnoreCase(mode)) {
            if (cb != null) cb.onFallbackDevice();
            return;
        }
        final long myGen = PLAY_GEN.incrementAndGet();
        final Context appCtx = ctx.getApplicationContext();
        final float effectiveSpeed = speed > 0.5f ? Math.max(0.95f, Math.min(1.38f, speed * 1.12f)) : 1.16f;
        STOPPED.set(false);
        PLAY_EXEC.execute(() -> {
            Future<File> nextFuture = null;
            try {
                if (STOPPED.get() || PLAY_GEN.get() != myGen) return;
                List<SpokenNarrator.Segment> rawSegs = SpokenNarrator.buildSegments(appCtx, rawMarkdown, false);
                List<SpokenNarrator.Segment> segs = mergeFastStartSegments(rawSegs, 95, 240);
                if (segs.isEmpty()) {
                    if (cb != null && PLAY_GEN.get() == myGen) cb.onCompleted();
                    return;
                }
                playing = true;
                if (cb != null) cb.onStarted();

                Future<File> curFuture = submitXiaoxiaoFetch(appCtx, segs.get(0), effectiveSpeed, myGen);

                for (int i = 0; i < segs.size(); i++) {
                    if (STOPPED.get() || PLAY_GEN.get() != myGen) break;
                    SpokenNarrator.Segment seg = segs.get(i);
                    if (i + 1 < segs.size()) {
                        nextFuture = submitXiaoxiaoFetch(appCtx, segs.get(i + 1), effectiveSpeed, myGen);
                    } else {
                        nextFuture = null;
                    }

                    File audioFile = null;
                    try {
                        audioFile = curFuture != null ? curFuture.get() : null;
                    } catch (Throwable ignored) {}

                    if (audioFile == null || STOPPED.get() || PLAY_GEN.get() != myGen) {
                        if (audioFile != null) {
                            try { audioFile.delete(); } catch (Throwable ignored) {}
                        }
                        if (!STOPPED.get() && PLAY_GEN.get() == myGen) {
                            playing = false;
                            if (cb != null) cb.onFallbackDevice();
                        }
                        if (nextFuture != null) nextFuture.cancel(true);
                        return;
                    }

                    playFileBlocking(audioFile, effectiveSpeed);
                    try { audioFile.delete(); } catch (Throwable ignored) {}

                    if (!STOPPED.get() && PLAY_GEN.get() == myGen && i + 1 < segs.size()) {
                        try { Thread.sleep(35L); } catch (InterruptedException ignored) {}
                    }
                    curFuture = nextFuture;
                    nextFuture = null;
                }
                if (PLAY_GEN.get() == myGen) {
                    playing = false;
                    if (cb != null) cb.onCompleted();
                }
            } catch (Throwable ex) {
                if (nextFuture != null) nextFuture.cancel(true);
                if (PLAY_GEN.get() == myGen) {
                    playing = false;
                    if (!STOPPED.get() && cb != null) cb.onFallbackDevice();
                }
            }
        });
    }

    private static Future<File> submitXiaoxiaoFetch(Context appCtx, SpokenNarrator.Segment seg, float speed, long expectedGen) {
        return FETCH_EXEC.submit(() -> {
            if (STOPPED.get() || PLAY_GEN.get() != expectedGen || seg == null) return null;
            String chunk = seg.text != null ? seg.text.trim() : "";
            if (chunk.isEmpty()) return null;
            float segRate = Math.max(0.88f, Math.min(1.38f, speed * seg.rateMul * 1.04f));
            float cutePitch = Math.max(1.06f, Math.min(1.22f, seg.pitchMul * 1.12f));
            byte[] mp3Bytes = EdgeTtsClient.synthesizeXiaoxiaoMp3(chunk, segRate, cutePitch, true);
            if (mp3Bytes != null && mp3Bytes.length >= 256) {
                File out = new File(appCtx.getCacheDir(), "tts_xiao_" + System.nanoTime() + ".mp3");
                try (FileOutputStream fos = new FileOutputStream(out)) {
                    fos.write(mp3Bytes);
                }
                return out;
            }
            return null;
        });
    }

    private static Future<File> submitFetch(Context appCtx, String rawText, boolean useApi, String apiVoice, float speed) {
        return FETCH_EXEC.submit(() -> {
            if (STOPPED.get()) return null;
            String chunk = rawText != null ? rawText.trim() : "";
            if (chunk.isEmpty()) return null;
            if (chunk.length() > 175 && !useApi) {
                chunk = chunk.substring(0, 175);
            }
            File f = useApi
                ? fetchApiSpeech(appCtx, chunk, apiVoice, speed)
                : fetchCloudIdSpeech(appCtx, chunk);
            if (f == null && useApi && !STOPPED.get()) {
                f = fetchCloudIdSpeech(appCtx, chunk);
            }
            return f;
        });
    }

    private static File fetchCloudIdSpeech(Context ctx, String text) {
        HttpURLConnection conn = null;
        try {
            String q = URLEncoder.encode(text, "UTF-8");
            String urlStr = "https://translate.google.com/translate_tts?ie=UTF-8&client=tw-ob&tl=id&q=" + q;
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(10000);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)");
            if (conn.getResponseCode() != 200) return null;
            File out = new File(ctx.getCacheDir(), "tts_cloud_" + System.nanoTime() + ".mp3");
            try (InputStream in = conn.getInputStream(); FileOutputStream fos = new FileOutputStream(out)) {
                byte[] buf = new byte[8192];
                int r;
                while (!STOPPED.get() && (r = in.read(buf)) != -1) fos.write(buf, 0, r);
            }
            return out.length() > 300L ? out : null;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static File fetchApiSpeech(Context ctx, String text, String voice, float speed) {
        HttpURLConnection conn = null;
        try {
            String prov = AIConfig.getEffectiveProvider();
            String key = AIConfig.USER_API_KEY;
            if (key == null || key.trim().isEmpty()) return null;
            String base;
            if (AIConfig.PROVIDER_OPENAI.equals(prov)) {
                base = "https://api.openai.com/v1";
            } else if (AIConfig.PROVIDER_CUSTOM.equals(prov) && AIConfig.USER_BASE_URL != null && !AIConfig.USER_BASE_URL.trim().isEmpty()) {
                base = AIConfig.USER_BASE_URL.trim();
                if (base.endsWith("/")) base = base.substring(0, base.length() - 1);
            } else {
                return null;
            }
            conn = (HttpURLConnection) new URL(base + "/audio/speech").openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(18000);
            conn.setRequestProperty("Authorization", "Bearer " + key.trim());
            conn.setRequestProperty("Content-Type", "application/json");
            JSONObject body = new JSONObject();
            body.put("model", "tts-1");
            body.put("voice", voice);
            body.put("input", text);
            body.put("speed", Math.max(0.80, Math.min(1.35, speed)));
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (conn.getResponseCode() != 200) return null;
            File out = new File(ctx.getCacheDir(), "tts_api_" + System.nanoTime() + ".mp3");
            try (InputStream in = conn.getInputStream(); FileOutputStream fos = new FileOutputStream(out)) {
                byte[] buf = new byte[8192];
                int r;
                while (!STOPPED.get() && (r = in.read(buf)) != -1) fos.write(buf, 0, r);
            }
            return out.length() > 300L ? out : null;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static void playFileBlocking(File file, float speed) {
        final Object lock = new Object();
        final boolean[] done = {false};
        MediaPlayer mp = new MediaPlayer();
        synchronized (PLAYER_LOCK) {
            if (STOPPED.get()) {
                try { mp.release(); } catch (Throwable ignored) {}
                return;
            }
            activePlayer = mp;
        }
        try {
            mp.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build());
            mp.setDataSource(file.getAbsolutePath());
            mp.prepare();
            try {
                if (android.os.Build.VERSION.SDK_INT >= 23) {
                    android.media.PlaybackParams pp = mp.getPlaybackParams();
                    pp.setSpeed(1.0f);
                    mp.setPlaybackParams(pp);
                }
            } catch (Throwable ignored) {}
            mp.setOnCompletionListener(m -> {
                synchronized (lock) { done[0] = true; lock.notifyAll(); }
            });
            mp.setOnErrorListener((m, w, e) -> {
                synchronized (lock) { done[0] = true; lock.notifyAll(); }
                return true;
            });
            mp.start();
            synchronized (lock) {
                while (!done[0] && !STOPPED.get()) {
                    try { lock.wait(100L); } catch (InterruptedException ignored) { break; }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            synchronized (PLAYER_LOCK) {
                if (activePlayer == mp) activePlayer = null;
            }
            try { mp.stop(); } catch (Throwable ignored) {}
            try { mp.release(); } catch (Throwable ignored) {}
        }
    }

    private static List<SpokenNarrator.Segment> mergeShortSegments(List<SpokenNarrator.Segment> in, int maxChars) {
        List<SpokenNarrator.Segment> out = new java.util.ArrayList<>();
        if (in == null || in.isEmpty()) return out;
        StringBuilder buf = new StringBuilder();
        for (SpokenNarrator.Segment s : in) {
            if (s == null || s.text == null || s.text.trim().isEmpty()) continue;
            String t = s.text.trim();
            if (buf.length() == 0) {
                buf.append(t);
            } else if (buf.length() + 1 + t.length() <= maxChars) {
                char last = buf.charAt(buf.length() - 1);
                if (last != '.' && last != '!' && last != '?' && last != ',') buf.append(',');
                buf.append(' ').append(t);
            } else {
                out.add(new SpokenNarrator.Segment(buf.toString(), 0, 1.0f, 1.02f));
                buf.setLength(0);
                buf.append(t);
            }
        }
        if (buf.length() > 0) {
            out.add(new SpokenNarrator.Segment(buf.toString(), 0, 1.0f, 1.02f));
        }
        return out;
    }

    private static List<SpokenNarrator.Segment> mergeFastStartSegments(List<SpokenNarrator.Segment> raw, int firstMax, int restMax) {
        java.util.List<SpokenNarrator.Segment> out = new java.util.ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        StringBuilder cur = new StringBuilder();
        float curRate = 1f;
        float curPitch = 1f;
        for (SpokenNarrator.Segment s : raw) {
            if (s == null || s.text == null || s.text.trim().isEmpty()) continue;
            String t = s.text.trim();
            int limit = out.isEmpty() ? firstMax : restMax;
            if (cur.length() > 0 && cur.length() + 1 + t.length() > limit) {
                out.add(new SpokenNarrator.Segment(cur.toString(), 90, curRate, curPitch));
                cur.setLength(0);
            }
            if (cur.length() == 0) {
                curRate = s.rateMul;
                curPitch = s.pitchMul;
                cur.append(t);
            } else {
                cur.append(' ').append(t);
            }
        }
        if (cur.length() > 0) {
            out.add(new SpokenNarrator.Segment(cur.toString(), 90, curRate, curPitch));
        }
        return out;
    }
}
