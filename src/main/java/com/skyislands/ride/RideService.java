package com.skyislands.ride;

import com.hypixel.hytale.builtin.mounts.MountedByComponent;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.MovementControllerType;
import com.hypixel.hytale.server.core.Message;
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
 * <p>Vehicles register themselves with {@link #registerVehicle} so /island board can find them,
 * and must call {@link #unregisterVehicle} (or {@link #dismountAll}) before they despawn. As a
 * safety net, riders of a vehicle that disappears are set down on the nearest island.
 *
 * <p>All entity work happens on the vehicle's world thread.
 */
public final class RideService {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final long TICK_MS = 200;
    private static final int MAX_SEATS = 16;

    /** A registered vehicle. seatOffset is in vehicle-local space, in blocks. */
    public record Vehicle(String kind, Ref<EntityStore> ref, World world, Vector3f seatOffset,
                          double boardRadius, @Nullable String anchorNode) {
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
        VEHICLES.put(ref, new Vehicle(kind, ref, world, new Vector3f(seatOffset), boardRadius, anchorNode));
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

        Rider old = RIDERS.remove(player.getUuid());
        if (old != null) removeMount(player, old);

        int seat = pickSeat(vehicle, store);
        Vector3f seatOffset = spread(offset, seat);
        if (!mountApiBroken) {
            try {
                store.tryRemoveComponent(pref, MountedComponent.getComponentType());
                store.addComponent(pref, MountedComponent.getComponentType(),
                        MountedComponent.forEntity(vehicle, seat, anchorNode, seatOffset, MovementControllerType.Passenger));
                RIDERS.put(player.getUuid(), new Rider(player.getUuid(), vehicle, world, seat, seatOffset, false));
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
        followStep(store, pref, vehicle, seatOffset, world);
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
    /** Players seated automatically. */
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
                                @Nonnull List<PlayerRef> standing, @Nonnull Vector3f offset,
                                @Nonnull Set<UUID> lastStanding, @Nonnull String what) {
        long nowMs = System.currentTimeMillis();
        Set<UUID> here = new HashSet<>();
        // seated automatically, no longer riding: they stepped off (dismount key or /island leave)
        AUTO_SEATED.removeIf(id -> {
            if (RIDERS.containsKey(id)) return false;
            STEPPED_OFF.put(id, nowMs);
            return true;
        });
        STEPPED_OFF.values().removeIf(t -> nowMs - t > STEPPED_OFF_CLEAR_MS);
        for (PlayerRef p : standing) {
            UUID id = p.getUuid();
            here.add(id);
            if (STEPPED_OFF.containsKey(id)) {
                STEPPED_OFF.put(id, nowMs);   // still standing on a deck after stepping off: leave them be
                continue;
            }
            long since = STANDING_SINCE.computeIfAbsent(id, k -> nowMs);
            if (nowMs - since < AUTO_SEAT_AFTER_MS) continue;
            if (board(p, vehicle, store, offset)) {
                AUTO_SEATED.add(id);
                STANDING_SINCE.remove(id);
                p.sendMessage(com.skyislands.social.Fr.raw(p, "[Sky Islands] You're riding the " + what
                        + ". Press F to step off."));
            }
        }
        // players who left this deck: their standing timer starts over next time
        lastStanding.removeIf(id -> {
            if (here.contains(id)) return false;
            STANDING_SINCE.remove(id);
            return true;
        });
        lastStanding.addAll(here);
    }

    /** Lets the player off where they are (they can open a glider). Safe from any thread. */
    public static void dismount(@Nonnull PlayerRef player) {
        Rider r = RIDERS.remove(player.getUuid());
        if (r == null) return;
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
        return MAX_SEATS;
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
            if (p == null) continue;
            removeMount(p, r);
            // watching an island being built: BuildSpectator puts them back on a new anchor
            if (com.skyislands.build.BuildSpectator.isWatching(r.playerUuid())) continue;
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
        for (World w : worlds) {
            onWorld(w, () -> tickWorld(w));
        }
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
                if (!com.skyislands.build.BuildSpectator.isWatching(r.playerUuid())) {   // watchers are seated again
                    p.sendMessage(com.skyislands.social.Fr.raw(p, "[Sky Islands] You have stepped off. Open your glider to descend gently."));
                }
            }
        }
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
