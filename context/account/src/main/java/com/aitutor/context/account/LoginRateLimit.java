package com.aitutor.context.account;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

final class LoginRateLimit {
    // Bounded storage even when clients submit many different login IDs.
    private static final int MAX_KEYS = 65_536;
    private final Map<String, Integer> attempts = new HashMap<>();
    private long currentWindow;

    synchronized boolean allow(String key, int limit) {
        long window = Instant.now().getEpochSecond() / 60;
        if (currentWindow != window) {
            currentWindow = window;
            attempts.clear();
        }
        int count = attempts.getOrDefault(key, 0);
        if (count >= limit || (count == 0 && attempts.size() >= MAX_KEYS)) {
            return false;
        }
        attempts.put(key, count + 1);
        return true;
    }
}
