package com.ilmi.termon.core;

import com.ilmi.termon.Logger;
import java.io.BufferedReader;
import java.io.FileReader;

public class BehaviorAnalyzer {
    private static final String TAG = "Behavior";

    public static BehaviorState analyze() {
        BehaviorState state = new BehaviorState();
        state.tempC = readTemp();
        state.batteryTempC = readBatteryTemp();
        state.batteryPct = readBattery();
        state.cpuLoad = readCpuLoad();
        state.isCharging = isCharging();
        state.coreCount = Runtime.getRuntime().availableProcessors();
        return state;
    }

    private static int readTemp() {
        try (BufferedReader br = new BufferedReader(new FileReader("/sys/class/thermal/thermal_zone0/temp"))) {
            String line = br.readLine();
            if (line == null) return 35;
            return Integer.parseInt(line.trim()) / 1000;
        } catch (Exception e) {
            return 35;
        }
    }

    private static int readBatteryTemp() {
        String[] paths = {
            "/sys/class/power_supply/battery/temp",
            "/sys/class/power_supply/battery/batt_temp"
        };
        for (String path : paths) {
            try (BufferedReader br = new BufferedReader(new FileReader(path))) {
                String line = br.readLine();
                if (line == null) continue;
                int raw = Integer.parseInt(line.trim());
                if (raw > 100) return raw / 10;
                return raw;
            } catch (Exception ignored) {}
        }
        return 30;
    }

    private static int readBattery() {
        try (BufferedReader br = new BufferedReader(new FileReader("/sys/class/power_supply/battery/capacity"))) {
            String line = br.readLine();
            if (line == null) return 50;
            return Integer.parseInt(line.trim());
        } catch (Exception e) {
            return 50;
        }
    }

    private static float readCpuLoad() {
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/stat"))) {
            String line = br.readLine();
            if (line == null) return 0.3f;
            String[] parts = line.split("\\s+");
            if (parts.length < 5) return 0.3f;
            long user = Long.parseLong(parts[1]);
            long nice = Long.parseLong(parts[2]);
            long system = Long.parseLong(parts[3]);
            long idle = Long.parseLong(parts[4]);
            long total = user + nice + system + idle;
            if (total == 0) return 0.3f;
            return (float) (user + system) / total;
        } catch (Exception e) {
            return 0.3f;
        }
    }

    private static boolean isCharging() {
        try (BufferedReader br = new BufferedReader(new FileReader("/sys/class/power_supply/battery/status"))) {
            String status = br.readLine();
            return status != null && status.contains("Charging");
        } catch (Exception e) {
            return false;
        }
    }

    public static String suggestMode(BehaviorState s) {
        if (s.batteryTempC > 45) return "cool";
        if (s.tempC > 70) return "cool";
        if (s.tempC > 65) return "balanced";
        if (s.batteryPct < 15 && !s.isCharging) return "powersave";
        if (s.cpuLoad > 0.7f && s.tempC < 65) return "performance";
        if (s.cpuLoad < 0.2f && s.tempC < 40) return "powersave";
        return "balanced";
    }

    public static class BehaviorState {
        public int tempC;
        public int batteryTempC;
        public int batteryPct;
        public float cpuLoad;
        public boolean isCharging;
        public int coreCount;
    }
}
