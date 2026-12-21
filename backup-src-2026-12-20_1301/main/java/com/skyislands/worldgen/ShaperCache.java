package com.skyislands.worldgen;

import com.skyislands.grid.IslandPlot;

import javax.annotation.Nonnull;
import java.util.concurrent.ConcurrentHashMap;

/** One shared IslandShaper per island, used by both the world generator and the live builder. */
public final class ShaperCache {

    private static final ConcurrentHashMap<String, IslandShaper> CACHE = new ConcurrentHashMap<>();

    private ShaperCache() {}

    @Nonnull
    public static IslandShaper get(@Nonnull IslandPlot plot) {
        IslandShaper s = CACHE.get(plot.id());
        if (s == null || !s.isReady()) {
            s = new IslandShaper(plot);
            if (s.isReady()) {
                CACHE.put(plot.id(), s);
            }
        }
        return s;
    }

    public static void forget(@Nonnull String plotId) {
        CACHE.remove(plotId);
    }
}
