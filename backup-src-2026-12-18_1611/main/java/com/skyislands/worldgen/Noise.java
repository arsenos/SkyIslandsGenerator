package com.skyislands.worldgen;

/** Small, dependency-free value noise. Deterministic for a given seed. */
final class Noise {

    private final long seed;

    Noise(long seed) {
        this.seed = seed;
    }

    static long hash(long seed, long x, long z) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL);
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        h *= 0xC4CEB9FE1A85EC53L;
        h ^= h >>> 33;
        return h;
    }

    /** Uniform value in [0, 1) for an integer lattice point. */
    static double random01(long seed, long x, long z) {
        return (hash(seed, x, z) >>> 11) * 0x1.0p-53;
    }

    /** Smooth value noise in [0, 1]. */
    double value(double x, double z) {
        long x0 = (long) Math.floor(x);
        long z0 = (long) Math.floor(z);
        double fx = x - x0;
        double fz = z - z0;
        double sx = fx * fx * (3 - 2 * fx);
        double sz = fz * fz * (3 - 2 * fz);
        double a = random01(seed, x0, z0);
        double b = random01(seed, x0 + 1, z0);
        double c = random01(seed, x0, z0 + 1);
        double d = random01(seed, x0 + 1, z0 + 1);
        double top = a + (b - a) * sx;
        double bottom = c + (d - c) * sx;
        return top + (bottom - top) * sz;
    }

    /** Fractal noise (several octaves) in roughly [0, 1]. */
    double fbm(double x, double z, int octaves) {
        double sum = 0;
        double amp = 0.5;
        double norm = 0;
        double freq = 1;
        for (int i = 0; i < octaves; i++) {
            sum += value(x * freq + i * 17.31, z * freq - i * 9.77) * amp;
            norm += amp;
            amp *= 0.5;
            freq *= 2;
        }
        return sum / norm;
    }

    static long hash3(long seed, long x, long y, long z) {
        return hash(seed ^ (y * 0xD6E8FEB86659FD93L), x, z);
    }

    /** Uniform value in [0, 1) for an integer 3D lattice point. */
    static double random01(long seed, long x, long y, long z) {
        return (hash3(seed, x, y, z) >>> 11) * 0x1.0p-53;
    }

    /** Smooth 3D value noise in [0, 1]. */
    double value3(double x, double y, double z) {
        long x0 = (long) Math.floor(x);
        long y0 = (long) Math.floor(y);
        long z0 = (long) Math.floor(z);
        double fx = x - x0, fy = y - y0, fz = z - z0;
        double sx = fx * fx * (3 - 2 * fx);
        double sy = fy * fy * (3 - 2 * fy);
        double sz = fz * fz * (3 - 2 * fz);
        double c000 = random01(seed, x0, y0, z0), c100 = random01(seed, x0 + 1, y0, z0);
        double c010 = random01(seed, x0, y0 + 1, z0), c110 = random01(seed, x0 + 1, y0 + 1, z0);
        double c001 = random01(seed, x0, y0, z0 + 1), c101 = random01(seed, x0 + 1, y0, z0 + 1);
        double c011 = random01(seed, x0, y0 + 1, z0 + 1), c111 = random01(seed, x0 + 1, y0 + 1, z0 + 1);
        double x00 = c000 + (c100 - c000) * sx, x10 = c010 + (c110 - c010) * sx;
        double x01 = c001 + (c101 - c001) * sx, x11 = c011 + (c111 - c011) * sx;
        double y0v = x00 + (x10 - x00) * sy, y1v = x01 + (x11 - x01) * sy;
        return y0v + (y1v - y0v) * sz;
    }

    /** Fractal 3D noise in roughly [0, 1]. */
    double fbm3(double x, double y, double z, int octaves) {
        double sum = 0, amp = 0.5, norm = 0, freq = 1;
        for (int i = 0; i < octaves; i++) {
            sum += value3(x * freq + i * 17.31, y * freq + i * 5.13, z * freq - i * 9.77) * amp;
            norm += amp;
            amp *= 0.5;
            freq *= 2;
        }
        return sum / norm;
    }
}
