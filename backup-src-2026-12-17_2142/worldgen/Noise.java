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
}
