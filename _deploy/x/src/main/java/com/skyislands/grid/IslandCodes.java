package com.skyislands.grid;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Locale;

/**
 * Short shareable island codes. A code names an existing island; typing it into the creator copies
 * that island's settings and seed, so the new island comes out identical (terrain is location-independent).
 */
public final class IslandCodes {
    private static final long SPACE = 36L * 36 * 36 * 36 * 36 * 36; // 6 base-36 characters

    private IslandCodes() {
    }

    @Nonnull
    public static String of(long seed) {
        long h = seed * 0x9E3779B97F4A7C15L;
        h ^= h >>> 31;
        String s = Long.toString(Math.floorMod(h, SPACE), 36).toUpperCase(Locale.ROOT);
        return "0".repeat(6 - s.length()) + s;
    }

    @Nonnull
    public static String of(@Nonnull IslandPlot plot) {
        return of(plot.seed());
    }

    /** The island with this code (any owner), or null. Accepts lower case, spaces and a leading '#'. */
    @Nullable
    public static IslandPlot find(@Nonnull IslandRegistry registry, @Nullable String code) {
        if (code == null) return null;
        String c = code.trim().replace("#", "").replace(" ", "").toUpperCase(Locale.ROOT);
        if (c.length() != 6) return null;
        for (IslandPlot p : registry.allPlots()) {
            if (!p.isStarter() && of(p).equals(c)) return p;
        }
        return null;
    }
}
