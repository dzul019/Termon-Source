package com.ilmi.termon;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class Logger {
    public static final ArrayList<String> logs = new ArrayList<>();
    private static final SimpleDateFormat TIME_FMT = new SimpleDateFormat("HH:mm:ss", Locale.US);

    public static void add(String text) {
        if (text == null) return;
        synchronized (logs) {
            if (logs.size() >= 300) {
                logs.remove(0);
            }
            String entry = hasLeadingTimestamp(text)
                ? text
                : (TIME_FMT.format(new Date()) + " " + text);
            logs.add(entry);
        }
    }

    private static boolean hasLeadingTimestamp(String text) {
        if (text.length() < 9 || text.charAt(2) != ':' || text.charAt(5) != ':' || text.charAt(8) != ' ') {
            return false;
        }
        return Character.isDigit(text.charAt(0))
            && Character.isDigit(text.charAt(1))
            && Character.isDigit(text.charAt(3))
            && Character.isDigit(text.charAt(4))
            && Character.isDigit(text.charAt(6))
            && Character.isDigit(text.charAt(7));
    }

    public static List<String> getLogs() {
        synchronized (logs) {
            return new ArrayList<>(logs);
        }
    }

    public static void clear() {
        synchronized (logs) {
            logs.clear();
        }
    }
}
