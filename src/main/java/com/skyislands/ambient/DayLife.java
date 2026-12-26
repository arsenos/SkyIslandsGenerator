package com.skyislands.ambient;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.Direction;
import com.hypixel.hytale.protocol.Position;
import com.hypixel.hytale.protocol.packets.world.SpawnParticleSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.skyislands.IslandService;
import com.skyislands.social.SocialConfig;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Pull #39: by day, leaves fall from the trees and butterflies fly over the flowers, close to each player. It has two limits: at most
 * {@link #SPOTS} spots a round for one player, and at most {@link #BUDGET_NANOS} of a tick for everybody together: who doesn't fit in this
 * round comes first in the next. {@code leavesAndButterflies} in social.json switches it off. {@code /iadmin ambienttest} measures it.
 */
public final class DayLife {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final String LEAVES = "Leaves_Oak_Wind", BUTTERFLIES = "Butterflies_GS";
    private static final int EVERY_SECONDS = 4, TRIES = 8, SPOTS = 2, RADIUS = 22;
    static final long BUDGET_NANOS = 1_500_000;   // 1.5 of the 33 to 50 ms of a tick
    private static final double SEEN_FROM = 40;
    private static final float LASTS = 5f;

    private enum Kind {OTHER, THROUGH, LEAF, FLOWER}

    private static final Map<Integer, Kind> KINDS = new ConcurrentHashMap<>();
    /** Where the next round starts in each world's list of players. */
    private static final Map<String, Integer> NEXT = new ConcurrentHashMap<>();
    private static ScheduledExecutorService ticker;
    private static volatile boolean warned;

    private DayLife() {
    }

    public static synchronized void install() {
        if (ticker != null) return;
        ticker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-DayLife");
            t.setDaemon(true);
            return t;
        });
        ticker.scheduleWithFixedDelay(DayLife::tick, 12, EVERY_SECONDS, TimeUnit.SECONDS);
    }

    public static synchronized void stop() {
        if (ticker != null) ticker.shutdownNow();
        ticker = null;
    }

    private static void tick() {
        try {
            if (!SocialConfig.get().leavesAndButterflies) return;
            for (World world : Universe.get().getWorlds().values()) {
                if (!IslandService.isSkyWorld(world) || world.getPlayerCount() == 0) continue;
                world.execute(() -> {
                    try {
                        if (isDay(world)) round(world);
                    } catch (RuntimeException | LinkageError e) {
                        warn(e);
                    }
                });
            }
        } catch (RuntimeException | LinkageError e) {
            warn(e);
        }
    }

    private static void warn(Throwable e) {
        if (warned) return;
        warned = true;
        LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Leaves and butterflies failed (further errors hidden)");
    }

    private static boolean isDay(World world) {
        WorldTimeResource time = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType());
        return time != null && time.getCurrentHour() >= 6 && time.getCurrentHour() < 19;
    }

    private record Watcher(PlayerRef player, double x, double y, double z) {
    }

    /** World thread. */
    private static void round(World world) {
        List<Watcher> all = new ArrayList<>();
        for (PlayerRef p : world.getPlayerRefs()) {
            Vector3d at = p.getTransform().getPosition();
            all.add(new Watcher(p, at.x, at.y, at.z));
        }
        if (all.isEmpty()) return;
        long end = System.nanoTime() + BUDGET_NANOS;
        int first = NEXT.getOrDefault(world.getName(), 0) % all.size(), done = 0;
        while (done < all.size() && System.nanoTime() < end) {
            Watcher w = all.get((first + done++) % all.size());
            for (Spot s : around(world.getChunkStore(), w.x, w.y, w.z)) send(s, all);
        }
        NEXT.put(world.getName(), first + done);
    }

    private record Spot(String system, double x, double y, double z) {
    }

    private static List<Spot> around(ChunkStore blocks, double px, double py, double pz) {
        List<Spot> out = new ArrayList<>(SPOTS);
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (int i = 0; i < TRIES && out.size() < SPOTS; i++) {
            double a = rnd.nextDouble() * Math.PI * 2, d = 3 + rnd.nextDouble() * (RADIUS - 3);
            int x = (int) Math.floor(px + Math.cos(a) * d), z = (int) Math.floor(pz + Math.sin(a) * d);
            Spot s = look(blocks, x, (int) Math.floor(py), z);
            if (s != null) out.add(s);
        }
        return out;
    }

    /** Down from above the player's head: the first block that isn't air says what flies here. */
    private static Spot look(ChunkStore blocks, int x, int py, int z) {
        BlockSection section = null;
        int row = Integer.MIN_VALUE;
        for (int y = Math.min(319, py + 14); y >= Math.max(0, py - 12); y--) {
            if (y >> 5 != row) {
                row = y >> 5;
                Ref<ChunkStore> ref = blocks.getChunkSectionReferenceAtBlock(x, y, z);
                section = ref == null || !ref.isValid() ? null : blocks.getStore().getComponent(ref, BlockSection.getComponentType());
                if (section == null) return null;   // not loaded
            }
            int id = section.get(x, y, z);
            if (id == 0) continue;
            switch (KINDS.computeIfAbsent(id, DayLife::kind)) {
                case THROUGH -> {
                }
                case LEAF -> {
                    return new Spot(LEAVES, x + 0.5, y, z + 0.5);
                }
                case FLOWER -> {
                    return new Spot(BUTTERFLIES, x + 0.5, y + 1.2, z + 0.5);
                }
                default -> {
                    return null;
                }
            }
        }
        return null;
    }

    private static Kind kind(int id) {
        BlockType t = BlockType.getAssetMap().getAsset(id);
        String n = t == null ? null : t.getId();
        return n == null ? Kind.OTHER : n.startsWith("Plant_Leaves") ? Kind.LEAF : n.startsWith("Plant_Flower") ? Kind.FLOWER
                : n.startsWith("Plant_Grass") || n.startsWith("Plant_Fern") ? Kind.THROUGH : Kind.OTHER;
    }

    private static void send(Spot s, List<Watcher> all) {
        if (ParticleSystem.getAssetMap().getAsset(s.system) == null) return;
        SpawnParticleSystem packet = new SpawnParticleSystem(s.system, null, new Position(s.x, s.y, s.z), new Direction(0f, 0f, 0f), 1f, null, LASTS);
        for (Watcher w : all) {
            double dx = w.x - s.x, dy = w.y - s.y, dz = w.z - s.z;
            if (dx * dx + dy * dy + dz * dz > SEEN_FROM * SEEN_FROM) continue;
            try {
                w.player.getPacketHandler().writeNoCache(packet);
            } catch (RuntimeException ignored) {
                // left in this very tick
            }
        }
    }

    /** World thread: how long a round takes for this many pretend players standing around (x, y, z). Sends nothing. */
    @Nonnull
    public static String measure(@Nonnull World world, int players, double x, double y, double z) {
        int rounds = 50, spots = 0;
        long worst = 0, all = 0;
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (int r = 0; r < rounds; r++) {
            long t = System.nanoTime();
            for (int i = 0; i < players; i++) spots += around(world.getChunkStore(), x + rnd.nextInt(-20, 21), y, z + rnd.nextInt(-20, 21)).size();
            t = System.nanoTime() - t;
            if (r == 0) continue;   // the first one also learns the blocks' names
            all += t;
            worst = Math.max(worst, t);
        }
        return String.format(java.util.Locale.ROOT, "Leaves and butterflies for %d players: %.3f ms a round on average, %.3f ms at worst, a round every %d s, %.1f spots each. Limit: %.1f ms.",
                players, all / 1e6 / (rounds - 1), worst / 1e6, EVERY_SECONDS, spots / (double) rounds / players, BUDGET_NANOS / 1e6);
    }
}
