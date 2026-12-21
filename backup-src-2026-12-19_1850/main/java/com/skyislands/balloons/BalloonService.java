package com.skyislands.balloons;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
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
import com.skyislands.ride.RideService;
import org.joml.Vector3d;
import org.joml.Vector3f;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.logging.Level;

/**
 * Ambient hot-air balloons. Each sky world with players gets a few balloons (role Sky_Balloon)
 * that drift slowly from island to island: the Starter Lobby, then the built player islands near
 * the players, then back. They pause above every island for a while so players can climb aboard
 * (boarding itself is RideService's job; every balloon is registered there as a "balloon" vehicle).
 * <p>
 * The balloons are frozen NPCs (no AI tick, no gravity), invulnerable and never saved with the world
 * (NonSerialized). One daemon scheduler posts a tick to each sky world's thread 4 times per second;
 * the tick moves the balloons by setting their TransformComponent. Untracked Sky_Balloon NPCs
 * (left over from a crash) are removed by a periodic sweep. Settings live in balloons.json.
 */
public final class BalloonService {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    public static final String ROLE = "Sky_Balloon";
    /** Envelope colour/pattern variants (same model, different texture); each pass picks one at random. */
    public static final List<String> ROLES = List.of(ROLE, "Sky_Balloon_Blue", "Sky_Balloon_Green",
            "Sky_Balloon_Purple", "Sky_Balloon_Rainbow", "Sky_Balloon_Sunset");
    /** Warm lantern glow (4-bit channels like block lights) put on balloons after dark. */
    private static final double NIGHT_SUNLIGHT = 0.3;
    public static final String VEHICLE_KIND = "balloon";
    /** Basket floor top in model units at scale 1 (64 units per block). */
    private static final double FLOOR_UNITS = 2.5;
    private static final double BOARD_RADIUS = 5.0;

    private static final long TICK_MS = 250L;            // 4 updates per second, max
    private static final long ROUTE_REBUILD_MS = 10_000L;
    private static final long SWEEP_MS = 5_000L;
    private static final long RESPAWN_RETRY_MS = 5_000L;
    private static final double TURN_RAD_PER_S = Math.toRadians(20.0);
    private static final double EASE_BLOCKS = 10.0;       // slow down / speed up over this distance at a stop
    private static final double BOB_AMPLITUDE = 0.6;
    private static final double BOB_PERIOD_S = 9.0;
    private static final double LOBBY_CIRCLE_RADIUS = 55.0;
    private static final int MAX_ISLAND_STOPS = 8;
    private static final double LANE_RADIUS = 12.0;       // balloons wait this far from an island's centre
    /** Spawn / despawn only beyond this horizontal distance from every player (out of sight). */
    private static final double HIDDEN_DIST = 205.0;
    private static final double DESPAWN_DIST = 350.0;
    private static final long LIFETIME_MS = 8 * 60_000L;
    private static final int MAX_PER_WORLD = 4;
    private static final int MAX_NEAR_PLAYER = 2;
    private static final double NEAR_PLAYER = 200.0;
    private static final double SPACING = 70.0;           // min distance between balloons at launch

    private static IslandService service;
    private static Path configFile;
    private static volatile Config config = new Config();
    private static ScheduledExecutorService scheduler;
    private static volatile boolean paused;
    private static final Map<String, WorldBalloons> WORLDS = new ConcurrentHashMap<>();

    private BalloonService() {
    }

    // ------------------------------------------------------------------ lifecycle

    public static void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService islandService) {
        stop();
        service = islandService;
        configFile = plugin.getDataDirectory().resolve("balloons.json");
        config = Config.load(configFile);
        paused = false;
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Balloons");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(BalloonService::tick, 4_000L, TICK_MS, TimeUnit.MILLISECONDS);
        LOG.at(Level.INFO).log("[SkyIslands] Hot-air balloons " + (config.enabled ? "enabled" : "disabled")
                + " (" + config.perWorld + " per sky world, speed " + config.speed + ", "
                + config.heightAboveIslands + " blocks above the islands).");
    }

    /** Plugin shutdown: stop the scheduler and remove every balloon. */
    public static void stop() {
        ScheduledExecutorService s = scheduler;
        scheduler = null;
        if (s != null) s.shutdownNow();
        for (WorldBalloons wb : WORLDS.values()) {
            try {
                wb.world.execute(() -> despawnAll(wb, true));
            } catch (RuntimeException ignored) {
                // world already shutting down; balloons are NonSerialized and are not saved
            }
        }
        WORLDS.clear();
    }

    // ------------------------------------------------------------------ admin API

    /** Respawns the balloons now in every sky world with players (and lifts a pause from 'clear'). */
    @Nonnull
    /** Live flight speed change (blocks/s), saved to balloons.json. */
    public static String setSpeed(double v) {
        Config c = config;
        c.speed = Math.max(0.3, Math.min(20.0, v));
        if (configFile != null) c.save(configFile);
        return "Hot-air balloons now fly at " + c.speed + " blocks/s (saved).";
    }

    public static String spawnNow() {
        if (!config.enabled) return "Hot-air balloons are disabled in balloons.json.";
        if (scheduler == null) return "The balloon service is not running.";
        paused = false;
        int worlds = 0;
        for (World w : Universe.get().getWorlds().values()) {
            if (!IslandService.isSkyWorld(w) || w.getPlayerCount() <= 0) continue;
            WorldBalloons wb = WORLDS.computeIfAbsent(w.getName(), k -> new WorldBalloons(w));
            wb.world = w;
            worlds++;
            w.execute(() -> {
                despawnAll(wb, true);
                wb.route = null;
                wb.routeBuiltAt = 0L;
                wb.nextPassAt.replaceAll((k, t) -> 0L);   // launch the next passes right away
            });
        }
        return worlds == 0 ? "No player is in a sky world."
                : "Balloons are being launched in " + worlds + " world(s): " + perWorld(config) + " each.";
    }

    /** Removes every balloon and pauses automatic spawning until 'spawn' or a restart. */
    @Nonnull
    public static String clearNow() {
        paused = true;
        int n = 0;
        for (WorldBalloons wb : WORLDS.values()) {
            n += wb.balloons.size();
            try {
                wb.world.execute(() -> despawnAll(wb, true));
            } catch (RuntimeException ignored) {
                // world gone
            }
        }
        return "Removing " + n + " balloon(s). Automatic launching is paused until '/islandadmin balloons spawn'.";
    }

    @Nonnull
    public static List<String> status() {
        List<String> out = new ArrayList<>();
        Config c = config;
        out.add("Hot-air balloons: " + (c.enabled ? "enabled" : "disabled") + (paused ? ", paused" : "")
                + ". Per world " + perWorld(c) + ", scale " + c.scale + ", speed " + c.speed + " blocks/s, "
                + c.heightAboveIslands + " blocks above the islands, pause " + c.dwellSeconds + " s at each stop.");
        if (WORLDS.isEmpty()) out.add("No sky world has balloons.");
        for (WorldBalloons wb : WORLDS.values()) {
            Route r = wb.route;
            out.add(wb.world.getName() + ": " + wb.balloons.size() + " balloon(s), route "
                    + (r == null ? "not built yet" : r.stops.size() + " stop(s) (" + r.describe + ")") + ".");
            List<Balloon> copy = new ArrayList<>(wb.balloons);
            int i = 1;
            for (Balloon b : copy) {
                String state = b.ref != null && b.ref.isValid() ? "" : " (not present, area not loaded)";
                String where = r == null || b.target >= r.stops.size() ? "" : ", heading to " + r.stops.get(b.target).label;
                out.add("  #" + i++ + " at " + (int) b.x + ", " + (int) b.y + ", " + (int) b.z + where
                        + (System.currentTimeMillis() < b.dwellUntil ? " (waiting)" : "") + state);
            }
        }
        return out;
    }

    private static int perWorld(Config c) {
        return Math.max(0, Math.min(4, c.perWorld));
    }

    // ------------------------------------------------------------------ scheduler tick (scheduler thread)

    private static void tick() {
        try {
            Config c = config;
            Set<String> seen = new HashSet<>();
            for (World w : Universe.get().getWorlds().values()) {
                if (!IslandService.isSkyWorld(w)) continue;
                String name = w.getName();
                boolean wanted = c.enabled && !paused && w.getPlayerCount() > 0;
                WorldBalloons wb = WORLDS.get(name);
                if (!wanted) {
                    if (wb != null) {
                        WORLDS.remove(name);
                        final WorldBalloons gone = wb;
                        try {
                            w.execute(() -> despawnAll(gone, true));
                        } catch (RuntimeException ignored) {
                            // world shutting down
                        }
                    }
                    continue;
                }
                seen.add(name);
                if (wb == null) {
                    wb = new WorldBalloons(w);
                    WORLDS.put(name, wb);
                }
                wb.world = w;
                if (!wb.pending.compareAndSet(false, true)) continue; // previous tick still queued
                final WorldBalloons fwb = wb;
                try {
                    w.execute(() -> {
                        try {
                            tickWorld(fwb, c, System.currentTimeMillis());
                        } catch (RuntimeException e) {
                            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Balloon tick failed in " + fwb.world.getName());
                        } finally {
                            fwb.pending.set(false);
                        }
                    });
                } catch (RuntimeException e) {
                    fwb.pending.set(false);
                }
            }
            for (String name : new ArrayList<>(WORLDS.keySet())) {
                if (!seen.contains(name) && !Universe.get().getWorlds().containsKey(name)) WORLDS.remove(name);
            }
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Balloon scheduler tick failed");
        }
    }

    // ------------------------------------------------------------------ world thread

    private static void tickWorld(WorldBalloons wb, Config c, long now) {
        World world = wb.world;
        Store<EntityStore> store = world.getEntityStore().getStore();
        double dt = wb.lastTickAt == 0L ? TICK_MS / 1000.0 : Math.min(1.0, (now - wb.lastTickAt) / 1000.0);
        wb.lastTickAt = now;

        // Straight passes along the cardinal axes: each player gets one every passIntervalSec, from the
        // N, E, S, W in turn, flying past them to the far horizon (Sam: no circling, no diagonals).
        List<PlayerRef> players = new ArrayList<>(world.getPlayerRefs());
        Set<java.util.UUID> online = new HashSet<>();
        java.util.concurrent.ThreadLocalRandom rnd = java.util.concurrent.ThreadLocalRandom.current();
        long interval = Math.clamp(c.passIntervalSec, 20, 60) * 1000L;
        for (PlayerRef p : players) {
            java.util.UUID id;
            Vector3d v;
            try {
                id = p.getUuid();
                v = p.getTransform().getPosition();
            } catch (RuntimeException ex) {
                continue;
            }
            online.add(id);
            double[] last = wb.lastPos.put(id, new double[]{v.x, v.z});
            if (last != null && Math.hypot(v.x - last[0], v.z - last[1]) > 600) {
                wb.nextPassAt.put(id, now + Math.max(5, c.firstPassDelaySec) * 1000L);   // teleported
            }
            Long due = wb.nextPassAt.get(id);
            if (due == null) {
                wb.nextPassAt.put(id, now + Math.clamp(c.firstPassDelaySec, 5, 20) * 1000L);
                wb.passSide.putIfAbsent(id, rnd.nextInt(4));
                continue;
            }
            if (now < due) continue;
            if (wb.balloons.size() >= Math.clamp(c.maxBalloons, 1, MAX_PER_WORLD)) {
                wb.nextPassAt.put(id, now + 10_000L);   // world full: try again soon
                continue;
            }
            int nearMe = 0;
            for (Balloon o : wb.balloons) {
                if (Math.hypot(o.x - v.x, o.z - v.z) <= NEAR_PLAYER) nearMe++;
            }
            if (nearMe >= MAX_NEAR_PLAYER) {
                wb.nextPassAt.put(id, now + 10_000L);
                continue;
            }
            // try each cardinal side (starting with the next in turn) until one starts out of every
            // player's sight and well apart from the other balloons
            int side = wb.passSide.getOrDefault(id, 0);
            Balloon nb = null;
            for (int k = 0; k < 4 && nb == null; k++) {
                int s = (side + k) % 4;
                Balloon cand = newPass(world, c, s, v.x, v.y, v.z, now);
                if (minPlayerDist(players, cand.x, cand.z) < HIDDEN_DIST + 10) continue;
                boolean crowded = false;
                for (Balloon o : wb.balloons) {
                    if (Math.hypot(o.x - cand.x, o.z - cand.z) < SPACING) crowded = true;
                }
                if (crowded) continue;
                nb = cand;
                wb.passSide.put(id, (s + 1) % 4);
            }
            if (nb == null) {
                wb.nextPassAt.put(id, now + 10_000L);
                continue;
            }
            wb.nextPassAt.put(id, now + interval);
            LOG.at(Level.INFO).log("[SkyIslands] Balloon " + nb.role + " launched in " + world.getName() + " at "
                    + (int) nb.x + ", " + (int) nb.baseY + ", " + (int) nb.z + " ("
                    + (int) minPlayerDist(players, nb.x, nb.z) + " blocks from the nearest player)");
            wb.balloons.add(nb);
        }
        wb.nextPassAt.keySet().retainAll(online);
        wb.lastPos.keySet().retainAll(online);
        wb.passSide.keySet().retainAll(online);

        double speed = Math.max(0.3, Math.min(20.0, c.speed));
        double tSec = now / 1000.0;
        float scale = (float) Math.max(0.5, Math.min(12.0, c.scale));
        boolean night = isNight(store);
        for (Balloon b : wb.balloons) {
            b.along += speed * dt;
            b.x = b.fromX + b.dirX * b.along;
            b.z = b.fromZ + b.dirZ * b.along;
            b.y = b.baseY + BOB_AMPLITUDE * Math.sin(2.0 * Math.PI * tSec / BOB_PERIOD_S + b.phase);
            boolean ridden = false;
            try {
                ridden = b.ref != null && b.ref.isValid() && RideService.hasRiders(b.ref);
            } catch (RuntimeException | LinkageError ignored) {
                // not ridden
            }
            double far = minPlayerDist(players, b.x, b.z);
            boolean hidden = far >= HIDDEN_DIST;
            if (!ridden) {
                boolean done = false;
                String why = null;
                if (far > DESPAWN_DIST) {
                    done = true;
                    why = "far from every player";
                } else if (now - b.bornAt > LIFETIME_MS && hidden) {
                    done = true;
                    why = "lifetime over";
                } else if (b.along >= b.length) {
                    if (hidden) {
                        done = true;
                        why = "end of its pass";
                    } else {
                        b.length += 40;   // a player followed it: keep drifting until it is out of sight
                    }
                }
                if (done) {
                    LOG.at(Level.INFO).log("[SkyIslands] Balloon removed (" + why + ") at " + (int) b.x + ", " + (int) b.z);
                    wb.balloons.remove(b);
                    removeBalloon(store, b);
                    continue;
                }
            }
            if (b.ref == null || !b.ref.isValid()) {
                if (b.ref != null) {
                    LOG.at(Level.INFO).log("[SkyIslands] Balloon entity went away at " + (int) b.x + ", " + (int) b.y + ", " + (int) b.z);
                    unregister(b.ref);
                    b.ref = null;
                }
                // load the area ahead of time so the balloon exists while still out of sight, then drifts in
                com.skyislands.util.KeepLoaded.hold(b, world, b.x, b.y, b.z, b.dirX * 40, b.dirZ * 40);
                // never pop into existence in front of a player. Only into a loaded AND ticking section:
                // spawned into a non-ticking section the engine stashes the entity in the section
                // ("Unable to handle non-spawned entity"), spawnEntity returns null and the copy only
                // comes back later as an untracked stray - so the balloon was never really there.
                if (now >= b.nextSpawnTryAt && hidden && chunkLoaded(world, b.x, b.z)) {
                    b.nextSpawnTryAt = now + 1_000L;   // section still loading: look again soon
                    boolean ticking = com.skyislands.clouds.CloudService.ensureTicking(world, b.x, b.y, b.z);
                    com.skyislands.clouds.CloudService.ensureTicking(world, b.x + b.dirX * 32, b.y, b.z + b.dirZ * 32);
                    if (ticking) {
                        b.nextSpawnTryAt = now + RESPAWN_RETRY_MS;
                        b.ref = spawnBalloon(store, b, scale);
                        b.lit = false;
                        if (b.ref != null) {
                            LOG.at(Level.INFO).log("[SkyIslands] Balloon " + b.role + " spawned at " + (int) b.x + ", "
                                    + (int) b.y + ", " + (int) b.z + " (" + (int) far + " blocks from the nearest player)");
                        } else {
                            LOG.at(Level.WARNING).log("[SkyIslands] Balloon " + b.role + " spawn refused by the engine at "
                                    + (int) b.x + ", " + (int) b.y + ", " + (int) b.z + "; retrying");
                            b.nextSpawnTryAt = now + 3_000L;
                        }
                    }
                }
                continue;
            }
            // keep the section it is in and the next one ahead ticking, or the engine stashes it away
            com.skyislands.clouds.CloudService.ensureTicking(world, b.x, b.y, b.z);
            com.skyislands.clouds.CloudService.ensureTicking(world, b.x + b.dirX * 32, b.y, b.z + b.dirZ * 32);
            applyTransform(store, b);
            com.skyislands.util.KeepLoaded.hold(b, world, b.x, b.y, b.z, b.dirX * 40, b.dirZ * 40);
            if (b.lit != night) setLantern(store, b, night);
        }
        if (now - wb.lastSweepAt >= SWEEP_MS) {
            wb.lastSweepAt = now;
            sweepStrays(store, wb);
        }
    }

    private static double legLength(Balloon b, Route route) {
        Stop t = route.stops.get(b.target);
        double dx = t.x - b.fromX, dz = t.z - b.fromZ;
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Moves a balloon along its current leg; at the end it waits, then takes the next leg. */
    private static void advance(Balloon b, Route route, double speed, double dt, long now, double tSec, Config c) {
        if (b.target >= route.stops.size()) b.target = 0;
        if (now >= b.dwellUntil) {
            double len = legLength(b, route);
            double remaining = len - b.along;
            // ease in when leaving a stop and ease out when arriving
            double ease = Math.max(0.2, Math.min(1.0, Math.min(b.along + 1.0, remaining) / EASE_BLOCKS));
            b.along += speed * ease * dt;
            if (b.along >= len) {
                Stop t = route.stops.get(b.target);
                b.fromX = t.x;
                b.fromZ = t.z;
                b.fromY = t.y;
                b.target = (b.target + 1) % route.stops.size();
                b.along = 0.0;
                b.dwellUntil = now + Math.max(0, c.dwellSeconds) * 1000L;
            }
        }
        placeOnLeg(b, route, tSec);
        // turn slowly toward the direction of travel (or of the next leg while waiting)
        Stop t = route.stops.get(b.target);
        double dx = t.x + b.laneX - b.x, dz = t.z + b.laneZ - b.z;
        if (dx * dx + dz * dz > 1.0) {
            double want = Math.atan2(dz, dx);
            double diff = Math.atan2(Math.sin(want - b.yaw), Math.cos(want - b.yaw));
            double max = TURN_RAD_PER_S * dt;
            b.yaw += Math.max(-max, Math.min(max, diff));
        }
    }

    /** Sets x, y, z from the leg (from -> target) and the distance travelled on it, plus a gentle bob. */
    private static void placeOnLeg(Balloon b, Route route, double tSec) {
        Stop t = route.stops.get(b.target);
        double len = legLength(b, route);
        double f = len < 0.001 ? 1.0 : Math.max(0.0, Math.min(1.0, b.along / len));
        b.x = b.fromX + (t.x - b.fromX) * f + b.laneX;
        b.z = b.fromZ + (t.z - b.fromZ) * f + b.laneZ;
        double smooth = f * f * (3.0 - 2.0 * f);
        b.baseY = b.fromY + (t.y - b.fromY) * smooth;
        b.y = b.baseY + b.heightOffset + BOB_AMPLITUDE * Math.sin(2.0 * Math.PI * tSec / BOB_PERIOD_S + b.phase);
    }

    @Nullable
    private static Ref<EntityStore> spawnBalloon(Store<EntityStore> store, Balloon b, float scale) {
        try {
            Rotation3f rot = Rotation3f.lookAt(Math.cos(b.yaw), 0.0, Math.sin(b.yaw));
            // Frozen / invulnerable / never saved / scale go on the entity BEFORE it is added, so a spawn
            // the engine defers (no ref returned) still comes out frozen and unsaved instead of a
            // free-roaming, spinning copy that is written into the chunk.
            final float sc = scale;
            int roleIndex = NPCPlugin.get().getIndex(b.role);
            if (roleIndex < 0) roleIndex = NPCPlugin.get().getIndex(ROLE);   // variant asset missing: plain balloon
            var pair = NPCPlugin.get().spawnEntity(store, roleIndex, new Vector3d(b.x, b.y, b.z), rot, null,
                    (npc, holder, st) -> {
                        holder.ensureComponent(Frozen.getComponentType());
                        holder.ensureComponent(Invulnerable.getComponentType());
                        holder.ensureComponent(EntityStore.REGISTRY.getNonSerializedComponentType());
                        holder.putComponent(EntityScaleComponent.getComponentType(), new EntityScaleComponent(sc));
                    }, null);
            if (pair == null) return null;
            Ref<EntityStore> ref = pair.first();
            if (ref == null || !ref.isValid()) return null;
            // no AI tick (no wandering, no gravity): this class moves it
            store.ensureComponent(ref, Frozen.getComponentType());
            store.ensureComponent(ref, Invulnerable.getComponentType());
            // never written to the world save, so a restart starts clean
            store.ensureComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType());
            // absolute scale (the model's own scale is 4); the hitbox follows
            store.putComponent(ref, EntityScaleComponent.getComponentType(), new EntityScaleComponent(scale));
            try {
                RideService.registerVehicle(VEHICLE_KIND, ref, seatOffset(scale), BOARD_RADIUS);
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not register a balloon with the ride service");
            }
            return ref;
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not spawn a balloon (role " + b.role + ")");
            return null;
        }
    }

    /** Standing spot inside the basket, relative to the balloon's position (the basket floor). */
    @Nonnull
    public static Vector3f seatOffset(float scale) {
        return new Vector3f(0f, (float) (FLOOR_UNITS / 64.0 * scale), 0f);
    }

    private static void applyTransform(Store<EntityStore> store, Balloon b) {
        Ref<EntityStore> ref = b.ref;
        Rotation3f rot = Rotation3f.lookAt(Math.cos(b.yaw), 0.0, Math.sin(b.yaw));
        TransformComponent tc = store.getComponent(ref, TransformComponent.getComponentType());
        if (tc != null) {
            tc.setPosition(new Vector3d(b.x, b.y, b.z));
            tc.setRotation(rot);
        }
        HeadRotation head = store.getComponent(ref, HeadRotation.getComponentType());
        if (head != null) head.setRotation(rot);
    }

    /** True when the world's sunlight is low (dusk to dawn). */
    static boolean isNight(Store<EntityStore> store) {
        try {
            var time = store.getResource(com.hypixel.hytale.server.core.modules.time.WorldTimeResource.getResourceType());
            return time != null && time.getSunlightFactor() < NIGHT_SUNLIGHT;
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    /** Lanterns: a warm dynamic light on the balloon at night, removed by day. */
    private static void setLantern(Store<EntityStore> store, Balloon b, boolean on) {
        b.lit = on;
        try {
            var type = com.hypixel.hytale.server.core.modules.entity.component.DynamicLight.getComponentType();
            if (on) {
                store.putComponent(b.ref, type, new com.hypixel.hytale.server.core.modules.entity.component.DynamicLight(
                        new com.hypixel.hytale.protocol.ColorLight((byte) 0, (byte) 15, (byte) 11, (byte) 6)));
            } else {
                store.removeComponentIfExists(b.ref, type);
            }
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not toggle a balloon lantern");
        }
    }

    private static void unregister(Ref<EntityStore> ref) {
        try {
            RideService.unregisterVehicle(ref);
        } catch (RuntimeException | LinkageError ignored) {
            // ride service unavailable
        }
    }

    private static void removeBalloon(Store<EntityStore> store, Balloon b) {
        com.skyislands.util.KeepLoaded.release(b);
        Ref<EntityStore> ref = b.ref;
        b.ref = null;
        if (ref == null) return;
        try {
            RideService.dismountAll(ref, store);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not set riders down from a balloon");
        }
        unregister(ref);
        try {
            if (ref.isValid()) store.removeEntity(ref, RemoveReason.REMOVE);
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not remove a balloon");
        }
    }

    /** World thread. Removes this world's balloons; with sweep also any untracked Sky_Balloon NPC. */
    private static void despawnAll(WorldBalloons wb, boolean sweep) {
        Store<EntityStore> store;
        try {
            store = wb.world.getEntityStore().getStore();
        } catch (RuntimeException e) {
            return;
        }
        for (Balloon b : wb.balloons) removeBalloon(store, b);
        wb.balloons.clear();
        if (sweep) sweepStrays(store, wb);
    }

    /** Removes Sky_Balloon NPCs that are not tracked here (leftovers from a crash or an older run). */
    private static void sweepStrays(Store<EntityStore> store, WorldBalloons wb) {
        Set<Ref<EntityStore>> ours = new HashSet<>();
        for (Balloon b : wb.balloons) {
            if (b.ref != null) ours.add(b.ref);
        }
        int[] removed = {0};
        BiConsumer<ArchetypeChunk<EntityStore>, CommandBuffer<EntityStore>> visit = (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                NPCComponent npc = chunk.getComponent(i, NPCComponent.getComponentType());
                if (npc == null || !ROLES.contains(npc.getRoleName())) continue;
                Ref<EntityStore> ref = chunk.getReferenceTo(i);
                if (ref == null || ours.contains(ref)) continue;
                buffer.removeEntity(ref, RemoveReason.REMOVE);
                removed[0]++;
            }
        };
        try {
            store.forEachChunk(NPCComponent.getComponentType(), visit);
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Balloon sweep failed");
        }
        if (removed[0] > 0) {
            LOG.at(Level.INFO).log("[SkyIslands] Removed " + removed[0] + " stray balloon(s) in " + wb.world.getName());
        }
    }

    /** Highest terrain of the island within radius of x,z (sampled every 16 blocks), at least the island base. */
    private static int surfaceTop(IslandPlot plot, double x, double z, double radius) {
        int top = plot.topElevationY();
        try {
            var sh = com.skyislands.worldgen.ShaperCache.get(plot);
            for (double dx = -radius; dx <= radius; dx += 16) {
                for (double dz = -radius; dz <= radius; dz += 16) {
                    if (dx * dx + dz * dz > radius * radius) continue;
                    var col = sh.column((int) (x + dx), (int) (z + dz));
                    if (col != null) top = Math.max(top, col.maxY);
                }
            }
        } catch (RuntimeException ignored) {
            // shaper not ready: island base
        }
        return Math.min(top, 300);
    }

    /** A balloon that crosses the player's position from one cardinal side (0 N, 1 E, 2 S, 3 W) to the other. */
    private static Balloon newPass(World world, Config c, int side, double px, double py, double pz, long now) {
        java.util.concurrent.ThreadLocalRandom rnd = java.util.concurrent.ThreadLocalRandom.current();
        // north = -Z: from the north the balloon travels +Z
        double dx = side == 1 ? -1 : side == 3 ? 1 : 0;
        double dz = side == 0 ? 1 : side == 2 ? -1 : 0;
        double lateral = rnd.nextDouble(-40, 40);
        // starts out of sight (beyond HIDDEN_DIST) and crosses over the player to the far side
        double start = Math.max(HIDDEN_DIST + 40, c.passStartDistance);
        Balloon b = new Balloon();
        b.bornAt = now;
        b.role = ROLES.get(rnd.nextInt(ROLES.size()));
        b.dirX = dx;
        b.dirZ = dz;
        b.fromX = px - dx * start + (-dz) * lateral;
        b.fromZ = pz - dz * start + dx * lateral;
        b.length = start * 2;
        b.along = 0;
        b.yaw = Math.atan2(dz, dx);
        b.phase = rnd.nextDouble(Math.PI * 2);
        // above the highest ground along the middle of the path (the part the player sees), but kept
        // close to the player's eye line: the old "highest ground over 520 blocks" often put balloons
        // 80-130 blocks overhead, where nobody looked
        int top = (int) Math.round(py);
        if (service != null) {
            for (double a = start - 90; a <= start + 90; a += 16) {
                double x = b.fromX + dx * a, z = b.fromZ + dz * a;
                for (IslandPlot plot : service.registry().plotsTouching((int) x - 8, (int) z - 8, (int) x + 8, (int) z + 8)) {
                    top = Math.max(top, surfaceTop(plot, x, z, 12));
                }
            }
        }
        int h = Math.clamp(c.heightAboveIslands, 8, 40);
        double y = top + h + rnd.nextInt(0, 8);
        y = Math.clamp(y, py + 12, Math.max(py + 45, top + 10));
        b.baseY = Math.min(300, y);
        b.x = b.fromX;
        b.z = b.fromZ;
        b.y = b.baseY;
        return b;
    }

    /** Smallest horizontal distance from (x, z) to any of the players (MAX_VALUE with none). */
    private static double minPlayerDist(List<PlayerRef> players, double x, double z) {
        double best = Double.MAX_VALUE;
        for (PlayerRef p : players) {
            try {
                Vector3d v = p.getTransform().getPosition();
                best = Math.min(best, Math.hypot(x - v.x, z - v.z));
            } catch (RuntimeException ignored) {
                // no position yet
            }
        }
        return best;
    }

    private static boolean nearPlayer(World world, double x, double z) {
        for (PlayerRef p : new ArrayList<PlayerRef>(world.getPlayerRefs())) {
            try {
                Vector3d v = p.getTransform().getPosition();
                if (Math.hypot(x - v.x, z - v.z) <= 192) return true;
            } catch (RuntimeException ignored) {
                // no position yet
            }
        }
        return false;
    }

    private static boolean chunkLoaded(World world, double x, double z) {
        try {
            Ref<?> ref = world.getChunkStore().getChunkReference(ChunkUtil.indexChunkFromBlock(x, z));
            return ref != null && ref.isValid();
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ route

    private record Stop(double x, double y, double z, String label) {
    }

    private static final class Route {
        final List<Stop> stops;
        final String key;
        final String describe;

        Route(List<Stop> stops, String key, String describe) {
            this.stops = stops;
            this.key = key;
            this.describe = describe;
        }

        int nearestStop(double x, double z) {
            int best = 0;
            double bestD = Double.MAX_VALUE;
            for (int i = 0; i < stops.size(); i++) {
                double dx = stops.get(i).x - x, dz = stops.get(i).z - z;
                double d = dx * dx + dz * dz;
                if (d < bestD) {
                    bestD = d;
                    best = i;
                }
            }
            return best;
        }
    }

    /**
     * World thread. Lobby first, then the built player islands that have their owner online in this
     * world or a player within maxIslandDistance, ordered as a nearest-neighbour tour. With no such
     * island the balloons circle the lobby.
     */
    @Nullable
    private static Route buildRoute(World world, Config c) {
        IslandService svc = service;
        if (svc == null) return null;
        IslandPlot lobby;
        try {
            lobby = svc.registry().starter();
        } catch (RuntimeException e) {
            return null;
        }
        double range = Math.max(64, c.maxIslandDistance);
        List<double[]> players = new ArrayList<>();
        for (PlayerRef p : new ArrayList<PlayerRef>(world.getPlayerRefs())) {
            try {
                Vector3d v = p.getTransform().getPosition();
                players.add(new double[]{v.x, v.z});
            } catch (RuntimeException ignored) {
                // no position yet
            }
        }
        String worldUuid = null;
        try {
            worldUuid = String.valueOf(world.getWorldConfig().getUuid());
        } catch (RuntimeException ignored) {
            // no uuid
        }
        double h = c.heightAboveIslands;
        List<IslandPlot> candidates = new ArrayList<>();
        for (IslandPlot plot : svc.registry().allPlots()) {
            if (plot.isStarter() || !plot.built()) continue;
            double cx = plot.centerWorldX(), cz = plot.centerWorldZ();
            boolean ok = false;
            PlayerRef owner = IslandService.onlinePlayer(plot.ownerUuid());
            if (owner != null && owner.getWorldUuid() != null && worldUuid != null
                    && worldUuid.equals(String.valueOf(owner.getWorldUuid()))) {
                ok = true;
            }
            for (double[] p : players) {
                if (ok) break;
                double dx = p[0] - cx, dz = p[1] - cz;
                if (dx * dx + dz * dz <= range * range) ok = true;
            }
            if (ok) candidates.add(plot);
        }

        // Player-driven: only the island each player is at (nearest one within range), so balloons
        // drift around where people are instead of touring every island far away.
        List<IslandPlot> near = new ArrayList<>();
        for (double[] p : players) {
            IslandPlot best = null;
            double bestD = range * range;
            for (IslandPlot plot : svc.registry().allPlots()) {
                if (!plot.built() || plot.id().startsWith("portal-")) continue;
                double dx = p[0] - plot.centerWorldX(), dz = p[1] - plot.centerWorldZ();
                double d = dx * dx + dz * dz;
                if (d < bestD) {
                    bestD = d;
                    best = plot;
                }
            }
            if (best != null && !near.contains(best)) near.add(best);
        }
        if (near.size() == 1) {
            // one island: circle it, slowly, low enough to board at each stop
            IslandPlot one = near.get(0);
            // stays inside spawn range of a player standing anywhere near the middle (was 35% of width: never spawned on big islands)
            double r = Math.clamp(one.islandWidth() * 0.35, 30.0, 130.0);
            List<Stop> ring = new ArrayList<>();
            String label = one.isStarter() ? "the Starter Lobby" : one.ownerName() + "'s island";
            // fly above the real terrain (mountains reach far above the island base, the balloons were inside them)
            int sky = surfaceTop(one, one.centerWorldX(), one.centerWorldZ(), r + 40);
            for (int i = 0; i < 6; i++) {
                double a = Math.PI * 2 * i / 6.0;
                ring.add(new Stop(one.centerWorldX() + Math.cos(a) * r, sky + h,
                        one.centerWorldZ() + Math.sin(a) * r, label));
            }
            return new Route(ring, "ring@" + one.id() + "#h" + (int) h, "circling " + label);
        }
        if (!near.isEmpty()) {
            candidates = near;
            candidates.removeIf(IslandPlot::isStarter);
        }

        List<Stop> stops = new ArrayList<>();
        StringBuilder key = new StringBuilder();
        double lx = lobby.centerWorldX(), lz = lobby.centerWorldZ();
        double ly = lobby.topElevationY() + h;
        if (candidates.isEmpty()) {
            for (int i = 0; i < 6; i++) {
                double a = Math.PI * 2 * i / 6.0;
                stops.add(new Stop(lx + Math.cos(a) * LOBBY_CIRCLE_RADIUS, ly, lz + Math.sin(a) * LOBBY_CIRCLE_RADIUS,
                        "the Starter Lobby"));
            }
            return new Route(stops, "lobby-circle@" + (int) lx + "," + (int) lz + "," + (int) ly,
                    "circling the Starter Lobby");
        }
        stops.add(new Stop(lx, ly, lz, "the Starter Lobby"));
        key.append(lobby.id());
        // nearest-neighbour tour from the lobby
        double cx = lx, cz = lz;
        List<IslandPlot> left = new ArrayList<>(candidates);
        StringBuilder names = new StringBuilder("Starter Lobby");
        while (!left.isEmpty() && stops.size() <= MAX_ISLAND_STOPS) {
            IslandPlot best = null;
            double bestD = Double.MAX_VALUE;
            for (IslandPlot p : left) {
                double dx = p.centerWorldX() - cx, dz = p.centerWorldZ() - cz;
                double d = dx * dx + dz * dz;
                if (d < bestD) {
                    bestD = d;
                    best = p;
                }
            }
            left.remove(best);
            String label = best.ownerName() + "'s island";
            stops.add(new Stop(best.centerWorldX(), surfaceTop(best, best.centerWorldX(), best.centerWorldZ(), 60) + h, best.centerWorldZ(), label));
            key.append('|').append(best.id()).append('@').append(best.topElevationY());
            names.append(" > ").append(best.ownerName());
            cx = best.centerWorldX();
            cz = best.centerWorldZ();
        }
        names.append(" > back");
        return new Route(stops, key.toString() + "#h" + (int) h, names.toString());
    }

    // ------------------------------------------------------------------ state

    private static final class WorldBalloons {
        volatile World world;
        final List<Balloon> balloons = new java.util.concurrent.CopyOnWriteArrayList<>();
        volatile Route route;
        long routeBuiltAt;
        long lastTickAt;
        long lastSweepAt;
        final AtomicBoolean pending = new AtomicBoolean(false);
        final Map<java.util.UUID, Long> nextPassAt = new java.util.HashMap<>();
        final Map<java.util.UUID, Integer> passSide = new java.util.HashMap<>();
        final Map<java.util.UUID, double[]> lastPos = new java.util.HashMap<>();

        WorldBalloons(World world) {
            this.world = world;
        }
    }

    private static final class Balloon {
        volatile Ref<EntityStore> ref;
        double fromX, fromY, fromZ;
        volatile int target;
        double along;
        volatile double x, y, z;
        double baseY;
        double yaw;
        double heightOffset;
        double laneX, laneZ;
        double phase;
        volatile long dwellUntil;
        long nextSpawnTryAt;
        long bornAt;
        double dirX, dirZ, length;
        String role = ROLE;
        boolean lit;
    }

    // ------------------------------------------------------------------ config

    static final class Config {
        boolean enabled = true;
        int perWorld = 3;
        double scale = 4.0;
        double speed = 2.0;
        int heightAboveIslands = 30;
        int dwellSeconds = 20;
        int maxIslandDistance = 400;
        int passIntervalSec = 60;
        int firstPassDelaySec = 15;
        int passStartDistance = 260;
        int maxBalloons = 4;

        static Config load(Path file) {
            Config c = new Config();
            try {
                if (Files.exists(file)) {
                    JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                    c.enabled = b(root, "enabled", c.enabled);
                    c.perWorld = i(root, "perWorld", c.perWorld);
                    c.scale = d(root, "scale", c.scale);
                    c.speed = d(root, "speed", c.speed);
                    c.heightAboveIslands = i(root, "heightAboveIslands", c.heightAboveIslands);
                    c.dwellSeconds = i(root, "dwellSeconds", c.dwellSeconds);
                    c.maxIslandDistance = i(root, "maxIslandDistance", c.maxIslandDistance);
                    c.passIntervalSec = i(root, "passIntervalSec", c.passIntervalSec);
                    c.firstPassDelaySec = i(root, "firstPassDelaySec", c.firstPassDelaySec);
                    c.passStartDistance = i(root, "passStartDistance", c.passStartDistance);
                    c.maxBalloons = i(root, "maxBalloons", c.maxBalloons);
                }
            } catch (IOException | RuntimeException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read balloons.json; using defaults");
            }
            c.save(file);
            return c;
        }

        void save(Path file) {
            JsonObject root = new JsonObject();
            root.addProperty("enabled", enabled);
            root.addProperty("perWorld", perWorld);
            root.addProperty("scale", scale);
            root.addProperty("speed", speed);
            root.addProperty("heightAboveIslands", heightAboveIslands);
            root.addProperty("dwellSeconds", dwellSeconds);
            root.addProperty("maxIslandDistance", maxIslandDistance);
            root.addProperty("passIntervalSec", passIntervalSec);
            root.addProperty("firstPassDelaySec", firstPassDelaySec);
            root.addProperty("passStartDistance", passStartDistance);
            root.addProperty("maxBalloons", maxBalloons);
            try {
                Files.createDirectories(file.getParent());
                Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
                Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(root), StandardCharsets.UTF_8);
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not write balloons.json");
            }
        }

        private static int i(JsonObject p, String key, int def) {
            JsonElement e = p.get(key);
            return e != null && e.isJsonPrimitive() ? e.getAsInt() : def;
        }

        private static double d(JsonObject p, String key, double def) {
            JsonElement e = p.get(key);
            return e != null && e.isJsonPrimitive() ? e.getAsDouble() : def;
        }

        private static boolean b(JsonObject p, String key, boolean def) {
            JsonElement e = p.get(key);
            return e != null && e.isJsonPrimitive() ? e.getAsBoolean() : def;
        }
    }
}
