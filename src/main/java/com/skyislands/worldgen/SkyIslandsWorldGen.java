package com.skyislands.worldgen;

import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.universe.world.worldgen.GeneratedBlockChunk;
import com.hypixel.hytale.server.core.universe.world.worldgen.GeneratedChunk;
import com.hypixel.hytale.server.core.universe.world.worldgen.IWorldGen;
import com.hypixel.hytale.server.core.universe.world.worldgen.WorldGenTimingsCollector;
import com.hypixel.hytale.server.core.work.WorkItem;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistry;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.List;
import java.util.Objects;

/**
 * World generator for the shared sky. Every chunk that has never been generated before is drawn
 * here: void, plus any part of any registered island (starter and player islands alike). This is
 * what makes giant islands possible: their chunks are generated on demand as players get close.
 *
 * Chunks that already existed when an island was claimed (someone flew through that sky earlier)
 * won't come through here again, so {@link com.skyislands.build.IslandBuilder} places blocks into
 * just those chunks live.
 */
public class SkyIslandsWorldGen implements IWorldGen {

    private static final int CHUNK_SIZE = 32;
    private static final int MAX_WORLD_Y = 319;

    private final IslandRegistry registry;
    /** Soft white cloud bed at the bottom of the sky: landing on it does no fall damage (ProtectionSystems.SoftLanding). */
    /** Invisible floor at the bottom of the void (Sam: no visible blocks, just no fall damage). */
    public static final String[] CLOUD_BLOCKS = {"Barrier"};
    /** The old visible cloud bed, stripped by /iadmin cloudfill. */
    public static final String[] OLD_CLOUD_BLOCKS = {"Cloth_Block_Wool_White"};
    public static final int CLOUD_BASE_Y = 1;
    public static final int CLOUD_MAX_TOP_Y = 7;
    private static final Noise CLOUD_N = new Noise(0xC10D5L);
    private static volatile int cloudId = Integer.MIN_VALUE;

    private static int cloudId() {
        int id = cloudId;
        if (id == Integer.MIN_VALUE) {
            try {
                id = BlockPalette.id(CLOUD_BLOCKS);
            } catch (RuntimeException e) {
                id = -1;
            }
            cloudId = id;
        }
        return id;
    }

    /** Top Y of the cloud bed in this column: 3..7 in soft puffs. */
    public static int cloudTop(int x, int z) {
        if (CLOUD_BLOCKS[0].equals("Barrier")) return CLOUD_BASE_Y;   // one flat invisible layer
        double n = CLOUD_N.fbm(x / 23.0, z / 23.0, 3);
        double puff = CLOUD_N.fbm(x / 7.0 + 51.3, z / 7.0 - 17.9, 2);
        return CLOUD_BASE_Y + 2 + (int) Math.round(Math.clamp((n - 0.3) * 6 + (puff - 0.5) * 2, 0, CLOUD_MAX_TOP_Y - CLOUD_BASE_Y - 2));
    }

    private final String realm;

    public SkyIslandsWorldGen(@Nonnull IslandRegistry registry) {
        this(registry, "");
    }

    public SkyIslandsWorldGen(@Nonnull IslandRegistry registry, @Nonnull String realm) {
        this.realm = realm;
        this.registry = Objects.requireNonNull(registry, "registry");
        this.registry.ensureStarterPlot();
    }

    private IslandShaper starter() {
        return ShaperCache.get(registry.starter());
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

        int baseX = chunkX * CHUNK_SIZE;
        int baseZ = chunkZ * CHUNK_SIZE;
        // Sky + fog environment and a default grass colour everywhere (0 would be black grass).
        int envSky = SkyEnvironment.sky();
        int envAbyss = SkyEnvironment.abyss();
        for (int lx = 0; lx < CHUNK_SIZE; lx++) {
            for (int lz = 0; lz < CHUNK_SIZE; lz++) {
                if (envSky >= 0) blocks.setEnvironmentColumn(lx, lz, envSky);
                if (envAbyss >= 0) {
                    for (int y = 0; y < SkyEnvironment.ABYSS_Y; y++) blocks.setEnvironment(lx, y, lz, envAbyss);
                }
                blocks.setTint(lx, lz, BlockPalette.DEFAULT_TINT);
                int cid = cloudId();
                if (cid > 0) {
                    int ct = cloudTop(baseX + lx, baseZ + lz);
                    for (int y = CLOUD_BASE_Y; y <= ct; y++) blocks.setBlock(lx, y, lz, cid, 0, 0);
                }
            }
        }
        List<IslandPlot> touching = registry.plotsTouching(baseX, baseZ, baseX + CHUNK_SIZE - 1, baseZ + CHUNK_SIZE - 1);
        com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection[] fluidSections =
                new com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection[chunk.getSections().length];
        for (IslandPlot plot : touching) {
            if (!com.skyislands.grid.Realms.in(plot, realm)) continue;   // other sky world's island
            IslandShaper shaper = ShaperCache.get(plot);
            if (baseX + CHUNK_SIZE <= shaper.minX() || baseX > shaper.maxX()
                    || baseZ + CHUNK_SIZE <= shaper.minZ() || baseZ > shaper.maxZ()) {
                continue;
            }
            for (int lx = 0; lx < CHUNK_SIZE; lx++) {
                for (int lz = 0; lz < CHUNK_SIZE; lz++) {
                    int x = baseX + lx;
                    int z = baseZ + lz;
                    IslandShaper.Column col = shaper.column(x, z);
                    if (col == null) {
                        continue;
                    }
                    blocks.setTint(lx, lz, shaper.tintAt(col));
                    int top = Math.min(MAX_WORLD_Y, col.maxY);
                    for (int y = Math.max(0, col.minY); y <= top; y++) {
                        int id = shaper.blockAt(x, y, z, col);
                        if (id > 0) {
                            blocks.setBlock(lx, y, lz, id, 0, 0);
                        }
                    }
                    if (shaper.hasFluid(col)) {
                        for (int y = Math.max(0, col.minY); y <= top; y++) {
                            int f = shaper.fluidAt(x, y, z, col);
                            if (f > 0) {
                                int si = com.hypixel.hytale.math.util.ChunkUtil.indexSection(y);
                                if (fluidSections[si] == null) {
                                    fluidSections[si] = chunk.getSections()[si].ensureAndGetComponent(
                                            com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection.getComponentType());
                                }
                                fluidSections[si].setFluid(lx, y & 31, lz, f, shaper.fluidLevel(f));
                            }
                        }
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
        com.skyislands.hub.Spots.Spot lobby = com.skyislands.hub.Spots.get(com.skyislands.hub.Spots.Kind.LOBBY);   // Pull #31
        if (lobby != null) return new Transform[]{lobby.transform()};
        double[] p = starter().spawnPoint();
        return new Transform[]{new Transform(p[0], p[1], p[2])};
    }
}
