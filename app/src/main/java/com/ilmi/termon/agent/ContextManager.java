package com.ilmi.termon.agent;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import com.ilmi.termon.Logger;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

public class ContextManager {

    private static ContextManager instance;
    private Context appContext;

    private String currentApp = "unknown";
    private boolean screenOn = true;
    private boolean screenLocked = false;
    private int batteryLevel = 100;
    private boolean isCharging = false;
    private String networkType = "unknown";
    private boolean isNightMode = false;
    private int hourOfDay = 0;
    private String dayOfWeek = "";
    private boolean isAudioPlaying = false;
    private int volumeLevel = 50;

    private final List<ContextListener> listeners = new ArrayList<>();
    private long lastUpdate = 0;
    private static final long MIN_UPDATE_INTERVAL = 5000;

    public interface ContextListener {
        void onContextChanged(String key, Object oldValue, Object newValue);
    }

    public static ContextManager getInstance() {
        if (instance == null) {
            instance = new ContextManager();
        }
        return instance;
    }

    public void init(Context context) {
        this.appContext = context.getApplicationContext();
        refresh();
    }

    public void refresh() {
        long now = System.currentTimeMillis();
        if (now - lastUpdate < MIN_UPDATE_INTERVAL) return;
        lastUpdate = now;

        String oldApp = currentApp;
        int oldBattery = batteryLevel;
        String oldNetwork = networkType;

        updateCurrentApp();
        updateBattery();
        updateNetwork();
        updateTime();

        if (!currentApp.equals(oldApp)) {
            notifyListeners("currentApp", oldApp, currentApp);
        }
        if (batteryLevel != oldBattery) {
            notifyListeners("batteryLevel", oldBattery, batteryLevel);
        }
        if (!networkType.equals(oldNetwork)) {
            notifyListeners("networkType", oldNetwork, networkType);
        }
    }

    private void updateCurrentApp() {
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) appContext.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                List<android.app.ActivityManager.RunningAppProcessInfo> processes = am.getRunningAppProcesses();
                if (processes != null && !processes.isEmpty()) {
                    for (android.app.ActivityManager.RunningAppProcessInfo process : processes) {
                        if (process.importance == android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) {
                            currentApp = process.processName;
                            return;
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    private void updateBattery() {
        try {
            IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            Intent batteryIntent = appContext.registerReceiver(null, filter);
            if (batteryIntent != null) {
                batteryLevel = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, 100);
                int status = batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                             status == BatteryManager.BATTERY_STATUS_FULL;
            }
        } catch (Exception ignored) {}
    }

    private void updateNetwork() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) appContext.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                android.net.NetworkInfo activeNetwork = cm.getActiveNetworkInfo();
                if (activeNetwork != null) {
                    networkType = activeNetwork.getTypeName();
                } else {
                    networkType = "none";
                }
            }
        } catch (Exception ignored) {
            networkType = "unknown";
        }
    }

    private void updateTime() {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        hourOfDay = cal.get(java.util.Calendar.HOUR_OF_DAY);
        isNightMode = hourOfDay >= 23 || hourOfDay < 6;
        java.text.SimpleDateFormat dayFormat = new java.text.SimpleDateFormat("EEEE", java.util.Locale.getDefault());
        dayOfWeek = dayFormat.format(cal.getTime());
    }

    public String getCurrentApp() { return currentApp; }
    public boolean isScreenOn() { return screenOn; }
    public boolean isScreenLocked() { return screenLocked; }
    public int getBatteryLevel() { return batteryLevel; }
    public boolean isCharging() { return isCharging; }
    public String getNetworkType() { return networkType; }
    public boolean isNightMode() { return isNightMode; }
    public int getHourOfDay() { return hourOfDay; }
    public String getDayOfWeek() { return dayOfWeek; }
    public boolean isAudioPlaying() { return isAudioPlaying; }
    public int getVolumeLevel() { return volumeLevel; }

    public boolean isLowBattery() { return batteryLevel < 15; }
    public boolean isCriticalBattery() { return batteryLevel < 5; }
    public boolean isOnWiFi() { return "WIFI".equalsIgnoreCase(networkType); }
    public boolean isOffline() { return "none".equals(networkType); }

    public void setScreenOn(boolean screenOn) { this.screenOn = screenOn; }
    public void setScreenLocked(boolean screenLocked) { this.screenLocked = screenLocked; }
    public void setAudioPlaying(boolean audioPlaying) { this.isAudioPlaying = audioPlaying; }
    public void setVolumeLevel(int volumeLevel) { this.volumeLevel = volumeLevel; }

    public void addListener(ContextListener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(ContextListener listener) {
        listeners.remove(listener);
    }

    private void notifyListeners(String key, Object oldValue, Object newValue) {
        for (ContextListener listener : listeners) {
            try {
                listener.onContextChanged(key, oldValue, newValue);
            } catch (Exception e) {
                Logger.add("[ContextManager] Listener error: " + e.getMessage());
            }
        }
    }

    public String getContextProfile() {
        try {
            JSONObject profile = new JSONObject();
            profile.put("app", currentApp);
            profile.put("battery", batteryLevel);
            profile.put("charging", isCharging);
            profile.put("network", networkType);
            profile.put("hour", hourOfDay);
            profile.put("night", isNightMode);
            profile.put("day", dayOfWeek);
            return profile.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    public void reset() {
        listeners.clear();
        currentApp = "unknown";
        batteryLevel = 100;
        networkType = "unknown";
        isNightMode = false;
    }
}
