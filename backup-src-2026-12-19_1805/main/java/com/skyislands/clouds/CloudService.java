package com.skyislands.clouds;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.entity.Frozen;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.logging.Level;

/**
 * Soft clouds drifting slowly between the islands. Same pattern as the balloons: frozen, invulnerable,
 * never-saved NPCs (role Sky_Cloud) moved by a scheduler that posts a tick to each sky world's thread.
 * <p>
 * Every sky world has one wind direction that turns very slowly; all clouds drift with it in straight
 * lines at island height. A path is only used if it stays clear of island terrain (checked against the
 * island shapes), so clouds pass between islands instead of through them. At most {@link #PER_PLAYER}
 * clouds near each player; clouds are removed at the end of their path or when no player is near.
 */
public final class CloudService {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    public static final String ROLE = "Sky_Cloud";

    private static final long TICK_MS = 500L;
    private static final long SWEEP_MS = 30_000L;
    private static final long SPAWN_GAP_MS = 15_000L;     // per player, between new clouds
    private static final int PER_PLAYER = 6;
    private static final int MAX_PER_WORLD = 24;
    private static final double AREA = 220.0;             // "near a player" for the cap and despawn
    private static final double START = 190.0;            // new clouds start this far upwind
    private static final double SPEED = 0.7;              // blocks per second
    private static final double CLEAR_XZ = 26.0;          // half width of a cloud (at the largest scale)
    private static final double CLEAR_Y = 12.0;
    private static final double WIND_TURN_RAD_PER_S = Math.toRadians(0.2);

    private static ScheduledExecutorService scheduler;
    private static IslandService service;
    private static final Map<String, WorldClouds> WORLDS = new ConcurrentHashMap<>();

    private CloudService() {
    }

    public static void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService islandService) {
        stop();
        service = islandService;
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Clouds");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(CloudService::tick, 6_000L, TICK_MS, TimeUnit.MILLISECONDS);
        LOG.at(Level.INFO).log("[SkyIslands] Drifting clouds enabled (" + PER_PLAYER + " per player area).");
    }

    public static void stop() {
        ScheduledExecutorService s = scheduler;
        scheduler = null;
        if (s != null) s.shutdownNow();
        for (WorldClouds wc : WORLDS.values()) {
            try {
                wc.world.execute(() -> despawnAll(wc));
            } catch (RuntimeException ignored) {
                // world shutting down; clouds are NonSerialized
            }
        }
        WORLDS.clear();
    }

    // ------------------------------------------------------------------ scheduler thread

    private static void tick() {
        try {
            Set<String> seen = new HashSet<>();
            for (World w : Universe.get().getWorlds().values()) {
                if (!IslandService.isSkyWorld(w)) continue;
                String name = w.getName();
                WorldClouds wc = WORLDS.get(name);
                if (w.getPlayerCount() <= 0) {
                    if (wc != null) {
                        WORLDS.remove(name);
                        final WorldClouds gone = wc;
                        try {
                            w.execute(() -> despawnAll(gone));
                        } catch (RuntimeException ignored) {
                            // world shutting down
                        }
                    }
                    continue;
                }
                seen.add(name);
                if (wc == null) {
                    wc = new WorldClouds(w);
                    WORLDS.put(name, wc);
                }
                wc.world = w;
                if (!wc.pending.compareAndSet(false, true)) continue;
                final WorldClouds f = wc;
                try {
                    w.execute(() -> {
                        try {
                            tickWorld(f, System.currentTimeMillis());
                        } catch (RuntimeException e) {
                            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Cloud tick failed in " + f.world.getName());
                        } finally {
                            f.pending.set(false);
                        }
                    });
                } catch (RuntimeException e) {
                    f.pending.set(false);
                }
            }
            WORLDS.keySet().removeIf(n -> !seen.contains(n) && !Universe.get().getWorlds().containsKey(n));
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Cloud scheduler tick failed");
        }
    }

    // ------------------------------------------------------------------ world thread

    private static void tickWorld(WorldClouds wc, long now) {
        World world = wc.world;
        Store<EntityStore> store = world.getEntityStore().getStore();
        double dt = wc.lastTickAt == 0L ? TICK_MS / 1000.0 : Math.min(2.0, (now - wc.lastTickAt) / 1000.0);
        wc.lastTickAt = now;
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        // the wind wanders very slowly; clouds keep the heading they were born with
        wc.windAngle += WIND_TURN_RAD_PER_S * dt * wc.windTurnSign;
        if (rnd.nextInt(2400) == 0) wc.windTurnSign = -wc.windTurnSign;

        List<double[]> players = new ArrayList<>();
        Set<UUID> online = new HashSet<>();
        for (PlayerRef p : new ArrayList<>(world.getPlayerRefs())) {
            try {
                Vector3d v = p.getTransform().getPosition();
                UUID id = p.getUuid();
                online.add(id);
                players.add(new double[]{v.x, v.y, v.z});
                if (wc.clouds.size() >= MAX_PER_WORLD) continue;
                Long next = wc.nextSpawnAt.get(id);
                if (next != null && now < next) continue;
                wc.nextSpawnAt.put(id, now + SPAWN_GAP_MS);
                int near = 0;
                for (Cloud c : wc.clouds) {
                    if (Math.hypot(c.x - v.x, c.z - v.z) <= AREA) near++;
                }
                if (near >= PER_PLAYER) continue;
                // the first clouds for a player are spread along their paths so the sky is not empty at first
                boolean fill = next == null;
                Cloud c = newCloud(wc, v.x, v.y, v.z, fill);
                if (c != null) wc.clouds.add(c);
            } catch (RuntimeException ignored) {
                // no position yet
            }
        }
        wc.nextSpawnAt.keySet().retainAll(online);

        for (Cloud c : wc.clouds) {
            c.along += SPEED * dt;
            c.x = c.fromX + c.dirX * c.along;
            c.z = c.fromZ + c.dirZ * c.along;
            boolean anyNear = false, spawnNear = false;
            for (double[] p : players) {
                if (Math.hypot(c.x - p[0], c.z - p[2]) <= 200) spawnNear = true;
                if (Math.hypot(c.x - p[0], c.z - p[2]) <= AREA + 80) {
                    anyNear = true;
                    break;
                }
            }
            if (c.along >= c.length || !anyNear) {
                wc.clouds.remove(c);
                remove(store, c);
                continue;
            }
            if (c.ref == null || !c.ref.isValid()) {
                c.ref = null;
                if (now >= c.nextSpawnTryAt && spawnNear && chunkLoaded(world, c.x, c.z)) {
                    c.nextSpawnTryAt = now + 5_000L;
                    c.ref = spawn(store, c);
                    if (c.ref == null) c.nextSpawnTryAt = now + 20_000L;
                }
                continue;
            }
            TransformComponent tc = store.getComponent(c.ref, TransformComponent.getComponentType());
            if (tc != null) tc.setPosition(new Vector3d(c.x, c.y, c.z));
            com.skyislands.util.KeepLoaded.hold(c, world, c.x, c.y, c.z, 0, 0);
        }
        if (now - wc.lastSweepAt >= SWEEP_MS) {
            wc.lastSweepAt = now;
            sweepStrays(store, wc);
        }
    }

    /** A cloud crossing the player's area with the wind, at island height, on a path clear of terrain. */
    @Nullable
    private static Cloud newCloud(WorldClouds wc, double px, double py, double pz, boolean fill) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        double a = wc.windAngle + rnd.nextDouble(-0.15, 0.15);
        double dx = Math.cos(a), dz = Math.sin(a);
        double length = START * 2;
        for (int attempt = 0; attempt < 10; attempt++) {
            double lateral = rnd.nextDouble(-AREA * 0.8, AREA * 0.8);
            // around the height of the islands the player is on: mostly a little below to a little above
            double y = Math.max(40, Math.min(300, py + rnd.nextDouble(-28, 14)));
            double fromX = px - dx * START + (-dz) * lateral;
            double fromZ = pz - dz * START + dx * lateral;
            if (!pathClear(fromX, fromZ, dx, dz, length, y)) continue;
            Cloud c = new Cloud();
            c.fromX = fromX;
            c.fromZ = fromZ;
            c.dirX = dx;
            c.dirZ = dz;
            c.length = length;
            c.along = fill ? rnd.nextDouble(0, length * 0.7) : 0;
            c.y = y;
            c.x = fromX + dx * c.along;
            c.z = fromZ + dz * c.along;
            c.yaw = rnd.nextDouble(Math.PI * 2);
            c.scale = (float) rnd.nextDouble(50.0, 80.0);   // roughly 30-48 blocks wide
            return c;
        }
        return null;
    }

    /** True if no island terrain (plus room for trees) is within the cloud's size anywhere on the path. */
    private static boolean pathClear(double fromX, double fromZ, double dx, double dz, double length, double y) {
        IslandService svc = service;
        if (svc == null) return true;
        for (double s = 0; s <= length; s += 8) {
            double x = fromX + dx * s, z = fromZ + dz * s;
            List<IslandPlot> plots;
            try {
                plots = svc.registry().plotsTouching((int) (x - CLEAR_XZ), (int) (z - CLEAR_XZ),
                        (int) (x + CLEAR_XZ), (int) (z + CLEAR_XZ));
            } catch (RuntimeException e) {
                return false;
            }
            for (IslandPlot plot : plots) {
                try {
                    var sh = com.skyislands.worldgen.ShaperCache.get(plot);
                    for (double ox = -CLEAR_XZ; ox <= CLEAR_XZ; ox += 8) {
                        for (double oz = -CLEAR_XZ; oz <= CLEAR_XZ; oz += 8) {
                            var col = sh.column((int) (x + ox), (int) (z + oz));
                            if (col == null) continue;
                            if (y + CLEAR_Y > col.minY - 2 && y - CLEAR_Y < col.maxY + 14) return false;
                        }
                    }
                } catch (RuntimeException e) {
                    // shape unknown: keep clear of the island's whole height band
                    if (y + CLEAR_Y > plot.topElevationY() - 80 && y - CLEAR_Y < plot.topElevationY() + 60) return false;
                }
            }
        }
        return true;
    }

    @Nullable
    private static Ref<EntityStore> spawn(Store<EntityStore> store, Cloud c) {
        try {
            Rotation3f rot = Rotation3f.lookAt(Math.cos(c.yaw), 0.0, Math.sin(c.yaw));
            final float sc = c.scale;
            var pair = NPCPlugin.get().spawnEntity(store, NPCPlugin.get().getIndex(ROLE), new Vector3d(c.x, c.y, c.z), rot, null,
                    (npc, holder, st) -> {
                        holder.ensureComponent(Frozen.getComponentType());
                        holder.ensureComponent(Invulnerable.getComponentType());
        holder.ensureComponent(com.hypixel.hytale.server.core.modules.entity.component.Intangible.getComponentType());
                        holder.ensureComponent(EntityStore.REGISTRY.getNonSerializedComponentType());
                        holder.putComponent(EntityScaleComponent.getComponentType(), new EntityScaleComponent(sc));
                    }, null);
            if (pair == null) return null;
            Ref<EntityStore> ref = pair.first();
            if (ref == null || !ref.isValid()) return null;
            store.ensureComponent(ref, Frozen.getComponentType());
            store.ensureComponent(ref, Invulnerable.getComponentType());
            store.ensureComponent(ref, com.hypixel.hytale.server.core.modules.entity.component.Intangible.getComponentType());
            store.ensureComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType());
            store.putComponent(ref, EntityScaleComponent.getComponentType(), new EntityScaleComponent(sc));
            HeadRotation head = store.getComponent(ref, HeadRotation.getComponentType());
            if (head != null) head.setRotation(rot);
            return ref;
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not spawn a cloud (role " + ROLE + ")");
            return null;
        }
    }

    private static void remove(Store<EntityStore> store, Cloud c) {
        com.skyislands.util.KeepLoaded.release(c);
        Ref<EntityStore> ref = c.ref;
        c.ref = null;
        try {
            if (ref != null && ref.isValid()) store.removeEntity(ref, RemoveReason.REMOVE);
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not remove a cloud");
        }
    }

    private static void despawnAll(WorldClouds wc) {
        Store<EntityStore> store;
        try {
            store = wc.world.getEntityStore().getStore();
        } catch (RuntimeException e) {
            return;
        }
        for (Cloud c : wc.clouds) remove(store, c);
        wc.clouds.clear();
        sweepStrays(store, wc);
    }

    /** Removes Sky_Cloud NPCs not tracked here (leftovers from a crash or an older run). */
    private static void sweepStrays(Store<EntityStore> store, WorldClouds wc) {
        Set<Ref<EntityStore>> ours = new HashSet<>();
        for (Cloud c : wc.clouds) {
            if (c.ref != null) ours.add(c.ref);
        }
        BiConsumer<ArchetypeChunk<EntityStore>, CommandBuffer<EntityStore>> visit = (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                NPCComponent npc = chunk.getComponent(i, NPCComponent.getComponentType());
                if (npc == null || !ROLE.equals(npc.getRoleName())) continue;
                Ref<EntityStore> ref = chunk.getReferenceTo(i);
                if (ref == null || ours.contains(ref)) continue;
                buffer.removeEntity(ref, RemoveReason.REMOVE);
            }
        };
        try {
            store.forEachChunk(NPCComponent.getComponentType(), visit);
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Cloud sweep failed");
        }
    }

    private static boolean chunkLoaded(World world, double x, double z) {
        try {
            Ref<?> ref = world.getChunkStore().getChunkReference(ChunkUtil.indexChunkFromBlock(x, z));
            return ref != null && ref.isValid();
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ state

    private static final class WorldClouds {
        volatile World world;
        final List<Cloud> clouds = new CopyOnWriteArrayList<>();
        final Map<UUID, Long> nextSpawnAt = new java.util.HashMap<>();
        final AtomicBoolean pending = new AtomicBoolean(false);
        long lastTickAt;
        long lastSweepAt;
        double windAngle = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
        int windTurnSign = ThreadLocalRandom.current().nextBoolean() ? 1 : -1;

        WorldClouds(World world) {
            this.world = world;
        }
    }

    private static final class Cloud {
        volatile Ref<EntityStore> ref;
        double fromX, fromZ, dirX, dirZ, length, along;
        double x, y, z, yaw;
        float scale;
        long nextSpawnTryAt;
    }
}
