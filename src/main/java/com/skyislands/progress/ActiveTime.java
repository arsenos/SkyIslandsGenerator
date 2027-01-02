package com.skyislands.progress;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Draft 18 (Sam, job 83): minutes really played, for the free Founder places. Each minute is looked at on its own and counts when the player did something in it:
 * chatted, built, broke a block, opened a menu, or moved and turned. Moving without turning is a mount (or a whale, a boat, water) that carries somebody who is
 * away, so a straight line counts for nothing. Plain Java, no server classes.
 */
public final class ActiveTime {

    public static final long MINUTE_MS = 60_000;
    /** At least this far in a minute, in blocks, and this much turning, in degrees. */
    static final double MOVED = 3, TURNED = 15;
    /** More than this between two looks is a teleport, not a step. */
    static final double JUMP = 120;

    private static final class Minute {
        long began;
        boolean acted, seen;
        double x, y, z, yaw, moved, turned;
    }

    private final Map<UUID, Minute> now = new ConcurrentHashMap<>();

    /** Chat, a block, a menu: this minute counts. */
    public void acted(UUID player) {
        Minute m = now.get(player);
        if (m != null) synchronized (m) {
            m.acted = true;
        }
    }

    /** Where the player is and looks, every few seconds. True when a minute ended just now and it counts. */
    public boolean look(UUID player, long at, double x, double y, double z, double yawDegrees) {
        Minute m = now.computeIfAbsent(player, k -> new Minute());
        synchronized (m) {
            if (!m.seen || at < m.began) {
                m.began = at;
                m.acted = false;
                m.moved = m.turned = 0;
            } else {
                double step = Math.sqrt((x - m.x) * (x - m.x) + (y - m.y) * (y - m.y) + (z - m.z) * (z - m.z));
                if (step < JUMP) m.moved += step;
                double turn = Math.abs(yawDegrees - m.yaw) % 360;
                m.turned += Math.min(turn, 360 - turn);
            }
            m.seen = true;
            m.x = x;
            m.y = y;
            m.z = z;
            m.yaw = yawDegrees;
            if (at - m.began < MINUTE_MS) return false;
            boolean counts = m.acted || m.moved >= MOVED && m.turned >= TURNED;
            m.began = at;
            m.acted = false;
            m.moved = m.turned = 0;
            return counts;
        }
    }

    /** They left: the minute they were in is gone. */
    public void left(UUID player) {
        now.remove(player);
    }

    public java.util.Set<UUID> watched() {
        return java.util.Set.copyOf(now.keySet());
    }
}
