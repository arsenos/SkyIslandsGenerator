package com.skyislands.ambient;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.Direction;
import com.hypixel.hytale.protocol.Position;
import com.hypixel.hytale.protocol.packets.world.SpawnParticleSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.skyislands.IslandService;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Fireflies at night, down on the islands: every 2 s, for each player in a sky world, a few spots
 * on grass / flowers / ferns within ~24 blocks get a short-lived firefly swarm 0.3-2.4 blocks above
 * the plants. Columns with no plant-covered ground near the player's height (open sky, bare rock,
 * water) get nothing, so fireflies never float in the void.
 */
public final class FireflyService {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    /** Our own small-area system (resources/Server/Particles/SkyIslands); the weather one spreads over 60 blocks. */
    private static final String SYSTEM = "SkyIslands_Fireflies";
    private static final String FALLBACK_SYSTEM = "Kweebec_Lantern";
    private static final int RADIUS = 24;
    private static final int TRIES_PER_PLAYER = 10;
    private static final int SPOTS_PER_PLAYER = 3;
    private static final double VIEW_DIST = 40;
    private static final float DURATION = 2.5f;

    private static ScheduledExecutorService ticker;
    /** Block id -> plant-like (true) or not, cached. */
    private static final ConcurrentHashMap<Integer, Boolean> PLANT = new ConcurrentHashMap<>();
    private static volatile boolean warned;

    private FireflyService() {}

    public static synchronized void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService service) {
        if (ticker != null) return;
        ticker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Fireflies");
            t.setDaemon(true);
            return t;
        });
        ticker.scheduleWithFixedDelay(FireflyService::tick, 10, 2, TimeUnit.SECONDS);
    }

    public static synchronized void shutdown() {
        if (ticker != null) {
            ticker.shutdownNow();
            ticker = null;
        }
    }

    private static void tick() {
        try {
            for (World world : Universe.get().getWorlds().values()) {
                if (!IslandService.isSkyWorld(world) || world.getPlayerCount() == 0) continue;
                world.execute(() -> {
                    try {
                        if (isNight(world)) spawnAround(world);
                    } catch (RuntimeException e) {
                        warnOnce(e);
                    }
                });
            }
        } catch (RuntimeException e) {
            warnOnce(e);
        }
    }

    private static void warnOnce(RuntimeException e) {
        if (warned) return;
        warned = true;
        LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Firefly tick failed (further errors hidden)");
    }

    /** World thread. Night = 20:00 to 05:00 game time. */
    private static boolean isNight(World world) {
        WorldTimeResource time = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType());
        if (time == null) return false;
        int h = time.getCurrentHour();
        return h >= 20 || h < 5;
    }

    /** World thread. */
    private static void spawnAround(World world) {
        String system = ParticleSystem.getAssetMap().getAsset(SYSTEM) != null ? SYSTEM : FALLBACK_SYSTEM;
        ChunkStore cs = world.getChunkStore();
        List<PlayerRef> players = new ArrayList<>(world.getPlayerRefs());
        List<double[]> positions = new ArrayList<>(players.size());
        for (PlayerRef pr : players) {
            try {
                Vector3d p = pr.getTransform().getPosition();
                positions.add(new double[]{p.x, p.y, p.z});
            } catch (RuntimeException e) {
                positions.add(null);
            }
        }
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (double[] pos : positions) {
            if (pos == null) continue;
            int placed = 0;
            for (int t = 0; t < TRIES_PER_PLAYER && placed < SPOTS_PER_PLAYER; t++) {
                double a = rnd.nextDouble() * Math.PI * 2, d = 4 + rnd.nextDouble() * (RADIUS - 4);
                int x = (int) Math.floor(pos[0] + Math.cos(a) * d), z = (int) Math.floor(pos[2] + Math.sin(a) * d);
                int y = plantTop(cs, x, (int) Math.floor(pos[1]), z);
                if (y == Integer.MIN_VALUE) continue;
                send(system, x + 0.5, y, z + 0.5, players, positions);
                placed++;
            }
        }
    }

    /**
     * Scans down from a bit above the player for the first solid-or-plant block. Returns the y just
     * above it if that block is a plant (or grass soil), else MIN_VALUE.
     */
    private static int plantTop(ChunkStore cs, int x, int py, int z) {
        for (int y = py + 10; y >= py - 14; y--) {
            int id = blockAt(cs, x, y, z);
            if (id < 0) return Integer.MIN_VALUE;     // not loaded
            if (id == 0) continue;
            int r = classify(id);
            if (r == 2) continue;                      // leaves: look under the canopy
            return r == 1 ? y + (isSoil(id) ? 1 : 0) : Integer.MIN_VALUE;
        }
        return Integer.MIN_VALUE;
    }

    /** 1 = plant / grass, 2 = leaves (skip through), 0 = anything else. */
    private static int classify(int id) {
        Boolean cached = PLANT.get(id);
        if (cached != null) return cached ? 1 : (LEAVES.contains(id) ? 2 : 0);
        String n = name(id);
        boolean plant = n.startsWith("Plant_Grass") || n.startsWith("Plant_Flower") || n.startsWith("Plant_Fern")
                || n.startsWith("Plant_Bush") || n.startsWith("Soil_Grass");
        boolean leaves = n.startsWith("Plant_Leaves");
        if (n.startsWith("Soil_Grass")) SOIL.add(id);
        if (leaves) LEAVES.add(id);
        PLANT.put(id, plant);
        return plant ? 1 : leaves ? 2 : 0;
    }

    private static final java.util.Set<Integer> SOIL = ConcurrentHashMap.newKeySet();
    private static final java.util.Set<Integer> LEAVES = ConcurrentHashMap.newKeySet();

    private static boolean isSoil(int id) { return SOIL.contains(id); }

    private static String name(int id) {
        try {
            var map = BlockType.getAssetMap();
            BlockType bt = map == null ? null : map.getAsset(id);
            String n = bt == null ? null : bt.getId();
            return n == null ? "" : n;
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static int blockAt(ChunkStore cs, int x, int y, int z) {
        Ref<ChunkStore> ref = cs.getChunkSectionReferenceAtBlock(x, y, z);
        if (ref == null || !ref.isValid()) return -1;
        BlockSection s = cs.getStore().getComponent(ref, BlockSection.getComponentType());
        return s == null ? -1 : s.get(x, y, z);
    }

    private static void send(String system, double x, double y, double z, List<PlayerRef> players, List<double[]> positions) {
        SpawnParticleSystem pkt = new SpawnParticleSystem(system, null, new Position(x, y, z),
                new Direction(0f, 0f, 0f), 1f, null, DURATION);
        for (int i = 0; i < players.size(); i++) {
            double[] p = positions.get(i);
            if (p == null) continue;
            double dx = p[0] - x, dy = p[1] - y, dz = p[2] - z;
            if (dx * dx + dy * dy + dz * dz > VIEW_DIST * VIEW_DIST) continue;
            try {
                players.get(i).getPacketHandler().writeNoCache(pkt);
            } catch (RuntimeException ignored) {
                // player left mid-tick
            }
        }
    }
}
