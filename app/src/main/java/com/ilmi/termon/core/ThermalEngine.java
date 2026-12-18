package com.ilmi.termon.core;

public class ThermalEngine {
    public static void apply(boolean gameMode, boolean idleMode, int temp) {
        if(gameMode) {
            if(temp < 32) {
                GovernorEngine.performance();
                GPUManager.gaming();
            }
            else if(temp > 46) {
                GovernorEngine.cool();
                GPUManager.cool();
            }
            else if(temp > 42) {
                GovernorEngine.balanced();
                GPUManager.balanced();
            }
        }
        else {
            if(idleMode) {
                GovernorEngine.cool();
                GPUManager.cool();
                NetworkManager.idle();
            }
            else {
                GovernorEngine.balanced();
                GPUManager.balanced();
            }
        }
    }

    public static void setProfile(String profile) {
        if("gaming".equals(profile) || "performance".equals(profile)) {
            GovernorEngine.performance();
            GPUManager.gaming();
        }
        else if("balanced".equals(profile)) {
            GovernorEngine.balanced();
            GPUManager.balanced();
        }
        else if("cooling".equals(profile) || "powersave".equals(profile)) {
            GovernorEngine.cool();
            GPUManager.cool();
        }
    }
}
