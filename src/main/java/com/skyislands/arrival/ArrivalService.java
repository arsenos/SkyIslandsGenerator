package com.skyislands.arrival;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.Frozen;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.SkyGrid;
import com.skyislands.ride.RideService;
import com.skyislands.util.KeepLoaded;
import com.skyislands.worldgen.ShaperCache;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * First-join arrival (plan item 22): a new player arrives on a flying boat, seated as a passenger, flies in
 * from far out to the Starter Lobby, the boat stops {@code height} blocks above the plaza, the player jumps
 * off and lands "bam" in the plaza (no fall damage), then the Welcome page opens (what the server is, the
 * rules, "Create my island").
 *
 * <p>Order of a ride: PENDING (short wait after joining) - LIFT (teleported to the start point, waiting for
 * the chunks to load) - FLY (boat spawned, player seated, the boat follows a curved path, eased in and out)
 * - HOVER (a second above the plaza) - FALL (dismounted with a small up/forward push; fall damage off until
 * they land or noFallSeconds pass) - landed (particle + sound, Welcome page).
 *
 * <p>Skip: /skip or the game's dismount key during the ride puts them straight on the plaza and opens the
 * page. Safety: anything that fails (no boat role, mount refused, world not ready, boat gone) falls back to
 * a teleport to the plaza and the page. A player who disconnects mid-ride is listed in arrival-state.json
 * and, on rejoin, put on the plaza and shown the page. The automatic ride never runs for players who
 * already have an island.
 *
 * <p>All entity work on the world thread; files are written on this service's own thread.
 */
public final class ArrivalService {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    static final String PREFIX = "[Sky Islands] ";

    /** Pull #56: far shorter than a tick of the world, so a step runs in every one of them. At 50 ms the boat missed one tick in three, and shook in the film. */
    private static final long TICK_MS = 10;
    /** Wait after joining before the ride starts (lets the client finish loading in). */
    private static final long START_DELAY_MS = 1_500L;
    /** Within this many blocks of the start point the teleport there has happened. */
    private static final double ARRIVED = 40;
    private static final long RETELEPORT_MS = 3_000L;
    /** Give up waiting at the start point after this long: plaza + page. */
    private static final long LIFT_TIMEOUT_MS = 15_000L;
    /** Seated check starts this long after boarding (the mount takes a moment to show up). */
    private static final long SEAT_GRACE_MS = 1_200L;
    /** Further than this from the boat while flying = something else moved them: the ride stops. */
    private static final double MOVED_AWAY = 40;
    private static final long HOVER_MS = 1_000L;
    /** Ground isn't checked for this long after the jump (they're still at the boat). */
    private static final long JUMP_GROUND_IGNORE_MS = 400L;
    /** Fall damage stays off this long after the landing is seen (the damage may come a tick later). */
    private static final long AFTER_LANDING_MS = 1_500L;
    /** Below the plaza by more than this while falling = they missed the island: put them on the plaza. */
    private static final double MISSED_BY = 25;
    /** The boat flies on after the jump for this long, then it's removed. */
    private static final long BOAT_LEAVE_MS = 4_000L;
    /** Pull #49: at most this long in the black before the boat leaves, for the land to load; and how long the film goes on after the landing. */
    private static final long LOAD_MS = 6_000L, FALL_MAX_MS = 6_000L;
    /** Players closer than this to the landing spot make it "occupied". */
    private static final double OCCUPIED = 1.6;
    private static final String STATE_FILE = "arrival-state.json";
    private static final String CONFIG_FILE = "arrival.json";

    enum Phase { PENDING, LIFT, FLY, HOVER, FALL }

    private static final class Flight {
        final UUID player;
        final World world;
        final boolean replay;
        Phase phase = Phase.PENDING;
        long phaseStart;
        long startAt;
        long lastTeleport;
        long boardedAt;
        /** Path: start S, control point C, stop point E (boat position above the plaza). */
        Vector3d s;
        Vector3d c;
        Vector3d e;
        /** Where the player should land (plaza spot, possibly offset if occupied). */
        Vector3d land;
        double plazaY;
        double exitDx;
        double exitDz;
        Ref<EntityStore> boat;
        Vector3d boatPos;
        boolean approachTitle, jumpTitle;
        /** Pull #49: the boat moves (before that it waits in the black for the land to load), and the film runs. */
        boolean rolling, film;
        /** What was on their screen before the film, or null. */
        java.util.Set<com.hypixel.hytale.protocol.packets.interface_.HudComponent> bars;
        long jumpedAt, sailedAt;
        /** Pull #62: its way to the dock, once the player is off. */
        MoorPath way;
        /** Pull #28: the Skip key on the screen, or null. */
        RideSkipPage skipPage;

        Flight(UUID player, World world, boolean replay) {
            this.player = player;
            this.world = world;
            this.replay = replay;
        }
    }

    private static final Map<UUID, Flight> FLIGHTS = new ConcurrentHashMap<>();
    /** No fall damage until this time (after the jump, after a fallback / rescue teleport). */
    private static final Map<UUID, Long> NO_FALL = new ConcurrentHashMap<>();
    /** Saved: players mid-ride (also when they disconnected or the server stopped). */
    private static final Set<String> IN_FLIGHT = ConcurrentHashMap.newKeySet();
    /** Saved: players who finished the arrival (landed, skipped or fell back) at least once. */
    private static final Set<String> DONE = ConcurrentHashMap.newKeySet();
    private static final Set<String> BUSY_WORLDS = ConcurrentHashMap.newKeySet();

    private static volatile IslandService service;
    private static volatile ArrivalConfig config = new ArrivalConfig();
    private static volatile Path dataDir;
    private static volatile ScheduledExecutorService ticker;
    private static volatile boolean roleWarned;
    private static volatile boolean velocityWarned;

    private static final class StateData {
        List<String> inFlight = new ArrayList<>();
        List<String> done = new ArrayList<>();
    }

    private ArrivalService() {
    }

    // ------------------------------------------------------------------ lifecycle

    /** Loads arrival.json and the state file, registers the damage filter and /welcome, /skip. Plugin setup. */
    public static synchronized void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService islandService) {
        service = islandService;
        dataDir = plugin.getDataDirectory();
        config = ArrivalConfig.load(dataDir.resolve(CONFIG_FILE));
        loadState();
        try {
            plugin.getEntityStoreRegistry().registerSystem(new NoDamageWhileArriving());
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not register the arrival damage filter");
        }
        try {
            com.skyislands.command.OwnCommands.register(plugin, () -> new WelcomeCommand(islandService));
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not register /welcome (another plugin may have it).");
        }
        try {
            com.skyislands.command.OwnCommands.register(plugin, SkipCommand::new);
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not register /skip (another plugin may have it).");
        }
        if (ticker == null) {
            ticker = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "SkyIslands-Arrival");
                t.setDaemon(true);
                return t;
            });
            ticker.scheduleAtFixedRate(ArrivalService::safeTick, 1000, TICK_MS, TimeUnit.MILLISECONDS);
        }
        LOG.at(Level.INFO).log("[SkyIslands] Arrival ready (" + (config.enabled ? "boat ride on" : "boat ride off")
                + ", " + (int) config.durationSeconds + " s, " + (int) config.height + " blocks above the plaza)");
    }

    /** Server stop: boats removed. Riders stay listed, so they're put on the plaza when they next join. */
    public static synchronized void stop() {
        Flight m = moored;
        if (m != null) try {
            onWorld(m.world, () -> leave(m));
        } catch (Throwable ignored) {
            // world already stopped
        }
        for (Flight f : new ArrayList<>(FLIGHTS.values())) {
            try {
                onWorld(f.world, () -> {
                    PlayerRef p = Universe.get().getPlayer(f.player);
                    if (p != null && f.boat != null && RideService.isSeatedOn(p, f.boat)) RideService.dismount(p);
                    removeBoat(f);
                });
            } catch (Throwable ignored) {
                // world already stopped
            }
        }
        FLIGHTS.clear();
        saveStateNow();
        if (ticker != null) {
            ticker.shutdownNow();
            ticker = null;
        }
    }

    /** Re-reads arrival.json (admin). */
    static String reload() {
        Path d = dataDir;
        if (d == null) return "The arrival isn't installed.";
        config = ArrivalConfig.load(d.resolve(CONFIG_FILE));
        return "Arrival settings reloaded: boat ride " + (config.enabled ? "on" : "off") + ", "
                + (int) config.durationSeconds + " s, stops " + (int) config.height + " blocks above the plaza.";
    }

    /** Pull #50 (admin): the new boat, or the one from before it. Saved in arrival.json; the next ride has it. */
    static String boat(boolean old) {
        Path d = dataDir;
        if (d == null) return "The arrival isn't installed.";
        config.boatRole = old ? ArrivalConfig.OLD_BOAT : ArrivalConfig.NEW_BOAT;
        config.save(d.resolve(CONFIG_FILE));
        return old ? "The old boat is back, from the next ride on." : "The new boat flies, from the next ride on.";
    }

    static String status() {
        return "Arrival: boat ride " + (config.enabled ? "on" : "off") + ", " + FLIGHTS.size() + " riding now, "
                + IN_FLIGHT.size() + " to set down on rejoin, " + DONE.size() + " arrived so far. Boat role "
                + role() + (hasBoatRole() ? "" : " (MISSING)") + ".";
    }

    // ------------------------------------------------------------------ public API

    /** True when the automatic first-join ride would run (enabled in arrival.json). */
    public static boolean enabledForFirstJoin() {
        return service != null && config.enabled;
    }

    /** True while this player is on (or jumping off) the arrival boat. */
    public static boolean isArriving(@Nonnull UUID player) {
        Long until = INTRO.get(player);
        return FLIGHTS.containsKey(player) || until != null && until > System.currentTimeMillis();
    }

    /** Pull #39: players who are at the language menu or in the first film, before the boat. Until when, at most. */
    private static final Map<UUID, Long> INTRO = new ConcurrentHashMap<>();
    private static final long INTRO_MS = 5 * 60_000L, LANGUAGE_DELAY_MS = 500L;

    /**
     * Pull #39 (Sam, Dec 26): what a new player goes through, in this order: the language menu, before anything else; the film, with the poem in
     * that language; the boat; the Welcome page. /welcome replays all of it. Answers a line for the command, or "" when it goes ahead.
     */
    @Nonnull
    public static String begin(@Nonnull PlayerRef player, @Nonnull World world, boolean replay) {
        if (service == null) return "The arrival isn't installed.";
        UUID id = player.getUuid();
        if (replay) {
            String no = com.skyislands.film.Films.refusal(player, world);
            if (no != null) return no;
        }
        INTRO.put(id, System.currentTimeMillis() + INTRO_MS);
        IN_FLIGHT.add(id.toString());   // who leaves in the middle is set down in the lobby next time, and still picks a language there
        saveState();
        Runnable open = () -> world.execute(() -> {
            if (INTRO.containsKey(id)) com.skyislands.social.LanguagePage.openFirst(service, player, () -> com.skyislands.film.FilmMaker.first(player, world, () -> boat(player, world, replay)));
        });
        ScheduledExecutorService t = ticker;
        if (t == null || replay) open.run();
        else t.schedule(open, LANGUAGE_DELAY_MS, TimeUnit.MILLISECONDS);
        return "";
    }

    /** World thread, after the film. */
    private static void boat(PlayerRef player, World world, boolean replay) {
        INTRO.remove(player.getUuid());
        if (config.enabled) {
            start(player, world, replay);
            return;
        }
        IN_FLIGHT.remove(player.getUuid().toString());
        markDone(player.getUuid().toString());
        showPageLater(player, config.pageDelayMs);
    }

    /**
     * Called from PlayerJoinListener for joins into the sky world. Rejoin after a ride that was cut short:
     * plaza + page. First join without an island: the ride (or plaza + page when the ride is off).
     */
    public static void onJoin(@Nonnull PlayerRef player, @Nonnull World world, boolean firstJoin, boolean hasIsland) {
        IslandService s = service;
        if (s == null) return;
        String id = player.getUuid().toString();
        INTRO.remove(player.getUuid());
        Flight stale = FLIGHTS.remove(player.getUuid());
        if (stale != null) {
            // rejoined before the tick saw them leave: drop the old boat
            onWorld(stale.world, () -> {
                RideService.dismount(player);
                removeBoat(stale);
            });
        }
        if (IN_FLIGHT.remove(id) || stale != null) {
            saveState();
            NO_FALL.put(player.getUuid(), System.currentTimeMillis() + 20_000L);
            player.sendMessage(com.skyislands.social.Fr.raw(player, PREFIX + "Your arrival was cut short. You're set down in the Starter Lobby."));
            setDownOnPlaza(player, null);
            markDone(id);
            showPageLater(player, config.pageDelayMs + 1_500L);
            return;
        }
        if (!firstJoin || hasIsland || DONE.contains(id)) return;
        begin(player, world, false);
    }

    /**
     * Starts the ride for this player (first join, /welcome, /iadmin arrival test). World thread or
     * not. Returns a line for the command sender.
     */
    @Nonnull
    public static String start(@Nonnull PlayerRef player, @Nonnull World world, boolean replay) {
        IslandService s = service;
        if (s == null) return "The arrival isn't installed.";
        if (!IslandService.isSkyWorld(world)) return "The arrival only works in the sky world.";
        if (FLIGHTS.containsKey(player.getUuid())) return "You're already on your way in.";
        try {
            if (com.skyislands.build.BuildSpectator.isWatching(player.getUuid())) {
                return "You're watching your island being built. Try again when it's done.";
            }
        } catch (Throwable ignored) {
            // watch-it-build not loaded
        }
        Flight f = new Flight(player.getUuid(), world, replay);
        f.startAt = System.currentTimeMillis() + (replay ? 300L : START_DELAY_MS);
        FLIGHTS.put(player.getUuid(), f);
        IN_FLIGHT.add(player.getUuid().toString());
        saveState();
        return "Here comes your boat.";
    }

    /** /skip and the dismount key: off the boat, onto the plaza, Welcome page. */
    @Nonnull
    public static String skip(@Nonnull PlayerRef player) {
        Flight f = FLIGHTS.get(player.getUuid());
        if (f == null) return "There's nothing to skip.";
        if (f.phase == Phase.FALL) return "Almost there, hold on!";
        onWorld(f.world, () -> {
            if (FLIGHTS.get(player.getUuid()) != f) return;
            fallBack(f, player, null);
        });
        return "Skipping the ride.";
    }

    // ------------------------------------------------------------------ tick

    private static void safeTick() {
        try {
            Flight m = moored;
            if (FLIGHTS.isEmpty() && m == null) {
                long now = System.currentTimeMillis();
                NO_FALL.values().removeIf(until -> until < now);
                return;
            }
            Set<World> worlds = new HashSet<>();
            for (Flight f : FLIGHTS.values()) worlds.add(f.world);
            if (m != null) worlds.add(m.world);
            for (World w : worlds) {
                String key = w.getName();
                if (!BUSY_WORLDS.add(key)) continue;   // last tick's job hasn't run yet
                try {
                    w.execute(() -> {
                        try {
                            tickWorld(w);
                        } finally {
                            BUSY_WORLDS.remove(key);
                        }
                    });
                } catch (RuntimeException e) {
                    BUSY_WORLDS.remove(key);
                }
            }
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Arrival tick failed");
        }
    }

    /** World thread. */
    private static void tickWorld(World world) {
        long now = System.currentTimeMillis();
        moor(world, now);
        for (Flight f : new ArrayList<>(FLIGHTS.values())) {
            if (f.world != world || FLIGHTS.get(f.player) != f) continue;
            try {
                tickFlight(f, now);
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Arrival step failed; setting the player down");
                PlayerRef p = Universe.get().getPlayer(f.player);
                if (p != null) {
                    fallBack(f, p, null);
                } else {
                    FLIGHTS.remove(f.player, f);
                    removeBoat(f);
                }
            }
        }
    }

    // ------------------------------------------------------------------ the dock (Pull #62)

    /** The boat that is on its way to the sky dock or rests there: one at a time. */
    private static volatile Flight moored;

    /** World thread. Their player has jumped and landed: the empty boat goes to the dock, when that stands and is free; else it is gone, as before. */
    private static void toDock(Flight f, long now) {
        if (moored != null || !config.moorAtDock || f.boat == null || !f.boat.isValid() || f.boatPos == null
                || !com.skyislands.lobby.LobbyPieces.stands(f.world, com.skyislands.lobby.LobbyPieces.Piece.DOCK)) {
            removeBoat(f);
            return;
        }
        int[] lobby = com.skyislands.lobby.LobbyPieces.lobby();
        if (Math.hypot(f.boatPos.x - lobby[0], f.boatPos.z - lobby[2]) > 200) {   // they arrive somewhere else now
            removeBoat(f);
            return;
        }
        f.way = new MoorPath(lobby, f.boatPos.x, f.boatPos.y, f.boatPos.z, f.exitDx, f.exitDz, f.plazaY);
        f.phaseStart = now;
        moored = f;
    }

    private static void moor(World world, long now) {
        Flight f = moored;
        if (f == null || f.world != world) return;
        try {
            double s = (now - f.phaseStart) / 1000.0;
            if (f.boat == null || !f.boat.isValid() || s > MoorPath.ALL) {
                leave(f);
                return;
            }
            double[] at = f.way.at(s);
            moveBoat(f.boat.getStore(), f.boat, new Vector3d(at[0], at[1], at[2]), at[3], at[4], world);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Arrival: the boat could not stay at the dock");
            leave(f);
        }
    }

    private static void leave(Flight f) {
        moored = null;
        removeBoat(f);
    }

    private static void tickFlight(Flight f, long now) {
        PlayerRef p = Universe.get().getPlayer(f.player);
        Ref<EntityStore> pref = p != null ? p.getReference() : null;
        if (p == null || pref == null || !pref.isValid()) {
            // disconnected: stays in IN_FLIGHT, set down on the plaza when they rejoin
            FLIGHTS.remove(f.player, f);
            removeBoat(f);
            return;
        }
        Store<EntityStore> store = pref.getStore();
        if (store.getExternalData().getWorld() != f.world) {
            abort(f, p);   // moved to another world by something else
            return;
        }
        switch (f.phase) {
            case PENDING -> {
                if (now < f.startAt) return;
                if (!plan(f, p, store)) {
                    fallBack(f, p, "The Starter Lobby isn't ready yet. You're set down in the lobby.");
                    return;
                }
                f.phase = Phase.LIFT;
                f.phaseStart = now;
                teleport(store, pref, f.s, lookAlong(f.c.x - f.s.x, f.c.z - f.s.z), f.world);
                f.lastTeleport = now;
            }
            case LIFT -> tickLift(f, p, pref, store, now);
            case FLY -> tickFly(f, p, pref, store, now);
            case HOVER -> {
                holdBoat(f, store);
                if (f.boat == null || !RideService.isSeatedOn(p, f.boat)) {
                    fallBack(f, p, null);
                    return;
                }
                if (now - f.phaseStart >= HOVER_MS) jump(f, p, pref, store, now);
            }
            case FALL -> tickFall(f, p, pref, store, now);
        }
    }

    /** Works out the path. False if the Starter Lobby isn't there or built. */
    private static boolean plan(Flight f, PlayerRef p, Store<EntityStore> store) {
        IslandPlot lobby = starter();
        if (lobby == null || !lobby.built()) return false;
        double[] sp = ShaperCache.get(lobby).spawnPoint();
        ArrivalConfig c = config;
        f.plazaY = sp[1];
        com.skyislands.hub.Spots.Spot picked = com.skyislands.hub.Spots.get(com.skyislands.hub.Spots.Kind.LANDING);
        if (picked != null) {   // Pull #31: exactly where an admin stood, nobody beside it: there may be no room around
            sp = picked.at();
            f.plazaY = sp[1];
        }
        f.land = picked != null ? new Vector3d(sp[0], sp[1], sp[2]) : freeLandingSpot(store, p, sp);
        // come in over open sky: from the side the lobby spawn looks out to
        double dx = 1, dz = 0;
        try {
            double[] d = com.skyislands.protect.StarterChest.openViewDirection(lobby);
            if (picked != null) {
                Vector3d look = picked.transform().getDirection();
                d = new double[]{look.x, look.z};
            }
            double l = Math.hypot(d[0], d[1]);
            if (l > 1e-6) {
                dx = d[0] / l;
                dz = d[1] / l;
            }
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Arrival: no open-view direction for the lobby");
        }
        double maxY = SkyGrid.WORLD_MAX_Y - 8;
        double stopY = Math.min(f.land.y + c.heightClamped(), maxY);
        f.e = new Vector3d(f.land.x, stopY, f.land.z);
        double dist = c.startDistanceClamped();
        f.s = new Vector3d(f.e.x + dx * dist, Math.min(stopY + Math.max(0, c.startExtraHeight), maxY), f.e.z + dz * dist);
        // control point: halfway, swung sideways so the ride curves past the lobby
        double sw = Math.clamp(c.sweep, -1.0, 1.0) * dist;
        f.c = new Vector3d((f.s.x + f.e.x) / 2 - dz * sw, (f.s.y + f.e.y) / 2 + 6, (f.s.z + f.e.z) / 2 + dx * sw);
        double ex = f.e.x - f.c.x, ez = f.e.z - f.c.z, el = Math.hypot(ex, ez);
        f.exitDx = el > 1e-6 ? ex / el : -dx;
        f.exitDz = el > 1e-6 ? ez / el : -dz;
        return true;
    }

    private static void tickLift(Flight f, PlayerRef p, Ref<EntityStore> pref, Store<EntityStore> store, long now) {
        TransformComponent t = store.getComponent(pref, TransformComponent.getComponentType());
        if (t == null) return;
        double dist = new Vector3d(t.getPosition()).distance(f.s);
        if (dist > ARRIVED) {
            if (now - f.phaseStart > LIFT_TIMEOUT_MS) {
                fallBack(f, p, null);
                return;
            }
            if (now - f.lastTeleport > RETELEPORT_MS) {
                teleport(store, pref, f.s, lookAlong(f.c.x - f.s.x, f.c.z - f.s.z), f.world);
                f.lastTeleport = now;
            }
            return;
        }
        if (RideService.isRiding(p)) RideService.dismount(p);   // off a balloon / whale first
        f.boatPos = new Vector3d(f.s);
        f.boat = spawnBoat(store, f.s, f.c.x - f.s.x, f.c.z - f.s.z);
        if (f.boat == null) {
            fallBack(f, p, null);
            return;
        }
        boolean ok = false;
        try {
            ok = RideService.board(p, f.boat, store, seatOffset());
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Arrival: could not seat " + p.getUsername() + " on the boat");
        }
        if (!ok) {
            fallBack(f, p, null);
            return;
        }
        f.boardedAt = now;
        f.phase = Phase.FLY;
        f.phaseStart = now;
        if (config.film) {
            openSkip(f, p, pref, store, true);
            hud(f, p, pref, store, false);
            p.sendMessage(com.skyislands.social.Fr.raw(p, PREFIX + "Type /skip to go straight to the lobby.").color(com.skyislands.social.Tone.HELP.hex));
            return;   // tickFly starts it once the land is there
        }
        depart(f, p, now);
        withoutFilm(f, p);
        if (config.skipButton) openSkip(f, p, pref, store, false);
    }

    /** The boat leaves. */
    private static void depart(Flight f, PlayerRef p, long now) {
        f.rolling = true;
        f.phaseStart = now;
        title(p, "Welcome to The Floating Isles", "Your journey begins");
    }

    private static void openSkip(Flight f, PlayerRef p, Ref<EntityStore> pref, Store<EntityStore> store, boolean film) {
        try {
            f.skipPage = RideSkipPage.open(p, pref, store, film, config.skipButton);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Arrival: the Skip button couldn't open; /skip still works");
        }
    }

    /** Pull #49: their bars at the bottom, map and compass go off the screen for the film, and come back exactly as they were. */
    private static void hud(Flight f, PlayerRef p, @Nullable Ref<EntityStore> pref, @Nullable Store<EntityStore> store, boolean back) {
        try {
            if (pref == null || !pref.isValid() || store == null || back && f.bars == null) return;
            var who = store.getComponent(pref, com.hypixel.hytale.server.core.entity.entities.Player.getComponentType());
            if (who == null) return;
            if (back) who.getHudManager().setVisibleHudComponents(p, f.bars);
            else {
                f.bars = new HashSet<>(who.getHudManager().getVisibleHudComponents());
                who.getHudManager().setVisibleHudComponents(p, Set.of());
                return;
            }
            f.bars = null;
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Arrival: the bars on the screen");
        }
    }

    /** Without the film: the camera behind them, and how to skip. */
    private static void withoutFilm(Flight f, PlayerRef p) {
        boolean third = false;
        try {
            third = ArrivalCamera.tryThirdPerson(p);
        } catch (RuntimeException | LinkageError ignored) {
            // hook only
        }
        if (!third) {
            p.sendMessage(com.skyislands.social.Fr.raw(p, PREFIX + "Tip: press your camera view key to see yourself on the boat. "
                    + "Type /skip to go straight to the lobby.").color(com.skyislands.social.Tone.HELP.hex));
        } else {
            p.sendMessage(com.skyislands.social.Fr.raw(p, PREFIX + "Type /skip to go straight to the lobby.").color(com.skyislands.social.Tone.HELP.hex));
        }
    }

    /** World thread. Takes the Skip key off the screen, if it's still there. Pull #49: the black bars too, and the camera and the screen are theirs again. */
    private static void hideSkip(Flight f, PlayerRef p) {
        if (f.film) com.skyislands.film.BoatCamera.stop(p);
        f.film = false;
        Ref<EntityStore> r = p.getReference();
        hud(f, p, r, r == null || !r.isValid() ? null : r.getStore(), true);
        RideSkipPage page = f.skipPage;
        f.skipPage = null;
        if (page != null) com.skyislands.ui.OpenPages.close(p, page);
    }

    private static void tickFly(Flight f, PlayerRef p, Ref<EntityStore> pref, Store<EntityStore> store, long now) {
        if (f.boat == null || !f.boat.isValid()) {
            fallBack(f, p, null);
            return;
        }
        if (now - f.boardedAt > SEAT_GRACE_MS && !RideService.isSeatedOn(p, f.boat)) {
            // the dismount key: same as /skip
            fallBack(f, p, null);
            return;
        }
        if (!f.rolling) {
            moveBoat(store, f.boat, f.s, f.c.x - f.s.x, f.c.z - f.s.z, f.world);
            long waited = now - f.boardedAt;
            if (waited < 900 || waited < LOAD_MS && com.skyislands.film.BoatCamera.loading(store, pref)) return;
            double flight = config.durationMs() / 1000.0;
            f.film = com.skyislands.film.BoatCamera.start(p, f.world, new com.skyislands.film.BoatShot.Boat() {
                @Override
                public double[] at(double seconds) {
                    Vector3d v = bezier(f, eased(seconds / flight));
                    return new double[]{v.x, v.y, v.z};
                }

                @Override
                public double[] heading(double seconds) {
                    return tangent(f, eased(seconds / flight));
                }
            }, flight, f.land, f.e.y);
            if (!f.film) withoutFilm(f, p);
            if (f.skipPage != null) f.skipPage.light(f.film);
            depart(f, p, now);
        }
        double t = Math.min(1.0, (now - f.phaseStart) / (double) config.durationMs());
        double u = eased(t);
        Vector3d pos = bezier(f, u);
        double[] dir = tangent(f, u);
        f.boatPos = pos;
        moveBoat(store, f.boat, pos, dir[0], dir[1], f.world);
        TransformComponent pt = store.getComponent(pref, TransformComponent.getComponentType());
        if (pt != null && now - f.boardedAt > 3_000L && new Vector3d(pt.getPosition()).distance(pos) > MOVED_AWAY) {
            abort(f, p);   // teleported elsewhere (a command, an admin): let them be
            return;
        }
        if (!f.approachTitle && t >= (f.film ? 0.65 : 0.68)) {
            f.approachTitle = true;
            title(p, "The Starter Lobby", f.film ? "Your new home in the sky" : "Get ready to jump!");
        }
        if (f.film && !f.jumpTitle && t >= 0.93) {
            f.jumpTitle = true;
            title(p, "Get ready to jump!", "The plaza is right below you");
        }
        if (t >= 1.0) {
            f.phase = Phase.HOVER;
            f.phaseStart = now;
        }
    }

    /** Slow at the start and at the end. */
    private static double eased(double t) {
        double x = Math.clamp(t, 0.0, 1.0);
        return x * x * (3 - 2 * x);
    }

    private static void jump(Flight f, PlayerRef p, Ref<EntityStore> pref, Store<EntityStore> store, long now) {
        hideSkip(f, p);   // Pull #56: their own view from here. The game doesn't let a player fall while a film has the camera: they hung in the air
        RideService.dismount(p);   // on this thread: the mount is gone before the push below
        f.phase = Phase.FALL;
        f.phaseStart = now;
        f.jumpedAt = f.sailedAt = now;
        NO_FALL.put(f.player, now + config.noFallMs());
        try {
            ArrivalCamera.restore(p);
        } catch (RuntimeException | LinkageError ignored) {
            // hook only
        }
        // the boat stopped straight above the landing spot, so even without the push they land on it
        try {
            Velocity vel = store.getComponent(pref, Velocity.getComponentType());
            if (vel != null) {
                double fw = config.jumpForward;
                vel.addInstruction(new Vector3d(f.exitDx * fw, config.jumpUp, f.exitDz * fw), null, ChangeVelocityType.Add);
            }
        } catch (RuntimeException | LinkageError e) {
            if (!velocityWarned) {
                velocityWarned = true;
                LOG.at(Level.INFO).withCause(e).log("[SkyIslands] Arrival: jump push unavailable, players just drop");
            }
        }
        p.sendMessage(com.skyislands.social.Fr.raw(p, PREFIX + "Jump!").color(com.skyislands.social.Tone.NEWS.hex));
    }

    private static void tickFall(Flight f, PlayerRef p, Ref<EntityStore> pref, Store<EntityStore> store, long now) {
        // the boat sails on and away, then goes
        if (f.boat != null) {
            if (now - f.jumpedAt > BOAT_LEAVE_MS || !f.boat.isValid()) {
                removeBoat(f);
            } else {
                double sec = (now - f.sailedAt) / 1000.0;
                f.sailedAt = now;
                f.boatPos = new Vector3d(f.boatPos.x + f.exitDx * 9 * sec, f.boatPos.y + 2 * sec, f.boatPos.z + f.exitDz * 9 * sec);
                moveBoat(store, f.boat, f.boatPos, f.exitDx, f.exitDz, f.world);
            }
        }
        TransformComponent t = store.getComponent(pref, TransformComponent.getComponentType());
        Vector3d pos = t != null ? new Vector3d(t.getPosition()) : null;
        if (pos != null && pos.y < f.plazaY - MISSED_BY) {
            // missed the island: straight onto the plaza
            teleport(store, pref, f.land, null, f.world);
            landed(f, p, store, now, f.land);
            return;
        }
        boolean onGround = false;
        if (now - f.jumpedAt > JUMP_GROUND_IGNORE_MS) {
            try {
                MovementStatesComponent msc = store.getComponent(pref, MovementStatesComponent.getComponentType());
                MovementStates ms = msc == null ? null : msc.getMovementStates();
                onGround = ms != null && (ms.onGround || ms.inFluid);
            } catch (RuntimeException | LinkageError ignored) {
                // no movement states: the height check below decides
            }
            if (!onGround && pos != null && pos.y <= f.plazaY + 0.3 && now - f.jumpedAt > 1_500L) onGround = true;
        }
        if (onGround) {
            landed(f, p, store, now, pos != null ? pos : f.land);
        } else if (now - f.jumpedAt > FALL_MAX_MS) {
            // still not down (caught on something?): put them there, never leave them in the air
            teleport(store, pref, f.land, null, f.world);
            landed(f, p, store, now, f.land);
        }
    }

    /** World thread. The "bam": particle burst + sound, then the Welcome page. */
    private static void landed(Flight f, PlayerRef p, Store<EntityStore> store, long now, Vector3d at) {
        FLIGHTS.remove(f.player, f);
        hideSkip(f, p);
        toDock(f, now);
        NO_FALL.put(f.player, now + AFTER_LANDING_MS);
        finish(f);
        impact(p, store, at);
        LOG.at(Level.INFO).log("[SkyIslands] " + p.getUsername() + " arrived on the Starter Lobby");
        showPageLater(p, config.pageDelayMs);
    }

    /**
     * World thread. Something didn't work (or /skip): boat gone, player on the plaza, page. message is shown
     * when given.
     */
    private static void fallBack(Flight f, PlayerRef p, @Nullable String message) {
        FLIGHTS.remove(f.player, f);
        hideSkip(f, p);
        try {
            if (f.boat != null && RideService.isSeatedOn(p, f.boat)) RideService.dismount(p);
        } catch (RuntimeException | LinkageError ignored) {
            // not seated
        }
        removeBoat(f);
        try {
            ArrivalCamera.restore(p);
        } catch (RuntimeException | LinkageError ignored) {
            // hook only
        }
        NO_FALL.put(f.player, System.currentTimeMillis() + 10_000L);
        finish(f);
        if (message != null) p.sendMessage(com.skyislands.social.Fr.raw(p, PREFIX + message));
        setDownOnPlaza(p, f.land);
        showPageLater(p, config.pageDelayMs + 600L);
    }

    /** World thread. The ride stops where they are (they were moved elsewhere); no page. */
    private static void abort(Flight f, PlayerRef p) {
        FLIGHTS.remove(f.player, f);
        hideSkip(f, p);
        try {
            if (f.boat != null && RideService.isSeatedOn(p, f.boat)) RideService.dismount(p);
        } catch (RuntimeException | LinkageError ignored) {
            // not seated
        }
        removeBoat(f);
        ArrivalCamera.restore(p);   // Pull #21
        NO_FALL.put(f.player, System.currentTimeMillis() + 10_000L);
        finish(f);
        p.sendMessage(com.skyislands.social.Fr.raw(p, PREFIX + "Your arrival ride stopped. Type /welcome to see the welcome again."));
    }

    private static void finish(Flight f) {
        String id = f.player.toString();
        IN_FLIGHT.remove(id);
        markDone(id);
    }

    private static void markDone(String id) {
        DONE.add(id);
        saveState();
    }

    // ------------------------------------------------------------------ boat

    /**
     * Where the passenger sits: on the deck (16 model units up, 64 units a block at scale 1). Pull #21: 8 units to the
     * right of the mast (the boat's right side is -x); in the middle, the mast stood right in front of them.
     */
    @Nonnull
    private static Vector3f seatOffset() {
        return new Vector3f((float) (-8.0 / 64.0 * config.scaleClamped()), (float) (16.0 / 64.0 * config.scaleClamped()), 0f);
    }

    /** The boat of arrival.json, or the old one when the server doesn't know it. */
    private static String role() {
        String want = config.boatRole;
        try {
            NPCPlugin npc = NPCPlugin.get();
            return npc.hasRoleName(want) || !npc.hasRoleName(ArrivalConfig.OLD_BOAT) ? want : ArrivalConfig.OLD_BOAT;
        } catch (RuntimeException | LinkageError e) {
            return want;
        }
    }

    private static boolean hasBoatRole() {
        try {
            return NPCPlugin.get().hasRoleName(role());
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    /** Frozen, invulnerable, never-saved boat NPC (like the balloons), or null. */
    @Nullable
    private static Ref<EntityStore> spawnBoat(Store<EntityStore> store, Vector3d at, double fx, double fz) {
        try {
            NPCPlugin npc = NPCPlugin.get();
            String role = role();
            if (!npc.hasRoleName(role)) {
                if (!roleWarned) {
                    LOG.at(Level.WARNING).log("[SkyIslands] Arrival: boat role " + role + " missing; new players go "
                            + "straight to the lobby");
                }
                roleWarned = true;
                return null;
            }
            final float sc = config.scaleClamped();
            var pair = npc.spawnEntity(store, npc.getIndex(role), new Vector3d(at), lookAlong(fx, fz), null,
                    (n, holder, st) -> {
                        holder.ensureComponent(Frozen.getComponentType());
                        holder.ensureComponent(Invulnerable.getComponentType());
                        holder.ensureComponent(EntityStore.REGISTRY.getNonSerializedComponentType());
                        holder.putComponent(EntityScaleComponent.getComponentType(), new EntityScaleComponent(sc));
                    }, null);
            if (pair == null) return null;
            Ref<EntityStore> ref = pair.first();
            if (ref == null || !ref.isValid()) return null;
            store.ensureComponent(ref, Frozen.getComponentType());
            store.ensureComponent(ref, Invulnerable.getComponentType());
            store.ensureComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType());
            store.putComponent(ref, EntityScaleComponent.getComponentType(), new EntityScaleComponent(sc));
            try {
                // board radius 0: nobody else can /island board it; registered for the ride service's safety net
                RideService.registerVehicle("boat", ref, seatOffset(), 0.0);
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Arrival: could not register the boat");
            }
            return ref;
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Arrival: could not spawn the boat");
            return null;
        }
    }

    /** Moves the boat (through the NPC, like the balloons; raw transform as fallback) and turns it. */
    private static void moveBoat(Store<EntityStore> store, Ref<EntityStore> ref, Vector3d pos, double fx, double fz,
                                 World world) {
        if (ref == null || !ref.isValid()) return;
        TransformComponent tc = store.getComponent(ref, TransformComponent.getComponentType());
        boolean moved = false;
        NPCComponent npc = store.getComponent(ref, NPCComponent.getComponentType());
        if (npc != null) {
            try {
                npc.moveTo(ref, pos.x, pos.y, pos.z, store);
                moved = true;
            } catch (RuntimeException | AssertionError e) {
                // fall back to the transform below
            }
        }
        if (!moved && tc != null) tc.setPosition(new Vector3d(pos));
        if (fx * fx + fz * fz > 1e-8) {
            Rotation3f rot = lookAlong(fx, fz);
            if (tc != null) tc.setRotation(rot);
            HeadRotation head = store.getComponent(ref, HeadRotation.getComponentType());
            if (head != null) head.setRotation(rot);
        }
        try {
            KeepLoaded.hold(ref, world, pos.x, pos.y, pos.z, fx * 24, fz * 24);
        } catch (RuntimeException e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Arrival: could not keep the boat's chunks loaded");
        }
    }

    /** Keeps the hovering boat where it stopped. */
    private static void holdBoat(Flight f, Store<EntityStore> store) {
        if (f.boat != null && f.boatPos != null) moveBoat(store, f.boat, f.boatPos, f.exitDx, f.exitDz, f.world);
    }

    private static void removeBoat(Flight f) {
        Ref<EntityStore> b = f.boat;
        f.boat = null;
        if (b == null) return;
        try {
            RideService.unregisterVehicle(b);
        } catch (RuntimeException | LinkageError ignored) {
            // ride service unavailable
        }
        try {
            KeepLoaded.release(b);
        } catch (RuntimeException ignored) {
            // nothing held
        }
        try {
            if (b.isValid()) b.getStore().removeEntity(b, RemoveReason.REMOVE);
        } catch (RuntimeException ignored) {
            // already gone
        }
    }

    // ------------------------------------------------------------------ path

    private static Vector3d bezier(Flight f, double u) {
        double a = (1 - u) * (1 - u), b = 2 * (1 - u) * u, c = u * u;
        return new Vector3d(a * f.s.x + b * f.c.x + c * f.e.x,
                a * f.s.y + b * f.c.y + c * f.e.y,
                a * f.s.z + b * f.c.z + c * f.e.z);
    }

    /** Horizontal heading of the path at u (unit length, or the exit heading at the very end). */
    private static double[] tangent(Flight f, double u) {
        double dx = 2 * (1 - u) * (f.c.x - f.s.x) + 2 * u * (f.e.x - f.c.x);
        double dz = 2 * (1 - u) * (f.c.z - f.s.z) + 2 * u * (f.e.z - f.c.z);
        double l = Math.hypot(dx, dz);
        if (l < 1e-6) return new double[]{f.exitDx, f.exitDz};
        return new double[]{dx / l, dz / l};
    }

    /** The model's bow is +Z; lookAt turns +Z toward (fx, 0, fz) (same as the pterodactyl). */
    private static Rotation3f lookAlong(double fx, double fz) {
        if (fx * fx + fz * fz < 1e-8) return new Rotation3f();
        return Rotation3f.lookAt(fx, 0.0, fz);
    }

    // ------------------------------------------------------------------ plaza

    @Nullable
    private static IslandPlot starter() {
        IslandService s = service;
        if (s == null) return null;
        try {
            return s.registry().starter();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The plaza spawn, or a spot a few blocks to the side when another player stands there. */
    private static Vector3d freeLandingSpot(Store<EntityStore> store, PlayerRef me, double[] sp) {
        double[][] offsets = {{0, 0}, {3, 0}, {-3, 0}, {0, 3}, {0, -3}, {3, 3}, {-3, -3}, {3, -3}, {-3, 3}};
        List<Vector3d> others = new ArrayList<>();
        try {
            for (PlayerRef o : Universe.get().getPlayers()) {
                if (o.getUuid().equals(me.getUuid())) continue;
                Ref<EntityStore> r = o.getReference();
                if (r == null || !r.isValid() || r.getStore() != store) continue;
                others.add(new Vector3d(o.getTransform().getPosition()));
            }
        } catch (RuntimeException | LinkageError ignored) {
            // can't list players: use the plaza spawn
        }
        for (double[] o : offsets) {
            Vector3d c = new Vector3d(sp[0] + o[0], sp[1], sp[2] + o[1]);
            boolean taken = false;
            for (Vector3d q : others) {
                if (Math.hypot(q.x - c.x, q.z - c.z) < OCCUPIED && Math.abs(q.y - c.y) < 4) {
                    taken = true;
                    break;
                }
            }
            if (!taken) return c;
        }
        return new Vector3d(sp[0], sp[1], sp[2]);
    }

    /** Puts the player on the plaza (at spot, or the lobby spawn). Any thread. */
    private static void setDownOnPlaza(PlayerRef p, @Nullable Vector3d spot) {
        IslandService s = service;
        IslandPlot lobby = starter();
        if (s == null || lobby == null) return;
        if (com.skyislands.hub.Spots.send(com.skyislands.hub.Spots.Kind.LANDING, p)) return;   // Pull #31
        try {
            if (spot != null) {
                World sky = IslandService.skyWorldFor(p);
                if (sky != null) {
                    double[] sp = {spot.x, spot.y, spot.z};
                    IslandService.teleport(p, sky, IslandService.spawnTransform(lobby, sp));
                    return;
                }
            }
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Arrival: direct set-down failed, using the lobby teleport");
        }
        s.teleportToIsland(p, lobby);
    }

    // ------------------------------------------------------------------ effects

    private static void title(PlayerRef p, String title, String sub) {
        com.skyislands.social.BigTitle.show(p, title, sub);   // Pull #25: on a gold plate, with a gear
    }

    /**
     * Pull #23 (visual upgrade 1): a gold sparkle burst a little above the landing spot, on top of the ring.
     * "Magic_Sparks_GS" is a particle system in Hytale's own Assets.zip (checked by name, not seen in game).
     */
    private static final String LANDING_SPARKLES = "Magic_Sparks_GS";

    /** World thread. Particle ring + sound at the landing spot (each skipped when its id is "" or unknown). */
    private static void impact(PlayerRef p, Store<EntityStore> store, Vector3d at) {
        ArrivalConfig c = config;
        if (c.landingParticle != null && !c.landingParticle.isBlank()) {
            List<Ref<EntityStore>> to = new ArrayList<>();
            try {
                for (PlayerRef o : Universe.get().getPlayers()) {
                    Ref<EntityStore> r = o.getReference();
                    if (r == null || !r.isValid() || r.getStore() != store) continue;
                    Vector3d q = o.getTransform().getPosition();
                    if (q != null && q.distance(at) < 64) to.add(r);
                }
            } catch (RuntimeException | LinkageError ignored) {
                // just the lander below
            }
            Ref<EntityStore> me = p.getReference();
            if (to.isEmpty() && me != null) to.add(me);
            float scale = (float) Math.clamp(c.landingParticleScale, 0.1, 10.0);
            try {
                ParticleUtil.spawnParticleEffect(c.landingParticle, at.x, at.y + 0.2, at.z, 0f, 0f, 0f, scale, null,
                        null, to, store);
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4;
                    ParticleUtil.spawnParticleEffect(c.landingParticle, at.x + Math.cos(a) * 1.4, at.y + 0.2,
                            at.z + Math.sin(a) * 1.4, (float) a, 0f, 0f, scale, null, null, to, store);
                }
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Arrival: landing particle failed");
            }
            try {
                // Pull #26: three gears turn flat on the ground, inside the ring
                if (com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem.getAssetMap().getAsset(com.skyislands.util.Bursts.LANDING) != null)
                    ParticleUtil.spawnParticleEffect(com.skyislands.util.Bursts.LANDING, at.x, at.y + 0.08, at.z, 0f, 0f, 0f, scale, null, null, to, store);
                ParticleUtil.spawnParticleEffect(LANDING_SPARKLES, at.x, at.y + 1.2, at.z, 0f, 0f, 0f, scale, null,
                        null, to, store);
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Arrival: landing sparkles failed");
            }
        }
        if (c.landingSound != null && !c.landingSound.isBlank()) {
            try {
                var map = SoundEvent.getAssetMap();
                int sound = map == null ? -1 : map.getIndexOrDefault(c.landingSound, -1);
                if (sound >= 0) {
                    SoundUtil.playSoundEvent2dToPlayer(p, sound, SoundCategory.Ambient,
                            (float) Math.clamp(c.landingSoundVolume, 0.0, 2.0), 1.0f);
                }
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Arrival: landing sound failed");
            }
        }
    }

    // ------------------------------------------------------------------ teleports

    private static void teleport(Store<EntityStore> store, Ref<EntityStore> pref, Vector3d to, @Nullable Rotation3f look,
                                 World world) {
        Rotation3f rot = look;
        if (rot == null) {
            TransformComponent t = store.getComponent(pref, TransformComponent.getComponentType());
            rot = t != null && t.getRotation() != null ? t.getRotation() : new Rotation3f();
        }
        store.putComponent(pref, Teleport.getComponentType(),
                Teleport.createForPlayer(world, new Transform(new Vector3d(to), rot)));
    }

    // ------------------------------------------------------------------ page

    /** Opens the Welcome page after delayMs, on the player's world thread; the language menu first when none was picked. */
    static void showPageLater(@Nonnull PlayerRef p, long delayMs) {
        ScheduledExecutorService t = ticker;
        Runnable open = () -> {
            try {
                World w = Universe.get().getWorld(p.getWorldUuid());
                if (w == null) return;
                w.execute(() -> {
                    com.skyislands.social.LanguagePage.openAfterArrival(service, p);
                });
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not open the Welcome page");
            }
        };
        if (t == null) {
            open.run();
        } else {
            t.schedule(open, Math.max(0, delayMs), TimeUnit.MILLISECONDS);
        }
    }

    // ------------------------------------------------------------------ persistence

    private static Path stateFile() {
        Path d = dataDir;
        return d == null ? null : d.resolve(STATE_FILE);
    }

    private static void loadState() {
        IN_FLIGHT.clear();
        DONE.clear();
        Path f = stateFile();
        if (f == null || !Files.exists(f)) return;
        try {
            StateData d = new Gson().fromJson(Files.readString(f, StandardCharsets.UTF_8), StateData.class);
            if (d != null) {
                if (d.inFlight != null) IN_FLIGHT.addAll(d.inFlight);
                if (d.done != null) DONE.addAll(d.done);
            }
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read " + STATE_FILE + "; starting fresh.");
        }
    }

    /** Saves on this service's thread (never the world thread). */
    private static void saveState() {
        ScheduledExecutorService t = ticker;
        if (t == null) {
            saveStateNow();
            return;
        }
        try {
            t.execute(ArrivalService::saveStateNow);
        } catch (RuntimeException e) {
            saveStateNow();
        }
    }

    private static synchronized void saveStateNow() {
        Path f = stateFile();
        if (f == null) return;
        try {
            StateData d = new StateData();
            d.inFlight.addAll(new LinkedHashSet<>(IN_FLIGHT));
            d.done.addAll(new LinkedHashSet<>(DONE));
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(d), StandardCharsets.UTF_8);
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save " + STATE_FILE);
        }
    }

    // ------------------------------------------------------------------ helpers

    static IslandService service() {
        return service;
    }

    private static void onWorld(World world, Runnable job) {
        if (world == null) return;
        if (world.isInThread()) {
            job.run();
        } else {
            world.execute(job);
        }
    }

    // ------------------------------------------------------------------ damage

    private static boolean noFall(UUID id) {
        Long until = NO_FALL.get(id);
        if (until == null) return false;
        if (until < System.currentTimeMillis()) {
            NO_FALL.remove(id, until);
            return false;
        }
        return true;
    }

    /**
     * On the boat (or waiting to board): no damage at all. Jumping off: no fall damage until they land or
     * noFallSeconds pass. Same filter group as ProtectionSystems.SoftLanding.
     */
    static final class NoDamageWhileArriving extends DamageEventSystem {
        @Override
        public SystemGroup<EntityStore> getGroup() {
            return DamageModule.get().getFilterDamageGroup();
        }

        @Override
        public Query<EntityStore> getQuery() {
            return TransformComponent.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull Damage damage) {
            if (damage.isCancelled()) return;
            if (FLIGHTS.isEmpty() && NO_FALL.isEmpty()) return;
            PlayerRef pr = chunk.getComponent(index, PlayerRef.getComponentType());
            if (pr == null) return;
            UUID id = pr.getUuid();
            Flight f = FLIGHTS.get(id);
            if (f != null && f.phase != Phase.FALL && f.phase != Phase.PENDING) {
                damage.setCancelled(true);
            } else if (damage.getCause() == DamageCause.FALL && (f != null || noFall(id))) {
                damage.setCancelled(true);
            }
        }
    }
}
