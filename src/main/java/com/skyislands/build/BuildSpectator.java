package com.skyislands.build;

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
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.Frozen;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistry;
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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * "Watch it build" (Sam, batch 8): after picking a spot on the island map, a player may choose to float
 * high above the new island while it is built. They hang there, unable to move but free to look around,
 * and are set down on the island's spawn when the build is done.
 *
 * <p>How the hold works: the player is first teleported to the watch spot. As soon as they are there (the
 * spot's chunk is then loaded), an invisible anchor is spawned at the spot (a frozen, invulnerable,
 * never-saved Empty_Role NPC shrunk to 1%, like the lobby's waypoint board lines) and the player is boarded
 * on it as a passenger through {@link RideService}: passengers can't steer and the camera stays free. If
 * they press the dismount key they are boarded again within a tick. If the anchor can't be spawned or
 * boarding fails, the player is instead teleported back to the spot whenever they drift from it (every
 * {@value #TICK_MS} ms check, velocity reset by the teleport).
 *
 * <p>No fall damage: while watching, every damage to the player is cancelled, and fall damage for a few
 * seconds after the hold ends.
 *
 * <p>The hold ends: when the build finishes (IslandService's done callback, then the normal teleport to the
 * island); when the player is teleported anywhere through IslandService (/island lobby, /island home,
 * /island visit, portals, ...); when the build fails or is cancelled (set down in the lobby); after
 * {@link #TIMEOUT_MS} (lobby; the island still teleports them when it's done); and on server stop.
 * Players who disconnect (or are still listed after a restart) are put on their island, or in the lobby if
 * it isn't built yet, when they next join.
 *
 * <p>All entity work on the world thread.
 */
public final class BuildSpectator {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final String PREFIX = "[Sky Islands] ";

    static final long TICK_MS = 100;
    /** Longest a player is held. Past it they're set down in the lobby (the build still teleports them when done). */
    static final long TIMEOUT_MS = 10 * 60_000L;
    /** Fall damage stays off this long after the hold ends (and after a rescue on join). */
    static final long GRACE_MS = 10_000L;
    /** The anchor NPC: a mannequin role with no behaviour, shrunk to 1% (see hub/WaypointBoard). */
    static final String ANCHOR_ROLE = "Empty_Role";
    private static final float ANCHOR_SCALE = 0.01f;
    /** Lowest lift above the island top. Wider islands get width * LIFT_PER_WIDTH. */
    private static final double MIN_LIFT = 60;
    private static final double LIFT_PER_WIDTH = 0.6;
    /** Share of that height actually used: 0.5 = half as high above the island as batch 8/9. */
    private static final double WATCH_HEIGHT_FACTOR = 0.5;
    /** Highest the player is held (below the world top, so their head stays inside the world). */
    private static final double MAX_WATCH_Y = SkyGrid.WORLD_MAX_Y - 6;
    /** Within this many blocks of the spot the teleport there has happened (and the chunk is loaded). */
    private static final double ARRIVED = 40;
    /** Follow fallback: teleport back when the player is further than this from the spot. */
    private static final double FOLLOW_SLACK = 0.35;
    /** Further than this from the spot while boarded = someone else moved them (admin teleport): stop holding. */
    private static final double MOVED_AWAY = 48;
    /** Seated but further than this from the spot for DRIFT_MS = the mount isn't holding them. */
    private static final double DRIFT = 3.0;
    private static final long DRIFT_MS = 1_000L;
    private static final long RETELEPORT_MS = 3_000L;
    private static final long FOLLOW_TELEPORT_MS = 90L;
    /** The build's done callback normally sets them down; past this after the island is built we do it. */
    private static final long BUILT_FALLBACK_MS = 4_000L;
    private static final int MAX_BOARD_TRIES = 6;
    private static final String RESCUE_FILE = "build-watchers.txt";

    private static final class Watch {
        final UUID player;
        final String plotId;
        final World world;
        final Vector3d spot;
        final Rotation3f look;
        final long startedAt = System.currentTimeMillis();
        /** The anchor entity the player rides, or null (not spawned yet, or follow mode). */
        Ref<EntityStore> anchor;
        /** Fallback: no anchor, teleport back to the spot when they drift. */
        boolean follow;
        boolean arrived;
        boolean finished;
        int boardTries;
        long lastTeleport;
        long builtSeenAt;
        long nextHint;
        long driftSince;

        Watch(UUID player, String plotId, World world, Vector3d spot, Rotation3f look) {
            this.player = player;
            this.plotId = plotId;
            this.world = world;
            this.spot = spot;
            this.look = look;
        }
    }

    private static final Map<UUID, Watch> WATCHES = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> GRACE = new ConcurrentHashMap<>();
    /** player -> plot id of everyone who is (or was, when they disconnected / the server stopped) held. Saved. */
    private static final Map<UUID, String> RESCUE = new ConcurrentHashMap<>();

    private static volatile IslandService service;
    private static volatile ScheduledExecutorService ticker;
    private static volatile Path rescueFile;
    private static volatile boolean roleWarned;

    private BuildSpectator() {
    }

    // ------------------------------------------------------------------ lifecycle

    /** Called from RideService.install (plugin setup): damage filter, join rescue, ticker. */
    public static synchronized void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService islandService) {
        service = islandService;
        if (ticker != null) return;
        try {
            rescueFile = plugin.getDataDirectory().resolve(RESCUE_FILE);
            loadRescue();
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read " + RESCUE_FILE);
        }
        try {
            plugin.getEntityStoreRegistry().registerSystem(new NoDamageWhileWatching());
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not register the watch-it-build damage filter");
        }
        try {
            plugin.getEventRegistry().registerGlobal(PlayerReadyEvent.class, BuildSpectator::onPlayerReady);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not register the watch-it-build join rescue");
        }
        ticker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-BuildWatch");
            t.setDaemon(true);
            return t;
        });
        ticker.scheduleAtFixedRate(BuildSpectator::safeTick, 1000, TICK_MS, TimeUnit.MILLISECONDS);
    }

    /**
     * Server stop: everyone held is set down (their island if it's built, else the lobby). They stay in
     * the rescue list, so if the stop beat the teleport they're put right when they next join.
     */
    public static synchronized void stop() {
        if (ticker != null) {
            ticker.shutdownNow();
            ticker = null;
        }
        for (Watch w : new ArrayList<>(WATCHES.values())) {
            try {
                onWorld(w.world, () -> {
                    PlayerRef p = Universe.get().getPlayer(w.player);
                    endWatch(w, p, false);
                    if (p != null) setDown(w, p, findPlot(w.plotId).filter(IslandPlot::built).orElse(null));
                });
            } catch (Throwable ignored) {
                // world already stopped
            }
        }
        WATCHES.clear();
        saveRescue();
    }

    // ------------------------------------------------------------------ public API

    /** True while this player is held above an island that's being built. */
    public static boolean isWatching(@Nonnull UUID player) {
        return WATCHES.containsKey(player);
    }

    /**
     * Holds the player high above this (just claimed, build queued) island until it's built. World thread
     * (UI page events and commands already are). Returns false if they couldn't be lifted (then nothing
     * changed: they're teleported when it's done as usual, if the build was queued with teleportWhenDone).
     */
    public static boolean watch(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull IslandPlot plot) {
        IslandService s = service;
        Ref<EntityStore> pref = player.getReference();
        if (s == null || pref == null || !pref.isValid()) return false;
        Store<EntityStore> store = pref.getStore();
        if (store.getExternalData().getWorld() != world) return false;
        if (plot.built()) {
            s.teleportToIsland(player, plot);
            return true;
        }
        Watch old = WATCHES.remove(player.getUuid());
        if (old != null) endWatch(old, player, true);
        if (RideService.isRiding(player)) RideService.dismount(player);   // off a balloon / whale first

        Vector3d spot = watchSpot(plot);
        // look down at the island, a little to the south so the horizon shows at the top of the view
        Rotation3f look = Rotation3f.lookAt(0.0, -1.0, 0.45);
        Watch w = new Watch(player.getUuid(), plot.id(), world, spot, look);
        WATCHES.put(player.getUuid(), w);
        RESCUE.put(player.getUuid(), plot.id());
        saveRescue();
        GRACE.remove(player.getUuid());
        try {
            store.putComponent(pref, Teleport.getComponentType(),
                    Teleport.createForPlayer(world, new Transform(new Vector3d(spot), look)));
            w.lastTeleport = System.currentTimeMillis();
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not lift " + player.getUsername() + " to watch " + plot.id());
            WATCHES.remove(player.getUuid(), w);
            RESCUE.remove(player.getUuid());
            saveRescue();
            return false;
        }
        try {
            KeepLoaded.hold(w, world, spot.x, spot.y, spot.z, 0, 0);
        } catch (RuntimeException e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not keep the watch spot loaded");
        }
        LOG.at(Level.INFO).log("[SkyIslands] " + player.getUsername() + " is watching " + plot.id() + " being built from "
                + (int) spot.x + ", " + (int) spot.y + ", " + (int) spot.z);
        player.sendMessage(com.skyislands.social.Fr.raw(player, PREFIX + "You're floating high above your island so you can watch it being built. "
                + "Look around freely; you'll be set down on it when it's done. Use /i lobby to stop watching."));
        return true;
    }

    /**
     * IslandService's build-done callback (world thread): the watcher of this island, if any and online,
     * so the caller teleports them to the island (the teleport releases the hold in the same tick).
     * An offline watcher is put on the island when they next join.
     */
    @Nullable
    public static PlayerRef buildFinished(@Nonnull String plotId) {
        for (Watch w : WATCHES.values()) {
            if (!w.plotId.equals(plotId)) continue;
            w.finished = true;
            PlayerRef p = Universe.get().getPlayer(w.player);
            if (p == null || p.getReference() == null || !p.getReference().isValid()) {
                WATCHES.remove(w.player, w);
                onWorld(w.world, () -> endWatch(w, null, false));
                return null;
            }
            return p;
        }
        return null;
    }

    /**
     * Ends the hold without moving the player. IslandService.teleport calls this on the player's world
     * thread right before it adds the Teleport, so the dismount and the teleport happen in the same tick.
     */
    public static void releaseHold(@Nonnull PlayerRef player) {
        Watch w = WATCHES.remove(player.getUuid());
        if (w == null) return;
        if (!w.finished) {
            player.sendMessage(com.skyislands.social.Fr.raw(player, PREFIX + "You stopped watching your island being built. "
                    + "You'll be taken there when it's done."));
        }
        onWorld(w.world, () -> endWatch(w, player, true));
    }

    // ------------------------------------------------------------------ the hold

    /** Above the island's centre: half of (island top + max(60, width * 0.6)) above the plaza, below the world top. */
    @Nonnull
    static Vector3d watchSpot(@Nonnull IslandPlot plot) {
        double top = SkyGrid.MAX_ISLAND_TOP_Y + 8;
        double ground = top;   // the island's own plaza height (its real top where the player lands)
        try {
            // Pull #37: never wait here for the shape of a wide island; its top is close enough for a place to watch from
            var shape = ShaperCache.ready(plot);
            ground = shape != null ? shape.spawnPoint()[1] : plot.topElevationY() + 2;
            top = Math.max(top, ground);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] No spawn point for " + plot.id() + " yet");
        }
        double lift = Math.max(MIN_LIFT, plot.islandWidth() * LIFT_PER_WIDTH);
        double high = Math.min(top + lift, MAX_WATCH_Y);
        // Batch 9b (Sam: too high): half as far above the island as batch 8/9 held them.
        double y = Math.min(ground + Math.max(0, high - ground) * WATCH_HEIGHT_FACTOR, MAX_WATCH_Y);
        return new Vector3d(plot.centerWorldX() + 0.5, y, plot.centerWorldZ() + 0.5);
    }

    private static void safeTick() {
        try {
            if (WATCHES.isEmpty()) {
                long now = System.currentTimeMillis();
                GRACE.values().removeIf(until -> until < now);
                return;
            }
            Set<World> worlds = new HashSet<>();
            for (Watch w : WATCHES.values()) worlds.add(w.world);
            for (World world : worlds) {
                onWorld(world, () -> tickWorld(world));
            }
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Build watch tick failed");
        }
    }

    /** World thread. */
    private static void tickWorld(World world) {
        IslandService s = service;
        if (s == null) return;
        long now = System.currentTimeMillis();
        for (Watch w : new ArrayList<>(WATCHES.values())) {
            if (w.world != world || WATCHES.get(w.player) != w) continue;
            try {
                tickWatch(s, w, now);
            } catch (RuntimeException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Build watch step failed for " + w.plotId);
            }
        }
    }

    private static void tickWatch(IslandService s, Watch w, long now) {
        PlayerRef p = Universe.get().getPlayer(w.player);
        Ref<EntityStore> pref = p != null ? p.getReference() : null;
        if (p == null || pref == null || !pref.isValid()) {
            // disconnected: keep them in the rescue list, they're set down when they next join
            WATCHES.remove(w.player, w);
            endWatch(w, null, false);
            return;
        }
        Store<EntityStore> store = pref.getStore();
        if (store.getExternalData().getWorld() != w.world) {
            WATCHES.remove(w.player, w);   // moved to another world by something else
            endWatch(w, p, true);
            return;
        }
        Optional<IslandPlot> plot = findPlot(w.plotId);
        if (plot.isEmpty() || IslandRegistry.DELETING.contains(w.plotId)) {
            finish(w, p, null, "Your island's build was cancelled. You're set down in the lobby.");
            return;
        }
        if (plot.get().built()) {
            if (w.builtSeenAt == 0) {
                w.builtSeenAt = now;
            } else if (now - w.builtSeenAt > BUILT_FALLBACK_MS) {
                finish(w, p, plot.get(), null);
                return;
            }
        } else if (!s.builder().isQueued(w.plotId)) {
            finish(w, p, null, "Something went wrong building your island. You're set down in the lobby; "
                    + "ask an admin to check the server log.");
            return;
        } else if (now - w.startedAt > TIMEOUT_MS) {
            finish(w, p, null, "Your island is taking a while. You're set down in the lobby and will be "
                    + "taken there when it's done.");
            return;
        }
        hold(w, p, pref, store, now);
    }

    /** World thread. Keeps the player at the spot: boarded on the anchor, or teleported back (follow). */
    private static void hold(Watch w, PlayerRef p, Ref<EntityStore> pref, Store<EntityStore> store, long now) {
        TransformComponent t = store.getComponent(pref, TransformComponent.getComponentType());
        if (t == null) return;
        double dist = new Vector3d(t.getPosition()).distance(w.spot);

        if (w.anchor != null) {
            if (!w.anchor.isValid()) {
                w.anchor = null;   // unloaded or removed: spawn a new one below
            } else if (RideService.isSeatedOn(p, w.anchor)) {
                if (dist > MOVED_AWAY && now - w.lastTeleport > RETELEPORT_MS) {
                    // an admin teleport or similar moved them: let go where they are
                    WATCHES.remove(w.player, w);
                    endWatch(w, p, true);
                    p.sendMessage(com.skyislands.social.Fr.raw(p, PREFIX + "You stopped watching your island being built. "
                            + "You'll be taken there when it's done."));
                    return;
                }
                if (dist > DRIFT) {
                    // seated on paper but drifting away (the mount isn't holding them): hold by teleport instead
                    if (w.driftSince == 0) {
                        w.driftSince = now;
                    } else if (now - w.driftSince > DRIFT_MS) {
                        LOG.at(Level.WARNING).log("[SkyIslands] Watch-it-build: the anchor doesn't hold "
                                + p.getUsername() + ", holding by teleport instead");
                        RideService.dismount(p);
                        removeAnchor(w);
                        w.follow = true;
                        teleportToSpot(w, store, pref, t, now);
                    }
                } else {
                    w.driftSince = 0;
                }
                return;
            } else {
                // dismount key (or something else took them off): back on at once
                if (now >= w.nextHint) {
                    w.nextHint = now + 15_000L;
                    p.sendMessage(com.skyislands.social.Fr.raw(p, PREFIX + "Hold tight, your island is still being built. "
                            + "Use /i lobby to stop watching."));
                }
                boardOrFallBack(w, p, store);
                return;
            }
        }

        if (!w.follow) {
            if (!w.arrived) {
                if (dist > ARRIVED) {
                    // the teleport up hasn't happened yet (chunks loading): ask again now and then
                    if (now - w.lastTeleport > RETELEPORT_MS) teleportToSpot(w, store, pref, t, now);
                    return;
                }
                w.arrived = true;
            }
            w.anchor = spawnAnchor(store, w.spot);
            if (w.anchor == null) {
                w.follow = true;
            } else {
                boardOrFallBack(w, p, store);
                if (w.anchor != null) return;
            }
        }

        // follow fallback: back to the spot whenever they drift (the teleport also resets their velocity)
        if (dist > FOLLOW_SLACK && now - w.lastTeleport >= FOLLOW_TELEPORT_MS) {
            teleportToSpot(w, store, pref, t, now);
        }
    }

    private static void boardOrFallBack(Watch w, PlayerRef p, Store<EntityStore> store) {
        boolean ok = false;
        try {
            ok = RideService.board(p, w.anchor, store, new Vector3f(0f, 0f, 0f));
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not seat " + p.getUsername() + " on the watch anchor");
        }
        if (ok) return;
        if (++w.boardTries >= MAX_BOARD_TRIES) {
            LOG.at(Level.WARNING).log("[SkyIslands] Watch-it-build: boarding failed, holding " + p.getUsername() + " by teleport instead");
            removeAnchor(w);
            w.follow = true;
        }
    }

    /** Teleports to the spot, keeping where they look (after the first lift). */
    private static void teleportToSpot(Watch w, Store<EntityStore> store, Ref<EntityStore> pref,
                                       @Nullable TransformComponent t, long now) {
        Rotation3f rot = w.arrived && t != null && t.getRotation() != null ? t.getRotation() : w.look;
        store.putComponent(pref, Teleport.getComponentType(), Teleport.createForPlayer(new Vector3d(w.spot), rot));
        w.lastTeleport = now;
    }

    /** A frozen, invulnerable, never-saved, 1%-scale Empty_Role NPC at the spot, or null. */
    @Nullable
    public static Ref<EntityStore> spawnAnchor(Store<EntityStore> store, Vector3d spot) {
        try {
            NPCPlugin npc = NPCPlugin.get();
            if (!npc.hasRoleName(ANCHOR_ROLE)) {
                if (!roleWarned) {
                    LOG.at(Level.WARNING).log("[SkyIslands] Watch-it-build: role " + ANCHOR_ROLE + " missing, holding players by teleport");
                }
                roleWarned = true;
                return null;
            }
            var pair = npc.spawnEntity(store, npc.getIndex(ANCHOR_ROLE), new Vector3d(spot), new Rotation3f(), null,
                    (c, holder, st) -> {
                        holder.ensureComponent(Frozen.getComponentType());
                        holder.ensureComponent(Invulnerable.getComponentType());
                        holder.ensureComponent(EntityStore.REGISTRY.getNonSerializedComponentType());
                        holder.putComponent(EntityScaleComponent.getComponentType(), new EntityScaleComponent(ANCHOR_SCALE));
                    }, null);
            if (pair == null) return null;
            Ref<EntityStore> ref = pair.first();
            if (ref == null || !ref.isValid()) return null;
            store.ensureComponent(ref, Frozen.getComponentType());
            store.ensureComponent(ref, Invulnerable.getComponentType());
            store.ensureComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType());
            store.putComponent(ref, EntityScaleComponent.getComponentType(), new EntityScaleComponent(ANCHOR_SCALE));
            return ref;
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Watch-it-build: could not spawn the anchor, holding by teleport");
            return null;
        }
    }

    /** Ends the hold and sets the player down on the island (built) or in the lobby (target null). */
    private static void finish(Watch w, PlayerRef p, @Nullable IslandPlot target, @Nullable String message) {
        WATCHES.remove(w.player, w);
        endWatch(w, p, true);
        if (message != null) p.sendMessage(com.skyislands.social.Fr.raw(p, PREFIX + message));
        setDown(w, p, target);
    }

    /**
     * World thread. Teleports the player to the island's spawn (or the lobby's) in this tick, right after
     * the dismount, so they don't drop in between. Falls back to IslandService's queued teleport.
     */
    private static void setDown(Watch w, PlayerRef p, @Nullable IslandPlot target) {
        IslandService s = service;
        if (s == null) return;
        if (target == null && com.skyislands.hub.Spots.send(com.skyislands.hub.Spots.Kind.LOBBY, p)) return;   // Pull #58
        IslandPlot plot = target != null ? target : s.registry().starter();
        if (plot == null) return;
        try {
            Ref<EntityStore> pref = p.getReference();
            World sky = IslandService.skyWorldFor(p);
            if (pref != null && pref.isValid() && sky != null && pref.getStore().getExternalData().getWorld() == w.world) {
                double[] sp = ShaperCache.get(plot).spawnPoint();
                pref.getStore().putComponent(pref, Teleport.getComponentType(),
                        Teleport.createForPlayer(sky, IslandService.spawnTransform(plot, sp)));
                return;
            }
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Direct set-down failed, using the normal teleport");
        }
        s.teleportToIsland(p, plot);
    }

    /**
     * World thread. Takes the player off the anchor (if they're on it), removes the anchor and the
     * keep-loaded hold, and starts the no-fall grace. Doesn't move the player. Idempotent.
     */
    private static void endWatch(Watch w, @Nullable PlayerRef p, boolean clearRescue) {
        if (p != null && w.anchor != null) {
            try {
                if (RideService.isSeatedOn(p, w.anchor)) RideService.dismount(p);
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Watch dismount failed");
            }
        }
        removeAnchor(w);
        try {
            KeepLoaded.release(w);
        } catch (RuntimeException ignored) {
            // nothing held
        }
        GRACE.put(w.player, System.currentTimeMillis() + GRACE_MS);
        if (clearRescue && RESCUE.remove(w.player) != null) saveRescue();
    }

    private static void removeAnchor(Watch w) {
        Ref<EntityStore> a = w.anchor;
        w.anchor = null;
        if (a == null) return;
        try {
            if (a.isValid()) a.getStore().removeEntity(a, RemoveReason.REMOVE);
        } catch (RuntimeException ignored) {
            // already gone
        }
    }

    // ------------------------------------------------------------------ join rescue

    /** Someone who disconnected while held (or was held when the server stopped) is set down safely. */
    private static void onPlayerReady(@Nonnull PlayerReadyEvent event) {
        try {
            PlayerRef player = event.getPlayer().getPlayerRef();
            if (player == null) return;
            String plotId = RESCUE.remove(player.getUuid());
            Watch stale = WATCHES.remove(player.getUuid());
            if (stale != null) {
                // rejoined before the tick saw them leave: drop the old seat too, so the ride service
                // doesn't land them somewhere else when the anchor goes
                onWorld(stale.world, () -> {
                    RideService.dismount(player);
                    endWatch(stale, null, false);
                });
            }
            if (plotId == null) return;
            saveRescue();
            IslandService s = service;
            if (s == null) return;
            GRACE.put(player.getUuid(), System.currentTimeMillis() + GRACE_MS + 5_000L);
            Optional<IslandPlot> plot = findPlot(plotId);
            if (plot.isPresent() && plot.get().built()) {
                player.sendMessage(com.skyislands.social.Fr.raw(player, PREFIX + "Your island was built while you were away. Setting you down on it."));
                s.teleportToIsland(player, plot.get());
                return;
            }
            com.skyislands.hub.Spots.toLobby(s, player);
            if (plot.isPresent()) {
                World sky = IslandService.skyWorldFor(player);
                if (sky != null) s.resumeBuildIfNeeded(sky, plot.get(), true);
                player.sendMessage(com.skyislands.social.Fr.raw(player, PREFIX + "Your island is still being built. You're set down in the lobby "
                        + "and will be taken there when it's done."));
            }
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Watch-it-build join rescue failed");
        }
    }

    private static Optional<IslandPlot> findPlot(String plotId) {
        IslandService s = service;
        return s == null ? Optional.empty() : s.registry().findById(plotId);
    }

    private static synchronized void loadRescue() {
        Path f = rescueFile;
        if (f == null || !Files.exists(f)) return;
        try {
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                String[] parts = line.trim().split("\\s+");
                if (parts.length < 2) continue;
                try {
                    RESCUE.put(UUID.fromString(parts[0]), parts[1]);
                } catch (IllegalArgumentException ignored) {
                    // bad line
                }
            }
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read " + f);
        }
    }

    private static synchronized void saveRescue() {
        Path f = rescueFile;
        if (f == null) return;
        try {
            if (RESCUE.isEmpty()) {
                Files.deleteIfExists(f);
                return;
            }
            List<String> lines = new ArrayList<>();
            for (Map.Entry<UUID, String> e : RESCUE.entrySet()) lines.add(e.getKey() + " " + e.getValue());
            Files.createDirectories(f.getParent());
            Files.write(f, lines, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save " + f);
        }
    }

    // ------------------------------------------------------------------ damage

    /** Grace check for the damage filter. */
    static boolean inGrace(UUID player) {
        Long until = GRACE.get(player);
        if (until == null) return false;
        if (until < System.currentTimeMillis()) {
            GRACE.remove(player, until);
            return false;
        }
        return true;
    }

    /**
     * While held: no damage at all. For a few seconds after: no fall damage. Same filter group as
     * ProtectionSystems.SoftLanding.
     */
    static final class NoDamageWhileWatching extends DamageEventSystem {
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
            if (WATCHES.isEmpty() && GRACE.isEmpty()) return;
            PlayerRef pr = chunk.getComponent(index, PlayerRef.getComponentType());
            if (pr == null) return;
            UUID id = pr.getUuid();
            if (WATCHES.containsKey(id)) {
                damage.setCancelled(true);
            } else if (damage.getCause() == com.hypixel.hytale.server.core.modules.entity.damage.DamageCause.FALL
                    && inGrace(id)) {
                damage.setCancelled(true);
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    private static void onWorld(World world, Runnable job) {
        if (world == null) return;
        if (world.isInThread()) {
            job.run();
        } else {
            world.execute(job);
        }
    }
}
