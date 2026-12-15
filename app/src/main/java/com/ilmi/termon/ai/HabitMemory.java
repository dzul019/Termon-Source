package com.ilmi.termon.ai;

import android.content.Context;
import android.content.SharedPreferences;

public class HabitMemory {
    private static volatile SharedPreferences prefs;

    public static void init(
        Context context
    ) {
        prefs =
            context.getSharedPreferences(
                "habit",
                Context.MODE_PRIVATE
            );
    }

    public static void save(
        String key,
        String value
    ) {
        if (prefs == null || key == null) return;
        prefs.edit()
            .putString(
                key,
                value
            )
            .apply();
    }

    public static String get(
        String key
    ) {
        if (prefs == null || key == null) return "";
        return prefs.getString(
            key,
            ""
        );
    }
}
