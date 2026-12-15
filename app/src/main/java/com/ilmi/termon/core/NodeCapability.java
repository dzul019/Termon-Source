package com.ilmi.termon.core;

import com.ilmi.termon.Prefs;

public class NodeCapability {
    public static String bypassNode = "";
    public static String gpuNode = "";
    public static String thermalNode = "";
    public static boolean bypassSupported = false;
    public static boolean gpuSupported = false;

    public static void saveBypassNode() {
        Prefs.putString("bypass_node", bypassNode);
        Prefs.put("bypass_node_supported", bypassSupported);
    }

    public static void loadBypassNode() {
        String saved = Prefs.getString("bypass_node", "");
        if(!saved.isEmpty()) {
            bypassNode = saved;
            bypassSupported = Prefs.get("bypass_node_supported");
        }
    }
}
