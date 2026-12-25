package com.skyislands.ride;

/**
 * Pull #30: the maths of hopping on a flying platform with the Use key (see {@link HopOn}), in plain Java so it's tested outside the game: does a
 * player look at a platform, is something in the way, and where does each rider sit.
 */
final class Hop {

    /** Places to sit on one platform. */
    static final int SEATS = 16;
    /** The platform's edge reaches this far below and above the floor players sit on (beams below, rails and rims above), in blocks. */
    private static final double BELOW = 0.8, ABOVE = 1.2;
    /** How far next to the platform still counts, close by and for every block of distance: a far platform is small on the screen. */
    private static final double NEAR_MISS = 0.35, FAR_MISS = 0.03;

    private Hop() {
    }

    /**
     * How far along the look (from the eyes, in a direction of length 1) the platform is, or -1 when the player looks past it. The platform is a
     * square of 2 x {@code half} blocks around (cx, cz), its floor at {@code top}, turned by {@code yaw} around its middle.
     */
    static double hit(double ex, double ey, double ez, double dx, double dy, double dz,
                      double cx, double top, double cz, double yaw, double half) {
        // the look, seen from the platform: its middle is 0, 0, 0 and its sides run along x and z
        double rx = ex - cx, ry = ey - top, rz = ez - cz;
        double cos = Math.cos(-yaw), sin = Math.sin(-yaw);
        double[] from = {rx * cos + rz * sin, ry, -rx * sin + rz * cos}, dir = {dx * cos + dz * sin, dy, -dx * sin + dz * cos};
        double miss = NEAR_MISS + FAR_MISS * Math.sqrt(rx * rx + ry * ry + rz * rz);
        double[] low = {-half - miss, -BELOW - miss, -half - miss}, high = {half + miss, ABOVE + miss, half + miss};
        double in = 0, out = Double.MAX_VALUE;
        for (int i = 0; i < 3; i++) {
            if (Math.abs(dir[i]) < 1e-9) {
                if (from[i] < low[i] || from[i] > high[i]) return -1;
                continue;
            }
            double a = (low[i] - from[i]) / dir[i], b = (high[i] - from[i]) / dir[i];
            in = Math.max(in, Math.min(a, b));
            out = Math.min(out, Math.max(a, b));
        }
        if (in > out) return -1;
        // standing on it, only a look down at the floor means the platform. With the head right under it, only a look up.
        boolean between = Math.abs(from[0]) <= high[0] && Math.abs(from[2]) <= high[2];
        if (between && from[1] > 0 && from[1] < 3 && dy > -0.3) return -1;
        return in == 0 && from[1] <= 0 && dy < 0.3 ? -1 : in;
    }

    /** Is a block in the way? */
    interface Blocked {
        boolean at(int x, int y, int z);
    }

    /** True when no block between the eyes and this distance is in the way. The block the eyes are in doesn't count. */
    static boolean clear(double ex, double ey, double ez, double dx, double dy, double dz, double distance, Blocked blocked) {
        int x = (int) Math.floor(ex), y = (int) Math.floor(ey), z = (int) Math.floor(ez);
        int sx = dx > 0 ? 1 : -1, sy = dy > 0 ? 1 : -1, sz = dz > 0 ? 1 : -1;
        double tx = next(ex, dx), ty = next(ey, dy), tz = next(ez, dz);
        double wx = Math.abs(1 / dx), wy = Math.abs(1 / dy), wz = Math.abs(1 / dz);   // endless for a direction of 0
        while (true) {
            double at;
            if (tx <= ty && tx <= tz) {
                at = tx;
                x += sx;
                tx += wx;
            } else if (ty <= tz) {
                at = ty;
                y += sy;
                ty += wy;
            } else {
                at = tz;
                z += sz;
                tz += wz;
            }
            if (!(at < distance)) return true;
            if (blocked.at(x, y, z)) return false;
        }
    }

    /** How far along the look the first side of a block is crossed. */
    private static double next(double at, double d) {
        if (d == 0) return Double.POSITIVE_INFINITY;
        double in = at - Math.floor(at);
        return d > 0 ? (1 - in) / d : in / -d;
    }

    /** Where rider {@code seat} (1 to {@link #SEATS}) sits: x and z from the platform's middle. The first one in the middle, the others around. */
    static float[] seat(int seat, double half) {
        double step = Math.max(0.2, Math.min(1.3, (half - 0.5) / 2));
        int[] s = SPOTS[Math.max(1, Math.min(SEATS, seat)) - 1];
        return new float[]{(float) (s[0] * step), (float) (s[1] * step)};
    }

    /** The nearest 16 places of a 5 by 5 square, the middle first. */
    private static final int[][] SPOTS = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, -1}, {1, -1}, {-1, 1},
            {2, 0}, {-2, 0}, {0, 2}, {0, -2}, {2, 1}, {-2, -1}, {2, -1}};
}
