package com.ilmi.termon.utils;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;

import java.util.Locale;

public final class Lang {
    private Lang() {}

    public static boolean isIndonesian(Context ctx) {
        Locale loc = null;
        if (ctx != null) {
            try {
                Configuration cfg = ctx.getResources().getConfiguration();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && !cfg.getLocales().isEmpty()) {
                    loc = cfg.getLocales().get(0);
                } else {
                    loc = cfg.locale;
                }
            } catch (Throwable ignored) {}
        }
        if (loc == null) {
            loc = Locale.getDefault();
        }
        if (loc == null) return false;
        String lang = loc.getLanguage();
        return "in".equalsIgnoreCase(lang) || "id".equalsIgnoreCase(lang);
    }

    public static boolean isIndonesian() {
        Locale loc = Locale.getDefault();
        if (loc == null) return false;
        String lang = loc.getLanguage();
        return "in".equalsIgnoreCase(lang) || "id".equalsIgnoreCase(lang);
    }

    public static String t(Context ctx, String en, String id) {
        return isIndonesian(ctx) ? id : en;
    }

    public static String t(String en, String id) {
        return isIndonesian() ? id : en;
    }
}
