package com.ilmi.termon.agent;

import android.content.Context;
import com.ilmi.termon.ai.HabitMemory;
import com.ilmi.termon.Logger;

public class UserActionTracker {
    private static boolean enabled = true;

    public static void init(Context ctx) {
        HabitMemory.init(ctx);
    }

    private static int safeParse(String value) {
        if(value == null || value.isEmpty()) return 0;
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static void trackBypass(boolean bypassEnabled) {
        if(!enabled || !bypassEnabled) return;
        String timestamp = String.valueOf(System.currentTimeMillis());
        HabitMemory.save("manual_bypass_last", timestamp);
        String bc = HabitMemory.get("manual_bypass_count");
        int bcn = safeParse(bc);
        HabitMemory.save("manual_bypass_count", String.valueOf(bcn + 1));
        Logger.add("[Tracker] Manual bypass detected");
    }

    public static void trackProfile(String profile) {
        if(!enabled) return;
        HabitMemory.save("last_profile", profile);
        String pc = HabitMemory.get("profile_" + profile + "_count");
        int pcn = safeParse(pc);
        HabitMemory.save("profile_" + profile + "_count", String.valueOf(pcn + 1));
        Logger.add("[Tracker] Profile: " + profile);
    }

    public static void trackGaming(boolean isGaming) {
        if(!enabled) return;
        if(isGaming) {
            String count = HabitMemory.get("gaming_session_count");
            int c = safeParse(count);
            HabitMemory.save("gaming_session_count", String.valueOf(c + 1));
            HabitMemory.save("last_gaming_time", String.valueOf(System.currentTimeMillis()));
            Logger.add("[Tracker] Gaming session started");
        }
    }

    public static String getFrequentProfile() {
        String gaming = HabitMemory.get("profile_gaming_count");
        String cool = HabitMemory.get("profile_cool_count");
        String balanced = HabitMemory.get("profile_balanced_count");

        int g = safeParse(gaming);
        int c = safeParse(cool);
        int b = safeParse(balanced);

        if(g > c && g > b) return "gaming";
        if(c > g && c > b) return "cool";
        if(b > g && b > c) return "balanced";
        return "balanced";
    }

    public static boolean shouldAutoEnableBypass() {
        String count = HabitMemory.get("manual_bypass_count");
        int c = safeParse(count);
        return c >= 3;
    }

    public static void setEnabled(boolean e) {
        enabled = e;
    }
}
