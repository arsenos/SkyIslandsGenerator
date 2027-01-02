package com.skyislands.lobby;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The clock tower's hands, plain Java: how far each one is turned, and which blocks of a face were its hands that stood still. A face: its
 * middle (the purple block) and where it looks. Everything is counted from the time alone, never added up, so it can't drift.
 */
public final class ClockPlan {

    /** What the clock shows: the time of the game's day, the server's own clock, or a fast one to look at. */
    public enum Mode {
        GAME, REAL, FAST;

        public static Mode of(String typed) {
            return switch (typed == null ? "" : typed.strip().toLowerCase(Locale.ROOT)) {
                case "game", "jeu" -> GAME;
                case "real", "vraie", "reel", "réel" -> REAL;
                case "fast", "demo", "rapide" -> FAST;
                default -> null;
            };
        }
    }

    public static final int HALF_DAY = 43_200, FASTEST = 2, SLOWEST = 3600;

    /** The middle of a face, and where it looks: one of (1,0), (-1,0), (0,1), (0,-1). */
    public record Face(int x, int y, int z, int fx, int fz) {

        /** A block of the face: {@code right} and {@code up} as somebody in front of it sees them, {@code out} towards them. */
        public int[] cell(int right, int up, int out) {
            return new int[]{x + fz * right + fx * out, y + up, z - fx * right + fz * out};
        }

        /** Where a hand turns: in the middle of the face, this far in front of its middle block. */
        public double[] axis(double before) {
            return new double[]{x + 0.5 + fx * (0.5 + before), y + 0.5, z + 0.5 + fz * (0.5 + before)};
        }
    }

    private ClockPlan() {
    }

    /** The seconds since twelve on the fast clock: its long hand goes around in {@code circle} seconds. The same for every server start. */
    public static double fast(long millis, int circle) {
        double circles = millis / 1000.0 / Math.clamp(circle, FASTEST, SLOWEST);
        return circles % 12 * 3600;
    }

    /** Degrees clockwise from twelve. */
    public static double minute(double seconds) {
        return Math.floorMod((long) (seconds * 1000), 3_600_000L) / 10_000.0;
    }

    public static double hour(double seconds) {
        return Math.floorMod((long) (seconds * 1000), HALF_DAY * 1000L) / 120_000.0;
    }

    /** The turn nearest to the last one that shows the same hand: 359 to 0 is one degree further, not a full circle back. */
    public static double next(double last, double degrees) {
        double d = last + Math.IEEEremainder(degrees - last, 360);
        return Math.abs(d) > 36_000 ? degrees : d;
    }

    /** Right, up of every block that may be part of the still hands: six up, four to either side, and the two short tails. */
    public static List<int[]> hands() {
        List<int[]> out = new ArrayList<>();
        for (int k = 1; k <= 6; k++) out.add(new int[]{0, k});
        for (int k = 1; k <= 4; k++) {
            out.add(new int[]{k, 0});
            out.add(new int[]{-k, 0});
        }
        out.add(new int[]{0, -1});
        return out;
    }
}
