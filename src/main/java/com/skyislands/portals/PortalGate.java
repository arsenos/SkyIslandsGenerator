package com.skyislands.portals;

import javax.annotation.Nonnull;
import java.util.List;

/**
 * How the World portal opens and closes (Pull #60, from Sam's pictures): seven isles guard the swirl, spin clockwise three times in four seconds and move outward, burst,
 * and land one a second, each with its building. Plain Java, in the plan's blocks (x to the right, y up, z to the player) and in seconds since the spin began.
 */
public final class PortalGate {

    /** In the order they land, and as they pulse while the gate is closed. */
    static final List<String> ISLES = List.of("purple", "white", "pink", "teal", "orange", "green", "gold");
    /** Where the top of each isle is. */
    private static final double[][] OPEN = {
            {-14.0, -5.0, 10.0},
            {14.0, -5.0, 10.0},
            {-20.5, 7.5, 9.5},
            {20.5, 7.5, 9.5},
            {-15.5, 21.0, 9.5},
            {15.5, 21.0, 9.5},
            {0.0, 28.0, 8.5}};
    private static final double[][] CLOSED = {
            {-5.0, -4.5, 5.5},
            {5.0, -4.5, 5.5},
            {-5.5, 4.25, 6.25},
            {5.5, 4.25, 6.25},
            {-4.75, 9.5, 6.0},
            {4.75, 9.5, 6.0},
            {0.0, 15.25, 5.5}};
    /** Places on the ring while it spins, in sevenths of a circle clockwise from the top. */
    private static final int[] PLACE = {4, 3, 5, 2, 6, 1, 0};
    /** The middle of the swirl, and of the ring. */
    static final double MIDDLE_X = 0.125, MIDDLE_Y = 9.1;
    /** An isle's middle is this far under its top. */
    private static final double BODY = 3.5;
    private static final double RING_IN = 8, RING_OUT = 11.5, RING_Z = 8;
    /** The spin, the burst at its end, the first landing, and when all stands. */
    static final double SPIN = 4, LAND = 5, DONE = 12.5;
    static final double CLOSING = 3.2;
    /** A building's pieces come down from this high, each in this long. */
    private static final double HIGH = 7, FALL = 0.3;

    private PortalGate() {
    }

    /** Who comes back from the survival world stands this far in front of the swirl. */
    static final double BACK_Z = 12;
    private static final double SWIRL_Z = -0.25, SWIRL_R = 7.8, BODY_UP = 0.9;

    /** Did somebody go into the swirl? {@code was} (may be null) and {@code is}: to the right, feet above the walkway, in front of the swirl. */
    static boolean through(double[] was, double[] is) {
        if (Math.abs(is[2] - SWIRL_Z) < 0.9 && round(is[0], is[1])) return true;
        if (was == null || (was[2] - SWIRL_Z) * (is[2] - SWIRL_Z) >= 0 || Math.abs(was[2] - is[2]) > 40) return false;   // further is a teleport
        double u = (was[2] - SWIRL_Z) / (was[2] - is[2]);
        return round(was[0] + (is[0] - was[0]) * u, was[1] + (is[1] - was[1]) * u);
    }

    private static boolean round(double x, double feet) {
        return Math.hypot(x - MIDDLE_X, feet + 1 + BODY_UP - MIDDLE_Y) < SWIRL_R;
    }

    private static double smooth(double u) {
        double x = Math.clamp(u, 0, 1);
        return x * x * (3 - 2 * x);
    }

    /** Full circles done: the first after 2 seconds, the second after 3.33, the third after 4, as it sounds. */
    static double turns(double t) {
        double[][] k = {{0, 0, 0}, {2, 1, 0.62}, {2 + 4 / 3.0, 2, 1.05}, {4, 3, 1.9}};
        if (t <= 0) return 0;
        for (int i = 1; i < k.length; i++) {
            if (t > k[i][0]) continue;
            double h = k[i][0] - k[i - 1][0], q = (t - k[i - 1][0]) / h, q2 = q * q, q3 = q2 * q;
            return (2 * q3 - 3 * q2 + 1) * k[i - 1][1] + (q3 - 2 * q2 + q) * h * k[i - 1][2] + (3 * q2 - 2 * q3) * k[i][1] + (q3 - q2) * h * k[i][2];
        }
        return 3;
    }

    private static double[] ring(int isle, double turns, double radius) {
        double a = Math.PI / 2 - 2 * Math.PI * (PLACE[isle] / 7.0 + turns);
        return new double[]{MIDDLE_X + radius * Math.cos(a), MIDDLE_Y + radius * Math.sin(a) + BODY, RING_Z};
    }

    private static double[] between(double[] a, double[] b, double u) {
        return new double[]{a[0] + (b[0] - a[0]) * u, a[1] + (b[1] - a[1]) * u, a[2] + (b[2] - a[2]) * u};
    }

    @Nonnull
    static double[] open(int isle) {
        return OPEN[isle].clone();
    }

    /** Closed. {@code lock}: seconds since the first lock opened (four, half a second apart), or below 0. Each one shakes the isles. */
    @Nonnull
    static double[] closed(int isle, double lock) {
        double[] p = CLOSED[isle].clone();
        if (lock < 0 || lock > 2.5) return p;
        double since = lock % 0.5, strength = lock < 2 ? 0.16 + 0.05 * Math.floor(lock / 0.5) : 0;
        double push = strength * Math.exp(-since / 0.12) * Math.cos(since * 30);
        p[0] += push * Math.signum(p[0]);
        p[1] += push * (isle == 6 ? 1 : 0.4);
        return p;
    }

    /** While it opens. */
    @Nonnull
    static double[] opening(int isle, double t) {
        if (t < SPIN) return between(CLOSED[isle], ring(isle, turns(t), RING_IN + (RING_OUT - RING_IN) * smooth(t / SPIN)), smooth(t / 0.9));
        double[] home = OPEN[isle], above = above(isle);
        double land = landing(isle);
        if (t < land - 0.3) {
            double u = Math.clamp((t - SPIN) / 0.8, 0, 1);
            return between(ring(isle, 3, RING_OUT), above, 1 - Math.pow(1 - u, 3));
        }
        if (t < land) {
            double u = (t - land + 0.3) / 0.3;
            return between(above, home, u * u);
        }
        double after = t - land;
        double[] p = home.clone();
        if (after < 0.5) p[1] -= 0.35 * Math.exp(-after / 0.12) * Math.sin(after * 20);
        return p;
    }

    /** The burst throws an isle past its place and above it: from there it drops. */
    private static double[] above(int isle) {
        double[] p = OPEN[isle].clone();
        double x = p[0] - MIDDLE_X, y = p[1] - BODY - MIDDLE_Y, far = Math.hypot(x, y);
        p[0] += 2.5 * x / far;
        p[1] += 3.5;
        return p;
    }

    /** When nobody is near any more: once around, the other way, and shut. */
    @Nonnull
    static double[] closing(int isle, double t) {
        double u = smooth(t / CLOSING);
        double[] ring = ring(isle, -u, RING_OUT + (RING_IN - RING_OUT) * u);
        return t < CLOSING / 2 ? between(OPEN[isle], ring, smooth(t / 1.2)) : between(ring, CLOSED[isle], smooth((t - CLOSING + 1.2) / 1.2));
    }

    static double landing(int isle) {
        return LAND + isle;
    }

    /** When piece {@code i} of a building's {@code n} pieces (the lowest first) starts to come down. */
    static double starts(int isle, int i, int n) {
        return landing(isle) + 0.05 + 0.4 * i / n;
    }

    /** How high above its place a piece of a building is. */
    static double height(double sinceStart) {
        double u = Math.clamp(sinceStart / FALL, 0, 1);
        return HIGH * (1 - u * u);
    }

    /** A goblin that saw somebody: two hops in a second. */
    static double hop(double since) {
        return since <= 0 || since >= 0.9 ? 0 : 0.55 * Math.abs(Math.sin(since / 0.45 * Math.PI)) * (since < 0.45 ? 1 : 0.6);
    }
}
