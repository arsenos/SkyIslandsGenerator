package com.skyislands.film;

import com.hypixel.hytale.builtin.weather.components.WeatherTracker;
import com.hypixel.hytale.builtin.weather.resources.WeatherResource;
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
import com.hypixel.hytale.protocol.EasingType;
import com.hypixel.hytale.protocol.InstantData;
import com.hypixel.hytale.protocol.packets.interface_.HudComponent;
import com.hypixel.hytale.protocol.packets.world.UpdateTime;
import com.hypixel.hytale.server.core.asset.type.weather.config.Weather;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketFilter;
import com.hypixel.hytale.server.core.modules.camera.CameraSequenceBuilder;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entity.player.ChunkTracker;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.build.BuildSpectator;
import com.skyislands.ride.RideService;
import com.skyislands.ui.OpenPages;
import org.joml.Vector3d;
import org.joml.Vector3f;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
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
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * Pull #39: shows a film with the game's own camera. It's never a recording: the camera of this one player flies over the islands as
 * they are right now. {@link FilmShots} works out the path, {@link FilmPage} lays the black, the words and the Skip key over it.
 *
 * <p>The game only loads land around a player, so for a shot far away the player goes along: under the black they're put in an
 * invisible seat above that island (the same one as {@link BuildSpectator}'s), and at the end back where they stood. They can't be
 * hurt meanwhile. Who leaves the game in the middle, or is in a film when the server stops, stands in their old place when they come back.
 *
 * <p>All work on the world thread.
 */
public final class Films {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    static final String PREFIX = "[Sky Islands] ";
    private static final long TICK_MS = 50;
    /** One step of the black, and how long a shot stays black at its start: the camera has to get there first. */
    private static final long STEP_MS = 70, BLACK_MS = 160;
    /** At most this long in the black for land that has to load. */
    private static final long LOAD_MS = 8_000;
    /** Closer than this to where they were sent = they're there. */
    private static final double THERE = 60;
    private static final long GRACE_MS = 6_000;

    /** One shot on the screen. The words are asked for when it starts, so votes are the ones of that moment. */
    record Take(@Nonnull FilmShots.Shot shot, @Nonnull Supplier<FilmPage.Words> words) {
    }

    /**
     * Shots at one place. {@code near}: the player has to be here for its land to load; {@code seat}: where they wait, or null when they stay
     * where they are. {@code first}: words that already stand on the black. {@code weather}: a weather for these shots only, or null.
     */
    record Scene(@Nonnull double[] near, @Nullable Vector3d seat, @Nonnull Supplier<FilmPage.Words> first, @Nullable String weather,
                 @Nonnull Function<FilmShots.Ground, List<Take>> takes) {
    }

    /** SHOW: the trailer, which goes by the clock of its sound ({@link Trailer}). */
    enum Phase {GO, LOAD, PLAY, SHOW, HOME, OUT}

    static final class Film {
        final UUID player;
        final World world;
        final List<Scene> scenes;
        /** Pull #40: null for the film of an island. */
        @Nullable
        final Trailer trailer;
        /** World thread, at the very end. */
        final Runnable after;
        /** Where they stood. */
        final Vector3d home;
        final Rotation3f homeLook;
        Phase phase = Phase.GO;
        long since = System.currentTimeMillis();
        int scene, take;
        List<Take> takes = List.of();
        FilmPage.Words words = FilmPage.Words.NONE;
        FilmPage page;
        boolean leaving, skipped, moved;
        Set<HudComponent> hud;
        Vector3d seat;
        Ref<EntityStore> anchor;
        long sentAt;
        /** The time their own sky shows, or 0 for the world's. */
        long nightSeconds;
        long reopened;
        boolean weather;

        Film(UUID player, World world, List<Scene> scenes, @Nullable Trailer trailer, Runnable after, Vector3d home, Rotation3f homeLook) {
            this.player = player;
            this.world = world;
            this.scenes = scenes;
            this.trailer = trailer;
            this.after = after;
            this.home = home;
            this.homeLook = homeLook;
        }

        void next(Phase p) {
            phase = p;
            since = System.currentTimeMillis();
        }
    }

    private static final Map<UUID, Film> FILMS = new ConcurrentHashMap<>();
    /** A film starts in a moment: their Island Card waits for it. Until when. */
    private static final Map<UUID, Long> SOON = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> GRACE = new ConcurrentHashMap<>();
    /** Saved: who has to be put back, and where. */
    private static final Map<UUID, double[]> BACK = new ConcurrentHashMap<>();
    private static ScheduledExecutorService ticker;
    private static PacketFilter clock;
    private static Path backFile;

    private Films() {
    }

    // ------------------------------------------------------------------ lifecycle

    public static synchronized void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService islands) {
        FilmMaker.install(plugin.getDataDirectory(), islands);
        backFile = plugin.getDataDirectory().resolve("film-watchers.txt");
        loadBack();
        try {
            plugin.getEntityStoreRegistry().registerSystem(new NoDamage());
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not keep players safe during a film");
        }
        plugin.getEventRegistry().registerGlobal(PlayerReadyEvent.class, Films::onReady);
        try {
            // a film with its own time of day: this one player's sky stays so, whatever time it is in the world
            clock = PacketAdapters.registerOutbound((PlayerRef p, com.hypixel.hytale.protocol.Packet packet) -> {
                if (!(packet instanceof UpdateTime t) || p == null) return false;
                Film f = FILMS.get(p.getUuid());
                return f != null && f.nightSeconds != 0 && t.gameTime != null && t.gameTime.seconds != f.nightSeconds;
            });
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The own sky of the films isn't available");
        }
        if (ticker != null) return;
        ticker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Films");
            t.setDaemon(true);
            return t;
        });
        ticker.scheduleAtFixedRate(Films::tick, 2_000, TICK_MS, TimeUnit.MILLISECONDS);
    }

    public static synchronized void stop() {
        if (ticker != null) ticker.shutdownNow();
        ticker = null;
        PacketFilter c = clock;
        clock = null;
        if (c != null) PacketAdapters.deregisterOutbound(c);
        for (Film f : FILMS.values()) if (f.trailer != null) f.trailer.release();
        FILMS.clear();   // whoever was watching is put back when they join again
        SOON.clear();
    }

    // ------------------------------------------------------------------ for the rest of the mod

    /** True while this player watches a film. */
    public static boolean isWatching(@Nonnull UUID player) {
        return FILMS.containsKey(player);
    }

    /** True while a film runs or is about to: no Island Card yet. */
    public static boolean busy(@Nonnull UUID player) {
        if (FILMS.containsKey(player)) return true;
        Long until = SOON.get(player);
        if (until == null) return false;
        if (until > System.currentTimeMillis()) return true;
        SOON.remove(player, until);
        return false;
    }

    /** The black and the words of a film: no page to go back to. */
    public static boolean isFilm(@Nullable Object page) {
        return page instanceof FilmPage;
    }

    static void soon(@Nonnull UUID player) {
        SOON.put(player, System.currentTimeMillis() + 5_000);
    }

    static void notSoon(@Nonnull UUID player) {
        SOON.remove(player);
    }

    /** Null when this player can watch a film now, else why not. */
    @Nullable
    public static String refusal(@Nonnull PlayerRef player, @Nullable World world) {
        UUID id = player.getUuid();
        if (!IslandService.isSkyWorld(world)) return "The films only play in the island world.";
        if (isWatching(id)) return "You're already watching a film.";
        if (com.skyislands.arrival.ArrivalService.isArriving(id)) return "You're still on your way in. Watch it after.";
        if (BuildSpectator.isWatching(id)) return "You're watching your island being built. Watch the film after.";
        if (RideService.isRiding(player)) return "Get off first, then you can watch the film.";
        if (com.skyislands.moderation.VisitGuard.combatLeftMs(id) > 0) return "You can't watch a film during a fight.";
        return null;
    }

    /** World thread. At the end they stand where they stand now. False when it couldn't start: then {@code after} is not run. */
    static boolean play(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull List<Scene> scenes, @Nonnull Runnable after) {
        return !scenes.isEmpty() && play(player, world, scenes, null, after);
    }

    /** World thread. Pull #40: the trailer. At the end they stand where they stand now. */
    static boolean play(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Trailer trailer, @Nonnull Runnable after) {
        return play(player, world, List.of(), trailer, after);
    }

    private static boolean play(PlayerRef player, World world, List<Scene> scenes, @Nullable Trailer trailer, Runnable after) {
        Ref<EntityStore> ref = player.getReference();
        if (ref == null || !ref.isValid() || isWatching(player.getUuid())) return false;
        Store<EntityStore> store = ref.getStore();
        TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
        Player who = store.getComponent(ref, Player.getComponentType());
        if (t == null || who == null || store.getExternalData().getWorld() != world) return false;
        Vector3d at = new Vector3d(t.getPosition());
        Film f = new Film(player.getUuid(), world, List.copyOf(scenes), trailer, after, at, new Rotation3f(t.getRotation()));
        if (trailer != null) f.phase = Phase.SHOW;
        f.page = new FilmPage(player, () -> skip(f), () -> gone(f, player));
        FILMS.put(f.player, f);
        SOON.remove(f.player);
        try {
            OpenPages.show(store, ref, f.page);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] A film couldn't start for " + player.getUsername());
            FILMS.remove(f.player, f);
            return false;
        }
        try {
            f.hud = new HashSet<>(who.getHudManager().getVisibleHudComponents());
            who.getHudManager().setVisibleHudComponents(player, Set.of());
        } catch (RuntimeException | LinkageError e) {
            f.hud = null;   // the bars at the bottom stay on the screen, nothing else
        }
        return true;
    }

    /** Something else moves this player (an admin, a gate): the film ends where they are. IslandService.teleport calls it in the same tick. */
    public static void movedAway(@Nonnull PlayerRef player, @Nullable Vector3d to) {
        Film f = FILMS.get(player.getUuid());
        if (f == null) return;
        if (to != null && f.phase == Phase.LOAD && f.seat == null) {   // the visit this film belongs to: they are only now on their way
            double[] near = f.scenes.get(f.scene).near();
            if (Math.hypot(near[0] - to.x, near[2] - to.z) < THERE) return;
        }
        FILMS.remove(f.player, f);
        dropSeat(f, player);
        forgetBack(f.player);
        end(f, player, false);
    }

    private static void skip(Film f) {
        if (f.leaving || f.skipped) return;
        f.skipped = true;
    }

    /** The page went away by itself. Right after a trip through the sky it may be the game that closed it: then it opens again. */
    private static void gone(Film f, PlayerRef player) {
        if (f.leaving || FILMS.get(f.player) != f) return;
        long now = System.currentTimeMillis();
        if (now - f.sentAt > 1_500 || now - f.reopened < 3_000) {   // the trailer travels every few seconds: a second Esc always counts
            f.skipped = true;
            return;
        }
        f.reopened = now;
        f.world.execute(() -> {
            Ref<EntityStore> ref = player.getReference();
            if (f.leaving || FILMS.get(f.player) != f || ref == null || !ref.isValid() || OpenPages.anyOpen(player)) return;
            f.page = new FilmPage(player, () -> skip(f), () -> gone(f, player));
            OpenPages.show(ref.getStore(), ref, f.page);
        });
    }

    // ------------------------------------------------------------------ the film

    private static void tick() {
        try {
            if (FILMS.isEmpty()) {
                long now = System.currentTimeMillis();
                GRACE.values().removeIf(until -> until < now);
                return;
            }
            Set<World> worlds = new HashSet<>();
            for (Film f : FILMS.values()) worlds.add(f.world);
            for (World w : worlds) {
                w.execute(() -> {
                    for (Film f : new ArrayList<>(FILMS.values())) if (f.world == w) step(f);
                });
            }
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Film tick failed");
        }
    }

    private static void step(Film f) {
        PlayerRef p = Universe.get().getPlayer(f.player);
        Ref<EntityStore> ref = p == null ? null : p.getReference();
        if (FILMS.get(f.player) != f) return;
        if (ref == null || !ref.isValid()) {   // left the game: put back when they return
            FILMS.remove(f.player, f);
            removeAnchor(f);
            if (f.trailer != null) f.trailer.release();
            return;
        }
        Store<EntityStore> store = ref.getStore();
        try {
            if (store.getExternalData().getWorld() != f.world) {
                movedAway(p, null);
                return;
            }
            step(f, p, ref, store, System.currentTimeMillis());
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] A film stopped for " + p.getUsername());
            FILMS.remove(f.player, f);
            dropSeat(f, p);
            if (f.moved) IslandService.teleport(p, f.world, new Transform(new Vector3d(f.home), f.homeLook));
            forgetBack(f.player);
            end(f, p, true);
        }
    }

    private static void step(Film f, PlayerRef p, Ref<EntityStore> ref, Store<EntityStore> store, long now) {
        if (f.skipped && f.phase != Phase.HOME && f.phase != Phase.OUT) {
            show(f, p, FilmPage.BLACK, FilmPage.Words.NONE);
            homeward(f, p, ref, store, now);
            return;
        }
        long in = now - f.since;
        switch (f.phase) {
            case GO -> {
                Scene s = f.scenes.get(f.scene);
                f.words = s.first().get();
                show(f, p, FilmPage.BLACK, f.words);
                weather(f, p, ref, store, s.weather());
                if (s.seat() != null) {
                    dropSeat(f, p);
                    if (!f.moved) remember(f);
                    f.moved = true;
                    f.seat = new Vector3d(s.seat());
                    send(f, store, ref, f.seat, null, now);
                }
                f.next(Phase.LOAD);
            }
            case LOAD -> {
                hold(f, p, ref, store, now);
                Scene s = f.scenes.get(f.scene);
                boolean there = near(store, ref, s.near());
                if (!there && f.seat != null && now - f.sentAt > 3_000) send(f, store, ref, f.seat, null, now);
                if (in < LOAD_MS && (!there || in < (f.seat == null ? 700 : 1_800) || loading(store, ref))) return;
                f.takes = s.takes().apply(new WorldGround(f.world.getChunkStore()));
                f.take = 0;
                if (f.takes.isEmpty()) {
                    nextScene(f, p, ref, store, now);
                    return;
                }
                start(f, p);
            }
            case PLAY -> {
                hold(f, p, ref, store, now);
                long all = BLACK_MS + (long) (f.takes.get(f.take).shot().seconds() * 1000);
                if (in >= all) {
                    show(f, p, FilmPage.BLACK, f.words);
                    if (++f.take < f.takes.size()) start(f, p);
                    else nextScene(f, p, ref, store, now);
                    return;
                }
                long open = (in - BLACK_MS) / STEP_MS, close = (all - in) / STEP_MS;
                show(f, p, in < BLACK_MS ? FilmPage.BLACK : (int) Math.max(0, FilmPage.BLACK - 1 - Math.min(open, close)), f.words);
            }
            case SHOW -> f.trailer.step(f, p, ref, store, now);
            case HOME -> {
                boolean there = near(store, ref, new double[]{f.home.x, f.home.y, f.home.z});
                if (!there && now - f.sentAt > 3_000) send(f, store, ref, f.home, f.homeLook, now);
                if (in < LOAD_MS && (!there || in < 900 || loading(store, ref))) return;
                forgetBack(f.player);
                release(f, p, store, ref);
                f.next(Phase.OUT);
            }
            case OUT -> {   // the camera is theirs again: the black goes, then the page
                if (in < BLACK_MS) return;
                int level = (int) (FilmPage.BLACK - 1 - (in - BLACK_MS) / STEP_MS);
                if (level > 0) {
                    show(f, p, level, FilmPage.Words.NONE);
                    return;
                }
                FILMS.remove(f.player, f);
                end(f, p, true);
            }
        }
    }

    static void show(Film f, PlayerRef p, int dark, FilmPage.Words words) {
        if (OpenPages.isOpen(p, f.page)) f.page.show(dark, words);
    }

    private static void start(Film f, PlayerRef p) {
        Take t = f.takes.get(f.take);
        f.words = t.words().get();
        show(f, p, FilmPage.BLACK, f.words);
        camera(p, t.shot());
        f.next(Phase.PLAY);
    }

    /** The camera flies this path from now on. */
    static void camera(PlayerRef p, FilmShots.Shot shot) {
        CameraSequenceBuilder camera = new CameraSequenceBuilder().addFlag((byte) 1).addFlag((byte) 2);   // no steering, and they don't see themselves
        FilmShots.Key last = null;
        for (FilmShots.Key k : shot.keys()) {
            camera.keyframeLookingAt(new Vector3d(k.x(), k.y(), k.z()), new Vector3d(k.lookX(), k.lookY(), k.lookZ()), (float) Math.max(0.02, k.seconds()), EasingType.Linear);
            last = k;
        }
        // stays there in the black until the next shot takes over, also when that one has to wait for land
        if (last != null) camera.keyframeLookingAt(new Vector3d(last.x(), last.y(), last.z()), new Vector3d(last.lookX(), last.lookY(), last.lookZ()), 12f, EasingType.Linear);
        camera.sendTo(p);
    }

    private static void nextScene(Film f, PlayerRef p, Ref<EntityStore> ref, Store<EntityStore> store, long now) {
        if (++f.scene < f.scenes.size()) f.next(Phase.GO);
        else homeward(f, p, ref, store, now);
    }

    /** Black, and back to where they stood. */
    static void homeward(Film f, PlayerRef p, Ref<EntityStore> ref, Store<EntityStore> store, long now) {
        f.words = FilmPage.Words.NONE;
        if (f.trailer != null) f.trailer.stop(p, ref, store);
        show(f, p, FilmPage.BLACK, f.words);
        weather(f, p, ref, store, null);
        dropSeat(f, p);
        if (f.moved) {
            if (f.trailer == null || !f.trailer.sentHome()) send(f, store, ref, f.home, f.homeLook, now);   // else they went under the last screen
            f.next(Phase.HOME);
        } else {
            release(f, p, store, ref);
            f.next(Phase.OUT);
        }
    }

    /** Gives the camera back: a last moment at their own eyes, with the sign that says the film is over. */
    private static void release(Film f, PlayerRef p, Store<EntityStore> store, Ref<EntityStore> ref) {
        TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
        Vector3d eyes = t == null ? new Vector3d() : new Vector3d(t.getPosition()).add(0, 1.6, 0);
        Rotation3f look = t == null ? new Rotation3f() : new Rotation3f(t.getRotation());
        new CameraSequenceBuilder().addFlag((byte) 1).addFlag((byte) 2).addFlag((byte) 4).keyframe(eyes, look, 0.05f, EasingType.Linear).sendTo(p);
    }

    /** The page, the bars and the sky as they were. {@code after}: what was meant to follow still happens. */
    private static void end(Film f, PlayerRef p, boolean after) {
        if (f.leaving) return;
        f.leaving = true;
        GRACE.put(f.player, System.currentTimeMillis() + GRACE_MS);
        Ref<EntityStore> ref = p.getReference();
        if (ref == null || !ref.isValid()) {
            if (f.trailer != null) f.trailer.release();
            return;
        }
        Store<EntityStore> store = ref.getStore();
        if (f.trailer != null) f.trailer.stop(p, ref, store);
        if (f.phase != Phase.OUT) {
            weather(f, p, ref, store, null);
            release(f, p, store, ref);
        }
        try {
            Player who = store.getComponent(ref, Player.getComponentType());
            if (who != null && f.hud != null) who.getHudManager().setVisibleHudComponents(p, f.hud);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The bars didn't come back after a film");
        }
        day(f, p, store);
        if (OpenPages.isOpen(p, f.page)) OpenPages.close(p, f.page);
        if (after) f.after.run();
    }

    // ------------------------------------------------------------------ the seat above an island

    /** The player goes to a seat, or under the last screen back home. */
    static void sit(Film f, PlayerRef p, Store<EntityStore> store, Ref<EntityStore> ref, @Nullable Vector3d seat, long now) {
        dropSeat(f, p);
        if (!f.moved) remember(f);
        f.moved = true;
        f.seat = seat == null ? null : new Vector3d(seat);
        send(f, store, ref, seat == null ? f.home : f.seat, seat == null ? f.homeLook : null, now);
    }

    static void send(Film f, Store<EntityStore> store, Ref<EntityStore> ref, Vector3d to, @Nullable Rotation3f look, long now) {
        store.putComponent(ref, Teleport.getComponentType(), Teleport.createForPlayer(f.world, new Transform(new Vector3d(to), look == null ? new Rotation3f() : new Rotation3f(look))));
        f.sentAt = now;
    }

    static boolean near(Store<EntityStore> store, Ref<EntityStore> ref, double[] at) {
        TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
        return t != null && Math.hypot(t.getPosition().x() - at[0], t.getPosition().z() - at[2]) < THERE;
    }

    private static boolean loading(Store<EntityStore> store, Ref<EntityStore> ref) {
        ChunkTracker t = store.getComponent(ref, ChunkTracker.getComponentType());
        return t != null && t.getLoadingSectionsCount() > 0;
    }

    /** Keeps them in the invisible seat; without one, they're put back there again and again. */
    static void hold(Film f, PlayerRef p, Ref<EntityStore> ref, Store<EntityStore> store, long now) {
        if (f.seat == null) return;
        TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
        if (t == null) return;
        double off = new Vector3d(t.getPosition()).distance(f.seat);
        if (off > THERE) return;   // not there yet
        if (f.anchor != null && !f.anchor.isValid()) f.anchor = null;
        if (f.anchor == null) f.anchor = BuildSpectator.spawnAnchor(store, f.seat);
        boolean sits = false;
        try {
            sits = f.anchor != null && (RideService.isSeatedOn(p, f.anchor) || RideService.board(p, f.anchor, store, new Vector3f()));
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] No seat in a film");
        }
        if ((!sits || off > 3) && now - f.sentAt > 120 && off > 0.4) send(f, store, ref, f.seat, null, now);
    }

    private static void dropSeat(Film f, PlayerRef p) {
        f.seat = null;
        if (f.anchor == null) return;
        try {
            if (RideService.isSeatedOn(p, f.anchor)) RideService.dismount(p);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Film seat");
        }
        removeAnchor(f);
    }

    private static void removeAnchor(Film f) {
        Ref<EntityStore> a = f.anchor;
        f.anchor = null;
        try {
            if (a != null && a.isValid()) a.getStore().removeEntity(a, RemoveReason.REMOVE);
        } catch (RuntimeException ignored) {
            // already gone
        }
    }

    // ------------------------------------------------------------------ night and mist, for one player

    /** This player's own time of day, in hours, until {@link #day}. */
    static void sky(Film f, PlayerRef p, Store<EntityStore> store, double hour) {
        try {
            WorldTimeResource time = store.getResource(WorldTimeResource.getResourceType());
            Instant dark = time.getGameDateTime().withHour(0).withMinute(0).withSecond(0).withNano(0).plusSeconds((long) (hour * 3600)).toInstant(WorldTimeResource.ZONE_OFFSET);
            f.nightSeconds = dark.getEpochSecond();
            p.getPacketHandler().writeNoCache(new UpdateTime(new InstantData(f.nightSeconds, 0)));
        } catch (RuntimeException | LinkageError e) {
            f.nightSeconds = 0;
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] This film plays in the light of the day");
        }
    }

    private static void day(Film f, PlayerRef p, Store<EntityStore> store) {
        if (f.nightSeconds == 0) return;
        f.nightSeconds = 0;
        Instant real = store.getResource(WorldTimeResource.getResourceType()).getGameTime();
        p.getPacketHandler().writeNoCache(new UpdateTime(new InstantData(real.getEpochSecond(), real.getNano())));
    }

    static void weather(Film f, PlayerRef p, Ref<EntityStore> ref, Store<EntityStore> store, @Nullable String id) {
        if (id == null && !f.weather) return;
        try {
            WeatherTracker w = store.getComponent(ref, WeatherTracker.getComponentType());
            if (w == null) return;
            if (id != null) {
                int index = Weather.getAssetMap().getIndex(id);
                if (index <= 0 || !w.tryClaimOverride(ref, index)) return;
                f.weather = true;
                w.sendWeatherIndex(p, index, 0.1f);
            } else {
                f.weather = false;
                w.releaseOverride(ref);
                TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
                w.sendWeatherIndex(p, w.resolveUnoverriddenWeatherIndex(store.getResource(WeatherResource.getResourceType()), t, store), 0.5f);
            }
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] No mist in this film");
        }
    }

    // ------------------------------------------------------------------ back to their place

    private static void remember(Film f) {
        BACK.put(f.player, new double[]{f.home.x, f.home.y, f.home.z, f.homeLook.yaw()});
        saveBack();
    }

    private static void forgetBack(UUID player) {
        if (BACK.remove(player) != null) saveBack();
    }

    private static void onReady(@Nonnull PlayerReadyEvent event) {
        try {
            PlayerRef p = event.getPlayer().getPlayerRef();
            if (p == null) return;
            Film was = FILMS.remove(p.getUuid());
            if (was != null && was.trailer != null) was.trailer.release();
            double[] at = BACK.get(p.getUuid());
            World w = p.getWorldUuid() == null ? null : Universe.get().getWorld(p.getWorldUuid());
            if (at == null || !IslandService.isSkyWorld(w)) return;
            forgetBack(p.getUuid());
            GRACE.put(p.getUuid(), System.currentTimeMillis() + GRACE_MS + 5_000);
            IslandService.teleport(p, w, new Transform(new Vector3d(at[0], at[1], at[2]), new Rotation3f(0f, (float) at[3], 0f)));
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not put a player back after a film");
        }
    }

    private static synchronized void loadBack() {
        BACK.clear();
        try {
            if (backFile == null || !Files.exists(backFile)) return;
            for (String line : Files.readAllLines(backFile, StandardCharsets.UTF_8)) {
                String[] s = line.trim().split("\\s+");
                if (s.length != 5) continue;
                try {
                    BACK.put(UUID.fromString(s[0]), new double[]{Double.parseDouble(s[1]), Double.parseDouble(s[2]), Double.parseDouble(s[3]), Double.parseDouble(s[4])});
                } catch (IllegalArgumentException ignored) {
                    // a line that isn't ours
                }
            }
        } catch (java.io.IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read " + backFile.getFileName());
        }
    }

    private static synchronized void saveBack() {
        try {
            if (backFile == null) return;
            if (BACK.isEmpty()) {
                Files.deleteIfExists(backFile);
                return;
            }
            List<String> lines = new ArrayList<>();
            BACK.forEach((id, a) -> lines.add(id + " " + a[0] + " " + a[1] + " " + a[2] + " " + a[3]));
            Files.write(backFile, lines, StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save " + backFile.getFileName());
        }
    }

    /** Nothing hurts who watches a film, and they don't fall hard right after. */
    static final class NoDamage extends DamageEventSystem {
        @Override
        public SystemGroup<EntityStore> getGroup() {
            return DamageModule.get().getFilterDamageGroup();
        }

        @Override
        public Query<EntityStore> getQuery() {
            return TransformComponent.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull Damage damage) {
            if (damage.isCancelled() || FILMS.isEmpty() && GRACE.isEmpty()) return;
            PlayerRef p = chunk.getComponent(index, PlayerRef.getComponentType());
            if (p == null) return;
            Long until = GRACE.get(p.getUuid());
            if (FILMS.containsKey(p.getUuid()) || until != null && until > System.currentTimeMillis() && damage.getCause() == DamageCause.FALL) damage.setCancelled(true);
        }
    }
}
