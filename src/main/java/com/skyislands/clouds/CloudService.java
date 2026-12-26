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
 * island shapes), so clouds pass between islands instead of through them. Clouds appear and are removed
 * only beyond every player's view radius (except one fill when a player joins or teleports), so they
 * never pop in or out in front of anyone.
 */
public final class CloudService {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    public static final String ROLE = "Sky_Cloud";

    /** 20 position updates per second (like the whales): at 2 per second the clouds visibly stepped. */
    private static final long TICK_MS = 50L;
    /** Chunk hold / section ticking refresh per cloud (not every tick: up to 100 clouds per world). */
    private static final long KEEP_LOADED_MS = 1_000L;
    private static final long SWEEP_MS = 5_000L;          // strays (engine-stashed copies) removed quickly
    private static final long SPAWN_GAP_MS = 4_000L;      // per player, between new clouds
    /** Target density: about 12 clouds within 320 blocks of a player (3x the old 4). */
    private static final double DENSITY_PER_320 = 12.0;
    private static final int MIN_PER_PLAYER = 12, MAX_PER_PLAYER_CAP = 60;
    private static final int MAX_PER_WORLD = 100;
    private static final double MIN_EDGE_GAP = 35.0;      // min open sky between two clouds' edges (was 50)
    /**
     * Spawn / despawn only out of sight: beyond every player's entity view radius (EntityViewer
     * .viewRadiusBlocks = view radius in chunks * 32; server max 32 chunks = 1024 blocks) plus this margin.
     * The cloud hitbox (0.7 blocks wide per scale unit, >= 42 at scale 60) passes the engine's LOD test
     * (largest side >= 3.5e-5 * dist^2) out to ~1100 blocks, so the view radius is the only limit.
     */
    private static final double HIDE_MARGIN = 24.0;
    private static final double START_BEYOND_VIEW = 48.0; // new clouds start this far beyond the view edge, upwind
    private static final double DESPAWN_BEYOND = 250.0;   // removed this far beyond every player's view edge
    private static final int DEFAULT_VIEW = 384, MAX_VIEW = 1024;
    /** Right after a player joins or teleports the sky is filled once, in view but at least this far away. */
    private static final long FILL_MS = 30_000L;
    private static final double FILL_MIN_DIST = 120.0;
    private static final long LIFETIME_MS = 15 * 60_000L;
    private static final double SPEED = 1.75;             // default blocks per second (clouds.json "speed")
    private static final double MAX_SPEED = 20.0;
    /** Live drift speed (blocks/s); 0 stops every cloud (for testing). */
    private static volatile double speed = SPEED;
    private static java.nio.file.Path configFile;
    /**
     * The model is 22 x 7 x 12 model units (64 per block): 0.344 blocks long, 0.109 tall and 0.1875 wide
     * per scale unit. Scale is one uniform float (EntityScaleComponent), so the proportions are the model's.
     * 58.2 -> 20 long x 10.9 wide; 290 -> 99.7 long x 54 wide.
     */
    private static final double MIN_SCALE = 58.2, MAX_SCALE = 290.0;
    private static final double BLOCKS_PER_SCALE = 22.0 / 64.0;   // length (longest side)
    private static final double HEIGHT_PER_SCALE = 7.0 / 64.0;
    /** Minimum height above the player (was 85: raised by 150); spawns anywhere up to ABOVE_RANGE above that. */
    private static final double MIN_ABOVE = 235.0, ABOVE_RANGE = 200.0;
    /** Highest block row of the world (ChunkUtil.HEIGHT 320 - 1): no part of a cloud goes above it. */
    private static final double WORLD_TOP_Y = 319.0;
    /** Height band kept just under the ceiling when the player is too high for the full band. */
    private static final double CEILING_BAND = 60.0;
    /** Server-wide cloud cap over all sky worlds (public server performance). */
    private static final int MAX_SERVER_TOTAL = 120;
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
        configFile = plugin.getDataDirectory().resolve("clouds.json");
        speed = loadSpeed(configFile);
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Clouds");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(CloudService::tick, 6_000L, TICK_MS, TimeUnit.MILLISECONDS);
        LOG.at(Level.INFO).log("[SkyIslands] Drifting clouds enabled (~" + (int) DENSITY_PER_320
                + " within 320 blocks of a player, " + (int) MIN_SCALE + "-" + (int) MAX_SCALE + " scale = 20-100 blocks long,"
                + " spawned beyond each player's view radius, speed " + speed + " blocks/s, height player+"
                + (int) MIN_ABOVE + ".." + (int) (MIN_ABOVE + ABOVE_RANGE) + " below the world top y " + (int) WORLD_TOP_Y
                + "). Caps: " + MAX_PER_PLAYER_CAP + " around any player (shared by nearby players), " + MAX_PER_WORLD
                + " per world, " + MAX_SERVER_TOTAL + " server-wide.");
    }

    private static int totalClouds() {
        int n = 0;
        for (WorldClouds w : WORLDS.values()) n += w.clouds.size();
        return n;
    }

    // ------------------------------------------------------------------ speed (admin)

    /** Live drift speed change (blocks/s, 0 stops the clouds for testing), saved to clouds.json. */
    @Nonnull
    public static String setSpeed(double v) {
        double s = clampSpeed(v);
        speed = s;
        if (configFile != null) saveSpeed(configFile, s);
        return s <= 0.0
                ? "Clouds stopped (speed 0, saved); no new clouds drift in until the speed is above 0."
                : "Clouds now drift at " + s + " blocks/s (saved).";
    }

    public static double speed() {
        return speed;
    }

    private static double clampSpeed(double v) {
        return Double.isNaN(v) ? 0.0 : Math.max(0.0, Math.min(MAX_SPEED, v));
    }

    private static double loadSpeed(java.nio.file.Path file) {
        double s = SPEED;
        try {
            if (java.nio.file.Files.exists(file)) {
                var root = com.google.gson.JsonParser.parseString(
                        java.nio.file.Files.readString(file, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
                var e = root.get("speed");
                if (e != null && e.isJsonPrimitive()) s = clampSpeed(e.getAsDouble());
            }
        } catch (java.io.IOException | RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read clouds.json; using defaults");
        }
        saveSpeed(file, s);
        return s;
    }

    private static void saveSpeed(java.nio.file.Path file, double s) {
        var root = new com.google.gson.JsonObject();
        root.addProperty("speed", s);
        try {
            java.nio.file.Files.createDirectories(file.getParent());
            java.nio.file.Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            java.nio.file.Files.writeString(tmp, new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(root),
                    java.nio.charset.StandardCharsets.UTF_8);
            java.nio.file.Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.io.IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not write clouds.json");
        }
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
        // monotonic clock: wall-clock adjustments must never make the clouds jump
        long nano = System.nanoTime();
        double dt = wc.lastTickNanos == 0L ? TICK_MS / 1000.0 : Math.min(0.5, (nano - wc.lastTickNanos) / 1e9);
        wc.lastTickNanos = nano;
        double sp = speed;
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        // the wind wanders very slowly; clouds keep the heading they were born with
        if (sp > 0.0) {
            wc.windAngle += WIND_TURN_RAD_PER_S * dt * wc.windTurnSign;
            if (rnd.nextDouble() < dt / 1200.0) wc.windTurnSign = -wc.windTurnSign;   // ~every 20 min
        }

        // players: {x, y, z, viewRadiusBlocks, fillUntil}
        List<double[]> players = new ArrayList<>();
        List<UUID> ids = new ArrayList<>();
        Set<UUID> online = new HashSet<>();
        for (PlayerRef p : new ArrayList<>(world.getPlayerRefs())) {
            try {
                Vector3d v = p.getTransform().getPosition();
                UUID id = p.getUuid();
                online.add(id);
                double[] last = wc.lastPos.put(id, new double[]{v.x, v.z});
                // just joined or teleported: fill the sky around them once
                if (last == null || Math.hypot(v.x - last[0], v.z - last[1]) > 400) {
                    wc.fillUntil.put(id, now + FILL_MS);
                    wc.nextSpawnAt.remove(id);
                }
                Long fill = wc.fillUntil.get(id);
                ids.add(id);
                players.add(new double[]{v.x, v.y, v.z, viewRadius(store, p), fill == null ? 0 : fill});
            } catch (RuntimeException ignored) {
                // no position yet
            }
        }
        wc.nextSpawnAt.keySet().retainAll(online);
        wc.lastPos.keySet().retainAll(online);
        wc.fillUntil.keySet().retainAll(online);

        for (int pi = 0; pi < players.size(); pi++) {
            try {
                UUID id = ids.get(pi);
                double[] p = players.get(pi);
                boolean filling = now < (long) p[4];
                if (sp <= 0.0 && !filling) continue;   // stopped: a new cloud would never drift into view
                Long next = wc.nextSpawnAt.get(id);
                if (next != null && now < next) continue;
                // while filling, a batch every half second (the tick now runs 20 times per second)
                wc.nextSpawnAt.put(id, now + (filling ? 500L : SPAWN_GAP_MS));
                int cap = perPlayerCap(p[3]);
                // while filling, several new clouds per tick; afterwards one per SPAWN_GAP_MS
                for (int k = 0; k < (filling ? 6 : 1); k++) {
                    if (wc.clouds.size() >= MAX_PER_WORLD || totalClouds() >= MAX_SERVER_TOTAL) break;
                    if (countNear(wc, p) >= cap) break;
                    Cloud c = newCloud(wc, p, filling, players, now);
                    if (c == null) break;
                    wc.clouds.add(c);
                }
            } catch (RuntimeException ignored) {
                // no position yet
            }
        }

        // all clouds drift with the current wind (not each with its own birth heading, which let clouds
        // born minutes apart converge into clumps): relative positions, and so the spacing, never change
        double wdx = Math.cos(wc.windAngle), wdz = Math.sin(wc.windAngle);
        for (Cloud c : wc.clouds) {
            c.along += sp * dt;
            c.dirX = wdx;
            c.dirZ = wdz;
            c.x += wdx * sp * dt;
            c.z += wdz * sp * dt;
            // how far the cloud's near edge is beyond the nearest player's view edge (negative = in view)
            double gap = viewGap(players, c.x, c.z) - c.halfWidth;
            boolean hidden = gap >= HIDE_MARGIN;
            boolean present = c.ref != null && c.ref.isValid();
            boolean done = gap > DESPAWN_BEYOND
                    || (hidden && (c.along >= c.length || now - c.bornAt > LIFETIME_MS))
                    // a fill cloud that never made it into the world before its window closed: drop it
                    // rather than let it pop into view later
                    || (!present && !c.spawnedOnce && c.fillUntil > 0 && now > c.fillUntil && !hidden);
            if (!done && c.along >= c.length) c.length += 40;   // still in view: let it drift on out
            if (done) {
                wc.clouds.remove(c);
                remove(store, c);
                continue;
            }
            if (!present) {
                c.ref = null;
                // load the area ahead of time so the cloud exists before it comes into view
                if (now - c.lastHoldAt >= KEEP_LOADED_MS) {
                    c.lastHoldAt = now;
                    com.skyislands.util.KeepLoaded.hold(c, world, c.x, c.y, c.z, c.dirX * 40, c.dirZ * 40);
                }
                // never pop into existence in view (only during the join/teleport fill, and then well
                // away from the player); only into a TICKING section: added to a non-ticking one, the engine
                // stashes the entity in the section (spawn returns null) and it reappears later untracked
                boolean mayAppear = hidden
                        || (now < c.fillUntil && fillOk(players, c.x, c.z, c.halfWidth, now));
                if (now >= c.nextSpawnTryAt && mayAppear && chunkLoaded(world, c.x, c.z)
                        && ensureTicking(world, c.x, c.y, c.z)) {
                    c.nextSpawnTryAt = now + 2_000L;
                    c.ref = spawn(store, c);
                    if (c.ref != null) c.spawnedOnce = true;
                    else c.nextSpawnTryAt = now + 5_000L;
                }
                continue;
            }
            // keep the section it is in and the next one ahead ticking, or the engine stashes it away
            // (refreshed once a second: at <= 20 blocks/s a cloud needs well over a second to reach the next one)
            if (now - c.lastHoldAt >= KEEP_LOADED_MS) {
                c.lastHoldAt = now;
                ensureTicking(world, c.x, c.y, c.z);
                ensureTicking(world, c.x + c.dirX * 32, c.y, c.z + c.dirZ * 32);
                com.skyislands.util.KeepLoaded.hold(c, world, c.x, c.y, c.z, c.dirX * 40, c.dirZ * 40);
            }
            // every tick while anyone can see it (smooth); out of everyone's sight once a second is enough
            if (!hidden || now - c.lastMoveAt >= KEEP_LOADED_MS) {
                c.lastMoveAt = now;
                move(store, c);
            }
        }
        if (now - wc.lastSweepAt >= SWEEP_MS) {
            wc.lastSweepAt = now;
            sweepStrays(store, wc);
        }
    }

    /** Clouds allowed around one player: ~DENSITY_PER_320 per 320-block circle over their whole view. */
    private static int perPlayerCap(double view) {
        double r = view + START_BEYOND_VIEW;
        return (int) Math.max(MIN_PER_PLAYER, Math.min(MAX_PER_PLAYER_CAP, DENSITY_PER_320 * (r / 320.0) * (r / 320.0)));
    }

    private static int countNear(WorldClouds wc, double[] p) {
        double r = p[3] + START_BEYOND_VIEW;
        int n = 0;
        for (Cloud o : wc.clouds) {
            if (Math.hypot(o.x - p[0], o.z - p[2]) <= r + o.halfWidth) n++;
        }
        return n;
    }

    /** A cloud crossing the player's view with the wind, high above the islands, on a path clear of terrain. */
    @Nullable
    private static Cloud newCloud(WorldClouds wc, double[] p, boolean fill, List<double[]> players, long now) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        double px = p[0], py = p[1], pz = p[2], view = p[3];
        double a = wc.windAngle;
        double dx = Math.cos(a), dz = Math.sin(a);
        for (int attempt = 0; attempt < 10; attempt++) {
            // wide variety of sizes, skewed toward small/medium with the odd huge one
            double u = rnd.nextDouble();
            float scale = (float) (MIN_SCALE + (MAX_SCALE - MIN_SCALE) * Math.pow(u, 1.8));
            double half = scale * BLOCKS_PER_SCALE / 2.0;
            double start = view + START_BEYOND_VIEW + half;
            double length = start * 2;
            double lateral = rnd.nextDouble(-view * 0.85, view * 0.85);
            // high in the sky, well above the islands the player is on (bigger clouds sit higher)
            // min raised by 150 (player +235) with spawns up to 200 above that, but always inside the world:
            // the engine's world is 320 blocks tall (ChunkUtil.HEIGHT), so the whole cloud stays below y 319.
            // When the player is high enough that the band hits the ceiling, keep a 60-block band of
            // variety just under the ceiling instead of stacking every cloud on one layer.
            double halfH0 = scale * HEIGHT_PER_SCALE / 2.0;
            double top = WORLD_TOP_Y - 2.0 * halfH0 - 1.0;   // origin is the model's bottom
            double lo = Math.min(py + MIN_ABOVE, top - CEILING_BAND);
            double hi = Math.min(lo + ABOVE_RANGE, top);
            double y = Math.max(110, lo + rnd.nextDouble() * Math.max(0.0, hi - lo));
            double fromX = px - dx * start + (-dz) * lateral;
            double fromZ = pz - dz * start + dx * lateral;
            double along = 0;
            if (fill) {
                // spread along the path (in view, but not close) so the sky is full straight away
                along = rnd.nextDouble(0, length * 0.85);
            }
            double x0 = fromX + dx * along, z0 = fromZ + dz * along;
            boolean hiddenNow = viewGap(players, x0, z0) - half >= HIDE_MARGIN + 8;
            if (!hiddenNow && !(fill && fillOk(players, x0, z0, half, now))) continue;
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
            // the cap holds around ANY player (per-player caps used to add up where several players
            // stand close together)
            for (double[] q : players) {
                double r = q[3] + START_BEYOND_VIEW;
                if (Math.hypot(x0 - q[0], z0 - q[2]) > r + half) continue;
                if (countNear(wc, q) >= perPlayerCap(q[3])) {
                    crowded = true;
                    break;
                }
            }
            if (crowded) continue;
            // the wind turns a little while the cloud crosses: keep a wider berth from the terrain
            double halfH = scale * HEIGHT_PER_SCALE / 2.0;
            if (!pathClear(fromX, fromZ, dx, dz, length, y + halfH, half + 25, halfH + 4)) continue;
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
            c.fillUntil = hiddenNow ? 0L : now + FILL_MS;
            return c;
        }
        return null;
    }

    /**
     * Smallest (horizontal distance - that player's view radius) over all players: how far (x, z) is
     * beyond the nearest view edge. The tracker uses 3D distance, which is never smaller.
     */
    private static double viewGap(List<double[]> players, double x, double z) {
        double best = Double.MAX_VALUE;
        for (double[] p : players) best = Math.min(best, Math.hypot(x - p[0], z - p[2]) - p[3]);
        return best;
    }

    /**
     * During the join/teleport fill a cloud may appear in view: at least FILL_MIN_DIST from every
     * player that is filling, and out of sight of every player that is not.
     */
    private static boolean fillOk(List<double[]> players, double x, double z, double half, long now) {
        for (double[] p : players) {
            double d = Math.hypot(x - p[0], z - p[2]) - half;
            boolean filling = now < (long) p[4];
            if (filling ? d < FILL_MIN_DIST : d < p[3] + HIDE_MARGIN) return false;
        }
        return true;
    }

    /** Entity view range of a player in blocks (the tracker's radius), within [128, MAX_VIEW]. */
    private static double viewRadius(Store<EntityStore> store, PlayerRef p) {
        try {
            Ref<EntityStore> r = p.getReference();
            if (r != null && r.isValid()) {
                var viewer = store.getComponent(r,
                        com.hypixel.hytale.server.core.modules.entity.tracker.EntityTrackerSystems.EntityViewer.getComponentType());
                if (viewer != null && viewer.viewRadiusBlocks > 0) return Math.clamp(viewer.viewRadiusBlocks, 128, MAX_VIEW);
            }
        } catch (RuntimeException | LinkageError ignored) {
            // no viewer yet
        }
        return DEFAULT_VIEW;
    }

    /** True if no island terrain (plus room for trees) is within the cloud's size anywhere on the path. */
    private static boolean pathClear(double fromX, double fromZ, double dx, double dz, double length, double y,
                                     double clearXZ, double clearY) {
        IslandService svc = service;
        if (svc == null) return true;
        double step = Math.max(12.0, clearXZ / 3.0);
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
                    var sh = com.skyislands.worldgen.ShaperCache.ready(plot);
                    if (sh == null) {   // Pull #37: still being calculated: no cloud there for now
                        com.skyislands.worldgen.ShaperCache.warm(plot);
                        return false;
                    }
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

    /** Same as the sky whales: through the NPC (falls back to the raw transform), exact doubles. */
    private static void move(Store<EntityStore> store, Cloud c) {
        Ref<EntityStore> ref = c.ref;
        if (ref == null || !ref.isValid()) return;
        NPCComponent npc = store.getComponent(ref, NPCComponent.getComponentType());
        if (npc != null) {
            try {
                npc.moveTo(ref, c.x, c.y, c.z, store);
                return;
            } catch (RuntimeException | AssertionError e) {
                // fall back to the transform below
            }
        }
        TransformComponent tc = store.getComponent(ref, TransformComponent.getComponentType());
        if (tc != null) tc.setPosition(new Vector3d(c.x, c.y, c.z));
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
        final Map<UUID, double[]> lastPos = new java.util.HashMap<>();
        final Map<UUID, Long> fillUntil = new java.util.HashMap<>();
        final AtomicBoolean pending = new AtomicBoolean(false);
        long lastTickNanos;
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
        long fillUntil;
        long lastHoldAt;
        long lastMoveAt;
        volatile boolean spawnedOnce;
    }
}
