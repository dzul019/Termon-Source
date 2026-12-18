package com.ilmi.termon.perception;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.LocationManager;
import android.os.BatteryManager;
import android.os.PowerManager;
import com.ilmi.termon.Logger;
import org.json.JSONObject;

public class ContextProbe {

    private static ContextProbe instance;
    private Context appContext;
    private SensorManager sensorManager;
    private PowerManager powerManager;
    private LocationManager locationManager;
    private PackageManager packageManager;

    private long lastProbeTime = 0;
    private static final long PROBE_INTERVAL = 10000;

    public static ContextProbe getInstance() {
        if (instance == null) {
            instance = new ContextProbe();
        }
        return instance;
    }

    public void init(Context context) {
        if (context == null) return;
        this.appContext = context.getApplicationContext();
        this.sensorManager = (SensorManager) appContext.getSystemService(Context.SENSOR_SERVICE);
        this.powerManager = (PowerManager) appContext.getSystemService(Context.POWER_SERVICE);
        this.locationManager = (LocationManager) appContext.getSystemService(Context.LOCATION_SERVICE);
        this.packageManager = appContext.getPackageManager();
    }

    private Context resolveContext() {
        if (appContext != null) return appContext;
        return com.ilmi.termon.App.getAppContext();
    }

    public String getFullContext() {
        long now = System.currentTimeMillis();
        if (now - lastProbeTime < PROBE_INTERVAL) {
            return getCachedContext();
        }
        lastProbeTime = now;

        StringBuilder sb = new StringBuilder();

        sb.append("=== DEVICE CONTEXT ===\n\n");

        sb.append("POWER STATE:\n");
        sb.append("  Screen On: ").append(isScreenOn()).append("\n");
        sb.append("  Interactive: ").append(isInteractive()).append("\n");
        sb.append("  Power Save: ").append(isPowerSaveMode()).append("\n");
        sb.append("  Doze Mode: ").append(isDozeMode()).append("\n\n");

        sb.append("BATTERY:\n");
        Context ctx = resolveContext();
        IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        Intent batteryIntent = ctx != null ? ctx.registerReceiver(null, filter) : null;
        if (batteryIntent != null) {
            int level = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0);
            int scale = batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int status = batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            int health = batteryIntent.getIntExtra(BatteryManager.EXTRA_HEALTH, 0);
            int temp = batteryIntent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
            int voltage = batteryIntent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
            String tech = batteryIntent.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY);
            boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
            int plugged = batteryIntent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            boolean usb = plugged == BatteryManager.BATTERY_PLUGGED_USB;
            boolean ac = plugged == BatteryManager.BATTERY_PLUGGED_AC;

            sb.append("  Level: ").append(scale > 0 ? (level * 100 / scale) : 0).append("%\n");
            sb.append("  Charging: ").append(charging).append("\n");
            sb.append("  USB: ").append(usb).append("\n");
            sb.append("  AC: ").append(ac).append("\n");
            sb.append("  Temperature: ").append(temp / 10.0).append("°C\n");
            sb.append("  Voltage: ").append(voltage / 1000.0).append("V\n");
            if (tech != null) sb.append("  Technology: ").append(tech).append("\n");
        }
        sb.append("\n");

        sb.append("LOCATION:\n");
        sb.append("  GPS Enabled: ").append(isGpsEnabled()).append("\n");
        sb.append("  Network Location: ").append(isNetworkLocationEnabled()).append("\n\n");

        sb.append("SENSORS:\n");
        if (sensorManager != null) {
            java.util.List<Sensor> sensors = sensorManager.getSensorList(Sensor.TYPE_ALL);
            sb.append("  Total Sensors: ").append(sensors.size()).append("\n");
            boolean hasAccelerometer = false;
            boolean hasGyroscope = false;
            boolean hasProximity = false;
            boolean hasLight = false;
            boolean hasBarometer = false;
            for (Sensor s : sensors) {
                switch (s.getType()) {
                    case Sensor.TYPE_ACCELEROMETER: hasAccelerometer = true; break;
                    case Sensor.TYPE_GYROSCOPE: hasGyroscope = true; break;
                    case Sensor.TYPE_PROXIMITY: hasProximity = true; break;
                    case Sensor.TYPE_LIGHT: hasLight = true; break;
                    case Sensor.TYPE_PRESSURE: hasBarometer = true; break;
                }
            }
            sb.append("  Accelerometer: ").append(hasAccelerometer).append("\n");
            sb.append("  Gyroscope: ").append(hasGyroscope).append("\n");
            sb.append("  Proximity: ").append(hasProximity).append("\n");
            sb.append("  Light: ").append(hasLight).append("\n");
            sb.append("  Barometer: ").append(hasBarometer).append("\n");
        }
        sb.append("\n");

        sb.append("INSTALLED APPS:\n");
        if (packageManager != null) {
            try {
                java.util.List<android.content.pm.ApplicationInfo> apps = packageManager.getInstalledApplications(0);
                int totalApps = apps != null ? apps.size() : 0;
                int systemApps = 0;
                int userApps = 0;
                if (apps != null) {
                    for (android.content.pm.ApplicationInfo app : apps) {
                        if ((app.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0) {
                            systemApps++;
                        } else {
                            userApps++;
                        }
                    }
                }
                sb.append("  Total: ").append(totalApps).append("\n");
                sb.append("  System: ").append(systemApps).append("\n");
                sb.append("  User: ").append(userApps).append("\n");
            } catch (RuntimeException ignored) {}
        }

        return sb.toString();
    }

    private String getCachedContext() {
        StringBuilder sb = new StringBuilder();
        sb.append("Screen: ").append(isScreenOn()).append("\n");
        sb.append("Battery: ").append(getBatteryLevel()).append("%\n");
        sb.append("Charging: ").append(isCharging()).append("\n");
        sb.append("GPS: ").append(isGpsEnabled()).append("\n");
        sb.append("Power Save: ").append(isPowerSaveMode()).append("\n");
        return sb.toString();
    }

    public boolean isScreenOn() {
        if (powerManager == null) return false;
        return powerManager.isScreenOn();
    }

    public boolean isInteractive() {
        if (powerManager == null) return false;
        return powerManager.isInteractive();
    }

    public boolean isPowerSaveMode() {
        if (powerManager == null) return false;
        return powerManager.isPowerSaveMode();
    }

    public boolean isDozeMode() {
        if (powerManager == null) return false;
        return powerManager.isDeviceIdleMode();
    }

    public int getBatteryLevel() {
        Context ctx = resolveContext();
        if (ctx == null) return 0;
        IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        Intent batteryIntent = ctx.registerReceiver(null, filter);
        if (batteryIntent == null) return 0;
        int level = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0);
        int scale = batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        return scale > 0 ? (level * 100 / scale) : 0;
    }

    public boolean isCharging() {
        Context ctx = resolveContext();
        if (ctx == null) return false;
        IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        Intent batteryIntent = ctx.registerReceiver(null, filter);
        if (batteryIntent == null) return false;
        int status = batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        return status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
    }

    public boolean isGpsEnabled() {
        if (locationManager == null) return false;
        return locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER);
    }

    public boolean isNetworkLocationEnabled() {
        if (locationManager == null) return false;
        return locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
    }

    public String getDeviceProfile() {
        StringBuilder sb = new StringBuilder();

        boolean screenOn = isScreenOn();
        boolean charging = isCharging();
        int battery = getBatteryLevel();
        boolean gpsOn = isGpsEnabled();
        boolean powerSave = isPowerSaveMode();
        boolean wifiOn = NetworkMonitor.getInstance().isWifiEnabled();
        boolean mobileOn = NetworkMonitor.getInstance().isMobileDataEnabled();

        sb.append("Profile: ");

        if (battery < 15) {
            sb.append("CRITICAL_BATTERY");
        } else if (battery < 30) {
            sb.append("LOW_BATTERY");
        } else if (charging && battery >= 80) {
            sb.append("CHARGING_FULL");
        } else if (charging) {
            sb.append("CHARGING");
        } else if (screenOn && battery > 50) {
            sb.append("ACTIVE_USE");
        } else if (!screenOn && battery > 30) {
            sb.append("IDLE");
        } else {
            sb.append("NORMAL");
        }

        sb.append("\n");
        sb.append("Recommendations:\n");

        if (battery < 15) {
            sb.append("  - Enable power save mode\n");
            sb.append("  - Disable GPS\n");
            sb.append("  - Reduce screen brightness\n");
        }
        if (powerSave) {
            sb.append("  - Background services limited\n");
        }
        if (!wifiOn && mobileOn) {
            sb.append("  - Using mobile data (higher battery drain)\n");
        }

        return sb.toString();
    }

    public String toJson() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("screenOn", isScreenOn());
            obj.put("interactive", isInteractive());
            obj.put("powerSave", isPowerSaveMode());
            obj.put("batteryLevel", getBatteryLevel());
            obj.put("charging", isCharging());
            obj.put("gpsEnabled", isGpsEnabled());
            obj.put("networkLocation", isNetworkLocationEnabled());
            return obj.toString();
        } catch (Exception e) {
            return "{}";
        }
    }
}
