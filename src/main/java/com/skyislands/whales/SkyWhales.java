package com.skyislands.whales;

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
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.Frozen;
import com.hypixel.hytale.server.core.entity.entities.Player;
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
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.logging.Level;

/**
 * Sky whales: single giant whales (internally still a "pod" of one) that rise over one horizon,
 * cross the populated part of the sky on one heading, and vanish over the other horizon once nobody
 * can see them any more. At most maxPods (4) per player (world cap = 4 x players in it), a new one per player about every 75 s
 * (passIntervalSec) and never two within 40 s in one world. They climb smoothly over islands on their
 * path (look-ahead) and the entity stays while any player is within ~1000 blocks. Each carries a rope-hung deck with an invisible Barrier
 * floor (DeckPlatform) players can stand on and are carried smoothly (velocity carry); the whale slows to\n * deckSpeed while a player is near it. Speed 0 (/iadmin whalespeed 0) makes every whale hover in place.
 * <p>
 * The whales are frozen NPCs (role Sky_Whale: no AI tick, no gravity) moved only by this class: one
 * daemon scheduler posts a tick to each sky world's thread at most 5 times per second. Pods far
 * away are simulated in memory ("dormant") and the entities appear once the chunk under a whale is
 * loaded. Whales are invulnerable, keep their scaled hitbox, drop nothing and are never saved with
 * the world (NonSerialized); stray Sky_Whale NPCs that this class does not track are removed by a
 * sweep. Settings live in whales.json in the plugin data folder.
 */
public final class SkyWhales {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    public static final String ROLE = "Sky_Whale";
    private static final String PREFIX = "[Sky Islands] ";
    // 20 position updates per second: at 5/s the 0.7-3 block steps arrived unevenly (scheduler delay +
    // world-thread queue) and the client showed them as a stutter/flicker
    private static final long TICK_MS = 50L;
    private static final long KEEP_LOADED_MS = 1_000L;   // chunk hold refresh per whale (not every tick)
    // crowding limits
    /** Whales per player in the world (Sam: 4 per player, not 4 per world); config maxPods, clamped to this. */
    private static final int MAX_WHALES_PER_PLAYER = 8;
    private static final double NEAR_PLAYER_RADIUS = 700.0;
    private static final double MIN_WHALE_SPACING = 60.0;   // between whales of different pods
    private static final double POD_PUSH_RANGE = 90.0;      // pods whose whales get this close drift apart
    private static final double POD_PUSH_SPEED = 4.0;       // blocks/s, lateral
    /**
     * Whale entities exist while within this (horizontal) distance of a player, capped by the player's
     * own view radius. The engine's entity tracker shows an entity up to the player's view radius
     * (chunks * 32, server MaxViewRadius) and, through its size LOD (thickness >= 3.5e-5 * dist^2),
     * up to about 1250 blocks for the scale-12 whale hitbox.
     */
    private static final double MAX_ENTITY_RANGE = 1000.0;
    private static final double DESPAWN_HYSTERESIS = 150.0; // removed only beyond range + this from everyone
    // island avoidance: look ahead along the path and climb over islands with this margin
    private static final double AVOID_LOOKAHEAD_S = 25.0;
    private static final double AVOID_MIN_LOOKAHEAD = 180.0;
    private static final double MAX_AVOID_CLIMB_PER_S = 10.0;
    private static final double VERTICAL_ACCEL = 2.5;       // blocks/s per second
    private static final double WORLD_TOP_Y = 296.0;        // whale origin cap (model reaches ~25 above it)
    private static final long AVOID_CHECK_MS = 250L;
    private static final long MAX_POD_LIFETIME_MS = 12 * 60_000L;
    private static final double SPEED_RAMP_PER_S = 2.0;     // blocks/s per second: no sudden speed jumps
    private static final double STALE_AIM = 700.0;
    private static final long SWEEP_MS = 5_000L;
    private static final long VISIBILITY_CHECK_MS = 3_000L;
    private static final long RESPAWN_RETRY_MS = 5_000L;
    private static final double AIM_SPREAD = 200.0;     // pods aim within this of the players' centroid
    private static final double MIN_HEADING_GAP = Math.toRadians(60.0);
    private static final double MAX_CLIMB_PER_S = 0.8;
    /** At least this long between two new whales in one world, whoever they are for. */
    private static final long WORLD_SPAWN_GAP_MS = 40_000L;
    /** A player's first whale comes this long after they arrive (plus up to 20 s). */
    private static final long FIRST_PASS_MS = 20_000L;
    private static final int MIN_PASS_INTERVAL_S = 45;
    // walkable deck: barrier floor while a player is within DECK_ACTIVE_RANGE of the deck; the whale
    // slows to deckSpeed and stops bobbing while a player (not seated) is within DECK_HOLD_RANGE
    private static final double DECK_ACTIVE_RANGE = 72.0;
    private static final double DECK_HOLD_RANGE = 32.0;
    /** A player counts as aboard this long after they were last seen standing on the deck / in the basket. */
    private static final long ABOARD_GRACE_MS = 1_500L;
    /** "Above your head": horizontally within the deck's half width plus this, and at most OVERHEAD_BELOW blocks under it. */
    private static final double OVERHEAD_MARGIN = 6.0;
    private static final double OVERHEAD_BELOW = 48.0;
    private static final double DECK_BRAKE_PER_S = 8.0;    // blocks/s per second when slowing for the deck
    private static final double BOB_AMPLITUDE = 2.5;
    private static final double BOB_PERIOD_S = 26.0;
    private static final double SWAY_AMPLITUDE = 3.0;
    private static final double SAFETY_ABOVE_TOPS = 25.0;
    private static final double RIDER_NEAR_WHALE = 40.0;
    private static final int FALLBACK_VIEW_CHUNKS = 12;
    /** Server-wide whale cap over all sky worlds: min(perPlayer x players, this). */
    private static final int MAX_SERVER_TOTAL = 24;

    private static IslandService service;
    private static Path configFile;
    private static volatile Config config = new Config();
    private static ScheduledExecutorService scheduler;
    private static volatile boolean paused;
    private static final Map<String, WorldWhales> WORLDS = new ConcurrentHashMap<>();

    private SkyWhales() {
    }

    // ------------------------------------------------------------------ lifecycle

    public static void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService islandService) {
        stop();
        service = islandService;
        configFile = plugin.getDataDirectory().resolve("whales.json");
        config = Config.load(configFile);
        DeckPlatform.init(plugin.getDataDirectory());
        paused = false;
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Whales");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(SkyWhales::tick, 3_000L, TICK_MS, TimeUnit.MILLISECONDS);
        LOG.at(Level.INFO).log("[SkyIslands] Sky whales " + (config.enabled ? "enabled" : "disabled")
                + " (single whales, at most " + perPlayerCap(config)
                + " per player in a sky world (shared by nearby players), server-wide cap min(" + perPlayerCap(config)
                + " x players, " + MAX_SERVER_TOTAL + "), scale " + config.scale + ", speed " + config.speed
                + ", deck speed " + config.deckSpeed + " while a player approaches, cruise speed once aboard).");
    }

    /** Plugin shutdown: stop the scheduler and remove every whale. */
    public static void stop() {
        ScheduledExecutorService s = scheduler;
        scheduler = null;
        if (s != null) s.shutdownNow();
        // deck floor positions on disk first: if the worlds stop before the removal below runs,
        // the next start removes the blocks
        DeckPlatform.saveNow(true);
        for (WorldWhales ww : WORLDS.values()) {
            try {
                ww.world.execute(() -> despawnAll(ww, true));
            } catch (RuntimeException ignored) {
                // world already shutting down; whales are NonSerialized so they are not saved
            }
        }
        WORLDS.clear();
    }

    // ------------------------------------------------------------------ admin API

    /**
     * Replaces the pods now in every sky world with players. For testing, the new pods start close
     * (about 250 blocks out) instead of beyond the horizon.
     */
    @Nonnull
    /** Live cruise speed change (blocks/s), saved to whales.json; applies to pods already in the sky. */
    public static String setSpeed(double v) {
        Config c = config;
        c.speed = Math.max(0.0, Math.min(30.0, v));   // 0 stops them (testing)
        if (configFile != null) c.save(configFile);
        return c.speed <= 0.0 ? "Sky whales are stopped: they hover in place (speed 0, saved)."
                : "Sky whales now cruise at " + c.speed + " blocks/s (saved).";
    }

    public static String spawnNow() {
        if (!config.enabled) return "Sky whales are disabled in whales.json.";
        if (scheduler == null) return "The sky whale service is not running.";
        paused = false;
        int worlds = 0;
        for (World w : Universe.get().getWorlds().values()) {
            if (!IslandService.isSkyWorld(w) || w.getPlayerCount() <= 0) continue;
            WorldWhales ww = WORLDS.computeIfAbsent(w.getName(), k -> new WorldWhales(w));
            ww.world = w;
            worlds++;
            w.execute(() -> {
                despawnAll(ww, true);
                ww.spawnClose = true;
            });
        }
        return worlds == 0 ? "No player is in a sky world."
                : "Calling a new sky whale in " + worlds + " world(s). It starts about 250 blocks out.";
    }

    /** Removes all whales and pauses automatic spawning until the next spawn command or restart. */
    @Nonnull
    public static String clearNow() {
        paused = true;
        int n = 0;
        for (WorldWhales ww : WORLDS.values()) {
            n += ww.whaleCount();
            try {
                ww.world.execute(() -> despawnAll(ww, true));
            } catch (RuntimeException ignored) {
                // world gone
            }
        }
        return "Removing " + n + " sky whale(s). Automatic spawning is paused until '/iadmin whales spawn'.";
    }

    @Nonnull
    public static List<String> status() {
        List<String> out = new ArrayList<>();
        Config c = config;
        out.add("Sky whales: " + (c.enabled ? "enabled" : "disabled") + (paused ? ", paused" : "")
                + ". Single whales, at most " + perPlayerCap(c) + " per player (world cap " + perPlayerCap(c) + " x players), one every "
                + c.passIntervalSec + " s per player, scale " + c.scale
                + ", speed " + c.speed + " blocks/s (" + c.deckSpeed + " near the deck), height " + c.minY + "-" + c.maxY + ".");
        if (WORLDS.isEmpty()) out.add("No sky world has whales.");
        for (WorldWhales ww : WORLDS.values()) {
            List<Pod> pods;
            synchronized (ww.pods) {
                pods = new ArrayList<>(ww.pods);
            }
            out.add(ww.world.getName() + ": " + pods.size() + " pod(s).");
            for (Pod p : pods) {
                int live = 0;
                for (Whale wh : p.whales) {
                    if (wh.ref != null && wh.ref.isValid()) live++;
                }
                String dist = Double.isNaN(p.nearestPlayer) ? "?" : String.valueOf((int) p.nearestPlayer);
                out.add("  Pod #" + p.id + ": " + p.whales.size() + " whales heading " + compass(p.heading)
                        + " at " + (int) p.x + ", " + (int) p.y + ", " + (int) p.z + "; " + dist
                        + " blocks from the nearest player; " + (p.passed ? "leaving" : "approaching")
                        + "; " + live + " visible, " + (p.whales.size() - live) + " dormant"
                        + (p.ridden ? "; carrying riders" : "") + (p.deckHold ? "; player at its deck" : "") + ".");
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ scheduler tick (scheduler thread)

    private static void tick() {
        try {
            Config c = config;
            Set<String> seen = new HashSet<>();
            for (World w : Universe.get().getWorlds().values()) {
                if (!IslandService.isSkyWorld(w)) continue;
                boolean wanted = c.enabled && !paused && w.getPlayerCount() > 0;
                WorldWhales existing = WORLDS.get(w.getName());
                if (!wanted) {
                    if (existing != null) {
                        WORLDS.remove(w.getName());
                        w.execute(() -> despawnAll(existing, true));
                    }
                    continue;
                }
                seen.add(w.getName());
                WorldWhales ww = existing != null ? existing : new WorldWhales(w);
                if (existing == null) WORLDS.put(w.getName(), ww);
                ww.world = w;
                if (!ww.pending.compareAndSet(false, true)) continue; // previous tick not run yet
                w.execute(() -> {
                    try {
                        tickWorld(ww, c, System.currentTimeMillis());
                    } catch (RuntimeException e) {
                        LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Sky whale tick failed in " + ww.world.getName());
                    } finally {
                        ww.pending.set(false);
                    }
                });
            }
            for (String name : new ArrayList<>(WORLDS.keySet())) {
                if (!seen.contains(name) && !Universe.get().getWorlds().containsKey(name)) WORLDS.remove(name);
            }
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Sky whale scheduler tick failed");
        }
    }

    // ------------------------------------------------------------------ world thread

    /** A player position with that player's view distance in blocks. */
    private record Viewer(PlayerRef ref, double x, double y, double z, double viewBlocks) {
    }

    private static void tickWorld(WorldWhales ww, Config c, long now) {
        World world = ww.world;
        Store<EntityStore> store = world.getEntityStore().getStore();
        // monotonic clock: wall-clock adjustments must never make the whales jump
        long nano = System.nanoTime();
        double dt = ww.lastTickNanos == 0L ? TICK_MS / 1000.0 : Math.min(0.5, (nano - ww.lastTickNanos) / 1e9);
        ww.lastTickNanos = nano;
        ww.simSec += dt;
        double tSec = ww.simSec;

        List<Viewer> viewers = viewers(world);
        if (viewers.isEmpty()) return;
        double speed = Math.max(0.0, Math.min(30.0, c.speed));   // 0: whales hover in place
        int worldCap = perPlayerCap(c) * viewers.size();
        // server-wide cap (public server performance): min(perPlayer x sky players, MAX_SERVER_TOTAL);
        // whales in other worlds use up part of it
        int skyPlayers = 0, otherWhales = 0;
        for (WorldWhales o : WORLDS.values()) {
            try {
                skyPlayers += Math.max(0, o.world.getPlayerCount());
            } catch (RuntimeException ignored) {
                // world going away
            }
            if (o != ww) otherWhales += o.whaleCount();
        }
        int serverCap = Math.min(perPlayerCap(c) * Math.max(skyPlayers, viewers.size()), MAX_SERVER_TOTAL);
        worldCap = Math.max(0, Math.min(worldCap, serverCap - otherWhales));

        // admin "spawn": one pod close in front of the players right now
        if (ww.spawnClose) {
            int room = worldCap - ww.whaleCount();
            if (room > 0) {
                addPod(ww, newPod(ww, viewers, c, true, null, cardinalHeading(), 1), "called by an admin");
                ww.lastSpawnAt = now;
            }
        }
        ww.spawnClose = false;
        schedulePasses(ww, viewers, c, now, speed, worldCap);

        boolean checkVisibility = now - ww.lastVisibilityCheckAt >= VISIBILITY_CHECK_MS;
        if (checkVisibility) ww.lastVisibilityCheckAt = now;

        List<Pod> podList = new ArrayList<>(ww.pods);
        separatePods(podList, dt);
        for (Pod p : podList) {
            // out of everyone's sight: cruise faster so passes arrive within a minute or two;
            // the speed eases toward the target instead of jumping (a 4x jump looked like a skip)
            double target = p.hidden ? speed * FAST_FACTOR : speed;
            if (now - p.lastAvoidAt >= AVOID_CHECK_MS) {
                p.lastAvoidAt = now;
                computeAvoid(p, Math.max(speed, Double.isNaN(p.curSpeed) ? speed : p.curSpeed), c);
            }
            // a player near the deck (not seated): walking pace, so they can land on it. Once someone
            // stands on the deck the whale eases back up to cruise speed (the deck carries them by velocity).
            boolean hold = false, aboard = false;
            for (Whale wh : p.whales) {
                if (wh.deckHold && !hold) p.deckAlign = wh.y - p.y + deckTopOffset((float) c.scale);
                hold |= wh.deckHold;
                aboard |= wh.aboard;
            }
            p.deckHold = hold;
            boolean slow = hold && !aboard;
            if (slow) target = Math.min(target, Math.max(0.0, Math.min(speed, c.deckSpeed)));
            if (Double.isNaN(p.curSpeed)) p.curSpeed = target;
            double step = (slow && p.curSpeed > target ? DECK_BRAKE_PER_S : SPEED_RAMP_PER_S) * dt;
            p.curSpeed += Math.max(-step, Math.min(step, target - p.curSpeed));
            movePod(p, p.curSpeed, dt, tSec, c);
            for (Whale wh : p.whales) {
                if (!p.deckHold) wh.ownSec += dt;   // bob/sway clock stands still while the deck is held
                double px = wh.x, pz = wh.z;
                placeWhale(p, wh, wh.ownSec);
                // the whale's (= its deck's) horizontal velocity this tick: the deck carries players with it
                if (wh.hasPrev && dt > 1e-3) {
                    double vx = (wh.x - px) / dt, vz = (wh.z - pz) / dt;
                    if (Math.hypot(vx, vz) > 40.0) vx = vz = 0.0;   // a jump, not motion
                    wh.vx = vx;
                    wh.vz = vz;
                }
                wh.hasPrev = true;
                if (wh.ref != null && wh.ref.isValid() && !withinEntityRange(viewers, wh.x, wh.z, DESPAWN_HYSTERESIS)
                        && !safeHasRiders(wh.ref)) {
                    // far beyond what anyone can see: drop the entity, the slot flies on in memory
                    removeWhale(store, wh);
                    wh.nextSpawnTryAt = 0L;
                    continue;
                }
                if (wh.ref == null || !wh.ref.isValid()) {
                    if (wh.ref != null) {
                        LOG.at(Level.INFO).log("[SkyIslands] Sky whale entity of pod #" + p.id + " went away "
                                + (now - wh.spawnedAt) / 1000 + " s after spawning (chunk unloaded or removed by the engine), "
                                + (int) nearestViewer(viewers, wh.x, wh.z) + " blocks from the nearest player, chunk loaded " + chunkLoaded(world, wh.x, wh.z));
                        wh.nextSpawnTryAt = 0L;   // put it back right away if a player can still see the spot
                        safeUnregister(wh.ref);
                        wh.ref = null;
                        wh.deck.clear();
                        wh.deckHold = false;
                        wh.aboard = false;
                        wh.aboardUntil = 0L;
                    }
                    // Only make the entity where a player has the area loaded: spawning into an unloaded
                    // chunk returns no ref ("non-spawned entity") and stores the whale in the chunk,
                    // which piled up duplicates that all appeared at once later.
                    // load the section first so the engine takes the spawn out at the edge of view (in the haze)
                    if (withinEntityRange(viewers, wh.x, wh.z, 64.0) && now - wh.lastHoldAt >= KEEP_LOADED_MS) {
                        wh.lastHoldAt = now;
                        com.skyislands.util.KeepLoaded.hold(wh, world, wh.x, wh.y, wh.z, Math.cos(p.heading) * 40, Math.sin(p.heading) * 40);
                    }
                    // first appearance: never pop in near a player (>= MIN_SPAWN_DIST from everyone); a whale
                    // that was already shown and lost its entity comes back right away wherever it is.
                    // Never next to another pod's whale. The section must be ticking or the engine defers the spawn.
                    if (now >= wh.nextSpawnTryAt && withinEntityRange(viewers, wh.x, wh.z, 0.0)
                            && (wh.everSpawned || nearestViewer(viewers, wh.x, wh.z) >= MIN_SPAWN_DIST)
                            && chunkLoaded(world, wh.x, wh.z)
                            && tickSection(world, wh.x, wh.y, wh.z)
                            && !liveWhaleNear(podList, p, wh.x, wh.y, wh.z, MIN_WHALE_SPACING)) {
                        wh.nextSpawnTryAt = now + RESPAWN_RETRY_MS;
                        // the engine may hand back a new ref for the same NPC: adopt one near this slot before spawning another
                        Ref<EntityStore> found = adoptNearby(store, ww, wh);
                        if (found != null) {
                            wh.ref = found;
                            wh.everSpawned = true;
                            LOG.at(Level.INFO).log("[SkyIslands] Re-attached a sky whale of pod #" + p.id);
                        } else {
                            wh.ref = spawnWhale(store, wh, p.heading, (float) c.scale);
                            wh.spawnedAt = now;
                            if (wh.ref != null) wh.everSpawned = true;
                            if (wh.ref == null) {
                                wh.nextSpawnTryAt = now + 15_000L;   // deferred by the engine: never double-spawn
                                ww.deferred++;
                            }
                        }
                    }
                    continue;
                }
                // Keep the section the whale is in, and the ones it is about to enter, TICKING before it
                // moves there. SectionUnloadingSystem stops ticking every section that is not "hot" for
                // some player once its active timer runs out, even keep-loaded ones, and an entity in (or
                // moving into) a non-ticking section is unloaded: the whale vanished 230-270 blocks out
                // and popped back later. Resetting the timer every tick keeps them all running.
                double fx = Math.cos(p.heading), fz = Math.sin(p.heading);
                double deckY = wh.y + deckTopOffset((float) c.scale) - 2.0;
                tickSection(world, wh.x, wh.y, wh.z);
                tickSection(world, wh.x + fx * 24, wh.y, wh.z + fz * 24);
                tickSection(world, wh.x, wh.y + 8, wh.z);
                tickSection(world, wh.x, deckY, wh.z);
                tickSection(world, wh.x + fx * 24, deckY, wh.z + fz * 24);
                applyTransform(store, wh, p.heading);
                updateDeck(world, store, viewers, wh, (float) c.scale, !"teleport".equals(c.deckCarry));
                // keep the sections under (and ahead of) the whale loaded, or the engine unloads them
                if (now - wh.lastHoldAt >= KEEP_LOADED_MS) {
                    wh.lastHoldAt = now;
                    com.skyislands.util.KeepLoaded.hold(wh, world, wh.x, wh.y, wh.z, fx * 40, fz * 40);
                }
            }
            if (checkVisibility && checkPod(ww, p, viewers, store, c, speed)) {
                ww.pods.remove(p);
                ww.lastHeadings.add(p.heading);
                while (ww.lastHeadings.size() > 3) ww.lastHeadings.remove(0);
                for (Whale wh : p.whales) removeWhale(store, wh);
                LOG.at(Level.INFO).log("[SkyIslands] Sky whale pod #" + p.id + " left " + world.getName()
                        + " over the horizon at " + (int) p.x + ", " + (int) p.z);
            }
        }

        if (now - ww.lastSweepAt >= SWEEP_MS) {
            ww.lastSweepAt = now;
            sweepStrays(store, ww);
            DeckPlatform.cleanupLeftovers(world);
        }
        DeckPlatform.saveNow(false);
    }

    /**
     * World thread. Keeps the invisible floor under the whale's deck while a player is around, and
     * sets wh.deckHold while a player who is not seated is close to (or on) the deck.
     */
    private static void updateDeck(World world, Store<EntityStore> store, List<Viewer> viewers, Whale wh, float scale,
                                   boolean velocityCarry) {
        double top = wh.y + deckTopOffset(scale);
        double half = deckHalf(scale);
        boolean active = false, hold = false;
        for (Viewer v : viewers) {
            double h = Math.hypot(v.x - wh.x, v.z - wh.z);
            double dy = v.y - top;
            if (h <= DECK_ACTIVE_RANGE && Math.abs(dy) <= DECK_ACTIVE_RANGE) active = true;
            // slow down only while the deck is above the player's head: the player stands (or flies)
            // under it, no higher than the deck, at most OVERHEAD_BELOW blocks below it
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
            wh.deck.update(world, store, active, wh.x, top, wh.z, half, wh.vx, wh.vz, velocityCarry);
            // stays "aboard" for a moment after the last check, so one missed tick (a jump, a step
            // between floor blocks) doesn't brake hard and then slowly speed up again
            long nowMs = System.currentTimeMillis();
            if (active && wh.deck.occupied(store)) wh.aboardUntil = nowMs + ABOARD_GRACE_MS;
            aboard = nowMs < wh.aboardUntil;
            if (aboard) hold = true;
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Sky whale deck floor update failed");
        }
        wh.deckHold = hold;
        wh.aboard = aboard;
        // smooth rides: players standing on the deck are seated (game mount) instead of carried by the floor
        if (active && wh.ref != null && wh.ref.isValid()) {
            try {
                RideService.autoSeat(store, wh.ref, wh.deck.standing(store), wh.standingIds);
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Sky whale automatic seating failed");
            }
        }
    }

    /** Half the deck's width in blocks: it's 32 model units square. */
    private static double deckHalf(float scale) {
        return 16.0 * scale / 64.0;
    }

    /** Height of the deck's walking surface above the whale's origin, in blocks (negative: below). */
    private static float deckTopOffset(float scale) {
        return seatOffset(scale).y;
    }

    /** Players in this world with their positions and view distances (world thread). */
    private static List<Viewer> viewers(World world) {
        int serverMax = FALLBACK_VIEW_CHUNKS;
        try {
            int m = HytaleServer.get().getConfig().getMaxViewRadius();
            if (m > 0) serverMax = m;
        } catch (RuntimeException ignored) {
            // keep fallback
        }
        List<Viewer> out = new ArrayList<>();
        for (PlayerRef p : new ArrayList<PlayerRef>(world.getPlayerRefs())) {
            try {
                Vector3d v = p.getTransform().getPosition();
                int chunks = serverMax;
                try {
                    Player pl = p.getComponent(Player.getComponentType());
                    if (pl != null && pl.getViewRadius() > 0) chunks = Math.min(serverMax, pl.getViewRadius());
                } catch (RuntimeException ignored) {
                    // use the server maximum
                }
                out.add(new Viewer(p, v.x, v.y, v.z, Math.max(2, chunks) * (double) ChunkUtil.SIZE));
            } catch (RuntimeException ignored) {
                // no position yet
            }
        }
        return out;
    }

    private static final double PASS_NEAR = 100.0;     // a pass crosses within this of the player (overhead/near)
    private static final double SHARE_NEAR = 300.0;    // a pod already flying this close (soon) counts as a pass
    private static final double SHARE_AHEAD_S = 120.0;
    private static final String[] SIDE_NAMES = {"north", "east", "south", "west"};
    private static final double FAST_BEYOND = 550.0;
    private static final double SPAWN_NEAR_MAX = 236.0;
    /** Never make (or adopt) a whale closer than this to any player: they come in from the haze (Sam). */
    private static final double MIN_SPAWN_DIST = 205.0;   // just inside where the engine drops entities (~245 blocks)
    private static final double FAST_FACTOR = 4.0;
    private static final double TELEPORT_JUMP = 600.0;

    private static void addPod(WorldWhales ww, @Nullable Pod p, String why) {
        if (p == null) return;
        ww.pods.add(p);
        LOG.at(Level.INFO).log("[SkyIslands] Sky whale pod #" + p.id + " (" + p.whales.size() + ") enters "
                + ww.world.getName() + " heading " + compass(p.heading) + " from " + (int) p.x + ", " + (int) p.z
                + " (" + why + ")");
    }

    /**
     * Every player gets a pod passing over or near them about every passIntervalSec (+-30 s),
     * from a different cardinal side each time (N, E, S, W in turn). A pod already flying near a
     * player counts for them; a world never has more than maxPods.
     */
    private static void schedulePasses(WorldWhales ww, List<Viewer> viewers, Config c, long now, double speed, int worldCap) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        long interval = Math.max(MIN_PASS_INTERVAL_S, c.passIntervalSec) * 1000L;
        long jitter = Math.max(5_000L, interval / 5);
        Set<UUID> online = new HashSet<>();
        for (Viewer v : viewers) {
            UUID id;
            try {
                id = v.ref().getUuid();
            } catch (RuntimeException e) {
                continue;
            }
            online.add(id);
            // (moving or teleporting never calls a new whale: Sam saw them spawn around too much when flying)
            ww.lastPos.put(id, new double[]{v.x, v.z});
            Long due = ww.nextPassAt.get(id);
            if (due == null) {   // just arrived: first whale after a while
                ww.nextPassAt.put(id, now + FIRST_PASS_MS + rnd.nextLong(20_000L));
                ww.firstPass.add(id);   // first pod starts just outside spawn range so it shows up within seconds
                ww.passSide.putIfAbsent(id, rnd.nextInt(4));
                continue;
            }
            if (now < due) continue;
            long next = now + interval + rnd.nextLong(-jitter, jitter + 1);
            int room = worldCap - ww.whaleCount();
            if (ww.pods.size() >= worldCap || room < 1
                    || now - ww.lastSpawnAt < WORLD_SPAWN_GAP_MS
                    || whalesNear(ww, v, NEAR_PLAYER_RADIUS) >= perPlayerCap(c)) {
                ww.nextPassAt.put(id, now + 15_000L);   // sky full / a whale came lately: try again soon
                continue;
            }
            int side = ww.passSide.getOrDefault(id, 0);
            ww.passSide.put(id, (side + 1) % 4);
            // from the N, E, S, W in turn (north = -Z); heading is the travel direction
            double heading = Math.PI / 2 + side * (Math.PI / 2);
            String name;
            try {
                name = v.ref().getUsername();
            } catch (RuntimeException e) {
                name = "a player";
            }
            Pod pod = newPod(ww, viewers, c, ww.firstPass.remove(id), v, heading, 1);
            ww.nextPassAt.put(id, next);
            if (pod == null) continue;
            ww.lastSpawnAt = now;
            // players lined up along this path share the pod: it counts as their pass too,
            // and the pod only counts as "passed" once it is beyond the last of them
            double fx = Math.cos(pod.baseHeading), fz = Math.sin(pod.baseHeading);
            double farAlong = 0;
            int shared = 0;
            for (Viewer o : viewers) {
                if (o == v) continue;
                double dx = o.x - pod.aimX, dz = o.z - pod.aimZ;
                if (Math.abs(dx * fz - dz * fx) > SHARE_NEAR) continue;
                try {
                    UUID oid = o.ref().getUuid();
                    ww.nextPassAt.put(oid, next + rnd.nextLong(-10_000L, 10_001L));
                    ww.passSide.merge(oid, 1, (a, b) -> (a + b) % 4);
                    shared++;
                } catch (RuntimeException ignored) {
                    continue;
                }
                farAlong = Math.max(farAlong, dx * fx + dz * fz);
            }
            pod.aimX += fx * farAlong;
            pod.aimZ += fz * farAlong;
            addPod(ww, pod, "passing " + name + (shared > 0 ? " and " + shared + " lined-up player(s)" : "")
                    + " from the " + SIDE_NAMES[side]);
        }
        ww.nextPassAt.keySet().retainAll(online);
        ww.lastPos.keySet().retainAll(online);
        ww.firstPass.retainAll(online);
    }

    private static boolean podComingNear(WorldWhales ww, Viewer v, double speed) {
        synchronized (ww.pods) {
            for (Pod p : ww.pods) {
                double dx = v.x - p.x, dz = v.z - p.z;
                if (Math.hypot(dx, dz) <= SHARE_NEAR) return true;
                double fx = Math.cos(p.baseHeading), fz = Math.sin(p.baseHeading);
                double along = dx * fx + dz * fz;
                if (along < 0 || along > SHARE_AHEAD_S * speed) continue;   // speed may be 0
                if (Math.abs(dx * fz - dz * fx) <= SHARE_NEAR) return true;
            }
        }
        return false;
    }

    /**
     * Whales of this world (shown or still out in the haze) that are within range of the player or
     * heading for them (a pod still on its way in to this player counts as near).
     */
    private static int whalesNear(WorldWhales ww, Viewer v, double range) {
        int n = 0;
        synchronized (ww.pods) {
            for (Pod p : ww.pods) {
                boolean near = false;
                for (Whale wh : p.whales) {
                    if (Math.hypot(wh.x - v.x, wh.z - v.z) <= range) near = true;
                }
                if (!near && !p.passed) {
                    double fx = Math.cos(p.baseHeading), fz = Math.sin(p.baseHeading);
                    double dx = v.x - p.x, dz = v.z - p.z;
                    near = dx * fx + dz * fz > 0 && Math.abs(dx * fz - dz * fx) <= SHARE_NEAR;
                }
                if (near) n += p.whales.size();
            }
        }
        return n;
    }

    /** A new pod beyond everyone's view, heading across the target player (or the players' centre). */
    @Nullable
    private static Pod newPod(WorldWhales ww, List<Viewer> viewers, Config c, boolean close,
                              @Nullable Viewer target, double fixedHeading, int maxSize) {
        if (maxSize < 1) return null;
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        double cx = 0, cz = 0;
        if (target != null) {
            cx = target.x;
            cz = target.z;
        } else {
            for (Viewer v : viewers) {
                cx += v.x;
                cz += v.z;
            }
            cx /= viewers.size();
            cz /= viewers.size();
        }

        // a heading clearly different from the pods in the sky and the last ones that left
        List<Double> avoid = new ArrayList<>(ww.lastHeadings);
        for (Pod p : ww.pods) avoid.add(p.baseHeading);
        double heading = rnd.nextDouble(Math.PI * 2);
        for (int tries = 0; tries < 24; tries++) {
            boolean ok = true;
            for (double a : avoid) {
                if (Math.abs(angleDiff(heading, a)) < MIN_HEADING_GAP) {
                    ok = false;
                    break;
                }
            }
            if (ok) break;
            heading = rnd.nextDouble(Math.PI * 2);
        }
        if (!Double.isNaN(fixedHeading)) heading = fixedHeading;
        double fx = Math.cos(heading), fz = Math.sin(heading);
        double ar = rnd.nextDouble(target != null ? PASS_NEAR : AIM_SPREAD), aa = rnd.nextDouble(Math.PI * 2);
        double ax = cx + Math.cos(aa) * ar, az = cz + Math.sin(aa) * ar;

        double d;
        if (close) {
            // close, but still out of sight: every whale slot starts beyond MIN_SPAWN_DIST from every
            // player so the whales fade in from the haze and fly in instead of popping up nearby
            double clear = MIN_SPAWN_DIST + 40 + 40 * sizeFactor(c.scale);
            d = 250;
            while (d < 3000) {
                double sx = ax - fx * d, sz = az - fz * d;
                boolean ok = true;
                for (Viewer v : viewers) {
                    if (Math.hypot(sx - v.x, sz - v.z) < clear) {
                        ok = false;
                        break;
                    }
                }
                if (ok) break;
                d += 16;
            }
        } else {
            double margin = Math.max(0, c.viewMarginBlocks);
            d = 200;
            while (d < 8000) {
                double sx = ax - fx * d, sz = az - fz * d;
                boolean hidden = true;
                for (Viewer v : viewers) {
                    double dx = sx - v.x, dz = sz - v.z;
                    if (Math.sqrt(dx * dx + dz * dz) <= v.viewBlocks + margin + 40 * sizeFactor(c.scale)) { // pod formation spread
                        hidden = false;
                        break;
                    }
                }
                if (hidden) break;
                d += 32;
            }
        }
        double lo = Math.min(c.minY, c.maxY), hi = Math.max(c.minY, c.maxY);
        Pod p = new Pod();
        p.id = ++ww.podCounter;
        p.x = ax - fx * d;
        p.z = az - fz * d;
        p.y = lo + (hi - lo) * (0.3 + 0.4 * rnd.nextDouble());
        p.baseHeading = heading;
        p.heading = heading;
        p.aimX = ax;
        p.aimZ = az;
        p.meander1 = rnd.nextDouble(Math.PI * 2);
        p.meander2 = rnd.nextDouble(Math.PI * 2);
        p.altPhase = rnd.nextDouble(Math.PI * 2);
        p.startSec = ww.simSec;
        p.createdAt = System.currentTimeMillis();
        // starts out of sight: already above any island on (or just ahead of) its path
        computeAvoid(p, Math.max(0.5, c.speed), c);
        if (p.avoidY > p.y) p.y = Math.min(WORLD_TOP_Y, p.avoidY);
        p.hidden = !close;

        int size = 1;   // always a single whale (Sam: no pods)
        boolean vee = rnd.nextBoolean();
        for (int i = 0; i < size; i++) {
            Whale wh = new Whale();
            if (i == 0) {
                wh.fwd = 0;
                wh.side = 0;
                wh.up = 0;
            } else if (size == 2) {
                // staggered pair
                wh.fwd = -(25 + rnd.nextDouble(10));
                wh.side = (rnd.nextBoolean() ? 1 : -1) * (25 + rnd.nextDouble(10));
                wh.up = -6 + rnd.nextDouble(12);
            } else if (vee) {
                // V: both followers behind, one each side
                wh.fwd = -(25 + rnd.nextDouble(10));
                wh.side = (i == 1 ? -1 : 1) * (25 + rnd.nextDouble(10));
                wh.up = (i == 1 ? 5 : -5) + rnd.nextDouble(4) - 2;
            } else {
                // staggered line
                wh.fwd = -i * (28 + rnd.nextDouble(7));
                wh.side = (i % 2 == 1 ? 1 : -1) * (12 + rnd.nextDouble(8));
                wh.up = (i == 1 ? 4 : -4);
            }
            double k = sizeFactor(c.scale);
            wh.fwd *= k;
            wh.side *= k;
            wh.up *= k;
            wh.bobPhase = rnd.nextDouble(Math.PI * 2);
            wh.swayPhase = rnd.nextDouble(Math.PI * 2);
            p.whales.add(wh);
        }
        return p;
    }

    /**
     * Pod centre: dead straight heading, gentle altitude drift within minY..maxY, and a smooth climb
     * over any island on the path ahead (computeAvoid), descending gently back to cruise after it.
     */
    private static void movePod(Pod p, double speed, double dt, double tSec, Config c) {
        double t = tSec - p.startSec;
        p.heading = p.baseHeading;   // dead straight along a cardinal axis (Sam)
        p.x += Math.cos(p.heading) * speed * dt;
        p.z += Math.sin(p.heading) * speed * dt;
        double lo = Math.min(c.minY, c.maxY), hi = Math.max(c.minY, c.maxY);
        double mid = (lo + hi) / 2.0, amp = (hi - lo) * 0.3;
        double ty = mid + amp * Math.sin(2 * Math.PI * t / 200.0 + p.altPhase);
        boolean avoiding = p.avoidY > ty - 0.5;
        if (avoiding) ty = p.avoidY;
        ty = Math.min(ty, WORLD_TOP_Y);
        // deck held (a player near or on it): keep the height, with the deck's walking surface on a
        // whole block so the invisible floor is exactly level with the visible deck (never into an island)
        boolean holdLevel = p.deckHold && !(avoiding && p.avoidY > p.y + 0.5);
        if (holdLevel) {
            ty = Math.round(p.y + p.deckAlign) - p.deckAlign;
            double dy = ty - p.y;
            double maxStep = MAX_CLIMB_PER_S * dt;
            p.y += Math.max(-maxStep, Math.min(maxStep, dy));
            p.vy = 0;
            return;
        }
        double dy = ty - p.y;
        // climbing over an island: fast enough to be above it (with margin) before reaching it;
        // otherwise the gentle cruise rate
        double maxRate = dy > 0 && avoiding
                ? Math.min(MAX_AVOID_CLIMB_PER_S, Math.max(MAX_CLIMB_PER_S, p.avoidRate * 1.3))
                : MAX_CLIMB_PER_S;
        // ease out near the target height; ease the vertical speed itself (no jolts)
        double want = Math.signum(dy) * Math.min(maxRate, Math.abs(dy) * 0.6);
        double accel = VERTICAL_ACCEL * dt;
        p.vy += Math.max(-accel, Math.min(accel, want - p.vy));
        p.y += p.vy * dt;
        if (p.y < p.avoidY - 1.0 && p.vy < 0) p.vy = 0;   // never sink into what it is avoiding
    }

    /** Height above an island's top elevation that its hills, mountains and trees may reach. */
    private static double peakAllowance(IslandPlot plot) {
        double r = Math.max(8, plot.islandWidth() / 2.0);
        double hills = Math.clamp(r / 7.0, 12.0, 36.0) * 1.9;
        double mountain = 0;
        try {
            double mh = plot.settingsOrDefault().mountainHeight();
            if (mh > 0.01) mountain = mh * Math.clamp(r * 0.9, 50.0, 170.0);
        } catch (RuntimeException | LinkageError ignored) {
            // older settings: hills only
        }
        return hills + mountain + 15.0;   // + trees
    }

    /**
     * Looks ahead along the pod's path and sets p.avoidY (lowest safe centre height over the islands
     * it will cross, or -inf) and p.avoidRate (climb rate needed to be there in time, blocks/s).
     * The safe height keeps the whole whale, its hanging deck included, clear of the island.
     */
    private static void computeAvoid(Pod p, double speed, Config c) {
        IslandService svc = service;
        if (svc == null) return;
        double k = sizeFactor(c.scale);
        double fx = Math.cos(p.baseHeading), fz = Math.sin(p.baseHeading);
        double look = Math.max(AVOID_MIN_LOOKAHEAD, speed * AVOID_LOOKAHEAD_S);
        double halfLen = 11.0 * k;                    // half the whale's length (about 22 * k blocks long)
        double below = 4.15 * k + 3.0 + 12.0;         // deck bottom below the centre + clearance
        double best = Double.NEGATIVE_INFINITY, rate = 0;
        List<IslandPlot> plots;
        try {
            plots = svc.registry().allPlots();
        } catch (RuntimeException e) {
            return;
        }
        for (IslandPlot plot : plots) {
            if (!plot.built() && !plot.isStarter()) continue;
            double r = plot.islandWidth() / 2.0 + halfLen + 24.0;
            double dx = plot.centerWorldX() - p.x, dz = plot.centerWorldZ() - p.z;
            double along = dx * fx + dz * fz;
            double lateral = Math.abs(dx * fz - dz * fx);
            if (lateral > r) continue;
            double half = Math.sqrt(r * r - lateral * lateral);
            if (along + half < -halfLen) continue;     // behind
            double entry = along - half;
            if (entry > look) continue;                // too far ahead to matter yet
            double need = plot.topElevationY() + peakAllowance(plot) + below;
            if (need > best) best = need;
            double climb = need - p.y;
            if (climb > 0) {
                double secs = Math.max(0.5, entry / Math.max(0.5, speed));
                rate = Math.max(rate, climb / secs);
            }
        }
        p.avoidY = best;
        p.avoidRate = rate;
    }

    /** Whale position from the pod centre and its formation slot, with its own bob and sway. */
    private static void placeWhale(Pod p, Whale wh, double tSec) {
        double fx = Math.cos(p.heading), fz = Math.sin(p.heading);
        double rx = -fz, rz = fx;
        double sway = SWAY_AMPLITUDE * Math.sin(2 * Math.PI * tSec / 37.0 + wh.swayPhase);
        double bob = BOB_AMPLITUDE * Math.sin(2 * Math.PI * tSec / BOB_PERIOD_S + wh.bobPhase);
        wh.x = p.x + fx * wh.fwd + rx * (wh.side + sway);
        wh.z = p.z + fz * wh.fwd + rz * (wh.side + sway);
        wh.y = p.y + wh.up + bob;
    }

    /**
     * Every few seconds: updates distances, the island-top floor and rider handling. Returns true
     * when the pod should vanish: it has passed the populated area and no player can see it.
     */
    private static boolean checkPod(WorldWhales ww, Pod p, List<Viewer> viewers, Store<EntityStore> store,
                                    Config c, double speed) {
        double margin = Math.max(0, c.viewMarginBlocks);
        double fx = Math.cos(p.baseHeading), fz = Math.sin(p.baseHeading);
        p.passed = (p.x - p.aimX) * fx + (p.z - p.aimZ) * fz > 0;

        // riders (players riding through RideService close to one of this pod's whales)
        boolean ridden = false;
        for (Whale wh : p.whales) {
            if (wh.ref != null && wh.ref.isValid() && safeHasRiders(wh.ref)) {
                ridden = true;
                break;
            }
        }
        p.ridden = ridden;

        boolean seen = false;
        double nearest = Double.MAX_VALUE;
        for (Viewer v : viewers) {
            double dx = p.x - v.x, dz = p.z - v.z;
            double dist = Math.sqrt(dx * dx + dz * dz);
            nearest = Math.min(nearest, dist);
            if (dist <= v.viewBlocks + margin + 40 * sizeFactor(c.scale)) seen = true;
        }
        p.nearestPlayer = nearest;
        p.hidden = !seen;

        // distance to the nearest island (riders are set down when the whale leaves the islands)
        double nearestIsland = Double.MAX_VALUE;
        if (ridden) {
            for (IslandPlot plot : service.registry().allPlots()) {
                if (!plot.built() && !plot.isStarter()) continue;
                nearestIsland = Math.min(nearestIsland, Math.hypot(p.x - plot.centerWorldX(), p.z - plot.centerWorldZ()));
            }
        }

        if (ridden && nearestIsland != Double.MAX_VALUE) {
            double cap = Math.max(200, c.maxDistanceFromIslands);
            if (!p.warned && nearestIsland > cap - 20 * speed) {
                p.warned = true;
                warnRiders(ww.world, p, viewers);
            }
            if (nearestIsland > cap) {
                // safe drop on the nearest island; the pod keeps flying without them
                for (Whale wh : p.whales) {
                    if (wh.ref == null) continue;
                    try {
                        RideService.dismountAll(wh.ref, store);
                    } catch (RuntimeException | LinkageError e) {
                        LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not set down sky whale riders");
                    }
                }
            }
        }
        long now = System.currentTimeMillis();
        // players teleported far away from where this pod was heading: let it go (once unseen) so a new one comes to them
        double aimNearest = Double.MAX_VALUE;
        for (Viewer v : viewers) aimNearest = Math.min(aimNearest, Math.hypot(p.aimX - v.x, p.aimZ - v.z));
        boolean stale = aimNearest > STALE_AIM;
        boolean old = now - p.createdAt > MAX_POD_LIFETIME_MS;
        // every whale of the pod beyond DESPAWN_FAR of every player (no entity left to see): a pod that
        // has done its pass, lost its player or outlived its lifetime goes now, without the 10 s wait
        boolean anyInRange = false;
        for (Whale wh : p.whales) anyInRange |= withinEntityRange(viewers, wh.x, wh.z, DESPAWN_HYSTERESIS);
        if (!ridden && !anyInRange && (p.passed || stale || old)) return true;
        if (seen || !(p.passed || stale || old)) {
            p.unseenSince = 0;
            return false;
        }
        if (p.unseenSince == 0) {
            p.unseenSince = now;
            return false;
        }
        // gone only after 10 s in a row past the islands and out of everyone's view
        return now - p.unseenSince >= 10_000;
    }

    private static void warnRiders(World world, Pod p, List<Viewer> viewers) {
        for (Viewer v : viewers) {
            try {
                if (!RideService.isRiding(v.ref)) continue;
            } catch (RuntimeException | LinkageError e) {
                return;
            }
            for (Whale wh : p.whales) {
                double dx = v.x - wh.x, dy = v.y - wh.y, dz = v.z - wh.z;
                if (dx * dx + dy * dy + dz * dz <= RIDER_NEAR_WHALE * RIDER_NEAR_WHALE) {
                    try {
                        v.ref.sendMessage(com.skyislands.social.Fr.raw(v.ref, PREFIX + "The whale is leaving the islands. You will be set down shortly."));
                    } catch (RuntimeException ignored) {
                        // player leaving
                    }
                    break;
                }
            }
        }
    }

    @Nullable
    /** 1.0 at the original scale 6 (about 20 blocks long); offsets and spacing grow with the whale. */
    private static double sizeFactor(double scale) {
        return Math.max(0.2, scale / 6.0);
    }

    private static Vector3f seatOffset(float scale) {
        float k = (float) sizeFactor(scale);
        // top of the rope-hung deck (Gondola.blockymodel): Gondola node 88.7 units below the whale's
        // Pelvis (y 44), deck top at +0.4 -> -44.3 model units = -44.3 * scale / 64 blocks (-8.3 at scale 12);
        // the deck is centred under the pelvis (z 0). Ropes were lengthened by 2 blocks (10.7 units at scale 12).
        return new Vector3f(0f, -4.15f * k, 0f);
    }

    private static Ref<EntityStore> spawnWhale(Store<EntityStore> store, Whale wh, double heading, float scale) {
        try {
            Rotation3f rot = Rotation3f.lookAt(Math.cos(heading), 0.0, Math.sin(heading));
            // Frozen / invulnerable / never saved / scale go on the entity BEFORE it is added, so a spawn
            // the engine defers (no ref returned) still comes out frozen and unsaved instead of a
            // free-roaming, spinning copy that is written into the chunk.
            final float sc = scale;
            var pair = NPCPlugin.get().spawnEntity(store, NPCPlugin.get().getIndex(ROLE), new Vector3d(wh.x, wh.y, wh.z), rot, null,
                    (npc, holder, st) -> {
                        holder.ensureComponent(Frozen.getComponentType());
                        holder.ensureComponent(Invulnerable.getComponentType());
                        holder.ensureComponent(EntityStore.REGISTRY.getNonSerializedComponentType());
                        holder.putComponent(EntityScaleComponent.getComponentType(), new EntityScaleComponent(sc));
                    }, null);
            if (pair == null) return null;
            Ref<EntityStore> ref = pair.first();
            if (ref == null || !ref.isValid()) return null;
            // no AI tick (no wandering, no gravity); this class moves it
            store.ensureComponent(ref, Frozen.getComponentType());
            store.ensureComponent(ref, Invulnerable.getComponentType());
            // never written to the world save; a restart starts clean
            store.ensureComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType());
            // absolute scale; the hitbox follows (EntityScaleBoundingBoxSystem)
            store.putComponent(ref, EntityScaleComponent.getComponentType(), new EntityScaleComponent(scale));
            try {
                RideService.registerPlatform("whale", ref, seatOffset(scale), 8.0 * sizeFactor(scale), deckHalf(scale));
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not register sky whale as a vehicle");
            }
            return ref;
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not spawn sky whale (role " + ROLE + ")");
            return null;
        }
    }

    private static void applyTransform(Store<EntityStore> store, Whale wh, double heading) {
        Ref<EntityStore> ref = wh.ref;
        Rotation3f rot = Rotation3f.lookAt(Math.cos(heading), 0.0, Math.sin(heading));
        NPCComponent npc = store.getComponent(ref, NPCComponent.getComponentType());
        TransformComponent tc = store.getComponent(ref, TransformComponent.getComponentType());
        boolean moved = false;
        if (npc != null) {
            try {
                npc.moveTo(ref, wh.x, wh.y, wh.z, store);
                moved = true;
            } catch (RuntimeException | AssertionError e) {
                // fall back to the transform below
            }
        }
        if (!moved && tc != null) tc.setPosition(new Vector3d(wh.x, wh.y, wh.z));
        if (tc != null) tc.setRotation(rot);
        HeadRotation head = store.getComponent(ref, HeadRotation.getComponentType());
        if (head != null) head.setRotation(rot);
    }

    private static void removeWhale(Store<EntityStore> store, Whale wh) {
        com.skyislands.util.KeepLoaded.release(wh);
        try {
            wh.deck.clear();
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not remove a sky whale deck floor");
        }
        wh.deckHold = false;
        wh.aboard = false;
        wh.aboardUntil = 0L;
        Ref<EntityStore> ref = wh.ref;
        wh.ref = null;
        if (ref == null) return;
        try {
            RideService.dismountAll(ref, store);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not dismount riders from a sky whale");
        }
        safeUnregister(ref);
        try {
            if (ref.isValid()) store.removeEntity(ref, RemoveReason.REMOVE);
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not remove a sky whale");
        }
    }

    private static void safeUnregister(Ref<EntityStore> ref) {
        try {
            RideService.unregisterVehicle(ref);
        } catch (RuntimeException | LinkageError ignored) {
            // ride service unavailable
        }
    }

    private static boolean safeHasRiders(Ref<EntityStore> ref) {
        try {
            return RideService.hasRiders(ref);
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    /** World thread. Removes this world's whales; with sweep also any untracked Sky_Whale NPC. */
    private static void despawnAll(WorldWhales ww, boolean sweep) {
        Store<EntityStore> store;
        try {
            store = ww.world.getEntityStore().getStore();
        } catch (RuntimeException e) {
            return;
        }
        synchronized (ww.pods) {
            for (Pod p : ww.pods) {
                for (Whale wh : p.whales) removeWhale(store, wh);
            }
            ww.pods.clear();
        }
        if (sweep) sweepStrays(store, ww);
    }

    /** Removes Sky_Whale NPCs that are not one of ours (leftovers from a crash or an older run). */
    private static void sweepStrays(Store<EntityStore> store, WorldWhales ww) {
        Set<Ref<EntityStore>> ours = new HashSet<>();
        synchronized (ww.pods) {
            for (Pod p : ww.pods) {
                for (Whale wh : p.whales) {
                    if (wh.ref != null) ours.add(wh.ref);
                }
            }
        }
        int[] removed = {0};
        BiConsumer<ArchetypeChunk<EntityStore>, CommandBuffer<EntityStore>> visit = (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                NPCComponent npc = chunk.getComponent(i, NPCComponent.getComponentType());
                if (npc == null || !ROLE.equals(npc.getRoleName())) continue;
                Ref<EntityStore> ref = chunk.getReferenceTo(i);
                if (ref == null || ours.contains(ref)) continue;
                TransformComponent tc = chunk.getComponent(i, TransformComponent.getComponentType());
                if (tc != null && nearOurSlot(ww, tc.getPosition().x, tc.getPosition().z)) continue;
                buffer.removeEntity(ref, RemoveReason.REMOVE);
                removed[0]++;
            }
        };
        try {
            store.forEachChunk(NPCComponent.getComponentType(), visit);
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Sky whale sweep failed");
        }
        if (removed[0] > 0) {
            LOG.at(Level.INFO).log("[SkyIslands] Removed " + removed[0] + " stray sky whale(s) in " + ww.world.getName());
        }
    }

    private static final double ADOPT_RANGE = 80.0;

    private static boolean nearOurSlot(WorldWhales ww, double x, double z) {
        synchronized (ww.pods) {
            for (Pod p : ww.pods) {
                for (Whale wh : p.whales) {
                    // only spare it for a slot that is still waiting for its entity
                    if (wh.ref != null && wh.ref.isValid()) continue;
                    double dx = wh.x - x, dz = wh.z - z;
                    if (dx * dx + dz * dz <= ADOPT_RANGE * ADOPT_RANGE) return true;
                }
            }
        }
        return false;
    }

    /** An untracked Sky_Whale NPC within ADOPT_RANGE of this whale slot, or null. World thread. */
    @Nullable
    private static Ref<EntityStore> adoptNearby(Store<EntityStore> store, WorldWhales ww, Whale target) {
        Set<Ref<EntityStore>> ours = new HashSet<>();
        synchronized (ww.pods) {
            for (Pod p : ww.pods) for (Whale wh : p.whales) if (wh.ref != null) ours.add(wh.ref);
        }
        @SuppressWarnings("unchecked") Ref<EntityStore>[] best = new Ref[1];
        double[] bestD = {ADOPT_RANGE * ADOPT_RANGE};
        BiConsumer<ArchetypeChunk<EntityStore>, CommandBuffer<EntityStore>> visit = (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                NPCComponent npc = chunk.getComponent(i, NPCComponent.getComponentType());
                if (npc == null || !ROLE.equals(npc.getRoleName())) continue;
                Ref<EntityStore> ref = chunk.getReferenceTo(i);
                if (ref == null || ours.contains(ref)) continue;
                TransformComponent tc = chunk.getComponent(i, TransformComponent.getComponentType());
                if (tc == null) continue;
                double dx = tc.getPosition().x - target.x, dz = tc.getPosition().z - target.z;
                double d = dx * dx + dz * dz;
                if (d < bestD[0]) { bestD[0] = d; best[0] = ref; }
            }
        };
        try {
            store.forEachChunk(NPCComponent.getComponentType(), visit);
        } catch (RuntimeException e) {
            return null;
        }
        if (best[0] != null) {
            try {
                RideService.registerPlatform("whale", best[0], seatOffset((float) config.scale), 8.0 * sizeFactor((float) config.scale), deckHalf((float) config.scale));
            } catch (RuntimeException | LinkageError ignored) {
                // ride service unavailable
            }
        }
        return best[0];
    }

    /**
     * Pods converging on the same spot (passes from N/E/S/W aimed near one player) used to stack up.
     * When whales of two pods come within POD_PUSH_RANGE, both pods drift sideways apart, gently
     * (speed proportional to the overlap, at most POD_PUSH_SPEED), so the motion stays smooth.
     */
    private static void separatePods(List<Pod> pods, double dt) {
        for (int i = 0; i < pods.size(); i++) {
            Pod a = pods.get(i);
            for (int j = i + 1; j < pods.size(); j++) {
                Pod b = pods.get(j);
                double best = Double.MAX_VALUE, bx = 0, bz = 0;
                for (Whale wa : a.whales) {
                    for (Whale wb : b.whales) {
                        double dx = wb.x - wa.x, dy = wb.y - wa.y, dz = wb.z - wa.z;
                        double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                        if (d < best) {
                            best = d;
                            bx = dx;
                            bz = dz;
                        }
                    }
                }
                if (best >= POD_PUSH_RANGE) continue;
                double h = Math.hypot(bx, bz);
                double nx, nz;
                if (h < 1e-3) {
                    nx = -Math.sin(a.baseHeading);
                    nz = Math.cos(a.baseHeading);
                } else {
                    nx = bx / h;
                    nz = bz / h;
                }
                double push = Math.min(POD_PUSH_SPEED, (POD_PUSH_RANGE - best) * 0.15) * dt * 0.5;
                a.x -= nx * push;
                a.z -= nz * push;
                b.x += nx * push;
                b.z += nz * push;
            }
        }
    }

    /** True if a whale entity of another pod is within range of (x, y, z). */
    private static boolean liveWhaleNear(List<Pod> pods, Pod self, double x, double y, double z, double range) {
        for (Pod p : pods) {
            if (p == self) continue;
            for (Whale wh : p.whales) {
                if (wh.ref == null || !wh.ref.isValid()) continue;
                double dx = wh.x - x, dy = wh.y - y, dz = wh.z - z;
                if (dx * dx + dy * dy + dz * dz < range * range) return true;
            }
        }
        return false;
    }

    private static double nearestViewer(List<Viewer> viewers, double x, double z) {
        double best = Double.MAX_VALUE;
        for (Viewer v : viewers) best = Math.min(best, Math.hypot(v.x - x, v.z - z));
        return best;
    }

    /** Horizontal range within which a whale entity should exist for this player. */
    private static double entityRange(Viewer v) {
        return Math.min(v.viewBlocks, MAX_ENTITY_RANGE);
    }

    /** True if (x, z) is within some player's entity range plus extra. */
    private static boolean withinEntityRange(List<Viewer> viewers, double x, double z, double extra) {
        for (Viewer v : viewers) {
            if (Math.hypot(x - v.x, z - v.z) <= entityRange(v) + extra) return true;
        }
        return false;
    }

    /**
     * World thread. Makes the loaded section at (x, y, z) tick and restarts its active timer, so the
     * engine does not stop ticking it (and unload the whale in it) while the whale is there or about
     * to arrive. False if the section is not loaded.
     */
    private static boolean tickSection(World world, double x, double y, double z) {
        try {
            com.hypixel.hytale.server.core.universe.world.storage.ChunkStore cs = world.getChunkStore();
            Ref<com.hypixel.hytale.server.core.universe.world.storage.ChunkStore> sec = cs.getChunkSectionReferenceAtBlock(
                    (int) Math.floor(x), (int) Math.max(0, Math.min(319, Math.floor(y))), (int) Math.floor(z));
            if (sec == null || !sec.isValid()) return false;
            Store<com.hypixel.hytale.server.core.universe.world.storage.ChunkStore> st = cs.getStore();
            com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection s =
                    st.getComponent(sec, com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection.getComponentType());
            if (s != null) {
                s.resetActiveTimer();
                s.resetKeepAlive();
            }
            var nonTicking = com.hypixel.hytale.server.core.universe.world.storage.ChunkStore.REGISTRY.getNonTickingComponentType();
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

    /** Whales per player, from whales.json maxPods (default 4). */
    private static int perPlayerCap(Config c) {
        return Math.max(1, Math.min(MAX_WHALES_PER_PLAYER, c.maxPods));
    }

    /** A random travel direction along a world axis (deck floor steps then stay on one axis). */
    private static double cardinalHeading() {
        return ThreadLocalRandom.current().nextInt(4) * (Math.PI / 2);
    }

    private static double angleDiff(double a, double b) {
        return Math.atan2(Math.sin(a - b), Math.cos(a - b));
    }

    /** Compass name for a heading in x/z (assumes north = -Z, east = +X). */
    static String compass(double heading) {
        double dx = Math.cos(heading), dz = Math.sin(heading);
        double bearing = Math.toDegrees(Math.atan2(dx, -dz));
        if (bearing < 0) bearing += 360;
        String[] names = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        return names[(int) Math.round(bearing / 45.0) % 8];
    }

    // ------------------------------------------------------------------ state

    private static final class WorldWhales {
        volatile World world;
        final List<Pod> pods = Collections.synchronizedList(new ArrayList<>());
        final List<Double> lastHeadings = new ArrayList<>();
        final AtomicBoolean pending = new AtomicBoolean();
        volatile boolean spawnClose;
        int podCounter;
        long lastTickNanos;
        double simSec;   // simulation clock (seconds), advanced by the measured tick interval
        long lastSweepAt;
        long lastVisibilityCheckAt;
        long lastSpawnAt;   // last new whale in this world (any player)
        int deferred;
        final Map<UUID, Long> nextPassAt = new HashMap<>();
        final Set<UUID> firstPass = new HashSet<>();
        final Map<UUID, Integer> passSide = new HashMap<>();
        final Map<UUID, double[]> lastPos = new HashMap<>();

        WorldWhales(World world) {
            this.world = world;
        }

        int whaleCount() {
            int n = 0;
            synchronized (pods) {
                for (Pod p : pods) n += p.whales.size();
            }
            return n;
        }
    }

    private static final class Pod {
        int id;
        volatile double x, y, z;
        volatile double heading;
        double baseHeading;
        double aimX, aimZ;
        double meander1, meander2, altPhase;
        double startSec;
        double avoidY = Double.NEGATIVE_INFINITY;   // lowest safe centre height over islands ahead
        double avoidRate;                           // climb rate needed to get there in time (blocks/s)
        double vy;                                  // eased vertical speed (blocks/s)
        long lastAvoidAt;
        volatile boolean hidden;                    // out of every player's view
        volatile double nearestPlayer = Double.NaN;
        volatile boolean passed;
        volatile boolean ridden;
        long unseenSince;   // 0 = seen at the last check
        boolean warned;
        double curSpeed = Double.NaN;   // eased cruise speed (blocks/s)
        boolean deckHold;               // a player is near/on a deck: slow, no altitude change
        double deckAlign;               // deck walking surface minus pod y (blocks)
        long createdAt;
        final List<Whale> whales = new ArrayList<>();
    }

    private static final class Whale {
        volatile Ref<EntityStore> ref;
        volatile double x, y, z;
        double fwd, side, up;   // formation slot relative to the pod centre (blocks)
        double bobPhase, swayPhase;
        long nextSpawnTryAt;
        long spawnedAt;
        long lastHoldAt;
        double ownSec;   // bob/sway clock; stands still while the deck is held
        boolean everSpawned;   // shown once: a lost entity is put back at once, wherever it is
        volatile boolean deckHold;
        volatile boolean aboard;        // a player (not seated) stands on the deck: back to cruise speed
        volatile long aboardUntil;      // epoch ms until which the mount counts as boarded
        /** Players seen standing on this deck last tick (for the automatic seating). */
        final java.util.Set<java.util.UUID> standingIds = new java.util.HashSet<>();
        double vx, vz;          // horizontal velocity over the last tick (blocks/s)
        boolean hasPrev;
        final DeckPlatform deck = new DeckPlatform();
    }

    // ------------------------------------------------------------------ config

    static final class Config {
        boolean enabled = true;
        int pods = 1;
        int podSizeMin = 1;   // kept for the file format: whales always come alone now
        int podSizeMax = 1;
        double scale = 12.0;   // about 40 blocks long
        double speed = 3.5;
        int minY = 220;
        int maxY = 280;
        int viewMarginBlocks = 64;
        int maxDistanceFromIslands = 2500;
        int passIntervalSec = 75;
        /** Whales per player (the world holds up to this many times its player count). */
        int maxPods = 4;
        /** How players on a deck are carried: "velocity" (smooth, default) or "teleport" (1-block steps). */
        String deckCarry = "velocity";
        /** Cruise speed (blocks/s) while a player who is not seated is near or on the deck. */
        double deckSpeed = 2.0;
        /** File layout version. 2 (2026-12-20): heights +30, up to 4 whales, one every ~75 s per player. */
        int version = CONFIG_VERSION;
        static final int CONFIG_VERSION = 2;

        static Config load(Path file) {
            Config c = new Config();
            try {
                if (Files.exists(file)) {
                    JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                    int fileVersion = i(root, "version", 1);
                    c.enabled = b(root, "enabled", c.enabled);
                    c.pods = Math.max(0, Math.min(2, i(root, "pods", c.pods)));
                    // single whales only (Sam: no pods); the keys are read and overwritten with 1
                    c.podSizeMin = 1;
                    c.podSizeMax = 1;
                    c.scale = Math.max(0.5, Math.min(20.0, d(root, "scale", c.scale)));
                    c.speed = Math.max(0.0, Math.min(30.0, d(root, "speed", c.speed)));
                    c.minY = i(root, "minY", c.minY);
                    c.maxY = i(root, "maxY", c.maxY);
                    c.viewMarginBlocks = Math.max(0, i(root, "viewMarginBlocks", c.viewMarginBlocks));
                    c.maxDistanceFromIslands = Math.max(200, i(root, "maxDistanceFromIslands", c.maxDistanceFromIslands));
                    c.passIntervalSec = Math.max(MIN_PASS_INTERVAL_S, i(root, "passIntervalSec", c.passIntervalSec));
                    c.maxPods = Math.max(1, Math.min(MAX_WHALES_PER_PLAYER, i(root, "maxPods", c.maxPods)));
                    JsonElement dc = root.get("deckCarry");
                    if (dc != null && dc.isJsonPrimitive()) c.deckCarry = "teleport".equalsIgnoreCase(dc.getAsString()) ? "teleport" : "velocity";
                    c.deckSpeed = Math.max(0.0, Math.min(8.0, d(root, "deckSpeed", c.deckSpeed)));
                    if (fileVersion < 2) {
                        // one-time migration (Sam 2026-12-20): 30 blocks higher, whales common again
                        c.minY += 30;
                        c.maxY += 30;
                        c.maxPods = 4;
                        c.passIntervalSec = 75;
                        LOG.at(Level.INFO).log("[SkyIslands] whales.json migrated: height " + c.minY + "-" + c.maxY
                                + ", up to " + c.maxPods + " whales, one every " + c.passIntervalSec + " s per player.");
                    }
                    c.maxY = Math.min(c.maxY, (int) WORLD_TOP_Y);
                    c.minY = Math.min(c.minY, c.maxY);
                }
            } catch (IOException | RuntimeException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read whales.json; using defaults");
            }
            c.save(file);
            return c;
        }

        void save(Path file) {
            JsonObject root = new JsonObject();
            root.addProperty("enabled", enabled);
            root.addProperty("pods", pods);
            root.addProperty("podSizeMin", podSizeMin);
            root.addProperty("podSizeMax", podSizeMax);
            root.addProperty("scale", scale);
            root.addProperty("speed", speed);
            root.addProperty("minY", minY);
            root.addProperty("maxY", maxY);
            root.addProperty("viewMarginBlocks", viewMarginBlocks);
            root.addProperty("maxDistanceFromIslands", maxDistanceFromIslands);
            root.addProperty("passIntervalSec", passIntervalSec);
            root.addProperty("maxPods", maxPods);
            root.addProperty("deckSpeed", deckSpeed);
            root.addProperty("deckCarry", deckCarry);
            root.addProperty("version", CONFIG_VERSION);
            try {
                Files.createDirectories(file.getParent());
                Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
                Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(root), StandardCharsets.UTF_8);
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not write whales.json");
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
