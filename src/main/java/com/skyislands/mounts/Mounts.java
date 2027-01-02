package com.skyislands.mounts;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.Frozen;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.player.PlayerInputActionEvent;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.skyislands.IslandService;
import com.skyislands.portals.PortalFrames;
import com.skyislands.protect.IslandProtection;
import com.skyislands.ride.RideService;
import com.skyislands.social.Fr;
import com.skyislands.util.Bursts;
import org.joml.Vector3d;
import org.joml.Vector3f;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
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
 * DRAFT (Duet, Jan 1, 2027). Written on a PC without Hytale: every call below is one the mod already uses, or is in the official
 * documentation (see 16-MOUNTS-BUILD-PREP.spec.md for the list). Not compiled against the game yet.
 *
 * <p>The mount is an entity of ours that the server moves 20 times a second, like the whales. The player sits on it with the game's own
 * passenger seat (RideService), behind the pilot, who is part of the model. The keys come from our own input actions, so each player can
 * change them in the game's Controls settings.
 */
public final class Mounts {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final long TICK_MS = 50L, PUFF_MS = 450L;
    /** After this long without a rider it goes home. */
    static final long WAIT_MS = 30_000L;
    /** As long as the goodbye in the model (Home, 60 pictures at 60 a second). */
    static final long HOME_MS = 1_000L;
    /** Between two calls of a mount, so nobody fills the sky with puffs. */
    static final long AGAIN_MS = 5_000L;
    /** The seat in the model. Without that part the seat is at {@link #SEAT}. */
    private static final String SEAT_NODE = "PlayerSeat";
    private static final Vector3f SEAT = new Vector3f(0f, 1.2f, -0.6f);

    static final MountSettings SETTINGS = new MountSettings();
    static final MobSettings MOBS = new MobSettings();

    /** One player's mounts, as saved. */
    public static final class Owned {
        Set<String> mounts = new LinkedHashSet<>();
        String favorite = "";
        /** The free first mount, once and for good. Empty: still to pick. */
        String gift = "";
        /** How far the camera was the last time, per mount; "guest:" before it on a friend's mount. */
        Map<String, Integer> zoom = new LinkedHashMap<>();
    }

    private static final class Flying {
        final UUID owner;
        final MountKind kind;
        final Ref<EntityStore> ref;
        final World world;
        final MountFlight flight;
        final MountFlight.Keys keys = new MountFlight.Keys();
        long emptySince;
        boolean boosted, tired;
        String playing = "";
        final Set<UUID> guests = ConcurrentHashMap.newKeySet();
        long puff, lead, wind, turnSound, born = System.currentTimeMillis();
        boolean leaving;

        Flying(UUID owner, MountKind kind, Ref<EntityStore> ref, World world, MountFlight flight) {
            this.owner = owner;
            this.kind = kind;
            this.ref = ref;
            this.world = world;
            this.flight = flight;
        }
    }

    private static final Map<String, Owned> OWNED = new ConcurrentHashMap<>();
    private static final Map<UUID, Flying> OUT = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> CALLED = new ConcurrentHashMap<>();
    private static ScheduledExecutorService ticker, writer;
    private static Path folder;

    private Mounts() {
    }

    // ------------------------------------------------------------------ start and stop

    public static synchronized void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService islands) {
        if (ticker != null) return;
        folder = plugin.getDataDirectory();
        writer = one("SkyIslands-Mounts-IO");
        for (String bad : reload()) LOG.at(Level.WARNING).log("[SkyIslands] mounts: left out " + bad);
        key(plugin, "Forward", (k, on) -> k.forward = on);
        key(plugin, "Back", (k, on) -> k.back = on);
        key(plugin, "Left", (k, on) -> k.left = on);
        key(plugin, "Right", (k, on) -> k.right = on);
        key(plugin, "Up", (k, on) -> k.up = on);
        key(plugin, "Down", (k, on) -> k.down = on);
        key(plugin, "Boost", (k, on) -> k.boost = on);
        key(plugin, "Drift", (k, on) -> k.drift = on);
        zoomKey(plugin, "Closer", -1);
        zoomKey(plugin, "Further", 1);
        try {
            plugin.getEntityStoreRegistry().registerSystem(new MountCamera.Wheel());
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The mouse wheel doesn't zoom on a mount; Page Up and Page Down do");
        }
        ticker = one("SkyIslands-Mounts");
        ticker.scheduleWithFixedDelay(Mounts::tick, 3_000L, TICK_MS, TimeUnit.MILLISECONDS);
    }

    public static synchronized void stop() {
        if (ticker != null) ticker.shutdownNow();
        ticker = null;
        OUT.clear();   // the entities are never saved, so a restart starts clean
        if (writer != null) {
            writer.shutdown();
            try {
                writer.awaitTermination(3, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        writer = null;
    }

    private static ScheduledExecutorService one(String name) {
        return Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            return t;
        });
    }

    private interface Press {
        void set(MountFlight.Keys k, boolean on);
    }

    /** One of our keys: down when it starts, up when it is let go or interrupted (a menu opens, the window loses focus). */
    private static void key(JavaPlugin plugin, String name, Press press) {
        String action = "SkyIslands_Mount_" + name;
        try {
            plugin.getEventRegistry().register(PlayerInputActionEvent.Started.class, action, e -> pressed(e.getPlayerRefComponent(), press, true));
            plugin.getEventRegistry().register(PlayerInputActionEvent.Completed.class, action, e -> pressed(e.getPlayerRefComponent(), press, false));
            plugin.getEventRegistry().register(PlayerInputActionEvent.Canceled.class, action, e -> pressed(e.getPlayerRefComponent(), press, false));
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The mount key " + name + " is off");
        }
    }

    private static void zoomKey(JavaPlugin plugin, String name, int by) {
        try {
            plugin.getEventRegistry().register(PlayerInputActionEvent.Started.class, "SkyIslands_Mount_" + name, e -> {
                if (e.getPlayerRefComponent() != null) zoom(e.getPlayerRefComponent(), by);
            });
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The mount key " + name + " is off");
        }
    }

    /** One step of the camera, kept for this player and this mount. */
    static void zoom(@Nonnull PlayerRef p, int by) {
        int level = MountCamera.step(p, by);
        if (level < 0) return;
        for (Flying f : OUT.values()) {
            boolean own = f.owner.equals(p.getUuid());
            if (!own && !f.guests.contains(p.getUuid())) continue;
            Integer before = zooms(p.getUuid()).put(own ? f.kind.id : "guest:" + f.kind.id, level);
            if (before == null || before != level) zoomChanged = true;
            return;
        }
    }

    private static volatile boolean zoomChanged;

    private static Map<String, Integer> zooms(UUID player) {
        Owned o = of(player);
        synchronized (o) {
            if (o.zoom == null || !(o.zoom instanceof ConcurrentHashMap)) o.zoom = new ConcurrentHashMap<>(o.zoom == null ? Map.of() : o.zoom);
            return o.zoom;
        }
    }

    private static void pressed(@Nullable PlayerRef p, Press press, boolean on) {
        Flying f = p == null ? null : OUT.get(p.getUuid());
        if (f != null) press.set(f.keys, on);
    }

    // ------------------------------------------------------------------ who has what

    private static Owned of(UUID player) {
        return OWNED.computeIfAbsent(player.toString(), u -> new Owned());
    }

    public static boolean has(@Nonnull UUID player, @Nonnull MountKind kind) {
        Owned o = OWNED.get(player.toString());
        return o != null && o.mounts.contains(kind.id);
    }

    @Nonnull
    public static Set<MountKind> mountsOf(@Nonnull UUID player) {
        Set<MountKind> out = EnumSet.noneOf(MountKind.class);
        for (MountKind k : MountKind.values()) if (has(player, k)) out.add(k);
        return out;
    }

    @Nullable
    public static MountKind favorite(@Nonnull UUID player) {
        Owned o = OWNED.get(player.toString());
        MountKind k = o == null ? null : MountKind.of(o.favorite);
        return k != null && has(player, k) ? k : null;
    }

    public static void favorite(@Nonnull UUID player, @Nonnull MountKind kind) {
        if (!has(player, kind)) return;
        Owned o = of(player);
        o.favorite = kind.id.equals(o.favorite) ? "" : kind.id;
        saveOwned();
    }

    /** They can still pick their free first mount. */
    public static boolean giftOpen(@Nonnull UUID player) {
        Owned o = OWNED.get(player.toString());
        return o == null || o.gift == null || o.gift.isEmpty();
    }

    /** The free first mount: one of the small ones, once, for good. The answer in English. */
    @Nonnull
    static String gift(@Nonnull PlayerRef player, @Nonnull MountKind kind) {
        if (kind.size() != MountKind.Size.SMALL) return "You don't have this mount yet.";
        Owned o = of(player.getUuid());
        synchronized (o) {
            if (!giftOpen(player.getUuid())) return "You already have your gift.";
            if (o.mounts.contains(kind.id)) return "You have this one already. Pick another.";
            o.gift = kind.id;
            o.mounts.add(kind.id);
            if (o.favorite == null || o.favorite.isEmpty()) o.favorite = kind.id;
        }
        saveOwned();
        log(player.getUsername(), "first mount " + kind.id);
        return "It is yours! Press Call it and fly.";
    }

    /** An admin gives a mount. False: they had it already. */
    public static boolean give(@Nonnull String admin, @Nonnull PlayerRef to, @Nonnull MountKind kind) {
        if (!of(to.getUuid()).mounts.add(kind.id)) return false;
        saveOwned();
        log(admin, "give " + kind.id + " to " + to.getUsername() + " (" + to.getUuid() + ")");
        return true;
    }

    /** An admin takes a mount away. When it is out, it leaves. False: they never had it. */
    public static boolean take(@Nonnull String admin, @Nonnull PlayerRef from, @Nonnull MountKind kind) {
        if (!of(from.getUuid()).mounts.remove(kind.id)) return false;
        saveOwned();
        Flying f = OUT.get(from.getUuid());
        if (f != null && f.kind == kind) dismiss(from);
        log(admin, "take " + kind.id + " from " + from.getUsername() + " (" + from.getUuid() + ")");
        return true;
    }

    // ------------------------------------------------------------------ calling and sending home

    @Nullable
    public static MountKind out(@Nonnull UUID player) {
        Flying f = OUT.get(player);
        return f == null ? null : f.kind;
    }

    /** World thread. Calls the mount and seats the player. The answer, in English, goes to the chat or the menu. */
    @Nonnull
    public static String summon(@Nonnull PlayerRef player, @Nonnull MountKind kind, @Nonnull Ref<EntityStore> me, @Nonnull Store<EntityStore> store) {
        UUID id = player.getUuid();
        World world = store.getExternalData().getWorld();
        if (!has(id, kind)) return "You don't have this mount yet.";
        if (!IslandService.isSkyWorld(world)) return "Mounts only fly in the sky world.";
        if (com.skyislands.arrival.ArrivalService.isArriving(id) || com.skyislands.film.Films.busy(id) || com.skyislands.build.BuildSpectator.isWatching(id)) return "You can call your mount in a moment.";
        Flying old = OUT.get(id);
        if (old == null && RideService.isRiding(player)) return "Step off first, then call your mount.";
        long now = System.currentTimeMillis(), last = CALLED.getOrDefault(id, 0L);
        if (now - last < AGAIN_MS) return "Your mount needs a few seconds.";
        TransformComponent t = store.getComponent(me, TransformComponent.getComponentType());
        if (t == null) return "You can call your mount in a moment.";
        if (old != null) remove(old);
        Vector3d at = new Vector3d(t.getPosition());
        float turned = TargetUtil.getLook(me, store).getRotation().yaw();
        Vector3d dir = TargetUtil.getLook(me, store).getDirection();
        double yaw = Math.atan2(dir.z, dir.x);
        if (!free(world, kind, at.x, at.y + 0.3, at.z)) return "There is no room for your mount here. Go to an open place.";
        double up = 0.3 + Math.random() * 2;              // each time it comes at its own little height
        if (!free(world, kind, at.x, at.y + up, at.z)) up = 0.3;
        CALLED.put(id, now);
        Ref<EntityStore> ref = spawn(store, kind, at, yaw);
        if (ref == null) return "Your mount could not come. Please tell an admin.";
        Flying f = new Flying(id, kind, ref, world, new MountFlight(kind, SETTINGS, at.x, at.y + up, at.z, yaw));
        OUT.put(id, f);
        if (!RideService.board(player, ref, store, SEAT, SEAT_NODE)) {
            remove(f);
            return "Your mount could not come. Please tell an admin.";
        }
        Bursts.at(world, Bursts.PURPLE, at.x, at.y + 1, at.z, 1.5f);
        sound(f, "Call");
        return "W flies, your mouse steers, A and D go sideways, Space goes up, Ctrl goes down. Shift is boost, Alt is drift, the wheel zooms. Press F to step off.";
    }

    /** A friend sits down behind the owner, where the mount has a place for one. World thread. */
    @Nonnull
    public static String join(@Nonnull PlayerRef guest, @Nonnull PlayerRef owner, @Nonnull Ref<EntityStore> me, @Nonnull Store<EntityStore> store) {
        Flying f = OUT.get(owner.getUuid());
        if (f == null || f.world != store.getExternalData().getWorld()) return "This player has no mount out.";
        if (f.kind.passengers < 1) return "This mount has one seat.";
        TransformComponent t = store.getComponent(me, TransformComponent.getComponentType());
        if (t == null || new Vector3d(t.getPosition()).distance(f.flight.x, f.flight.y, f.flight.z) > 8) return "Go closer to the mount first.";
        if (Math.abs(f.flight.speed) > 1) return "Wait until the mount stands still.";
        if (!RideService.board(guest, f.ref, store, SEAT, "GuestSeat")) return "This mount is full.";
        f.guests.add(guest.getUuid());
        sound(f, "SkyIslands_Mount_Friend", 1);
        return "You're riding along. Press F to step off.";
    }

    /** Sends the mount home. In mid-air too: RideService sets its riders down on the nearest island, so nobody falls. */
    public static boolean dismiss(@Nonnull PlayerRef player) {
        Flying f = OUT.get(player.getUuid());
        if (f == null) return false;
        f.world.execute(() -> remove(f));
        return true;
    }

    @Nullable
    private static Ref<EntityStore> spawn(Store<EntityStore> store, MountKind kind, Vector3d at, double yaw) {
        try {
            float scale = (float) SETTINGS.get(kind, MountSettings.Key.SCALE);
            var pair = NPCPlugin.get().spawnEntity(store, NPCPlugin.get().getIndex(kind.role()), at, Rotation3f.lookAt(Math.cos(yaw), 0, Math.sin(yaw)), null,
                    (npc, holder, st) -> {
                        holder.ensureComponent(Frozen.getComponentType());
                        holder.ensureComponent(Invulnerable.getComponentType());
                        holder.ensureComponent(EntityStore.REGISTRY.getNonSerializedComponentType());
                        holder.putComponent(EntityScaleComponent.getComponentType(), new EntityScaleComponent(scale));
                    }, null);
            Ref<EntityStore> ref = pair == null ? null : pair.first();
            return ref != null && ref.isValid() ? ref : null;
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not call a mount (role " + kind.role() + ")");
            return null;
        }
    }

    /** World thread. Its riders step off, it bows, flies up a little and is gone. */
    private static void remove(Flying f) {
        OUT.remove(f.owner, f);
        MountCamera.restore(f.owner, Universe.get().getPlayer(f.owner));
        for (UUID g : f.guests) MountCamera.restore(g, Universe.get().getPlayer(g));
        if (zoomChanged) {
            zoomChanged = false;
            saveOwned();
        }
        if (f.leaving || !f.ref.isValid()) return;
        f.leaving = true;
        Store<EntityStore> store = f.ref.getStore();
        try {
            RideService.dismountAll(f.ref, store);
            sound(f, "Home");
            MountPictures.play(f.ref, "Home", store);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] A mount left without its bow");
        }
        ScheduledExecutorService t = ticker;
        try {
            if (t == null) gone(f);
            else t.schedule(() -> {
                try {
                    f.world.execute(() -> gone(f));
                } catch (RuntimeException e) {
                    // the world is closing: the mount is never saved
                }
            }, HOME_MS, TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            gone(f);
        }
    }

    private static void gone(Flying f) {
        if (!f.ref.isValid()) return;
        Bursts.at(f.world, Bursts.GOLD, f.flight.x, f.flight.y + 1, f.flight.z, 1.5f);
        f.ref.getStore().removeEntity(f.ref, com.hypixel.hytale.component.RemoveReason.REMOVE);
    }

    // ------------------------------------------------------------------ flying

    private static void tick() {
        Set<World> worlds = new LinkedHashSet<>();
        for (Flying f : OUT.values()) worlds.add(f.world);
        for (World w : worlds) {
            try {
                w.execute(() -> {
                    for (Flying f : new ArrayList<>(OUT.values())) if (f.world == w) safe(f);
                });
            } catch (RuntimeException e) {
                // the world is closing
            }
        }
    }

    private static void safe(Flying f) {
        try {
            fly(f);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] A mount went home after a problem");
            OUT.remove(f.owner, f);
            remove(f);
        }
    }

    private static void fly(Flying f) {
        PlayerRef p = Universe.get().getPlayer(f.owner);
        if (p == null || !f.ref.isValid() || p.getReference() == null || !p.getReference().isValid() || p.getReference().getStore() != f.ref.getStore()) {
            remove(f);   // left the game, or went through the gate
            return;
        }
        Store<EntityStore> store = f.ref.getStore();
        long now = System.currentTimeMillis();
        boolean riding = RideService.isSeatedOn(p, f.ref);
        double look = f.flight.yaw;
        camera(f, p, riding, f.kind.id);
        for (UUID g : f.guests) {
            PlayerRef guest = Universe.get().getPlayer(g);
            boolean sits = guest != null && RideService.isSeatedOn(guest, f.ref);
            boolean sat = MountCamera.on(g);
            camera(f, guest, sits, "guest:" + f.kind.id);
            if (guest == null || !sits && sat) f.guests.remove(g);      // stepped off, not "is still sitting down"
        }
        if (!riding) {
            MountFlight.Keys k = f.keys;   // nobody at the wheel: every key is up
            k.forward = k.back = k.left = k.right = k.up = k.down = k.boost = k.drift = false;
            if (f.emptySince == 0) f.emptySince = now;
            if (now - f.emptySince > WAIT_MS) {
                remove(f);
                return;
            }
        } else {
            f.emptySince = 0;
            Vector3d dir = TargetUtil.getLook(p.getReference(), store).getDirection();
            look = Math.atan2(dir.z, dir.x);
        }
        MountFlight m = f.flight;
        double ox = m.x, oy = m.y, oz = m.z;
        m.step(f.keys, look, TICK_MS / 1000.0);
        if (!free(f.world, f.kind, m.x, m.y, m.z)) m.hit(ox, oy, oz);
        place(store, f);
        juice(f, p);
    }

    /** Behind the mount while they sit on it, their own view when they don't. */
    private static void camera(Flying f, @Nullable PlayerRef p, boolean sits, String key) {
        if (p == null) return;
        if (!sits) MountCamera.restore(p.getUuid(), p);
        else if (!MountCamera.on(p.getUuid())) MountCamera.show(p, zooms(p.getUuid()).getOrDefault(key, MountZoom.first(f.kind)));
    }

    private static void place(Store<EntityStore> store, Flying f) {
        MountFlight m = f.flight;
        double y = m.y + m.bob();
        Rotation3f rot = Rotation3f.lookAt(Math.cos(m.yaw), Math.sin(m.pitch), Math.sin(m.yaw));
        // the lean: PC check 4 in the spec says which way round roll goes
        rot.setRoll((float) -m.bank);
        NPCComponent npc = store.getComponent(f.ref, NPCComponent.getComponentType());
        TransformComponent tc = store.getComponent(f.ref, TransformComponent.getComponentType());
        boolean moved = false;
        if (npc != null) {
            try {
                npc.moveTo(f.ref, m.x, y, m.z, store);
                moved = true;
            } catch (RuntimeException | AssertionError e) {
                // the transform below does it
            }
        }
        if (tc != null) {
            if (!moved) tc.setPosition(new Vector3d(m.x, y, m.z));
            tc.setRotation(rot);
        }
    }

    /** No solid block where the mount would be: its middle, and 8 points around it at its width. */
    private static boolean free(World world, MountKind kind, double x, double y, double z) {
        if (y < 1 || y > 318) return false;
        ChunkStore cs = world.getChunkStore();
        double r = 0.35 * SETTINGS.get(kind, MountSettings.Key.SCALE);
        for (int up = 0; up <= 2; up++) for (int i = 0; i < 9; i++) {
            double a = i * Math.PI / 4, far = i == 8 ? 0 : r;
            int id = PortalFrames.blockAt(cs, (int) Math.floor(x + Math.cos(a) * far), (int) Math.floor(y + up), (int) Math.floor(z + Math.sin(a) * far));
            if (id < 0) return false;                       // not loaded: never fly into land that isn't there yet
            if (id > 0 && MountBlocks.solid(id)) return false;
        }
        return true;
    }

    /** Animations and sounds that follow how it flies. Each is sent only when it changes. */
    private static void juice(Flying f, PlayerRef p) {
        MountFlight.Juice j = f.flight.juice();
        String want = j.tired() ? "Tired" : j.drifting() ? "Drift" : j.boosting() ? "Boost" : j.speed() > 0.1 ? "Fly" : "FlyIdle";
        if (!want.equals(f.playing)) {
            f.playing = want;
            MountPictures.play(f.ref, want, f.ref.getStore());
        }
        long now = System.currentTimeMillis();
        MountFlight m = f.flight;
        if (j.boosting() && !f.boosted) sound(f, "Boost");
        f.boosted = j.boosting();
        // ---- the dust: small, behind it, only when it flies forward; richer in a boost
        if (m.speed > 1.5 && now >= f.puff) {
            f.puff = now + PUFF_MS;
            double back = 0.45 * SETTINGS.get(f.kind, MountSettings.Key.SCALE), size = SETTINGS.get(f.kind, MountSettings.Key.SCALE) / 4;
            Bursts.at(f.world, f.kind.role() + (j.boosting() ? "_Boost" : "_Puff"), m.x - Math.cos(m.way) * back, m.y + 0.4 * size, m.z - Math.sin(m.way) * back, (float) size);
        }
        // ---- the sounds: its own beat, quicker with speed; its turn; the wind up high, for the riders alone
        if (now >= f.lead) {
            f.lead = now + MountSounds.beat(f.kind, j.speed());
            if (now - f.born > 1_200) sound(f, f.kind.role() + "_Lead", MountSounds.leadVolume(j.speed()));
        }
        if (Math.abs(j.lean()) > 0.75 && j.speed() > 0.3 && now >= f.turnSound) {
            f.turnSound = now + 1_800;
            sound(f, j.drifting() ? "SkyIslands_Mount_Drift" : f.kind.role() + "_Turn", 1);
        }
        double wind = MountSounds.wind(m.y);
        if (wind > 0 && now >= f.wind) {
            f.wind = now + MountSounds.WIND_MS;
            whisper(p, wind);
            for (UUID g : f.guests) whisper(Universe.get().getPlayer(g), wind);
        }
        if (j.tired() && !f.tired) sound(f, "SkyIslands_Mount_Tired", 1);
        if (j.tired() && !f.tired) p.sendMessage(Fr.raw(p, Fr.PREFIX + "Your mount is tired and sinks softly. Land and let it rest."));
        f.tired = j.tired();
    }

    /** Only for this rider: the wind. */
    private static void whisper(@Nullable PlayerRef p, double loud) {
        if (p == null) return;
        try {
            int i = SoundEvent.getAssetMap().getIndexOrDefault("SkyIslands_Mount_Wind", -1);
            if (i >= 0) SoundUtil.playSoundEvent2dToPlayer(p, i, SoundCategory.Ambient, (float) loud, 1f);
        } catch (RuntimeException | LinkageError e) {
            // no sound
        }
    }

    private static void sound(Flying f, String what) {
        sound(f, f.kind.role() + "_" + what, 1);
    }

    private static void sound(Flying f, String id, double loud) {
        try {
            int i = SoundEvent.getAssetMap().getIndexOrDefault(id, -1);
            if (i >= 0) SoundUtil.playSoundEvent3d(i, SoundCategory.Ambient, f.flight.x, f.flight.y, f.flight.z, (float) loud, 1f, f.ref.getStore());
        } catch (RuntimeException | LinkageError e) {
            // no sound
        }
    }

    // ------------------------------------------------------------------ the numbers, and who changed them

    /** Null when it worked, else why not, in English. */
    @Nullable
    public static String set(@Nonnull PlayerRef admin, @Nonnull MountKind kind, @Nonnull MountSettings.Key key, double v) {
        if (!IslandProtection.isAdmin(admin)) return "Only an admin can do this.";
        String no = SETTINGS.why(kind, key, v);
        if (no != null) return no;
        MountSettings.Change c = SETTINGS.set(kind, key, v);
        if (c != null) {
            saveSettings();
            log(admin.getUsername(), "set " + kind.id + " " + key.id + " " + c.before() + " to " + c.after());
            if (key == MountSettings.Key.SCALE) resize(kind);
        }
        return null;
    }

    @Nullable
    public static String set(@Nonnull PlayerRef admin, @Nonnull MobSettings.Mob mob, @Nonnull MobSettings.Key key, double v) {
        if (!IslandProtection.isAdmin(admin)) return "Only an admin can do this.";
        String no = MOBS.why(mob, key, v);
        if (no != null) return no;
        double before = MOBS.set(mob, key, v);
        if (before != v) {
            saveSettings();
            log(admin.getUsername(), "set " + mob.id + " " + key.id + " " + before + " to " + v);
        }
        return null;
    }

    public static boolean reset(@Nonnull PlayerRef admin, @Nonnull MountKind kind) {
        if (!IslandProtection.isAdmin(admin)) return false;
        for (MountSettings.Change c : SETTINGS.reset(kind)) log(admin.getUsername(), "reset " + kind.id + " " + c.key().id + " " + c.before() + " to " + c.after());
        saveSettings();
        resize(kind);
        return true;
    }

    public static boolean reset(@Nonnull PlayerRef admin, @Nonnull MobSettings.Mob mob) {
        if (!IslandProtection.isAdmin(admin)) return false;
        MOBS.reset(mob);
        saveSettings();
        log(admin.getUsername(), "reset " + mob.id);
        return true;
    }

    private static void resize(MountKind kind) {
        float scale = (float) SETTINGS.get(kind, MountSettings.Key.SCALE);
        for (Flying f : OUT.values()) if (f.kind == kind) f.world.execute(() -> {
            if (f.ref.isValid()) f.ref.getStore().putComponent(f.ref, EntityScaleComponent.getComponentType(), new EntityScaleComponent(scale));
        });
    }

    // ------------------------------------------------------------------ files

    private record Saved(Map<String, Map<String, Double>> mounts, Map<String, Double> mobs) {
    }

    /** Reads all files again. What could not be used is named in the answer. */
    @Nonnull
    public static synchronized List<String> reload() {
        List<String> bad = new ArrayList<>();
        Saved s = read("mount-settings.json", new TypeToken<Saved>() {
        }.getType(), bad);
        if (s != null) {
            bad.addAll(SETTINGS.load(s.mounts() == null ? Map.of() : s.mounts()));
            bad.addAll(MOBS.load(s.mobs() == null ? Map.of() : s.mobs()));
        }
        Map<String, Owned> o = read("mounts.json", new TypeToken<LinkedHashMap<String, Owned>>() {
        }.getType(), bad);
        if (o != null) {
            OWNED.clear();
            OWNED.putAll(o);
        }
        return bad;
    }

    /** A broken file is never written over: everybody's mounts are in it. */
    @Nullable
    private static <T> T read(String name, java.lang.reflect.Type type, List<String> bad) {
        Path file = folder.resolve(name);
        if (!Files.exists(file)) return null;
        try {
            return GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), type);
        } catch (IOException | RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read " + name + ". A copy is kept as " + name + ".broken");
            try {
                Files.copy(file, folder.resolve(name + ".broken"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                // the log says it
            }
            bad.add(name);
            return null;
        }
    }

    private static void saveOwned() {
        write("mounts.json", GSON.toJson(OWNED));
    }

    private static void saveSettings() {
        write("mount-settings.json", GSON.toJson(new Saved(SETTINGS.toMap(), MOBS.toMap())));
    }

    private static void write(String name, String text) {
        ScheduledExecutorService w = writer;
        if (w != null) w.execute(() -> {
            try {
                Path tmp = folder.resolve(name + ".tmp");
                Files.writeString(tmp, text, StandardCharsets.UTF_8);
                Files.move(tmp, folder.resolve(name), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save " + name);
            }
        });
    }

    private static final java.util.ArrayDeque<String> LAST = new java.util.ArrayDeque<>();

    /** Who, when, what: mount-admin.log, and the last 20 for the settings menu. */
    static void log(String who, String what) {
        String line = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS) + " " + who + ": " + what;
        synchronized (LAST) {
            LAST.addFirst(line);
            while (LAST.size() > 20) LAST.removeLast();
        }
        ScheduledExecutorService w = writer;
        if (w != null) w.execute(() -> {
            try {
                Files.writeString(folder.resolve("mount-admin.log"), line + System.lineSeparator(), StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not write mount-admin.log");
            }
        });
    }

    static List<String> lastChanges() {
        synchronized (LAST) {
            return List.copyOf(LAST);
        }
    }

    /** The game's own movement states while seated: the fallback when our keys stay silent (PC check 2). */
    @Nullable
    static MovementStates states(Store<EntityStore> store, Ref<EntityStore> me) {
        MovementStatesComponent c = store.getComponent(me, MovementStatesComponent.getComponentType());
        return c == null ? null : c.getMovementStates();
    }
}
