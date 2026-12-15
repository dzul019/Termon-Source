package com.ilmi.termon;

import android.content.Context;
import android.content.SharedPreferences;

public class Prefs {
    private static SharedPreferences prefs;

    public static void init(Context c) {
        if (c == null) return;
        prefs = c.getApplicationContext().getSharedPreferences(
            "ilmios",
            Context.MODE_PRIVATE
        );
    }

    public static void put(String key, boolean value) {
        if (prefs == null) return;
        prefs.edit().putBoolean(key, value).apply();
    }

    public static boolean get(String key) {
        if (prefs == null) return false;
        return prefs.getBoolean(key, false);
    }

    public static void putString(String key, String value) {
        if (prefs == null) return;
        prefs.edit().putString(key, value).apply();
    }

    public static String getString(String key, String def) {
        if (prefs == null) return def;
        return prefs.getString(key, def);
    }
}
