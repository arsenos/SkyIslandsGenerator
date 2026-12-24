package com.skyislands.worldgen;

import com.skyislands.grid.IslandSettings;

import javax.annotation.Nonnull;
import java.util.Arrays;

/**
 * Pull #19: where the second biome goes. Every pattern is a "how much does this spot want the second biome" number, and
 * the line between the two biomes is drawn so that exactly the asked share of the island gets it. So every pattern
 * shows, whatever the island looks like. Read-only after {@link #ready()}.
 */
final class MixV19 {

    private final CreatorTerrain t;
    private final IslandSettings.BlendPattern pattern;
    private final long seed;
    private final double share, cos, sin, turn, R;
    private double line = Double.MAX_VALUE;

    MixV19(@Nonnull CreatorTerrain t, @Nonnull IslandSettings s, long seed, double angle) {
        this.t = t;
        this.pattern = s.blendPattern();
        this.share = s.blendAmount();
        this.seed = seed;
        this.cos = Math.cos(angle);
        this.sin = Math.sin(angle);
        this.turn = angle;
        this.R = t.mainR;
    }

    /** Finds the line: the height of the {@code share} highest numbers among a grid of spots on land. */
    void ready() {
        CreatorTerrain.Ground g = new CreatorTerrain.Ground();
        double step = Math.max(1.0, R / 45.0);
        double[] all = new double[(int) Math.pow(2 * R / step + 2, 2)];
        int n = 0;
        for (double x = -R; x <= R; x += step) {
            for (double z = -R; z <= R; z += step) {
                int ix = (int) Math.round(x), iz = (int) Math.round(z);
                t.shape(ix, iz, g);
                if (g.land && n < all.length) all[n++] = wish(ix, iz, g, t.naturalTop(ix, iz, g));
            }
        }
        if (n == 0) return;
        Arrays.sort(all, 0, n);
        line = all[Math.clamp((int) Math.round(n * (1 - share)), 0, n - 1)];
    }

    boolean second(int x, int z, @Nonnull CreatorTerrain.Ground g, int top) {
        return wish(x, z, g, top) > line;
    }

    private double wish(int x, int z, CreatorTerrain.Ground g, int top) {
        double n = t.blendN.fbm(x / 30.0, z / 30.0, 2) - 0.5;   // makes every border uneven
        double dx = x - t.bodyX, dz = z - t.bodyZ;
        double wave = t.blendN.fbm(x / 85.0 + 40, z / 85.0 - 40, 2) - 0.5;
        return switch (pattern) {
            case MOUNTAIN_PEAKS -> top + n * 5;
            case LOW_GROUND -> -top + n * 5;
            case OUTER_RING -> -g.t + n * 0.24;
            case MIDDLE -> g.t + n * 0.24;
            case PATCHY_POCKETS -> t.patchN.fbm(x / 45.0, z / 45.0, 3) + n * 0.12;
            case SPLIT_HALF -> dx * cos + dz * sin + wave * R * 0.35 + n * 10;
            case STRIPES -> Math.sin((dx * cos + dz * sin + wave * 30 + n * 6) / Math.clamp(R * 0.38, 26, 110) * Math.PI * 2);
            case RINGS -> Math.sin((Math.hypot(dx, dz) + wave * 26 + n * 6) / Math.clamp(R * 0.36, 24, 100) * Math.PI * 2 + turn);
            case SPIRAL -> {
                double d = Math.hypot(dx, dz) + wave * 16 + n * 4;
                yield Math.sin(2 * Math.atan2(dz, dx) + d / Math.clamp(R * 0.75, 40, 220) * Math.PI * 2 + turn);
            }
            case WEDGES -> {
                int k = 3 + (int) ((seed >>> 7) & 1);
                yield Math.sin(k * (Math.atan2(dz, dx) + turn) + wave * 2 + n * 0.5);
            }
            // block by block: rare on one side, everywhere on the other
            case FADE -> (dx * cos + dz * sin) / R + wave * 0.4 + (Noise.random01(seed ^ 0x19E0L, x, z) - 0.5) * 1.1;
            case ROUND_SPOTS -> spots(x, z) + n * 0.25;
            case VEINS -> -Math.abs(t.warpN.fbm(x / 38.0 + 9, z / 38.0 + 77, 2) - 0.5) + n * 0.02;
            case BESIDE_WATER -> {
                double d = t.water() == null ? -1 : t.water().distance(x, z);
                yield d < 0 ? -g.t + n * 0.24 : -d + n * 9;   // no water: the coast is the closest thing to it
            }
        };
    }

    /** Round spots of different sizes: 1 in the middle of one, falling off outwards. */
    private double spots(int x, int z) {
        double cs = Math.clamp(R * 0.3, 22, 60), best = -9;
        int gx = (int) Math.floor(x / cs), gz = (int) Math.floor(z / cs);
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                long h = Noise.hash(seed ^ 0x19E1L, gx + i, gz + j);
                double px = (gx + i + 0.2 + 0.6 * (h & 0xFF) / 255.0) * cs, pz = (gz + j + 0.2 + 0.6 * ((h >>> 8) & 0xFF) / 255.0) * cs;
                double r = cs * (0.3 + 0.35 * ((h >>> 16) & 0xFF) / 255.0);
                best = Math.max(best, 1 - Math.hypot(x - px, z - pz) / r);
            }
        }
        return best;
    }
}
