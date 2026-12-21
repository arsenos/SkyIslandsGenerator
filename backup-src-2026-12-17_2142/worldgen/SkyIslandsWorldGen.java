package com.skyislands.worldgen;

import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.universe.world.worldgen.GeneratedBlockChunk;
import com.hypixel.hytale.server.core.universe.world.worldgen.GeneratedChunk;
import com.hypixel.hytale.server.core.universe.world.worldgen.IWorldGen;
import com.hypixel.hytale.server.core.universe.world.worldgen.WorldGenTimingsCollector;
import com.hypixel.hytale.server.core.work.WorkItem;
import com.skyislands.grid.IslandRegistry;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Objects;

/**
 * World generator for the shared sky: empty void everywhere except the Starter Lobby Island.
 * Player islands are NOT generated here; they are built live into the running world by
 * {@link com.skyislands.build.IslandBuilder}, so they can appear next to chunks that already exist.
 */
public class SkyIslandsWorldGen implements IWorldGen {

    private static final int CHUNK_SIZE = 32;
    private static final int MAX_WORLD_Y = 319;

    private final IslandRegistry registry;
    private volatile IslandShaper starterShaper;

    public SkyIslandsWorldGen(@Nonnull IslandRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.registry.ensureStarterPlot();
    }

    private IslandShaper starter() {
        IslandShaper s = starterShaper;
        if (s == null || !s.isReady()) {
            s = new IslandShaper(registry.starter());
            starterShaper = s;
        }
        return s;
    }

    @Nullable
    @Override
    public WorldGenTimingsCollector getTimings() {
        return null;
    }

    @Nonnull
    @Override
    public WorkItem<GeneratedChunk> generate(int seed, long index, int chunkX, int chunkZ) {
        GeneratedChunk chunk = new GeneratedChunk();
        GeneratedBlockChunk blocks = chunk.getBlockChunk();
        blocks.setCoordinates(index, chunkX, chunkZ);

        IslandShaper shaper = starter();
        int baseX = chunkX * CHUNK_SIZE;
        int baseZ = chunkZ * CHUNK_SIZE;
        if (baseX + CHUNK_SIZE <= shaper.minX() || baseX > shaper.maxX()
                || baseZ + CHUNK_SIZE <= shaper.minZ() || baseZ > shaper.maxZ()) {
            return WorkItem.completed(chunk);
        }

        for (int lx = 0; lx < CHUNK_SIZE; lx++) {
            for (int lz = 0; lz < CHUNK_SIZE; lz++) {
                int x = baseX + lx;
                int z = baseZ + lz;
                IslandShaper.Column col = shaper.column(x, z);
                if (col == null) {
                    continue;
                }
                int top = Math.min(MAX_WORLD_Y, col.maxY);
                for (int y = Math.max(0, col.minY); y <= top; y++) {
                    int id = shaper.blockAt(x, y, z, col);
                    if (id > 0) {
                        blocks.setBlock(lx, y, lz, id, 0, 0);
                    }
                }
            }
        }
        return WorkItem.completed(chunk);
    }

    @SuppressWarnings("deprecation")
    @Nonnull
    @Override
    public Transform[] getSpawnPoints(int seed) {
        double[] p = starter().spawnPoint();
        return new Transform[]{new Transform(p[0], p[1], p[2])};
    }
}
