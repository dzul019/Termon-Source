package com.ilmi.termon.perception;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import com.ilmi.termon.Logger;
import org.json.JSONObject;

public class AudioCapture {

    private static AudioCapture instance;
    private Context appContext;
    private AudioManager audioManager;

    public static AudioCapture getInstance() {
        if (instance == null) {
            instance = new AudioCapture();
        }
        return instance;
    }

    public void init(Context context) {
        this.appContext = context.getApplicationContext();
        this.audioManager = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
    }

    public String getAudioState() {
        if (audioManager == null) return "AudioManager unavailable";

        int ringerMode = audioManager.getRingerMode();
        int streamVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
        int maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int ringVolume = audioManager.getStreamVolume(AudioManager.STREAM_RING);
        int maxRingVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_RING);
        int notifVolume = audioManager.getStreamVolume(AudioManager.STREAM_NOTIFICATION);
        int callVolume = audioManager.getStreamVolume(AudioManager.STREAM_VOICE_CALL);
        int alarmVolume = audioManager.getStreamVolume(AudioManager.STREAM_ALARM);

        boolean isWiredHeadsetOn = audioManager.isWiredHeadsetOn();
        boolean isBluetoothA2dpOn;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            isBluetoothA2dpOn = audioManager.isBluetoothA2dpOn();
        } else {
            isBluetoothA2dpOn = false;
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Ringer Mode: ").append(getRingerModeName(ringerMode)).append("\n");
        sb.append("Media Volume: ").append(streamVolume).append("/").append(maxVolume).append("\n");
        sb.append("Ring Volume: ").append(ringVolume).append("/").append(maxRingVolume).append("\n");
        sb.append("Notification Volume: ").append(notifVolume).append("\n");
        sb.append("Call Volume: ").append(callVolume).append("\n");
        sb.append("Alarm Volume: ").append(alarmVolume).append("\n");
        sb.append("Wired Headset: ").append(isWiredHeadsetOn).append("\n");
        sb.append("Bluetooth A2DP: ").append(isBluetoothA2dpOn).append("\n");

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AudioDeviceInfo[] devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
            if (devices != null && devices.length > 0) {
                sb.append("\nOutput Devices:\n");
                for (AudioDeviceInfo device : devices) {
                    sb.append("  - ").append(getDeviceTypeName(device.getType())).append(": ").append(device.getProductName()).append("\n");
                }
            }
        }

        return sb.toString();
    }

    public boolean isPlayingMedia() {
        if (audioManager == null) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            return audioManager.isMusicActive();
        }
        return false;
    }

    public int getRingerMode() {
        if (audioManager == null) return AudioManager.RINGER_MODE_SILENT;
        return audioManager.getRingerMode();
    }

    public void setRingerMode(int mode) {
        if (audioManager == null) return;
        try {
            audioManager.setRingerMode(mode);
            Logger.add("[AudioCapture] Ringer mode set to " + getRingerModeName(mode));
        } catch (SecurityException e) {
            Logger.add("[AudioCapture] DND policy access required: " + e.getMessage());
        }
    }

    public void setMediaVolume(int volume) {
        if (audioManager == null) return;
        int max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int clamped = Math.max(0, Math.min(volume, max));
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, clamped, 0);
        Logger.add("[AudioCapture] Media volume set to " + clamped);
    }

    public void setRingVolume(int volume) {
        if (audioManager == null) return;
        int max = audioManager.getStreamMaxVolume(AudioManager.STREAM_RING);
        int clamped = Math.max(0, Math.min(volume, max));
        try {
            audioManager.setStreamVolume(AudioManager.STREAM_RING, clamped, 0);
            Logger.add("[AudioCapture] Ring volume set to " + clamped);
        } catch (SecurityException e) {
            Logger.add("[AudioCapture] DND policy access required: " + e.getMessage());
        }
    }

    public void muteAll() {
        if (audioManager == null) return;
        try {
            audioManager.setRingerMode(AudioManager.RINGER_MODE_SILENT);
        } catch (SecurityException e) {
            Logger.add("[AudioCapture] DND policy access required: " + e.getMessage());
        }
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0);
        try {
            audioManager.setStreamVolume(AudioManager.STREAM_NOTIFICATION, 0, 0);
        } catch (SecurityException e) {
            Logger.add("[AudioCapture] DND policy access required: " + e.getMessage());
        }
        Logger.add("[AudioCapture] All audio muted");
    }

    public void restoreNormal() {
        if (audioManager == null) return;
        try {
            audioManager.setRingerMode(AudioManager.RINGER_MODE_NORMAL);
        } catch (SecurityException e) {
            Logger.add("[AudioCapture] DND policy access required: " + e.getMessage());
        }
        int maxMedia = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int maxRing = audioManager.getStreamMaxVolume(AudioManager.STREAM_RING);
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maxMedia / 2, 0);
        try {
            audioManager.setStreamVolume(AudioManager.STREAM_RING, maxRing / 2, 0);
        } catch (SecurityException e) {
            Logger.add("[AudioCapture] DND policy access required: " + e.getMessage());
        }
        Logger.add("[AudioCapture] Audio restored to normal");
    }

    public String toJson() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("ringerMode", getRingerModeName(getRingerMode()));
            obj.put("mediaPlaying", isPlayingMedia());
            obj.put("wiredHeadset", audioManager != null && audioManager.isWiredHeadsetOn());
            obj.put("bluetoothA2dp", audioManager != null && audioManager.isBluetoothA2dpOn());
            return obj.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    private String getRingerModeName(int mode) {
        switch (mode) {
            case AudioManager.RINGER_MODE_NORMAL: return "Normal";
            case AudioManager.RINGER_MODE_VIBRATE: return "Vibrate";
            case AudioManager.RINGER_MODE_SILENT: return "Silent";
            default: return "Unknown";
        }
    }

    private String getDeviceTypeName(int type) {
        switch (type) {
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER: return "Built-in Speaker";
            case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE: return "Earpiece";
            case AudioDeviceInfo.TYPE_WIRED_HEADSET: return "Wired Headset";
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES: return "Wired Headphones";
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO: return "Bluetooth SCO";
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP: return "Bluetooth A2DP";
            case AudioDeviceInfo.TYPE_HDMI: return "HDMI";
            case AudioDeviceInfo.TYPE_USB_DEVICE: return "USB Device";
            case AudioDeviceInfo.TYPE_USB_ACCESSORY: return "USB Accessory";
            default: return "Unknown (" + type + ")";
        }
    }
}
