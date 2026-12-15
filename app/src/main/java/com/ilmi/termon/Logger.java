package com.ilmi.termon;

import java.util.ArrayList;
import java.util.List;

public class Logger {
    public static final ArrayList<String> logs = new ArrayList<>();

    public static void add(String text) {
        synchronized(logs) {
            if(logs.size() > 300) {
                logs.remove(0);
            }
            logs.add(text);
        }
    }

    public static List<String> getLogs() {
        synchronized(logs) {
            return new ArrayList<>(logs);
        }
    }

    public static void clear() {
        synchronized(logs) {
            logs.clear();
        }
    }
}
