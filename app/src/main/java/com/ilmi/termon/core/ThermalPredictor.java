package com.ilmi.termon.core;

public class ThermalPredictor {
    private static int lastTemp = -1;

    public static synchronized boolean overheating(int current) {
        if (lastTemp < 0) {
            lastTemp = current;
            return false;
        }
        int delta = current - lastTemp;
        lastTemp = current;
        return delta >= 2;
    }
}
