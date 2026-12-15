package com.ilmi.termon.core;

import android.content.Context;
import java.io.File;

public class SystemInstaller {
    private static final String MODULE_DIR = "/data/adb/modules/termon_bridge";

    public static boolean installAsSystemApp(Context context) {
        return false;
    }

    public static boolean installDaemon(Context context) {
        return false;
    }

    public static boolean isSystemApp() {
        return false;
    }

    public static boolean isDaemonInstalled() {
        return new File(MODULE_DIR + "/module.prop").exists();
    }

    public static void startDaemon() {
    }
}
