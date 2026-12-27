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
 * (NonSerialized). One daemon scheduler posts a tick to each sky world's thread 20 times per second
 * (steady nanoTime clock, eased speed changes) and the tick moves the balloons through the NPC
 * (moveTo), like the sky whales. While a player is near, the basket gets an invisible solid floor and
 * walls (BalloonDeck). Untracked Sky_Balloon NPCs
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

    /**
     * 20 position updates per second (like the sky whales): at 4 per second the client's interpolation
     * could not hide the steps and the balloons looked jumpy while moving.
     */
    private static final long TICK_MS = 50L;
    private static final long KEEP_LOADED_MS = 1_000L;   // chunk hold refresh per balloon (not every tick)
    /** Visible basket floor top in model units (Basket_Floor: y 0..2). */
    private static final double BASKET_FLOOR_TOP_UNITS = 2.0;
    /** Inner half width of the basket in model units (the walls' inner faces are at +-22). */
    private static final double BASKET_INNER_HALF_UNITS = 22.0;
    // walkable basket: barrier blocks while a player is within DECK_ACTIVE_RANGE; the balloon slows to
    // deckSpeed, stops bobbing and settles its basket floor onto the barrier floor within DECK_HOLD_RANGE
    private static final double DECK_ACTIVE_RANGE = 72.0;
    private static final double DECK_HOLD_RANGE = 32.0;
    /** A player counts as aboard this long after they were last seen standing on the deck / in the basket. */
    private static final long ABOARD_GRACE_MS = 1_500L;
    /** "Above your head": horizontally within the basket's half width plus this, and at most OVERHEAD_BELOW blocks under it. */
    private static final double OVERHEAD_MARGIN = 6.0;
    private static final double OVERHEAD_BELOW = 48.0;
    private static final double SPEED_RAMP_PER_S = 1.5;   // blocks/s per second: no sudden speed changes
    private static final double DECK_BRAKE_PER_S = 6.0;
    private static final double ALIGN_PER_S = 0.8;        // basket settling onto the floor takes ~1.2 s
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
    /**
     * Spawn / despawn only outside every player's entity view range (EntityViewer.viewRadiusBlocks,
     * the client's view radius in chunks * 32, capped by MaxViewRadius) plus this margin.
     */
    private static final double HIDE_MARGIN = 16.0;
    /** New passes start this far beyond the player's view range (just out of sight). */
    private static final double SPAWN_BEYOND_VIEW = 32.0;
    /** Used when a player's view range cannot be read. */
    private static final int DEFAULT_VIEW = 384;
    /**
     * Engine limit for seeing an entity: the tracker shows it only within the player's view radius
     * (EntityViewer.viewRadiusBlocks = view radius in chunks * 32, server MaxViewRadius is at most 32
     * chunks = 1024 blocks) AND while its bounding box's largest side >= ENTITY_LOD_RATIO (3.5e-5) * dist^2
     * (VisibilityGrid.scanCell). The balloon's hitbox now covers the whole model (3.55 blocks tall per scale
     * unit, 42.6 at scale 12), so it passes the LOD test out to ~1100 blocks: the view radius is the limit.
     */
    private static final int MAX_SPAWN_VIEW = 1024;
    /**
     * Hitbox height in blocks per scale unit, for the LOD check in the log. The hitbox spans Y 0.6..3.55
     * (burner and envelope only, starting above the basket rim) so it never blocks players standing in
     * the basket; 2.95 * 12 = 35 blocks still keeps it visible out to ~1000 blocks.
     */
    private static final double MODEL_HEIGHT_PER_SCALE = 2.95;
    private static final long LIFETIME_MS = 12 * 60_000L;
    private static final int MAX_PER_WORLD = 6;
    /** Server-wide cap over all sky worlds (public server performance). */
    private static final int MAX_SERVER_TOTAL = 12;

    private static int totalBalloons() {
        int n = 0;
        for (WorldBalloons w : WORLDS.values()) n += w.balloons.size();
        return n;
    }
    private static final int MAX_NEAR_PLAYER = 3;
    private static final double NEAR_PLAYER = 200.0;
    private static final double SPACING = 120.0;          // min distance between balloons at launch
    /** Minimum height of a pass above the player's feet (was 4: raised by 30). */
    private static final double MIN_ABOVE_PLAYER = 34.0;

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
        BalloonDeck.init(plugin.getDataDirectory());
        paused = false;
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Balloons");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(BalloonService::tick, 4_000L, TICK_MS, TimeUnit.MILLISECONDS);
        LOG.at(Level.INFO).log("[SkyIslands] Hot-air balloons " + (config.enabled ? "enabled" : "disabled")
                + " (" + config.perWorld + " per sky world, speed " + config.speed + ", "
                + config.heightAboveIslands + " blocks above the islands, scale " + config.scale
                + ", engine LOD keeps it visible to ~" + (int) Math.sqrt(MODEL_HEIGHT_PER_SCALE * clampScale(config) / 3.5e-5)
                + " blocks; spawns just beyond each player's view radius, max " + MAX_SPAWN_VIEW + ")."
                + " Caps: " + MAX_PER_WORLD + " per world, " + MAX_NEAR_PLAYER + " near any player (shared by nearby players), "
                + MAX_SERVER_TOTAL + " server-wide.");
    }

    /** Plugin shutdown: stop the scheduler and remove every balloon. */
    public static void stop() {
        ScheduledExecutorService s = scheduler;
        scheduler = null;
        if (s != null) s.shutdownNow();
        // basket block positions on disk first: if the worlds stop before the removal below runs,
        // the next start removes the blocks
        BalloonDeck.saveNow(true);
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

    /** Live flight speed change (blocks/s, 0 stops them for testing), saved to balloons.json. */
    @Nonnull
    public static String setSpeed(double v) {
        Config c = config;
        c.speed = clampSpeed(v);
        if (configFile != null) c.save(configFile);
        return c.speed <= 0.0
                ? "Hot-air balloons stopped (speed 0, saved); no new passes are launched until the speed is above 0."
                : "Hot-air balloons now fly at " + c.speed + " blocks/s (saved).";
    }

    private static double clampSpeed(double v) {
        return Double.isNaN(v) ? 0.0 : Math.max(0.0, Math.min(20.0, v));
    }

    /** Respawns the balloons now in every sky world with players (and lifts a pause from 'clear'). */
    @Nonnull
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
        return "Removing " + n + " balloon(s). Automatic launching is paused until '/iadmin balloons spawn'.";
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
                        + (b.deckHold ? " (player at its basket)" : "")
                        + (b.deck.active() ? ", basket floor solid" : "") + state);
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
        // monotonic clock: wall-clock adjustments must never make the balloons jump
        long nano = System.nanoTime();
        double dt = wb.lastTickNanos == 0L ? TICK_MS / 1000.0 : Math.min(0.5, (nano - wb.lastTickNanos) / 1e9);
        wb.lastTickNanos = nano;
        wb.simSec += dt;

        // Straight passes along the cardinal axes (Sam: no circling, no diagonals). Each player gets one
        // every passIntervalSec. The balloon starts just outside that player's entity view range (the
        // engine's tracker radius = view radius in chunks * 32), AHEAD of them when they are moving,
        // and flies toward them so its path passes 40-80 blocks to their side at eye level to +40.
        List<PlayerRef> players = new ArrayList<>(world.getPlayerRefs());
        List<PInfo> infos = new ArrayList<>();
        Set<java.util.UUID> online = new HashSet<>();
        java.util.concurrent.ThreadLocalRandom rnd = java.util.concurrent.ThreadLocalRandom.current();
        long interval = Math.clamp(c.passIntervalSec, 20, 120) * 1000L;
        double speed = clampSpeed(c.speed);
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
            double[] vel = wb.vel.computeIfAbsent(id, k -> new double[2]);
            double[] last = wb.lastPos.put(id, new double[]{v.x, v.z});
            if (last != null && Math.hypot(v.x - last[0], v.z - last[1]) > 600) {
                wb.nextPassAt.put(id, now + Math.max(5, c.firstPassDelaySec) * 1000L);   // teleported
                vel[0] = 0;
                vel[1] = 0;
            } else if (last != null && dt > 0) {
                // smoothed horizontal velocity (2.5 s time constant, whatever the update rate)
                double a = 1.0 - Math.exp(-dt / 2.5);
                vel[0] += a * ((v.x - last[0]) / dt - vel[0]);
                vel[1] += a * ((v.z - last[1]) / dt - vel[1]);
            }
            infos.add(new PInfo(p, id, v.x, v.y, v.z, vel[0], vel[1], effectiveView(viewRadius(store, p))));
        }
        for (PInfo pi : infos) {
            java.util.UUID id = pi.id;
            PlayerRef p = pi.ref;
            double[] vel = {pi.vx, pi.vz};
            Long due = wb.nextPassAt.get(id);
            if (due == null) {
                wb.nextPassAt.put(id, now + Math.clamp(c.firstPassDelaySec, 5, 20) * 1000L);
                continue;
            }
            if (now < due) continue;
            if (speed <= 0.0) {   // stopped for testing: a new pass would never arrive
                wb.nextPassAt.put(id, now + 5_000L);
                continue;
            }
            if (wb.balloons.size() >= Math.clamp(c.maxBalloons, 1, MAX_PER_WORLD) || totalBalloons() >= MAX_SERVER_TOTAL) {
                wb.nextPassAt.put(id, now + 10_000L);   // world full: try again soon
                continue;
            }
            int nearMe = 0;
            for (Balloon o : wb.balloons) {
                if (Math.hypot(o.x - pi.x, o.z - pi.z) <= pi.view + 150) nearMe++;
            }
            if (nearMe >= MAX_NEAR_PLAYER) {
                wb.nextPassAt.put(id, now + 10_000L);
                continue;
            }
            Balloon nb = null;
            for (int k = 0; k < 4 && nb == null; k++) {
                Balloon cand = newPass(c, pi, speed, now, k);
                if (cand == null) continue;
                if (!hiddenFromAll(infos, cand.x, cand.z, HIDE_MARGIN + halfWidth(c))) continue;
                boolean crowded = false;
                for (Balloon o : wb.balloons) {
                    if (Math.hypot(o.x - cand.x, o.z - cand.z) < SPACING) crowded = true;
                }
                if (crowded) continue;
                nb = cand;
            }
            if (nb == null) {
                wb.nextPassAt.put(id, now + 10_000L);
                continue;
            }
            wb.nextPassAt.put(id, now + interval);
            LOG.at(Level.INFO).log("[SkyIslands] Balloon " + nb.role + " launched in " + world.getName() + " at "
                    + (int) nb.x + ", " + (int) nb.baseY + ", " + (int) nb.z + " (" + (int) Math.hypot(nb.x - pi.x, nb.z - pi.z)
                    + " blocks from " + p.getUsername() + ", whose entity view range is " + pi.view
                    + "; player speed " + String.format(java.util.Locale.ROOT, "%.1f", Math.hypot(vel[0], vel[1]))
                    + " b/s; passes ~" + (int) nb.passLateral + " blocks to their side in ~" + (int) (nb.crossAlong / speed) + " s)");
            wb.balloons.add(nb);
        }
        wb.nextPassAt.keySet().retainAll(online);
        wb.lastPos.keySet().retainAll(online);
        wb.vel.keySet().retainAll(online);

        float scale = clampScale(c);
        double hideMargin = HIDE_MARGIN + halfWidth(c);
        boolean night = isNight(store);
        double floorOff = BASKET_FLOOR_TOP_UNITS / 64.0 * scale;
        double deckSpeed = Math.max(0.0, Math.min(speed, c.deckSpeed));
        for (Balloon b : wb.balloons) {
            boolean present = b.ref != null && b.ref.isValid();
            // eased cruise speed: walking pace while a player is at the basket, 0 when stopped by an admin
            double target = b.test ? Math.min(b.speedOverride, speed) : speed;
            // walking pace while a player approaches the basket, so they can climb in; once someone
            // stands in the basket it eases back up to cruise speed (the basket carries them along)
            boolean slow = b.deckHold && !b.aboard;
            if (slow) target = Math.min(target, deckSpeed);
            if (Double.isNaN(b.curSpeed)) b.curSpeed = target;
            double step = (slow && b.curSpeed > target ? DECK_BRAKE_PER_S : SPEED_RAMP_PER_S) * dt;
            b.curSpeed += Math.max(-step, Math.min(step, target - b.curSpeed));
            // do not fly the path "virtually" before the entity first exists: it used to creep into view
            // with nothing there, then could never spawn because a player was too close
            if (present || b.spawnedOnce) b.along += b.curSpeed * dt;
            b.x = b.fromX + b.dirX * b.along;
            b.z = b.fromZ + b.dirZ * b.along;
            // the bob clock stands still while the basket is held; the basket floor settles exactly onto
            // the top of the barrier floor (whole block height) so players stand on what they see
            if (!b.deckHold) b.ownSec += dt;
            double alignTarget = b.deckHold ? 1.0 : 0.0;
            double aStep = ALIGN_PER_S * dt;
            b.align += Math.max(-aStep, Math.min(aStep, alignTarget - b.align));
            double a = b.align * b.align * (3.0 - 2.0 * b.align);
            int floorTop = (int) Math.round(b.baseY + floorOff);
            double snap = floorTop - floorOff - b.baseY;
            double bob = BOB_AMPLITUDE * Math.sin(2.0 * Math.PI * b.ownSec / BOB_PERIOD_S + b.phase);
            b.y = b.baseY + bob * (1.0 - a) + snap * a;
            b.floorY = floorTop - 1;
            boolean ridden = false;
            try {
                ridden = present && RideService.hasRiders(b.ref);
            } catch (RuntimeException | LinkageError ignored) {
                // not ridden
            }
            // per-player view ranges: hidden = outside every player's entity view range
            boolean hidden = true;
            boolean wayOut = true;
            PInfo nearest = null;
            double far = Double.MAX_VALUE;
            for (PInfo pi : infos) {
                double d = Math.hypot(b.x - pi.x, b.z - pi.z);
                if (d <= pi.view + hideMargin) hidden = false;
                if (d <= pi.view + hideMargin + 150) wayOut = false;
                if (d < far) {
                    far = d;
                    nearest = pi;
                }
            }
            if (nearest != null && present && far <= 150 && now - b.lastPosLogAt >= 10_000L) {
                b.lastPosLogAt = now;
                double d3 = Math.sqrt((b.x - nearest.x) * (b.x - nearest.x) + (b.y - nearest.y) * (b.y - nearest.y)
                        + (b.z - nearest.z) * (b.z - nearest.z));
                LOG.at(Level.INFO).log(String.format(java.util.Locale.ROOT,
                        "[SkyIslands] Balloon %s entity at %.1f, %.1f, %.1f: %.0f blocks from %s (horizontal %.0f, height %+.0f; player at %.0f, %.0f, %.0f)",
                        b.role, b.x, b.y, b.z, d3, nearest.ref.getUsername(), far, b.y - nearest.y,
                        nearest.x, nearest.y, nearest.z));
            }
            if (!ridden && present && (b.deckHold || b.deck.occupied(store))) ridden = true;   // someone at / in the basket
            if (!ridden) {
                boolean done = false;
                String why = null;
                if (!b.spawnedOnce && !present && now - b.bornAt > 30_000L) {
                    done = true;
                    why = "could not spawn within 30 s";
                } else if (wayOut && (b.spawnedOnce || now - b.bornAt > 20_000L)) {
                    done = true;
                    why = "more than view range + 150 from every player";
                } else if (now - b.bornAt > LIFETIME_MS && hidden) {
                    done = true;
                    why = "lifetime over";
                } else if (b.along >= b.length) {
                    if (hidden) {
                        done = true;
                        why = "end of its pass, " + (int) b.along + " blocks flown";
                    } else {
                        b.length += 40;   // still in someone's view: keep drifting until it is out of sight
                    }
                }
                if (done) {
                    LOG.at(Level.INFO).log("[SkyIslands] Balloon removed (" + why + ") at " + (int) b.x + ", " + (int) b.z
                            + (far < Double.MAX_VALUE ? ", " + (int) far + " blocks from the nearest player" : ""));
                    wb.balloons.remove(b);
                    removeBalloon(store, b);
                    continue;
                }
            }
            if (!present) {
                if (b.ref != null) {
                    LOG.at(Level.INFO).log("[SkyIslands] Balloon entity went away at " + (int) b.x + ", " + (int) b.y + ", " + (int) b.z);
                    unregister(b.ref);
                    b.ref = null;
                    b.deck.clear();
                    b.deckHold = false;
                    b.aboard = false;
                    b.aboardUntil = 0L;
                }
                // load the area ahead of time so the balloon exists while still out of sight, then drifts in
                if (now - b.lastHoldAt >= KEEP_LOADED_MS) {
                    b.lastHoldAt = now;
                    com.skyislands.util.KeepLoaded.hold(b, world, b.x, b.y, b.z, b.dirX * 40, b.dirZ * 40);
                }
                // never pop into existence in front of a player. Only into a loaded AND ticking section:
                // spawned into a non-ticking section the engine stashes the entity in the section
                // ("Unable to handle non-spawned entity"), spawnEntity returns null and the copy only
                // comes back later as an untracked stray - so the balloon was never really there.
                // (a test balloon from '/iadmin balloons test' spawns in plain view on purpose)
                if (now >= b.nextSpawnTryAt && (hidden || b.test) && chunkLoaded(world, b.x, b.z)) {
                    b.nextSpawnTryAt = now + 1_000L;   // section still loading: look again soon
                    boolean ticking = com.skyislands.clouds.CloudService.ensureTicking(world, b.x, b.y, b.z);
                    com.skyislands.clouds.CloudService.ensureTicking(world, b.x + b.dirX * 32, b.y, b.z + b.dirZ * 32);
                    if (ticking) {
                        b.nextSpawnTryAt = now + RESPAWN_RETRY_MS;
                        b.ref = spawnBalloon(store, b, scale);
                        b.lit = false;
                        if (b.ref != null) {
                            b.spawnedOnce = true;
                            LOG.at(Level.INFO).log("[SkyIslands] Balloon " + b.role + (b.test ? " (test)" : "") + " spawned at "
                                    + (int) b.x + ", " + (int) b.y + ", " + (int) b.z + " (" + (int) far
                                    + " blocks from the nearest player" + (nearest != null ? ", whose entity view range is " + nearest.view : "") + ")");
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
            updateDeck(world, store, infos, b, scale);
            if (now - b.lastHoldAt >= KEEP_LOADED_MS) {
                b.lastHoldAt = now;
                com.skyislands.util.KeepLoaded.hold(b, world, b.x, b.y, b.z, b.dirX * 40, b.dirZ * 40);
            }
            if (b.lit != night) setLantern(store, b, night);
        }
        if (now - wb.lastSweepAt >= SWEEP_MS) {
            wb.lastSweepAt = now;
            sweepStrays(store, wb);
            BalloonDeck.cleanupLeftovers(world);
        }
        BalloonDeck.saveNow(false);
    }

    /**
     * World thread. Keeps the invisible basket floor and walls while a player is around, and sets
     * b.deckHold while a player who is not seated is close to (or in) the basket.
     */
    private static void updateDeck(World world, Store<EntityStore> store, List<PInfo> infos, Balloon b, float scale) {
        double top = b.floorY + 1;
        double half = BASKET_INNER_HALF_UNITS / 64.0 * scale;
        boolean active = false, hold = false;
        for (PInfo v : infos) {
            double h = Math.hypot(v.x - b.x, v.z - b.z);
            double dy = v.y - top;
            if (h <= DECK_ACTIVE_RANGE && Math.abs(dy) <= DECK_ACTIVE_RANGE) active = true;
            // slow down only while the basket is above the player's head: the player stands (or flies)
            // under it, no higher than the basket floor, at most OVERHEAD_BELOW blocks below it
            if (h <= half + OVERHEAD_MARGIN && dy <= 1.0 && dy >= -OVERHEAD_BELOW) {
                boolean seated;
                try {
                    seated = RideService.isRiding(v.ref());
                } catch (RuntimeException | LinkageError e) {
                    seated = false;
                }
                if (!seated) hold = true;
            }
        }
        boolean aboard = false;
        try {
            b.deck.update(world, store, active, b.x, b.z, b.floorY, half);
            // stays "aboard" for a moment after the last check, so one missed tick (a jump, a step
            // between floor blocks) doesn't brake hard and then slowly speed up again
            long nowMs = System.currentTimeMillis();
            if (active && b.deck.occupied(store)) b.aboardUntil = nowMs + ABOARD_GRACE_MS;
            aboard = nowMs < b.aboardUntil;
            if (aboard) hold = true;
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Balloon basket floor update failed");
        }
        b.deckHold = hold;
        b.aboard = aboard;
        if (active) autoSeat(store, b);
    }

    /** Seats players standing in the basket (smooth ride; see RideService.autoSeat). */
    private static void autoSeat(Store<EntityStore> store, Balloon b) {
        if (b.ref == null || !b.ref.isValid()) return;
        try {
            RideService.autoSeat(store, b.ref, b.deck.standing(store), b.standingIds);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Balloon automatic seating failed");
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
                RideService.registerPlatform(VEHICLE_KIND, ref, seatOffset(scale), BOARD_RADIUS, BASKET_INNER_HALF_UNITS / 64.0 * scale);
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
        // same as the sky whales: move through the NPC (keeps its own position state in step with the
        // transform) and fall back to the raw transform; exact doubles, no rounding
        NPCComponent npc = store.getComponent(ref, NPCComponent.getComponentType());
        boolean moved = false;
        if (npc != null) {
            try {
                npc.moveTo(ref, b.x, b.y, b.z, store);
                moved = true;
            } catch (RuntimeException | AssertionError e) {
                // fall back to the transform below
            }
        }
        if (!moved && tc != null) tc.setPosition(new Vector3d(b.x, b.y, b.z));
        if (tc != null) tc.setRotation(rot);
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
        try {
            b.deck.clear();
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not remove a balloon basket floor");
        }
        b.deckHold = false;
        b.aboard = false;
        b.aboardUntil = 0L;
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

    /**
     * A straight cardinal pass toward the player. The balloon starts just outside the player's entity
     * view range, ahead of them when they move (the cardinal direction nearest to their heading), and
     * flies against their heading so the two meet; the path is offset 40-80 blocks to the side, with the
     * player's sideways drift until the meeting allowed for. attempt 0/1: best axis, either side;
     * 2/3: the two neighbouring axes.
     */
    @Nullable
    private static Balloon newPass(Config c, PInfo p, double speed, long now, int attempt) {
        java.util.concurrent.ThreadLocalRandom rnd = java.util.concurrent.ThreadLocalRandom.current();
        double pv = Math.hypot(p.vx, p.vz);
        double ux, uz;   // player's heading (random when standing or hovering)
        if (pv > 1.5) {
            ux = p.vx / pv;
            uz = p.vz / pv;
        } else {
            double a = rnd.nextDouble(Math.PI * 2);
            ux = Math.cos(a);
            uz = Math.sin(a);
        }
        // balloon flies along the cardinal axis nearest to -heading (no diagonals)
        double dx, dz;
        if (Math.abs(ux) >= Math.abs(uz)) {
            dx = -Math.signum(ux);
            dz = 0;
        } else {
            dx = 0;
            dz = -Math.signum(uz);
        }
        if (dx == 0 && dz == 0) dx = 1;
        if (attempt >= 2) {   // a neighbouring axis (rotate 90 degrees either way)
            double s = attempt == 2 ? 1 : -1;
            double ndx = -dz * s, ndz = dx * s;
            dx = ndx;
            dz = ndz;
        }
        double nx = -dz, nz = dx;   // the balloon's left
        double start = p.view + SPAWN_BEYOND_VIEW + halfWidth(c);
        // time until the balloon is level with the player, both moving: balloon pos along d = -start + speed*t,
        // player's = (v.d)*t
        double closing = Math.max(1.0, speed - (p.vx * dx + p.vz * dz));
        double t = Math.min(start / closing, 240.0);
        double side = (attempt % 2 == 0) == rnd.nextBoolean() ? 1 : -1;
        // the balloon is ~24 blocks wide at scale 12: pass further to the side than the old small one
        double lateral = side * rnd.nextDouble(60, 120);
        double drift = (p.vx * nx + p.vz * nz) * t;   // where the player will be, sideways, at the meeting
        if (Math.abs(drift) > 600) return null;
        Balloon b = new Balloon();
        b.bornAt = now;
        b.role = ROLES.get(rnd.nextInt(ROLES.size()));
        b.dirX = dx;
        b.dirZ = dz;
        b.passLateral = Math.abs(lateral);
        b.fromX = p.x - dx * start + nx * (lateral + drift);
        b.fromZ = p.z - dz * start + nz * (lateral + drift);
        b.crossAlong = speed * t;
        // flies on past the player until well out of sight behind them (extended while anyone still sees it)
        b.length = b.crossAlong + p.view + 120;
        b.along = 0;
        b.yaw = Math.atan2(dz, dx);
        b.phase = rnd.nextDouble(Math.PI * 2);
        // eye level to +40 above the player, but clear of the ground around the meeting point
        int top = Integer.MIN_VALUE;
        if (service != null) {
            for (double a = b.crossAlong - 90; a <= b.crossAlong + 90; a += 16) {
                double x = b.fromX + dx * a, z = b.fromZ + dz * a;
                for (IslandPlot plot : service.registry().plotsTouching((int) x - 8, (int) z - 8, (int) x + 8, (int) z + 8)) {
                    top = Math.max(top, surfaceTop(plot, x, z, 12));
                }
            }
        }
        // 30 blocks higher than before: 34-66 above the player, at least 42 above the terrain below
        double y = p.y + rnd.nextDouble(MIN_ABOVE_PLAYER, MIN_ABOVE_PLAYER + 32);
        if (top != Integer.MIN_VALUE) y = Math.max(y, top + 42);
        b.baseY = Math.min(310, Math.min(y, Math.max(300, p.y + MIN_ABOVE_PLAYER + 36)));
        b.x = b.fromX;
        b.z = b.fromZ;
        b.y = b.baseY;
        return b;
    }

    /** Entity view range of a player in blocks: the tracker's own radius (view radius in chunks * 32). */
    private static int viewRadius(Store<EntityStore> store, PlayerRef p) {
        try {
            Ref<EntityStore> r = p.getReference();
            if (r != null && r.isValid()) {
                var viewer = store.getComponent(r,
                        com.hypixel.hytale.server.core.modules.entity.tracker.EntityTrackerSystems.EntityViewer.getComponentType());
                if (viewer != null && viewer.viewRadiusBlocks > 0) return viewer.viewRadiusBlocks;
            }
        } catch (RuntimeException | LinkageError ignored) {
            // no viewer yet
        }
        return DEFAULT_VIEW;
    }

    /** View range used for spawning: real range, but never closer than 64 and never further than MAX_SPAWN_VIEW. */
    private static int effectiveView(int view) {
        return Math.clamp(view, 64, MAX_SPAWN_VIEW);
    }

    private static boolean hiddenFromAll(List<PInfo> infos, double x, double z, double margin) {
        for (PInfo pi : infos) {
            if (Math.hypot(x - pi.x, z - pi.z) <= pi.view + margin) return false;
        }
        return true;
    }

    /** Half the balloon's width in blocks (the model is 2 blocks wide per scale unit). */
    private static double halfWidth(Config c) {
        return clampScale(c);
    }

    private static float clampScale(Config c) {
        return (float) Math.max(0.5, Math.min(40.0, c.scale));
    }

    private record PInfo(PlayerRef ref, java.util.UUID id, double x, double y, double z, double vx, double vz, int view) {
    }

    /**
     * Admin test: a balloon 70 blocks in front of the player, at their eye level + 3, spawned at once in
     * plain view (drifts sideways at 1 block/s, then flies off and is removed like any other).
     */
    @Nonnull
    public static String spawnTest(@Nonnull java.util.UUID playerUuid) {
        if (scheduler == null) return "The balloon service is not running.";
        PlayerRef p = Universe.get().getPlayer(playerUuid);
        if (p == null) return "Run this as a player in a sky world.";
        World w = p.getWorldUuid() == null ? null : Universe.get().getWorld(p.getWorldUuid());
        if (w == null || !IslandService.isSkyWorld(w)) return "Run this in a sky world.";
        if (!config.enabled) return "Hot-air balloons are disabled in balloons.json.";
        paused = false;
        WorldBalloons wb = WORLDS.computeIfAbsent(w.getName(), k -> new WorldBalloons(w));
        wb.world = w;
        Vector3d pos;
        Vector3d look;
        try {
            pos = new Vector3d(p.getTransform().getPosition());
            look = new com.hypixel.hytale.math.vector.Transform(pos, p.getHeadRotation()).getDirection();
        } catch (RuntimeException e) {
            return "Could not read your position.";
        }
        double lx = look.x, lz = look.z, ll = Math.hypot(lx, lz);
        if (ll < 1e-3) {
            lx = 1;
            lz = 0;
        } else {
            lx /= ll;
            lz /= ll;
        }
        java.util.concurrent.ThreadLocalRandom rnd = java.util.concurrent.ThreadLocalRandom.current();
        Balloon b = new Balloon();
        b.test = true;
        b.bornAt = System.currentTimeMillis();
        b.role = ROLES.get(rnd.nextInt(ROLES.size()));
        b.dirX = -lz;   // sideways across the view
        b.dirZ = lx;
        b.fromX = pos.x + lx * 70;
        b.fromZ = pos.z + lz * 70;
        b.baseY = pos.y + 1.6 + 3;
        b.x = b.fromX;
        b.z = b.fromZ;
        b.y = b.baseY;
        b.speedOverride = 1.0;
        b.length = 300;
        b.yaw = Math.atan2(b.dirZ, b.dirX);
        b.phase = 0;
        wb.balloons.add(b);
        String where = String.format(java.util.Locale.ROOT, "%.0f, %.0f, %.0f", b.x, b.y, b.z);
        LOG.at(Level.INFO).log("[SkyIslands] Test balloon " + b.role + " requested by " + p.getUsername() + " at " + where
                + " (player at " + (int) pos.x + ", " + (int) pos.y + ", " + (int) pos.z + ")");
        return "Test balloon (" + b.role + ") spawning 70 blocks in front of you at " + where
                + ". It appears within a second; check the server log for 'Balloon ... spawned'.";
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
            lobby = com.skyislands.hub.Spots.lobby();   // Pull #58: where it is now
            if (lobby == null) return null;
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
            String label = one.isStarter() ? "the Starter Lobby" : com.skyislands.social.Visits.labelOr(one, one.ownerName() + "'s island");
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
            String label = com.skyislands.social.Visits.labelOr(best, best.ownerName() + "'s island");
            stops.add(new Stop(best.centerWorldX(), surfaceTop(best, best.centerWorldX(), best.centerWorldZ(), 60) + h, best.centerWorldZ(), label));
            key.append('|').append(best.id()).append('@').append(best.topElevationY()).append('~').append(label);
            names.append(" > ").append(label);   // batch 13 (item 41): the island's own name when it has one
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
        long lastTickNanos;
        double simSec;
        long lastSweepAt;
        final AtomicBoolean pending = new AtomicBoolean(false);
        final Map<java.util.UUID, Long> nextPassAt = new java.util.HashMap<>();
        final Map<java.util.UUID, Integer> passSide = new java.util.HashMap<>();
        final Map<java.util.UUID, double[]> lastPos = new java.util.HashMap<>();
        final Map<java.util.UUID, double[]> vel = new java.util.HashMap<>();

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
        volatile boolean spawnedOnce;
        boolean test;
        double speedOverride;
        long lastPosLogAt;
        double passLateral, crossAlong;
        double curSpeed = Double.NaN;   // eased flight speed (blocks/s)
        double ownSec;                  // bob clock (stands still while the basket is held)
        double align;                   // 0..1: basket floor settled onto the barrier floor
        int floorY;                     // barrier floor block height (its top is the basket floor)
        volatile boolean deckHold;      // a player (not seated) is near / in the basket
        volatile boolean aboard;        // a player (not seated) stands in the basket: back to cruise speed
        volatile long aboardUntil;      // epoch ms until which the mount counts as boarded
        /** Players seen standing in this basket last tick (for the automatic seating). */
        final Set<java.util.UUID> standingIds = new HashSet<>();
        long lastHoldAt;
        final BalloonDeck deck = new BalloonDeck();
    }

    // ------------------------------------------------------------------ config

    static final class Config {
        static final int CONFIG_VERSION = 3;
        boolean enabled = true;
        int perWorld = 3;
        double scale = 12.0;
        double speed = 5.0;
        int heightAboveIslands = 60;
        int dwellSeconds = 20;
        int maxIslandDistance = 400;
        int passIntervalSec = 40;
        int configVersion = CONFIG_VERSION;
        int firstPassDelaySec = 15;
        int passStartDistance = 260;
        int maxBalloons = 6;
        /** Flight speed (blocks/s) while a player who is not seated is near or in the basket. */
        double deckSpeed = 1.0;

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
                    c.speed = clampSpeed(c.speed);
                    c.deckSpeed = Math.max(0.0, Math.min(8.0, d(root, "deckSpeed", c.deckSpeed)));
                    int ver = i(root, "configVersion", 1);
                    if (ver < 2) {
                        // v2: passes start just outside the view range and fly toward the player, faster
                        c.speed = Math.max(c.speed, 5.0);
                        c.passIntervalSec = Math.min(c.passIntervalSec, 40);
                    }
                    if (ver < 3) {
                        // v3: balloons 3x bigger, 30 blocks higher
                        c.scale = Math.min(40.0, c.scale * 3.0);
                        c.heightAboveIslands += 30;
                        c.maxBalloons = Math.max(c.maxBalloons, MAX_PER_WORLD);
                    }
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
            root.addProperty("deckSpeed", deckSpeed);
            root.addProperty("configVersion", CONFIG_VERSION);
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
