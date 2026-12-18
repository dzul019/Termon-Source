package com.ilmi.termon.agent;

import com.ilmi.termon.Logger;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class RateLimiter {

    private static volatile RateLimiter instance;

    private final Map<String, RateLimit> limits = new ConcurrentHashMap<>();
    private int successStreak = 0;
    private int failureStreak = 0;
    private double globalMultiplier = 1.0;
    private boolean nightMode = false;

    public static final String AI_REQUEST = "ai_request";
    public static final String PLANNING = "planning";
    public static final String SCREEN_CAPTURE = "screen_capture";
    public static final String TASK_EXECUTION = "task_execution";
    public static final String HEARTBEAT = "heartbeat";
    public static final String MEMORY_WRITE = "memory_write";
    public static final String EVENT_PUBLISH = "event_publish";

    public static class RateLimit {
        public long minInterval;
        public long cooldownDuration;
        public int maxFailures;
        public long lastRequest;
        public int consecutiveFailures;
        public long cooldownUntil;
        public int totalRequests;
        public int totalFailures;

        public RateLimit(long minInterval, long cooldownDuration, int maxFailures) {
            this.minInterval = minInterval;
            this.cooldownDuration = cooldownDuration;
            this.maxFailures = maxFailures;
            this.lastRequest = 0;
            this.consecutiveFailures = 0;
            this.cooldownUntil = 0;
            this.totalRequests = 0;
            this.totalFailures = 0;
        }
    }

    public static RateLimiter getInstance() {
        RateLimiter inst = instance;
        if (inst == null) {
            synchronized (RateLimiter.class) {
                inst = instance;
                if (inst == null) {
                    inst = new RateLimiter();
                    instance = inst;
                }
            }
        }
        return inst;
    }

    private RateLimiter() {
        limits.put(AI_REQUEST, new RateLimit(8000, 30000, 3));
        limits.put(PLANNING, new RateLimit(15000, 60000, 2));
        limits.put(SCREEN_CAPTURE, new RateLimit(3000, 10000, 0));
        limits.put(TASK_EXECUTION, new RateLimit(0, 0, 0));
        limits.put(HEARTBEAT, new RateLimit(30000, 0, 0));
        limits.put(MEMORY_WRITE, new RateLimit(1000, 0, 0));
        limits.put(EVENT_PUBLISH, new RateLimit(100, 0, 0));
    }

    public synchronized boolean canProceed(String key) {
        RateLimit limit = limits.get(key);
        if (limit == null) return true;

        long now = System.currentTimeMillis();

        if (limit.cooldownUntil > 0 && now < limit.cooldownUntil) {
            Logger.add("[RateLimiter] " + key + " in cooldown, " + (limit.cooldownUntil - now) + "ms left");
            return false;
        }

        if (limit.cooldownUntil > 0 && now >= limit.cooldownUntil) {
            limit.cooldownUntil = 0;
            limit.consecutiveFailures = 0;
            Logger.add("[RateLimiter] " + key + " cooldown expired, resuming");
        }

        long effectiveInterval = (long)(limit.minInterval * globalMultiplier);
        if (nightMode) effectiveInterval *= 3;

        if (successStreak > 5) {
            effectiveInterval = (long)(effectiveInterval * 0.8);
        }

        if (failureStreak > 3) {
            effectiveInterval *= 2;
        }

        long elapsed = now - limit.lastRequest;
        return elapsed >= effectiveInterval;
    }

    public synchronized void recordSuccess(String key) {
        RateLimit limit = limits.get(key);
        if (limit != null) {
            limit.lastRequest = System.currentTimeMillis();
            limit.totalRequests++;
            limit.consecutiveFailures = 0;
        }
        successStreak++;
        failureStreak = 0;
    }

    public synchronized void recordFailure(String key) {
        RateLimit limit = limits.get(key);
        if (limit != null) {
            limit.lastRequest = System.currentTimeMillis();
            limit.totalRequests++;
            limit.totalFailures++;
            limit.consecutiveFailures++;

            if (limit.maxFailures > 0 && limit.consecutiveFailures >= limit.maxFailures) {
                limit.cooldownUntil = System.currentTimeMillis() + limit.cooldownDuration;
                Logger.add("[RateLimiter] " + key + " entered cooldown (" + limit.cooldownDuration + "ms)");
            }
        }
        failureStreak++;
        successStreak = 0;

        if (failureStreak > 5) {
            globalMultiplier = Math.min(3.0, globalMultiplier + 0.2);
        }
    }

    public synchronized long getWaitTime(String key) {
        RateLimit limit = limits.get(key);
        if (limit == null) return 0;

        long now = System.currentTimeMillis();
        if (limit.cooldownUntil > now) {
            return limit.cooldownUntil - now;
        }

        long effectiveInterval = (long)(limit.minInterval * globalMultiplier);
        if (nightMode) effectiveInterval *= 3;
        if (successStreak > 5) effectiveInterval = (long)(effectiveInterval * 0.8);
        if (failureStreak > 3) effectiveInterval *= 2;

        long elapsed = now - limit.lastRequest;
        return Math.max(0, effectiveInterval - elapsed);
    }

    public synchronized void setNightMode(boolean enabled) {
        this.nightMode = enabled;
    }

    public synchronized void setGlobalMultiplier(double multiplier) {
        this.globalMultiplier = Math.max(0.5, Math.min(3.0, multiplier));
    }

    public synchronized void resetStreaks() {
        successStreak = 0;
        failureStreak = 0;
        globalMultiplier = 1.0;
    }

    public synchronized String getStats(String key) {
        RateLimit limit = limits.get(key);
        if (limit == null) return "unknown";
        return "requests=" + limit.totalRequests + " failures=" + limit.totalFailures +
               " streak=" + limit.consecutiveFailures + " cooldown=" + (limit.cooldownUntil > 0);
    }

    public synchronized void reset() {
        for (RateLimit limit : limits.values()) {
            limit.lastRequest = 0;
            limit.consecutiveFailures = 0;
            limit.cooldownUntil = 0;
            limit.totalRequests = 0;
            limit.totalFailures = 0;
        }
        resetStreaks();
    }
}
