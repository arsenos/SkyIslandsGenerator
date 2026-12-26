package com.skyislands.ride;

import com.hypixel.hytale.builtin.mounts.MountedByComponent;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.MovementControllerType;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistry;
import org.joml.Vector3d;
import org.joml.Vector3f;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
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
 * Lets players ride as passengers on flying entities (sky whale gondolas, balloon baskets).
 *
 * <p>Boarding uses the game's own mount system: a {@link MountedComponent} with the
 * {@link MovementControllerType#Passenger} controller is added to the player, pointing at the
 * vehicle entity. The built-in MountSystems then register the player in the vehicle's
 * {@link MountedByComponent}, tell every client (MountedUpdate) and the client draws the player
 * attached to the vehicle, so the ride is smooth. Passengers never steer the vehicle (the built-in
 * input system only moves the mount for the driver). The player can step off on their own with
 * the game's dismount key (the client sends a Dismount packet; the built-in handler removes the
 * component), or with /island leave.
 *
 * <p>If the mount component cannot be used (mount plugin missing), the player is instead moved to
 * the seat five times per second (follow mode, visibly jerkier).
 *
 * <p>Vehicles register themselves with {@link #registerVehicle}, the ones with a platform to sit on (balloons, whales) with
 * {@link #registerPlatform}, and must call {@link #unregisterVehicle} (or {@link #dismountAll}) before they despawn. As a
 * safety net, riders of a vehicle that disappears are set down on the nearest island, and so is a player who left the game
 * (or was on when the server stopped) while riding, when they come back in mid-air (Pull #30, riders.txt).
 *
 * <p>Players get on a platform by standing on it for a moment ({@link #autoSeat}) or with the Use key ({@link HopOn}).
 *
 * <p>All entity work happens on the vehicle's world thread.
 */
public final class RideService {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final long TICK_MS = 200;
    private static final int MAX_SEATS = Hop.SEATS;
    /** The key that gets a player off also counts as a press of the Use key: this long, it doesn't put them back on. */
    private static final long JUST_LEFT_MS = 1_500L;

    /** A registered vehicle. seatOffset is in vehicle-local space, in blocks; half is half the width of its platform, 0 without one. */
    public record Vehicle(String kind, Ref<EntityStore> ref, World world, Vector3f seatOffset,
                          double boardRadius, @Nullable String anchorNode, double half) {
        boolean platform() {
            return half > 0;
        }

        boolean balloon() {
            return kind.equals("balloon");
        }
    }

    /** A player currently riding. follow = teleport-follow fallback instead of a real mount. */
    private record Rider(UUID playerUuid, Ref<EntityStore> vehicle, World world, int seat, Vector3f offset,
                         boolean follow) {
    }

    private static final Map<Ref<EntityStore>, Vehicle> VEHICLES = new ConcurrentHashMap<>();
    private static final Map<UUID, Rider> RIDERS = new ConcurrentHashMap<>();

    private static volatile IslandService service;
    private static volatile ScheduledExecutorService ticker;
    private static volatile boolean mountApiBroken;
    /** When each player last got off a ride. */
    private static final Map<UUID, Long> LEFT = new ConcurrentHashMap<>();
    /** Everyone sitting or standing on a platform, and who left the game from there or was on when the server stopped. Saved in riders.txt. */
    private static final Set<UUID> ABOARD = ConcurrentHashMap.newKeySet();
    private static volatile boolean aboardChanged;
    private static volatile Path aboardFile;

    private RideService() {
    }

    // ------------------------------------------------------------------ lifecycle

    /** Call once from SkyIslandsPlugin.setup()/start(). */
    public static synchronized void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService islandService) {
        service = islandService;
        try {
            com.skyislands.build.BuildSpectator.install(plugin, islandService);   // "watch it build" holds
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Watch-it-build could not start");
        }
        if (ticker != null) return;
        try {
            aboardFile = plugin.getDataDirectory().resolve("riders.txt");
            if (Files.exists(aboardFile)) for (String l : Files.readAllLines(aboardFile)) if (!l.isBlank()) ABOARD.add(UUID.fromString(l.trim()));
            plugin.getEventRegistry().registerGlobal(PlayerReadyEvent.class, RideService::onReady);
        } catch (IOException | RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Riders who leave in mid-air are not caught when they come back");
        }
        HopOn.install();
        ticker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Rides");
            t.setDaemon(true);
            return t;
        });
        ticker.scheduleAtFixedRate(RideService::safeTick, 1000, TICK_MS, TimeUnit.MILLISECONDS);
        LOG.at(Level.INFO).log("[SkyIslands] Ride service ready");
    }

    /** Call from SkyIslandsPlugin shutdown: everyone steps off where they are. */
    public static synchronized void stop() {
        try {
            com.skyislands.build.BuildSpectator.stop();   // set down anyone watching an island being built
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Could not stop watch-it-build");
        }
        if (ticker != null) {
            ticker.shutdownNow();
            ticker = null;
        }
        HopOn.stop();
        saveAboard();   // whoever rides now comes back in mid-air
        for (Rider r : new ArrayList<>(RIDERS.values())) {
            try {
                onWorld(r.world(), () -> {
                    PlayerRef p = Universe.get().getPlayer(r.playerUuid());
                    if (p != null) removeMount(p, r);
                });
            } catch (Throwable ignored) {
                // world already stopped
            }
        }
        RIDERS.clear();
        VEHICLES.clear();
    }

    // ------------------------------------------------------------------ vehicle registry

    /**
     * Makes a vehicle boardable with /island board.
     *
     * @param kind        "whale", "balloon", ... (shown to players)
     * @param ref         the vehicle entity
     * @param seatOffset  where passengers stand, relative to the vehicle origin, in blocks
     * @param boardRadius how close (blocks, measured from the seat) a player must be to board
     */
    public static void registerVehicle(@Nonnull String kind, @Nonnull Ref<EntityStore> ref,
                                       @Nonnull Vector3f seatOffset, double boardRadius) {
        registerVehicle(kind, ref, seatOffset, boardRadius, null);
    }

    /**
     * Same, with a model node to seat passengers on. The client uses the node when the vehicle's
     * model has it and falls back to seatOffset otherwise.
     */
    public static void registerVehicle(@Nonnull String kind, @Nonnull Ref<EntityStore> ref,
                                       @Nonnull Vector3f seatOffset, double boardRadius,
                                       @Nullable String anchorNode) {
        World world = ref.getStore().getExternalData().getWorld();
        VEHICLES.put(ref, new Vehicle(kind, ref, world, new Vector3f(seatOffset), boardRadius, anchorNode, 0));
    }

    /**
     * A vehicle with a platform players sit on ("balloon" or "whale"): {@code floor} is the middle of its floor, half is half its width, in blocks.
     * It has {@link Hop#SEATS} places, and players can hop on it with the Use key (Pull #30).
     */
    public static void registerPlatform(@Nonnull String kind, @Nonnull Ref<EntityStore> ref, @Nonnull Vector3f floor, double boardRadius, double half) {
        World world = ref.getStore().getExternalData().getWorld();
        VEHICLES.put(ref, new Vehicle(kind, ref, world, new Vector3f(floor), boardRadius, null, half));
    }

    /** Any thread: does this world have a platform now? */
    static boolean hasPlatforms(@Nonnull World world) {
        for (Vehicle v : VEHICLES.values()) if (v.platform() && v.world() == world) return true;
        return false;
    }

    static List<Vehicle> platforms(@Nonnull Store<EntityStore> store) {
        List<Vehicle> out = new ArrayList<>();
        for (Vehicle v : VEHICLES.values()) if (v.platform() && v.ref().isValid() && v.ref().getStore() == store) out.add(v);
        return out;
    }

    /** World thread. Where in the world the next rider of this platform will sit, or null when every place is taken. */
    @Nullable
    static Vector3d freePlace(@Nonnull Vehicle v, @Nonnull Store<EntityStore> store) {
        int seat = pickSeat(v.ref(), store);
        return seat == 0 ? null : seatPosition(store, v.ref(), place(v.seatOffset(), seat, v));
    }

    /** True for a moment after a player got off. */
    static boolean leftJustNow(@Nonnull UUID player) {
        Long at = LEFT.get(player);
        return at != null && System.currentTimeMillis() - at < JUST_LEFT_MS;
    }

    /** Does something on this world's thread a little later. */
    static void later(@Nonnull World world, long ms, @Nonnull Runnable job) {
        ScheduledExecutorService t = ticker;
        if (t == null || t.isShutdown()) return;
        t.schedule(() -> {
            try {
                onWorld(world, job);
            } catch (RuntimeException e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] A ride step was skipped: the world is gone");
            }
        }, ms, TimeUnit.MILLISECONDS);
    }

    /** Removes a vehicle; anyone riding it is set down on the nearest island. Call before despawning it. */
    public static void unregisterVehicle(@Nonnull Ref<EntityStore> ref) {
        Vehicle v = VEHICLES.remove(ref);
        if (hasRiders(ref)) {
            World world = v != null ? v.world() : ref.getStore().getExternalData().getWorld();
            onWorld(world, () -> landRidersOf(ref));
        }
    }

    /** Registered vehicles (snapshot). */
    public static List<Vehicle> vehicles() {
        return new ArrayList<>(VEHICLES.values());
    }

    /** True if any player is riding this vehicle. */
    public static boolean hasRiders(@Nonnull Ref<EntityStore> vehicle) {
        for (Rider r : RIDERS.values()) {
            if (r.vehicle().equals(vehicle)) return true;
        }
        return false;
    }

    /** True if the player is riding something through this service. */
    public static boolean isRiding(@Nonnull PlayerRef player) {
        return RIDERS.containsKey(player.getUuid());
    }

    /**
     * True if the player is seated on this vehicle right now: the mount component still points at it, or
     * they ride it in follow mode. World thread.
     */
    public static boolean isSeatedOn(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> vehicle) {
        Rider r = RIDERS.get(player.getUuid());
        if (r == null || !r.vehicle().equals(vehicle)) return false;
        if (r.follow()) return true;
        Ref<EntityStore> pref = player.getReference();
        if (pref == null || !pref.isValid()) return false;
        MountedComponent mc = pref.getStore().getComponent(pref, MountedComponent.getComponentType());
        return mc != null && vehicle.equals(mc.getMountedToEntity());
    }

    // ------------------------------------------------------------------ boarding

    /** Boards the player as a passenger. Must run on the world thread (commands already do). */
    public static boolean board(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> vehicle,
                                @Nonnull Store<EntityStore> store, @Nonnull Vector3f offset) {
        return board(player, vehicle, store, offset, null);
    }

    /** Boards the player as a passenger, seated on anchorNode if the vehicle model has it. */
    public static boolean board(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> vehicle,
                                @Nonnull Store<EntityStore> store, @Nonnull Vector3f offset,
                                @Nullable String anchorNode) {
        Ref<EntityStore> pref = player.getReference();
        if (pref == null || !pref.isValid() || !vehicle.isValid()) return false;
        if (pref.getStore() != store || vehicle.getStore() != store) return false;
        World world = store.getExternalData().getWorld();
        Vehicle v = VEHICLES.get(vehicle);
        boolean platform = v != null && v.platform();
        if (platform && pickSeat(vehicle, store) == 0) return false;   // full

        Rider old = RIDERS.remove(player.getUuid());
        if (old != null) removeMount(player, old);

        int free = pickSeat(vehicle, store), seat = free == 0 ? MAX_SEATS : free;
        Vector3f seatOffset = platform ? place(offset, seat, v) : spread(offset, seat);
        if (!mountApiBroken) {
            try {
                store.tryRemoveComponent(pref, MountedComponent.getComponentType());
                store.addComponent(pref, MountedComponent.getComponentType(),
                        MountedComponent.forEntity(vehicle, seat, anchorNode, seatOffset, MovementControllerType.Passenger));
                RIDERS.put(player.getUuid(), new Rider(player.getUuid(), vehicle, world, seat, seatOffset, false));
                if (platform) aboard(player.getUuid(), true);
                return true;
            } catch (LinkageError | NullPointerException t) {
                // Mount plugin missing or not loaded: switch every ride to follow mode.
                mountApiBroken = true;
                LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Passenger mount unavailable, using follow mode for rides");
            } catch (RuntimeException t) {
                LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Could not board " + player.getUsername());
                return false;
            }
        }
        RIDERS.put(player.getUuid(), new Rider(player.getUuid(), vehicle, world, seat, seatOffset, true));
        if (platform) aboard(player.getUuid(), true);
        followStep(store, pref, vehicle, seatOffset, world);
        return true;
    }

    /** World thread. Seats a player who is on this platform, and tells them how to get off. False: every place is taken. */
    static boolean seat(@Nonnull PlayerRef player, @Nonnull Vehicle v, @Nonnull Store<EntityStore> store) {
        if (!board(player, v.ref(), store, v.seatOffset())) return false;
        UUID id = player.getUuid();
        AUTO_SEATED.add(id);
        STANDING_SINCE.remove(id);
        STEPPED_OFF.remove(id);
        player.sendMessage(com.skyislands.social.Fr.raw(player, "[Sky Islands] " + (v.balloon()
                ? "You're riding the balloon. Press F to step off." : "You're riding the sky whale. Press F to step off.")));
        return true;
    }

    // ---- smooth rides: players standing on a deck/basket are seated (game mount, drawn smoothly) ----
    // The invisible deck blocks can only sit on whole block positions, so players standing on them were
    // moved in steps (or pushed by velocity) every tick, which looked jumpy at cruise speed. A seated
    // passenger is attached by the game's mount system instead, which the client draws smoothly.

    /** Stand this long on a deck before being seated (lets players jump on and settle). */
    private static final long AUTO_SEAT_AFTER_MS = 700L;
    /** First time each player was seen standing on a deck, unseated. */
    private static final Map<UUID, Long> STANDING_SINCE = new ConcurrentHashMap<>();
    /** Players seated on a platform. */
    private static final Set<UUID> AUTO_SEATED = ConcurrentHashMap.newKeySet();
    /** Players who stepped off, with when they last stood on a deck: not seated again until off decks this long. */
    private static final Map<UUID, Long> STEPPED_OFF = new ConcurrentHashMap<>();
    private static final long STEPPED_OFF_CLEAR_MS = 3_000L;

    /**
     * World thread. Seats every player in {@code standing} (unseated players on the vehicle's deck) after a
     * short moment, unless they stepped off and haven't left the deck since. {@code lastStanding} is the
     * caller's per-vehicle set of who stood there last tick (kept up to date here).
     */
    public static void autoSeat(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> vehicle,
                                @Nonnull List<PlayerRef> standing, @Nonnull Set<UUID> lastStanding) {
        Vehicle v = VEHICLES.get(vehicle);
        if (v == null) return;
        long nowMs = System.currentTimeMillis();
        Set<UUID> here = new HashSet<>();
        // seated here, no longer riding: they stepped off with the game's key
        AUTO_SEATED.removeIf(id -> {
            if (RIDERS.containsKey(id)) return false;
            STEPPED_OFF.put(id, nowMs);
            return true;
        });
        STEPPED_OFF.values().removeIf(t -> nowMs - t > STEPPED_OFF_CLEAR_MS);
        for (PlayerRef p : standing) {
            UUID id = p.getUuid();
            here.add(id);
            aboard(id, true);   // who leaves the game from here is in mid-air when they come back, too
            if (STEPPED_OFF.containsKey(id)) {
                STEPPED_OFF.put(id, nowMs);   // still standing on a deck after stepping off: leave them be
                continue;
            }
            long since = STANDING_SINCE.computeIfAbsent(id, k -> nowMs);
            if (nowMs - since < AUTO_SEAT_AFTER_MS) continue;
            seat(p, v, store);
        }
        // players who left this deck: their standing timer starts over next time
        lastStanding.removeIf(id -> {
            if (here.contains(id)) return false;
            STANDING_SINCE.remove(id);
            PlayerRef p = Universe.get().getPlayer(id);
            if (p != null && p.getReference() != null && !RIDERS.containsKey(id)) aboard(id, false);   // walked or jumped off
            return true;
        });
        lastStanding.addAll(here);
    }

    /** Lets the player off where they are (they can open a glider). Safe from any thread. */
    public static void dismount(@Nonnull PlayerRef player) {
        Rider r = RIDERS.remove(player.getUuid());
        if (r == null) return;
        gotOff(player.getUuid());
        onWorld(r.world(), () -> removeMount(player, r));
    }

    /**
     * Takes everyone off this vehicle and sets them down on the nearest island, so nobody is left
     * hanging over the void when it despawns. Safe from any thread.
     */
    public static void dismountAll(@Nonnull Ref<EntityStore> vehicle, @Nonnull Store<EntityStore> store) {
        if (!hasRiders(vehicle)) return;
        onWorld(store.getExternalData().getWorld(), () -> landRidersOf(vehicle));
    }

    /** The nearest registered vehicle whose seat is within its board radius of pos, or null. */
    @Nullable
    public static Vehicle nearestBoardable(@Nonnull Store<EntityStore> store, @Nonnull Vector3d pos) {
        Vehicle best = null;
        double bestD = Double.MAX_VALUE;
        for (Vehicle v : VEHICLES.values()) {
            if (!v.ref().isValid() || v.ref().getStore() != store) continue;
            Vector3d seat = seatPosition(store, v.ref(), v.seatOffset());
            if (seat == null) continue;
            double d = seat.distance(pos);
            if (d <= v.boardRadius() && d < bestD) {
                best = v;
                bestD = d;
            }
        }
        return best;
    }

    /** Distance from pos to the nearest registered vehicle seat in this store, or -1 if none. */
    public static double nearestVehicleDistance(@Nonnull Store<EntityStore> store, @Nonnull Vector3d pos) {
        double best = -1;
        for (Vehicle v : VEHICLES.values()) {
            if (!v.ref().isValid() || v.ref().getStore() != store) continue;
            Vector3d seat = seatPosition(store, v.ref(), v.seatOffset());
            if (seat == null) continue;
            double d = seat.distance(pos);
            if (best < 0 || d < best) best = d;
        }
        return best;
    }

    /** World position of a seat: vehicle position plus the offset turned by the vehicle's yaw. */
    @Nullable
    public static Vector3d seatPosition(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> vehicle,
                                        @Nonnull Vector3f offset) {
        TransformComponent t = store.getComponent(vehicle, TransformComponent.getComponentType());
        if (t == null) return null;
        Vector3d local = new Vector3d(offset.x, offset.y, offset.z);
        Rotation3f rot = t.getRotation();
        if (rot != null) local.rotateY(rot.yaw());
        return new Vector3d(t.getPosition()).add(local);
    }

    // ------------------------------------------------------------------ internals

    /** The first free seat, from 1, or 0 when they're all taken. */
    private static int pickSeat(Ref<EntityStore> vehicle, Store<EntityStore> store) {
        MountedByComponent by = null;
        try {
            by = store.getComponent(vehicle, MountedByComponent.getComponentType());
        } catch (Throwable ignored) {
            // mount plugin missing: any seat number will do for follow mode
        }
        Set<Integer> taken = new HashSet<>();
        for (Rider r : RIDERS.values()) {
            if (r.vehicle().equals(vehicle)) taken.add(r.seat());
        }
        // Seat 0 is the driver's; passengers start at 1.
        for (int i = 1; i <= MAX_SEATS; i++) {
            boolean free = by == null || by.getPassengerInSeat(i, store) == null;
            if (free && !taken.contains(i)) return i;
        }
        return 0;
    }

    /** Rider number {@code seat} of a platform: their own place on its floor. */
    private static Vector3f place(Vector3f floor, int seat, Vehicle v) {
        float[] s = Hop.seat(seat, v.half());
        return new Vector3f(floor.x + s[0], floor.y, floor.z + s[1]);
    }

    /** Spreads passengers a little so several riders don't stand inside each other. */
    private static Vector3f spread(Vector3f base, int seat) {
        int i = Math.max(0, seat - 1) % 4;
        float dx = (i == 1 ? 0.6f : i == 2 ? -0.6f : 0f);
        float dz = (i == 3 ? -0.6f : 0f);
        return new Vector3f(base.x + dx, base.y, base.z + dz);
    }

    /** World thread. Removes the mount (if it is ours) without moving the player. */
    private static void removeMount(PlayerRef player, Rider r) {
        Ref<EntityStore> pref = player.getReference();
        if (pref == null || !pref.isValid() || r.follow()) return;
        Store<EntityStore> store = pref.getStore();
        try {
            MountedComponent mc = store.getComponent(pref, MountedComponent.getComponentType());
            if (mc != null && r.vehicle().equals(mc.getMountedToEntity())) {
                store.tryRemoveComponent(pref, MountedComponent.getComponentType());
            }
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Could not dismount " + player.getUsername());
        }
    }

    /** World thread. Takes every rider off the vehicle and puts them on the nearest island. */
    private static void landRidersOf(Ref<EntityStore> vehicle) {
        for (Rider r : new ArrayList<>(RIDERS.values())) {
            if (!r.vehicle().equals(vehicle)) continue;
            RIDERS.remove(r.playerUuid());
            PlayerRef p = Universe.get().getPlayer(r.playerUuid());
            if (p == null) continue;   // left the game: caught when they come back
            gotOff(r.playerUuid());
            removeMount(p, r);
            // watching an island being built: BuildSpectator puts them back on a new anchor
            if (com.skyislands.build.BuildSpectator.isWatching(r.playerUuid()) || com.skyislands.film.Films.isWatching(r.playerUuid())) continue;
            landOnNearestIsland(p);
        }
    }

    private static void landOnNearestIsland(PlayerRef player) {
        IslandService s = service;
        if (s == null) return;
        try {
            Vector3d pos = player.getTransform().getPosition();
            IslandPlot best = null;
            double bestD = Double.MAX_VALUE;
            for (IslandPlot plot : s.registry().allPlots()) {
                if (IslandRegistry.DELETING.contains(plot.id()) || !plot.built()) continue;
                double dx = plot.centerWorldX() - pos.x;
                double dz = plot.centerWorldZ() - pos.z;
                double d = dx * dx + dz * dz;
                if (d < bestD) {
                    bestD = d;
                    best = plot;
                }
            }
            if (best != null) {
                player.sendMessage(com.skyislands.social.Fr.raw(player, "[Sky Islands] Your ride has gone. You are set down safely on the nearest island."));
                s.teleportToIsland(player, best);
            } else {
                player.sendMessage(com.skyislands.social.Fr.raw(player, "[Sky Islands] Your ride has gone. Open your glider."));
            }
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Could not land " + player.getUsername());
        }
    }

    /** Fallback: puts the player on the seat, keeping where they look. */
    private static void followStep(Store<EntityStore> store, Ref<EntityStore> pref, Ref<EntityStore> vehicle,
                                   Vector3f offset, World world) {
        Vector3d seat = seatPosition(store, vehicle, offset);
        if (seat == null) return;
        TransformComponent pt = store.getComponent(pref, TransformComponent.getComponentType());
        Rotation3f rot = pt != null ? pt.getRotation() : new Rotation3f();
        store.putComponent(pref, Teleport.getComponentType(), Teleport.createForPlayer(seat, rot));
    }

    private static void safeTick() {
        try {
            tick();
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Ride tick failed");
        }
    }

    /** Scheduler thread: one job per world that has riders or vehicles. */
    private static void tick() {
        Set<World> worlds = new HashSet<>();
        for (Rider r : RIDERS.values()) worlds.add(r.world());
        for (Vehicle v : VEHICLES.values()) worlds.add(v.world());
        worlds.addAll(HopOn.worlds());
        for (World w : worlds) {
            try {
                onWorld(w, () -> tickWorld(w));
            } catch (RuntimeException e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] No ride tick in a world that is stopping");
            }
        }
        long now = System.currentTimeMillis();
        LEFT.values().removeIf(at -> now - at > 10 * JUST_LEFT_MS);
        if (aboardChanged) saveAboard();
    }

    /** World thread. */
    private static void tickWorld(World world) {
        // Vehicles that vanished without unregistering.
        for (Vehicle v : new ArrayList<>(VEHICLES.values())) {
            if (v.world() == world && !v.ref().isValid()) {
                VEHICLES.remove(v.ref());
                landRidersOf(v.ref());
            }
        }
        for (Rider r : new ArrayList<>(RIDERS.values())) {
            if (r.world() != world || RIDERS.get(r.playerUuid()) != r) continue;
            PlayerRef p = Universe.get().getPlayer(r.playerUuid());
            Ref<EntityStore> pref = p != null ? p.getReference() : null;
            if (pref == null || !pref.isValid() || pref.getStore() != r.vehicle().getStore()) {
                RIDERS.remove(r.playerUuid()); // logged off or changed world
                if (pref != null && pref.isValid()) aboard(r.playerUuid(), false);   // another world: nothing to catch later
                continue;
            }
            if (!r.vehicle().isValid()) {
                landRidersOf(r.vehicle());
                continue;
            }
            Store<EntityStore> store = pref.getStore();
            if (r.follow()) {
                followStep(store, pref, r.vehicle(), r.offset(), world);
                continue;
            }
            MountedComponent mc = store.getComponent(pref, MountedComponent.getComponentType());
            if (mc == null || !r.vehicle().equals(mc.getMountedToEntity())) {
                // They used the dismount key (or something else took them off).
                RIDERS.remove(r.playerUuid());
                gotOff(r.playerUuid());
                if (!com.skyislands.build.BuildSpectator.isWatching(r.playerUuid()) && !com.skyislands.film.Films.isWatching(r.playerUuid())) {   // watchers are seated again
                    p.sendMessage(com.skyislands.social.Fr.raw(p, "[Sky Islands] You have stepped off. Open your glider to descend gently."));
                }
            }
        }
        HopOn.look(world);
    }

    // ------------------------------------------------------------------ riders who leave the game (Pull #30)

    private static void gotOff(UUID player) {
        LEFT.put(player, System.currentTimeMillis());
        aboard(player, false);
    }

    /** Who comes back to the game in mid-air when they leave now. */
    static void aboard(UUID player, boolean on) {
        if (on ? ABOARD.add(player) : ABOARD.remove(player)) aboardChanged = true;
    }

    private static synchronized void saveAboard() {
        Path file = aboardFile;
        if (file == null) return;
        aboardChanged = false;
        try {
            List<String> lines = new ArrayList<>();
            for (UUID id : ABOARD) lines.add(id.toString());
            Files.write(file, lines);
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save riders.txt");
        }
    }

    /** They left the game on a platform, and that is long gone: set down on the nearest island, unless they stand on something. */
    private static void onReady(@Nonnull PlayerReadyEvent event) {
        PlayerRef player = event.getPlayer().getPlayerRef();
        if (player == null || isRiding(player) || !ABOARD.contains(player.getUuid())) return;
        aboard(player.getUuid(), false);
        World world = Universe.get().getWorld(player.getWorldUuid());
        if (IslandService.isSkyWorld(world)) catchLater(player, world, 5);
    }

    private static void catchLater(PlayerRef player, World world, int tries) {
        later(world, 700, () -> {
            Ref<EntityStore> me = player.getReference();
            if (me == null || !me.isValid() || isRiding(player) || me.getStore() != world.getEntityStore().getStore()) return;
            Vector3d at = player.getTransform().getPosition();
            int x = (int) Math.floor(at.x), y = (int) Math.floor(at.y), z = (int) Math.floor(at.z);
            boolean loaded = true;
            for (int i = 0; i <= 4; i++) {
                int block = com.skyislands.portals.PortalFrames.blockAt(world.getChunkStore(), x, y - i, z);
                if (block > 0) return;   // on the ground
                loaded &= block == 0;
            }
            if (loaded) landOnNearestIsland(player);
            else if (tries > 0) catchLater(player, world, tries - 1);
        });
    }

    private static void onWorld(World world, Runnable job) {
        if (world == null) return;
        if (world.isInThread()) {
            job.run();
        } else {
            world.execute(job);
        }
    }
}
