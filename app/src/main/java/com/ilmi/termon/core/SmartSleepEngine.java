package com.ilmi.termon.core;

public class SmartSleepEngine {
    public static void activate() {
        GovernorEngine.cool();
        GPUManager.cool();
        CoreController.idle();
        NetworkManager.idle();
    }
}
