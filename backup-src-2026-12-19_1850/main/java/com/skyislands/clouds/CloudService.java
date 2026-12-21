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
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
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
    private static final long SWEEP_MS = 5_000L;          // strays (engine-stashed copies) removed quickly
    private static final long SPAWN_GAP_MS = 15_000L;     // per player, between new clouds
    private static final int PER_PLAYER = 4;              // max clouds within AREA of ANY player
    private static final int MAX_PER_WORLD = 10;
    private static final double MIN_EDGE_GAP = 50.0;      // min open sky between two clouds' edges
    private static final double AREA = 320.0;             // "near a player" for the per-player cap
    private static final double HIDDEN_DIST = 205.0;      // spawn only beyond this from every player
    private static final double START = 300.0;            // new clouds start this far upwind (+ half their width)
    private static final double DESPAWN_DIST = 480.0;     // removed beyond this from every player
    private static final long LIFETIME_MS = 15 * 60_000L;
    private static final double SPEED = 1.75;             // blocks per second (was 0.7: 2.5x faster)
    /** Entity scale range (the model is ~0.6 blocks wide per scale unit): ~36 to ~190 blocks wide. */
    private static final double MIN_SCALE = 60.0, MAX_SCALE = 320.0;
    private static final double BLOCKS_PER_SCALE = 0.6;
    private static final double THICK_PER_SCALE = 0.15;   // half height of a cloud per scale unit
    /** Very slow: every cloud moves with the CURRENT wind, so their spacing never changes. */
    private static final double WIND_TURN_RAD_PER_S = Math.toRadians(0.04);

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
        List<UUID> ids = new ArrayList<>();
        Set<UUID> online = new HashSet<>();
        for (PlayerRef p : new ArrayList<>(world.getPlayerRefs())) {
            try {
                Vector3d v = p.getTransform().getPosition();
                UUID id = p.getUuid();
                online.add(id);
                ids.add(id);
                players.add(new double[]{v.x, v.y, v.z});
            } catch (RuntimeException ignored) {
                // no position yet
            }
        }
        for (int pi = 0; pi < players.size(); pi++) {
            try {
                UUID id = ids.get(pi);
                double[] pos = players.get(pi);
                Vector3d v = new Vector3d(pos[0], pos[1], pos[2]);
                if (wc.clouds.size() >= MAX_PER_WORLD) continue;
                Long next = wc.nextSpawnAt.get(id);
                if (next != null && now < next) continue;
                wc.nextSpawnAt.put(id, now + SPAWN_GAP_MS);
                int near = 0;
                for (Cloud c : wc.clouds) {
                    if (Math.hypot(c.x - v.x, c.z - v.z) <= AREA) near++;
                }
                if (near >= PER_PLAYER) continue;
                // the first clouds for a player are spread along their paths (only where still out of
                // sight) so the sky fills in sooner
                boolean fill = next == null;
                Cloud c = newCloud(wc, v.x, v.y, v.z, fill, players, now);
                if (c != null) wc.clouds.add(c);
            } catch (RuntimeException ignored) {
                // no position yet
            }
        }
        wc.nextSpawnAt.keySet().retainAll(online);

        // all clouds drift with the current wind (not each with its own birth heading, which let clouds
        // born minutes apart converge into clumps): relative positions, and so the spacing, never change
        double wdx = Math.cos(wc.windAngle), wdz = Math.sin(wc.windAngle);
        for (Cloud c : wc.clouds) {
            c.along += SPEED * dt;
            c.dirX = wdx;
            c.dirZ = wdz;
            c.x += wdx * SPEED * dt;
            c.z += wdz * SPEED * dt;
            double far = minDist(players, c.x, c.z);
            // "out of sight" is measured from the cloud's near edge, not its centre
            boolean hidden = far - c.halfWidth * 0.5 >= HIDDEN_DIST;
            boolean done = far > DESPAWN_DIST
                    || (hidden && (c.along >= c.length || now - c.bornAt > LIFETIME_MS));
            if (!done && c.along >= c.length) c.length += 40;   // still in view: let it drift on out
            if (done) {
                wc.clouds.remove(c);
                remove(store, c);
                continue;
            }
            if (c.ref == null || !c.ref.isValid()) {
                c.ref = null;
                // load the area ahead of time so the cloud exists before it comes into view
                com.skyislands.util.KeepLoaded.hold(c, world, c.x, c.y, c.z, c.dirX * 40, c.dirZ * 40);
                // only into a TICKING section: added to a non-ticking one, the engine stashes the entity
                // in the section (spawn returns null) and it reappears later as an untracked, frozen copy
                if (now >= c.nextSpawnTryAt && hidden && chunkLoaded(world, c.x, c.z)
                        && ensureTicking(world, c.x, c.y, c.z)) {
                    c.nextSpawnTryAt = now + 5_000L;
                    c.ref = spawn(store, c);
                    if (c.ref == null) c.nextSpawnTryAt = now + 10_000L;
                }
                continue;
            }
            // keep the section it is in and the next one ahead ticking, or the engine stashes it away
            ensureTicking(world, c.x, c.y, c.z);
            ensureTicking(world, c.x + c.dirX * 32, c.y, c.z + c.dirZ * 32);
            TransformComponent tc = store.getComponent(c.ref, TransformComponent.getComponentType());
            if (tc != null) tc.setPosition(new Vector3d(c.x, c.y, c.z));
            com.skyislands.util.KeepLoaded.hold(c, world, c.x, c.y, c.z, c.dirX * 40, c.dirZ * 40);
        }
        if (now - wc.lastSweepAt >= SWEEP_MS) {
            wc.lastSweepAt = now;
            sweepStrays(store, wc);
        }
    }

    /** A cloud crossing the player's area with the wind, at island height, on a path clear of terrain. */
    @Nullable
    private static Cloud newCloud(WorldClouds wc, double px, double py, double pz, boolean fill,
                                  List<double[]> players, long now) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        double a = wc.windAngle;
        double dx = Math.cos(a), dz = Math.sin(a);
        for (int attempt = 0; attempt < 10; attempt++) {
            // wide variety of sizes, skewed toward small/medium with the odd huge one
            double u = rnd.nextDouble();
            float scale = (float) (MIN_SCALE + (MAX_SCALE - MIN_SCALE) * Math.pow(u, 1.8));
            double half = scale * BLOCKS_PER_SCALE / 2.0;
            double start = START + half;
            double length = start * 2;
            double lateral = rnd.nextDouble(-AREA * 0.7, AREA * 0.7);
            // high in the sky, well above the islands the player is on (bigger clouds sit higher)
            double y = Math.max(60, Math.min(305, py + rnd.nextDouble(35, 95) + half * 0.15));
            double fromX = px - dx * start + (-dz) * lateral;
            double fromZ = pz - dz * start + dx * lateral;
            double along = 0;
            if (fill) {
                along = rnd.nextDouble(0, length * 0.7);
                double fx = fromX + dx * along, fz = fromZ + dz * along;
                if (minDist(players, fx, fz) - half * 0.5 < HIDDEN_DIST + 10) along = 0;   // would pop in view
            }
            double x0 = fromX + dx * along, z0 = fromZ + dz * along;
            if (minDist(players, x0, z0) - half * 0.5 < HIDDEN_DIST + 10) continue;
            // keep clouds apart, edge to edge by their real size, at any height (stacked clouds look
            // like one clump from below). They all drift with the same wind, so this spacing holds.
            boolean crowded = false;
            for (Cloud o : wc.clouds) {
                if (Math.hypot(o.x - x0, o.z - z0) - (o.halfWidth + half) < MIN_EDGE_GAP) {
                    crowded = true;
                    break;
                }
            }
            if (crowded) continue;
            // at most PER_PLAYER clouds around ANY player (per-player caps used to add up where
            // several players stand close together)
            for (double[] p : players) {
                if (Math.hypot(x0 - p[0], z0 - p[2]) > AREA + half) continue;
                int n = 0;
                for (Cloud o : wc.clouds) {
                    if (Math.hypot(o.x - p[0], o.z - p[2]) <= AREA + o.halfWidth) n++;
                }
                if (n >= PER_PLAYER) {
                    crowded = true;
                    break;
                }
            }
            if (crowded) continue;
            // the wind turns a little while the cloud crosses: keep a wider berth from the terrain
            if (!pathClear(fromX, fromZ, dx, dz, length, y, half + 25, scale * THICK_PER_SCALE)) continue;
            Cloud c = new Cloud();
            c.fromX = fromX;
            c.fromZ = fromZ;
            c.dirX = dx;
            c.dirZ = dz;
            c.length = length;
            c.along = along;
            c.y = y;
            c.x = x0;
            c.z = z0;
            c.yaw = rnd.nextDouble(Math.PI * 2);
            c.scale = scale;
            c.halfWidth = half;
            c.bornAt = now;
            return c;
        }
        return null;
    }

    private static double minDist(List<double[]> players, double x, double z) {
        double best = Double.MAX_VALUE;
        for (double[] p : players) best = Math.min(best, Math.hypot(x - p[0], z - p[2]));
        return best;
    }

    /** True if no island terrain (plus room for trees) is within the cloud's size anywhere on the path. */
    private static boolean pathClear(double fromX, double fromZ, double dx, double dz, double length, double y,
                                     double clearXZ, double clearY) {
        IslandService svc = service;
        if (svc == null) return true;
        double step = Math.max(8.0, clearXZ / 4.0);
        for (double s = 0; s <= length; s += step) {
            double x = fromX + dx * s, z = fromZ + dz * s;
            List<IslandPlot> plots;
            try {
                plots = svc.registry().plotsTouching((int) (x - clearXZ), (int) (z - clearXZ),
                        (int) (x + clearXZ), (int) (z + clearXZ));
            } catch (RuntimeException e) {
                return false;
            }
            for (IslandPlot plot : plots) {
                // quick reject: the whole island is far below or above the cloud
                if (y - clearY > plot.topElevationY() + 120 || y + clearY < plot.topElevationY() - 160) continue;
                try {
                    var sh = com.skyislands.worldgen.ShaperCache.get(plot);
                    for (double ox = -clearXZ; ox <= clearXZ; ox += step) {
                        for (double oz = -clearXZ; oz <= clearXZ; oz += step) {
                            var col = sh.column((int) (x + ox), (int) (z + oz));
                            if (col == null) continue;
                            if (y + clearY > col.minY - 2 && y - clearY < col.maxY + 14) return false;
                        }
                    }
                } catch (RuntimeException e) {
                    // shape unknown: keep clear of the island's whole height band
                    if (y + clearY > plot.topElevationY() - 80 && y - clearY < plot.topElevationY() + 60) return false;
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
        int[] removed = {0};
        BiConsumer<ArchetypeChunk<EntityStore>, CommandBuffer<EntityStore>> visit = (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                NPCComponent npc = chunk.getComponent(i, NPCComponent.getComponentType());
                if (npc == null || !ROLE.equals(npc.getRoleName())) continue;
                Ref<EntityStore> ref = chunk.getReferenceTo(i);
                if (ref == null || ours.contains(ref)) continue;
                buffer.removeEntity(ref, RemoveReason.REMOVE);
                removed[0]++;
            }
        };
        try {
            store.forEachChunk(NPCComponent.getComponentType(), visit);
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Cloud sweep failed");
        }
        if (removed[0] > 0) {
            LOG.at(Level.INFO).log("[SkyIslands] Removed " + removed[0] + " stray cloud(s) in " + wc.world.getName());
        }
    }

    /**
     * Makes the chunk section at (x, y, z) tick and keeps it ticking. Sections outside every player's
     * view stop ticking (SectionUnloadingSystem adds NonTicking, even to keep-loaded ones), and an entity
     * added to or moved into a NonTicking section is taken out of the world and stored in the section
     * (UpdateLocationSystems.updateEntityInChunk): spawnEntity returns null ("Unable to handle
     * non-spawned entity") and the copy comes back later, untracked, when the section ticks again.
     * World thread. False if the section is not loaded.
     */
    public static boolean ensureTicking(World world, double x, double y, double z) {
        try {
            ChunkStore cs = world.getChunkStore();
            Ref<ChunkStore> sec = cs.getChunkSectionReferenceAtBlock((int) Math.floor(x),
                    (int) Math.max(0, Math.min(319, Math.floor(y))), (int) Math.floor(z));
            if (sec == null || !sec.isValid()) return false;
            Store<ChunkStore> st = cs.getStore();
            ChunkSection s = st.getComponent(sec, ChunkSection.getComponentType());
            if (s != null) {
                s.resetActiveTimer();
                s.resetKeepAlive();
            }
            var nonTicking = ChunkStore.REGISTRY.getNonTickingComponentType();
            if (st.getArchetype(sec).contains(nonTicking)) st.tryRemoveComponent(sec, nonTicking);
            return sec.isValid() && !st.getArchetype(sec).contains(nonTicking);
        } catch (RuntimeException e) {
            return false;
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
        double halfWidth;
        long nextSpawnTryAt;
        long bornAt;
    }
}
