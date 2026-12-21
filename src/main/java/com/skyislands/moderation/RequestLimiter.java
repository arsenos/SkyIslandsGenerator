package com.skyislands.moderation;

import javax.annotation.Nonnull;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Request spam guard (Sam, batch 10): if a player sends the SAME kind of request to the SAME person 3 times
 * within 1 minute, that sender's requests of that kind to that person are blocked from arriving for 1 minute.
 * Each kind/target pair is counted on its own, so normal play is never slowed down.
 */
public final class RequestLimiter {

    public static final int MAX_IN_WINDOW = 3;
    public static final long WINDOW_MS = 60_000;
    public static final long BLOCK_MS = 60_000;

    private static final Map<String, Deque<Long>> SENT = new ConcurrentHashMap<>();
    private static final Map<String, Long> BLOCKED_UNTIL = new ConcurrentHashMap<>();

    private RequestLimiter() {
    }

    /**
     * Records one request and says whether it may arrive. Returns 0 if allowed, else the milliseconds the
     * sender must still wait (the request must then be dropped without telling the target).
     */
    public static synchronized long check(@Nonnull String sender, @Nonnull String target, @Nonnull String kind) {
        String key = sender + "|" + target + "|" + kind;
        long now = System.currentTimeMillis();
        Long until = BLOCKED_UNTIL.get(key);
        if (until != null) {
            if (now < until) return until - now;
            BLOCKED_UNTIL.remove(key);
        }
        Deque<Long> q = SENT.computeIfAbsent(key, k -> new ArrayDeque<>());
        while (!q.isEmpty() && now - q.peekFirst() > WINDOW_MS) q.pollFirst();
        q.addLast(now);
        if (q.size() > MAX_IN_WINDOW) {
            q.clear();
            BLOCKED_UNTIL.put(key, now + BLOCK_MS);
            return BLOCK_MS;
        }
        if (SENT.size() > 5000) SENT.entrySet().removeIf(e -> e.getValue().isEmpty());
        return 0;
    }

    /** "N second(s)". */
    @Nonnull
    public static String seconds(long ms) {
        long s = Math.max(1, (ms + 999) / 1000);
        return s + " second" + (s == 1 ? "" : "s");
    }
}
