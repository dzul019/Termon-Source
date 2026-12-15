package com.ilmi.termon.core;

public class CoreController {
    public static void idle() {
        GovernorEngine.cool();
    }

    public static void gaming() {
        GovernorEngine.gaming();
    }
}
