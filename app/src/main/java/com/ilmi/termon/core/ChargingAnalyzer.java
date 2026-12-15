package com.ilmi.termon.core;

import java.io.BufferedReader;
import java.io.FileReader;

public class ChargingAnalyzer {
    public static int currentNow() {
        try (BufferedReader br =
                new BufferedReader(
                    new FileReader(
                        "/sys/class/power_supply/battery/current_now"
                    )
                )) {
            return Integer.parseInt(
                br.readLine()
            );
        }
        catch(Exception e) {
            return 0;
        }
    }

    public static int voltageNow() {
        try (BufferedReader br =
                new BufferedReader(
                    new FileReader(
                        "/sys/class/power_supply/battery/voltage_now"
                    )
                )) {
            return Integer.parseInt(
                br.readLine()
            );
        }
        catch(Exception e) {
            return 0;
        }
    }
}
