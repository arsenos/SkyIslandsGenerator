package com.skyislands.music;

import com.hypixel.hytale.builtin.audio.components.ForcedMusicTracker;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.UpdateType;
import com.hypixel.hytale.protocol.packets.assets.UpdateAudioCategories;
import com.hypixel.hytale.server.core.asset.type.audiocategory.config.AudioCategory;
import com.hypixel.hytale.server.core.asset.common.CommonAsset;
import com.hypixel.hytale.server.core.asset.common.CommonAssetRegistry;
import com.hypixel.hytale.server.core.asset.type.musiccontainer.config.MusicContainer;
import com.hypixel.hytale.server.core.asset.type.musiccontainer.config.RandomMusicContainer;
import com.hypixel.hytale.server.core.asset.type.musiccontainer.config.SingleTrackMusicContainer;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.hub.Spots;
import com.skyislands.lobby.BoardFace;
import com.skyislands.social.Chat;
import com.skyislands.social.SocialStore;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * All music players hear. Pull #39: an island's own song, for everybody on it; the owner picks it in {@link MusicPage}, an admin does it for the
 * lobby. Pull #49 (Sam): players hear only our music, everywhere: Hytale's own is never let through. Each player picks which songs they
 * hear ({@link MusicChoice}); Hytale's songs are in there too, off from the start. {@link Turns} plays them one after the other.
 */
public final class IslandMusic {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    /** What we made each player hear. */
    private static final Map<UUID, Integer> HEARS = new ConcurrentHashMap<>();
    /** The song whose turn it is, for the music menu. */
    private static final Map<UUID, String> PLAYS = new ConcurrentHashMap<>();
    /** Pull #40: the sound of the trailer goes before everything, also for who switched the islands' songs off. */
    private static final Map<UUID, Integer> FILM = new ConcurrentHashMap<>();
    /** Pull #42: the sound category of all our songs. Each player gets it with a volume of their own. */
    static final String CATEGORY = "AudioCat_SkyIslands_Songs";
    /** The volume each player's game has now. Nobody here: {@link Loudness#NORMAL}, as in the file. */
    private static final Map<UUID, Sent> LEVELS = new ConcurrentHashMap<>();

    /** Pull #43: our own songs take turns, for each player apart. */
    private static final Map<UUID, Mine> TURNS = new ConcurrentHashMap<>();
    /** Pull #49: silence that fades in over 4 seconds. It plays between two songs, so the game's own music never comes in. */
    static final String QUIET = "SkyIslands_Quiet";
    /** The same in just over half a second, before something that has to start on time. */
    static final String SILENCE = "SkyIslands_Silence";
    /** Pull #49: how long each of Hytale's songs is, in seconds, read from its sound file once. */
    private static final Map<String, Integer> SECONDS = new ConcurrentHashMap<>();
    /** When a song's file can't be read: about as long as most of them are. */
    private static final int GUESS = 180;

    /** The turns belong to one stay on the server: who joins again starts with a short pause again. */
    private record Mine(PlayerRef player, Turns turns) {
    }
    /** Pull #43: the song an admin is listening to, for them alone. */
    private static final Map<UUID, Listen> LISTEN = new ConcurrentHashMap<>();

    private record Listen(OurSongs.Tune tune, long until) {
    }

    private record Sent(PlayerRef player, int percent) {
    }

    /** Pull #60 (Sam): how fast the music follows a player up the portal's stairs ({@link PortalHearing#left}): this many percent, four times a second. */
    private static final int FADE_STEP = 10;
    /** The portal's own song (Sam locked it on Jan 1, 2027), again and again as long as the player stays there. It starts at once: its first tick is the clock's. */
    static final String PORTAL_WALTZ = "SkyIslands_Portal_Waltz";
    /** Silence that lets the song fade out when a player walks away from the portal. */
    static final String PORTAL_HUSH = "SkyIslands_Portal_Hush";
    /** So long that fade goes before the clock outside and the next song. */
    private static final long HUSH_MS = 1900;
    /** The old music needs this long to stop. The song comes after it: it sets the volume back to the player's own, and what still played would be heard again. */
    private static final long STOP_MS = 800;
    private static final Map<UUID, Near> NEAR = new ConcurrentHashMap<>();

    /** {@code goal}: how much of the player's own volume should be left here, {@code percent}: how much is left now. {@code quiet}: since when nothing plays (0: something does). {@code song}: the portal's song plays. {@code hush}: until when it fades out. */
    private record Near(PlayerRef player, World world, int zone, int goal, int percent, boolean song, long quiet, long hush) {
        boolean fading() {
            return System.currentTimeMillis() < hush;
        }
    }

    private static ScheduledExecutorService ticker;
    private static volatile boolean warned;

    private IslandMusic() {
    }

    public static synchronized void install(@Nonnull JavaPlugin plugin) {
        try {
            Songs.load(plugin.getDataDirectory());
        } catch (java.io.IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] songs.json can't be read; only the game's songs are in the list");
        }
        try {
            OurSongs.load(plugin.getDataDirectory());
        } catch (java.io.IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] our-songs.json can't be read; none of our own songs plays");
        }
        String pack = plugin.getIdentifier().toString();
        plugin.getEventRegistry().register(com.hypixel.hytale.server.core.event.events.BootEvent.class, e -> ownSongs(pack, plugin.getDataDirectory()));
        if (ticker != null) return;
        ticker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Music");
            t.setDaemon(true);
            return t;
        });
        ticker.scheduleWithFixedDelay(IslandMusic::tick, 5, 1, TimeUnit.SECONDS);
        ticker.scheduleWithFixedDelay(IslandMusic::fade, 5000, 250, TimeUnit.MILLISECONDS);
    }

    /** Pull #43, once the server is up and before anyone can join: every song in the Songs folder becomes a sound and a music container. */
    private static void ownSongs(String pack, java.nio.file.Path dataDir) {
        try {
            OurSongs.scan(OurSongs.folderFor(dataDir));
            java.nio.file.Path made = java.nio.file.Files.createTempDirectory("skyislands-songs");
            List<java.nio.file.Path> files = new ArrayList<>();
            for (OurSongs.Tune t : OurSongs.all()) {
                BoardFace.add(pack, t.sound(), java.nio.file.Files.readAllBytes(t.file()));
                files.add(java.nio.file.Files.writeString(made.resolve(t.id() + ".json"), OurSongs.container(t)));
            }
            if (!files.isEmpty()) MusicContainer.getAssetStore().loadAssetsFromPaths(pack, files);
            for (java.nio.file.Path f : files) java.nio.file.Files.deleteIfExists(f);
            java.nio.file.Files.deleteIfExists(made);
            long ready = OurSongs.all().stream().filter(t -> known(t.id())).count();
            LOG.at(Level.INFO).log("[SkyIslands] Our own songs: " + ready + " of " + OurSongs.all().size() + " ready, from " + OurSongs.folder() + (OurSongs.unusable().isEmpty() ? "" : ". Can't be played: " + OurSongs.unusable()));
        } catch (java.io.IOException | RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The Songs folder can't be read; none of our own songs plays");
        }
        Thread t = new Thread(IslandMusic::measure, "SkyIslands-SongLengths");
        t.setDaemon(true);
        t.start();
    }

    /** Pull #49: reads how long Hytale's songs are, so the pause after each one starts when it's over. */
    private static void measure() {
        List<String> unknown = new ArrayList<>();
        for (Songs.Song s : list()) {
            int seconds = 0;
            try {
                String track = track(s.id(), 0);
                CommonAsset sound = track == null ? null : CommonAssetRegistry.getByName(track);
                if (sound != null) seconds = OggLength.seconds(sound.getBlob().get(30, TimeUnit.SECONDS));
            } catch (Exception | LinkageError e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] The length of " + s.id() + " can't be read");
            }
            if (seconds > 0) SECONDS.put(s.id(), seconds);
            else unknown.add(s.name());
        }
        LOG.at(Level.INFO).log("[SkyIslands] Length of Hytale's songs: " + SECONDS.size() + " read" + (unknown.isEmpty() ? "" : ", " + GUESS + " seconds taken for " + unknown));
    }

    /** The sound file a container plays, or null. */
    private static String track(String container, int deep) {
        MusicContainer c = MusicContainer.getAssetMap().getAsset(container);
        if (c instanceof SingleTrackMusicContainer one) return one.getTrack();
        if (c instanceof RandomMusicContainer many && deep < 4 && many.getChildIds() != null) for (String child : many.getChildIds()) {
            String t = track(child, deep + 1);
            if (t != null) return t;
        }
        return null;
    }

    public static synchronized void stop() {
        if (ticker != null) ticker.shutdownNow();
        ticker = null;
        HEARS.clear();
        PLAYS.clear();
        FILM.clear();
        LEVELS.clear();
        TURNS.clear();
        LISTEN.clear();
        NEAR.clear();
    }

    /** World thread: where this player is near the World portal now, and how much of the music is left there ({@link PortalHearing}). */
    public static void nearPortal(@Nonnull PlayerRef p, @Nonnull World w, int zone, int goal) {
        Near was = near(p);
        if (was != null && was.zone() == zone && was.goal() == goal || was == null && zone == PortalHearing.AWAY) return;
        long now = System.currentTimeMillis();
        NEAR.compute(p.getUuid(), (id, old) -> {
            if (old != null && old.player() != p) old = null;
            int percent = old == null ? 100 : old.percent();
            boolean song = old != null && old.song() && zone == PortalHearing.SONG;
            long hush = old == null ? 0 : old.song() && !song ? now + HUSH_MS : old.hush();
            long quiet = goal > 0 || song ? 0 : old != null && old.quiet() > 0 ? old.quiet() : Math.max(now, hush);
            return new Near(p, w, zone, goal, percent, song, quiet, hush);
        });
        hear(p, w);
    }

    /** World thread, on a tick of the clock: the portal's song starts for who is at the top of the stairs, at their own volume. True: it started now. */
    public static boolean portalSong(@Nonnull PlayerRef p, @Nonnull World w) {
        Near n = near(p);
        if (n == null || n.zone() != PortalHearing.SONG || n.song() || !known(PORTAL_WALTZ) || others(p)) return false;
        if (n.quiet() == 0 || System.currentTimeMillis() < n.quiet() + STOP_MS) return false;
        NEAR.put(p.getUuid(), new Near(p, w, n.zone(), n.goal(), 100, true, 0, 0));
        hear(p, w);
        return true;
    }

    /** Whether this player hears the portal's song. */
    public static boolean hearsPortal(@Nonnull PlayerRef p) {
        Near n = near(p);
        return n != null && n.song() && !others(p);
    }

    /** Whether the portal's clock keeps quiet for this player: it's in the song they hear, or that song is still fading out. */
    public static boolean hidesClock(@Nonnull PlayerRef p) {
        Near n = near(p);
        return n != null && (n.song() && !others(p) || n.fading());
    }

    @javax.annotation.Nullable
    private static Near near(PlayerRef p) {
        Near n = NEAR.get(p.getUuid());
        return n == null || n.player() != p ? null : n;
    }

    /** Something that goes before the portal's song: a film, a song an admin tries out, or no music at all. */
    private static boolean others(PlayerRef p) {
        return FILM.containsKey(p.getUuid()) || listening(p) != null || muted(p);
    }

    /** What is left of the volume after this step. */
    static int faded(int percent, int goal) {
        return percent > goal ? Math.max(goal, percent - FADE_STEP) : Math.min(goal, percent + FADE_STEP);
    }

    private static void fade() {
        try {
            for (Near n : NEAR.values()) {
                UUID id = n.player().getUuid();
                if (Universe.get().getPlayer(id) != n.player()) {
                    NEAR.remove(id, n);
                    continue;
                }
                int next = n.song() ? 100 : faded(n.percent(), n.goal());
                if (next == n.percent()) {
                    if (n.zone() == PortalHearing.AWAY && next == 100 && !n.fading()) NEAR.remove(id, n);
                    continue;
                }
                if (!NEAR.replace(id, n, new Near(n.player(), n.world(), n.zone(), n.goal(), next, n.song(), n.quiet(), n.hush()))) continue;   // they just came or went: next time
                n.world().execute(() -> loudness(n.player()));
            }
        } catch (RuntimeException | LinkageError e) {
            warn(e);
        }
    }

    /** What belongs to the portal for this player now, or null: the song, a short fade after it, and silence near the top of the stairs until it starts. */
    @javax.annotation.Nullable
    private static String portal(PlayerRef p) {
        Near n = near(p);
        if (n == null || !known(PORTAL_WALTZ)) return null;
        if (n.song()) return PORTAL_WALTZ;
        return n.fading() ? PORTAL_HUSH : n.quiet() > 0 ? SILENCE : null;
    }

    /** World thread. From now on this player hears only this container (made for films); null = what belongs to where they stand. */
    public static void film(@Nonnull PlayerRef p, @Nonnull World w, @javax.annotation.Nullable String container) {
        if (container == null) {
            if (FILM.remove(p.getUuid()) == null) return;
        } else {
            FILM.put(p.getUuid(), Math.max(0, MusicContainer.getAssetMap().getIndex(container)));
        }
        hear(p, w);
    }

    private static void tick() {
        try {
            HEARS.keySet().removeIf(id -> Universe.get().getPlayer(id) == null);
            PLAYS.keySet().removeIf(id -> Universe.get().getPlayer(id) == null);
            FILM.keySet().removeIf(id -> Universe.get().getPlayer(id) == null);
            LEVELS.keySet().removeIf(id -> Universe.get().getPlayer(id) == null);
            TURNS.keySet().removeIf(id -> Universe.get().getPlayer(id) == null);
            LISTEN.keySet().removeIf(id -> Universe.get().getPlayer(id) == null);
            for (World w : Universe.get().getWorlds().values()) {
                if (w.getPlayerCount() == 0) continue;
                w.execute(() -> {
                    for (PlayerRef p : new ArrayList<>(w.getPlayerRefs())) {
                        try {
                            hear(p, w);
                        } catch (RuntimeException | LinkageError e) {
                            warn(e);
                        }
                    }
                });
            }
        } catch (RuntimeException | LinkageError e) {
            warn(e);
        }
    }

    private static void warn(Throwable e) {
        if (warned) return;
        warned = true;
        LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Island music failed (further errors hidden)");
    }

    /** World thread. */
    static void hear(@Nonnull PlayerRef p, @Nonnull World w) {
        String before = PLAYS.get(p.getUuid());
        play(p, w);
        if (java.util.Objects.equals(before, PLAYS.get(p.getUuid()))) return;
        Ref<EntityStore> ref = p.getReference();
        if (ref != null && ref.isValid()) MusicPage.changed(p, ref, ref.getStore());   // Pull #60: the gear in an open menu
    }

    private static void play(PlayerRef p, World w) {
        loudness(p);
        Integer now = HEARS.get(p.getUuid());
        Integer film = FILM.get(p.getUuid());
        OurSongs.Tune listen = film != null ? null : listening(p);
        int want;
        boolean others = film != null || listen != null || muted(p);
        String portal = others ? null : portal(p);
        // the portal's song was pushed aside: it starts again on a tick of the clock
        if (others) NEAR.computeIfPresent(p.getUuid(), (id, n) -> n.song() ? new Near(n.player(), n.world(), n.zone(), n.goal(), n.percent(), false, System.currentTimeMillis(), 0) : n);
        if (portal != null) {
            Mine t = TURNS.get(p.getUuid());
            if (t != null) t.turns().interrupted();
            PLAYS.remove(p.getUuid());
            want = index(portal);
        } else if (film != null || listen != null || muted(p)) {
            Mine t = TURNS.get(p.getUuid());
            if (t != null) t.turns().interrupted();
            PLAYS.remove(p.getUuid());
            want = film != null ? film : listen != null ? index(listen.id()) : index(QUIET);
        } else {
            Turns.Track t = turn(p, w);
            want = index(t == null ? QUIET : t.id());
            if (t == null) PLAYS.remove(p.getUuid());
            else PLAYS.put(p.getUuid(), t.id());
        }
        if (now == null && want == 0 || now != null && now == want) return;
        Ref<EntityStore> ref = p.getReference();
        if (ref == null || !ref.isValid()) return;
        Store<EntityStore> store = ref.getStore();
        ForcedMusicTracker t = (ForcedMusicTracker) store.getComponent(ref, ForcedMusicTracker.getComponentType());
        if (t == null) return;
        t.setCurrentContainerIndex(want);   // the game sends it by itself
        if (want == 0) HEARS.remove(p.getUuid());
        else HEARS.put(p.getUuid(), want);
    }

    /** 0 (the game's own music) when it isn't there. */
    private static int index(String container) {
        return Math.max(0, MusicContainer.getAssetMap().getIndex(container));
    }

    private static Turns.Track turn(PlayerRef p, World w) {
        IslandPlot plot = IslandService.isSkyWorld(w) ? Chat.islandUnder(p) : null;
        return turns(p).now(plot == null ? elsewhere(choice(p)) : pool(playlist(plot), songs(plot, MusicChoice.Side.ISLES)), plot == null ? null : first(plot), plot == null ? "" : plot.id(), System.currentTimeMillis());
    }

    /** The first song of this island, or null. */
    private static Turns.Track first(IslandPlot plot) {
        String season = Spots.isOn(Spots.Kind.LOBBY, plot) ? com.skyislands.season.Seasons.song() : "";   // Pull #62: a season starts the lobby's music
        String song = !season.isEmpty() && known(season) && side(season) != null ? season : songOf(plot);
        return !song.isEmpty() && known(song) && side(song) != null ? track(song) : null;
    }

    /** Pull #57 (Sam): on an island the owner's playlist counts, everywhere else what the player picked. {@code isles}: which of our songs may come there. */
    /** Draft 16: what takes turns away from islands: on, and allowed elsewhere. An island's own music never asks this. */
    private static List<Turns.Track> elsewhere(MusicChoice c) {
        List<Turns.Track> out = new ArrayList<>();
        for (MusicChoice.Side side : MusicChoice.Side.values()) for (String song : songs(side)) if (c.turnElsewhere(side, song)) out.add(track(song));
        return out;
    }

    /** World thread: one song may take turns away from islands, or not. */
    static void elsewhere(@Nonnull PlayerRef p, @Nonnull World w, @Nonnull String song, boolean yes) {
        if (side(song) == null) return;
        choice(p).elsewhere(song, yes);
        SocialStore.savePlayers();
        hear(p, w);
    }

    /** World thread: the two keys over a column of the music menu. */
    static void all(@Nonnull PlayerRef p, @Nonnull World w, @Nonnull MusicChoice.Side side, boolean elsewhere, boolean yes) {
        if (elsewhere) choice(p).elsewhere(songs(side), yes);
        else {
            choice(p).all(side, yes, songs(side));
            if (!yes) for (String song : songs(side)) unask(p, song);
        }
        SocialStore.savePlayers();
        hear(p, w);
    }

    private static List<Turns.Track> pool(MusicChoice c, List<String> isles) {
        List<Turns.Track> out = new ArrayList<>();
        for (String song : isles) if (c.on(MusicChoice.Side.ISLES, song)) out.add(track(song));
        if (c.on(MusicChoice.Side.HYTALE)) for (Songs.Song s : list()) if (c.on(MusicChoice.Side.HYTALE, s.id())) out.add(track(s.id()));
        return out;
    }

    /** The playlist of an island. Never touched: all our songs; in the lobby and on the market the ones an admin put there, when there are any. */
    @Nonnull
    static MusicChoice playlist(@Nonnull IslandPlot plot) {
        SocialStore.IslandData d = SocialStore.islandIfKnown(plot.id());
        if (d != null && d.playlist != null) return d.playlist;
        MusicChoice c = new MusicChoice();
        OurSongs.Place where = Spots.isOn(Spots.Kind.MARKET, plot) ? OurSongs.Place.MARKET : Spots.isOn(Spots.Kind.LOBBY, plot) ? OurSongs.Place.LOBBY : OurSongs.Place.EVERYWHERE;
        List<OurSongs.Tune> its = OurSongs.on(where).isEmpty() ? OurSongs.on(OurSongs.Place.EVERYWHERE) : OurSongs.on(where);
        for (OurSongs.Tune t : OurSongs.all()) if (!its.contains(t)) c.off.add(t.id());
        return c;
    }

    /** The songs an owner can pick from: ours that are only for the lobby or the market stay there. */
    @Nonnull
    static List<String> songs(@Nonnull IslandPlot plot, @Nonnull MusicChoice.Side side) {
        if (side == MusicChoice.Side.HYTALE || Spots.isOn(Spots.Kind.MARKET, plot) || Spots.isOn(Spots.Kind.LOBBY, plot)) return songs(side);
        return OurSongs.on(OurSongs.Place.EVERYWHERE).stream().map(OurSongs.Tune::id).filter(IslandMusic::known).toList();
    }

    /** World thread: one song of an island's playlist, or a whole side of it when {@code song} is null. A first song that goes off isn't the first any more. */
    static void playlist(@Nonnull IslandPlot plot, @Nonnull MusicChoice.Side side, @javax.annotation.Nullable String song, boolean on) {
        SocialStore.IslandData d = SocialStore.island(plot.id());
        MusicChoice c = playlist(plot);
        if (song == null) c.set(side, on, songs(plot, side));
        else c.set(side, song, on, songs(plot, side));
        d.playlist = c;
        MusicChoice.Side first = d.song == null || d.song.isEmpty() ? null : side(d.song);
        if (first != null && !c.on(first, d.song)) d.song = "";
        SocialStore.saveIslands();
    }

    private static Turns.Track track(String song) {
        OurSongs.Tune own = OurSongs.byId(song);
        return new Turns.Track(song, own != null ? own.seconds() : SECONDS.getOrDefault(song, GUESS));
    }

    /** Which list a song is in, or null when it's in none (taken out by an admin, or gone). */
    @javax.annotation.Nullable
    static MusicChoice.Side side(@Nonnull String song) {
        OurSongs.Tune own = OurSongs.byId(song);
        if (own != null) return OurSongs.isOn(own) ? MusicChoice.Side.ISLES : null;
        return Songs.byId(song) != null ? MusicChoice.Side.HYTALE : null;
    }

    /** The songs of one list, by their containers' names. */
    @Nonnull
    static List<String> songs(@Nonnull MusicChoice.Side side) {
        return side == MusicChoice.Side.HYTALE ? list().stream().map(Songs.Song::id).toList() : OurSongs.all().stream().filter(t -> OurSongs.isOn(t) && known(t.id())).map(OurSongs.Tune::id).toList();
    }

    /** The name of a song of either list, or null. */
    @javax.annotation.Nullable
    static String nameOf(@Nonnull String song) {
        OurSongs.Tune own = OurSongs.byId(song);
        Songs.Song s = own == null ? Songs.byId(song) : null;
        return own != null ? own.name() : s != null ? s.name() : null;
    }

    /** What this player wants to hear. */
    @Nonnull
    static MusicChoice choice(@Nonnull PlayerRef p) {
        SocialStore.PlayerData d = SocialStore.player(p.getUuid().toString());
        if (d.music == null) d.music = new MusicChoice();
        return d.music;
    }

    /** The switches in My settings: whether this player hears these songs away from islands. */
    public static boolean on(@Nonnull PlayerRef p, @Nonnull MusicChoice.Side side) {
        return choice(p).on(side);
    }

    /** World thread. */
    public static void side(@Nonnull PlayerRef p, @Nonnull World w, @Nonnull MusicChoice.Side side, boolean on) {
        choice(p).set(side, on, songs(side));
        if (!on) for (String song : songs(side)) unask(p, song);
        SocialStore.savePlayers();
        hear(p, w);
    }

    /** World thread. Pull #59: Play now, for this player only. False while their music is muted. */
    static boolean playNow(@Nonnull PlayerRef p, @Nonnull World w, @Nonnull String song) {
        if (side(song) == null || muted(p)) return false;
        LISTEN.remove(p.getUuid());
        turns(p).ask(track(song), System.currentTimeMillis());
        hear(p, w);
        return true;
    }

    private static void unask(PlayerRef p, String song) {
        Mine m = TURNS.get(p.getUuid());
        if (m != null) m.turns().unask(song);
    }

    private static Turns turns(PlayerRef p) {
        return TURNS.compute(p.getUuid(), (id, old) -> old != null && old.player() == p ? old : new Mine(p, new Turns())).turns();
    }

    /** World thread: one song on or off for this player. */
    static void song(@Nonnull PlayerRef p, @Nonnull World w, @Nonnull String song, boolean on) {
        MusicChoice.Side side = side(song);
        if (side == null) return;
        choice(p).set(side, song, on, songs(side));
        if (!on) unask(p, song);
        SocialStore.savePlayers();
        hear(p, w);
    }

    /** The song this player hears right now, or null in the pause. */
    @javax.annotation.Nullable
    static String heard(@Nonnull PlayerRef p) {
        String song = PLAYS.get(p.getUuid());
        return song == null || nameOf(song) == null ? null : song;
    }

    /** The song this admin is trying out, or null. */
    @javax.annotation.Nullable
    static OurSongs.Tune listening(@Nonnull PlayerRef p) {
        Listen l = LISTEN.get(p.getUuid());
        if (l == null) return null;
        if (System.currentTimeMillis() < l.until()) return l.tune();
        LISTEN.remove(p.getUuid());
        return null;
    }

    /** World thread: plays one of our songs once, for this player only; null = stop. */
    static void listen(@Nonnull PlayerRef p, @Nonnull World w, @javax.annotation.Nullable OurSongs.Tune t) {
        if (t == null) LISTEN.remove(p.getUuid());
        else LISTEN.put(p.getUuid(), new Listen(t, System.currentTimeMillis() + t.seconds() * 1000L));
        hear(p, w);
    }

    /** Tells this player's game how loud our songs are, when it doesn't know yet. The song goes on; only its volume changes. */
    private static void loudness(PlayerRef p) {
        Near near = FILM.containsKey(p.getUuid()) ? null : NEAR.get(p.getUuid());
        int want = level(p) * (near == null ? 100 : near.percent()) / 100;
        Sent now = LEVELS.get(p.getUuid());
        if (want == (now == null || now.player() != p ? Loudness.NORMAL : now.percent())) return;
        UpdateAudioCategories packet = volume(want);
        if (packet == null) return;
        p.getPacketHandler().writeNoCache(packet);
        LEVELS.put(p.getUuid(), new Sent(p, want));
    }

    /** What a player's game needs to know to play our songs this loud, or null when our category isn't there. */
    private static UpdateAudioCategories volume(int percent) {
        AudioCategory ours = AudioCategory.getAssetMap().getAsset(CATEGORY);
        if (ours == null) return null;
        com.hypixel.hytale.protocol.AudioCategory c = new com.hypixel.hytale.protocol.AudioCategory(ours.toPacket());   // a copy: the server keeps its own for everybody
        c.volume = Loudness.volume(c.volume, percent);
        return new UpdateAudioCategories(UpdateType.AddOrUpdate, Map.of(AudioCategory.getAssetMap().getIndex(CATEGORY), c));
    }

    /** /iadmin ambienttest: makes this message for every step, as it would be sent. */
    @Nonnull
    public static String rehearse() {
        StringBuilder s = new StringBuilder("Music volume, " + list().size() + " songs:");
        for (int p : new int[]{0, 50, 100, 150, 200}) {
            UpdateAudioCategories packet = volume(p);
            if (packet == null) return "Music volume: the category " + CATEGORY + " is missing";
            s.append(String.format(java.util.Locale.ROOT, " %d%% = %.2f", p, packet.categories.values().iterator().next().volume));
        }
        s.append(". Our own songs:");
        for (OurSongs.Tune t : OurSongs.all()) s.append(' ').append(t.name()).append(known(t.id()) ? OurSongs.isOn(t) ? " (on)" : " (off)" : " (MISSING)").append(',');
        return s.toString();
    }

    /** In percent. */
    public static int level(@Nonnull PlayerRef p) {
        return Loudness.of(SocialStore.player(p.getUuid().toString()).musicLevel);
    }

    public static boolean muted(@Nonnull PlayerRef p) {
        return SocialStore.player(p.getUuid().toString()).musicOff;
    }

    /** World thread, while the slider moves: this loud, for this player only. {@code save}: the mouse was let go. */
    public static void loud(@Nonnull PlayerRef p, int percent, boolean save) {
        SocialStore.player(p.getUuid().toString()).musicLevel = Loudness.of(percent);
        if (save) SocialStore.savePlayers();
        loudness(p);
    }

    /** World thread: mutes all music for this player, or brings them back. */
    public static void mute(@Nonnull PlayerRef p, @Nonnull World w, boolean off) {
        SocialStore.player(p.getUuid().toString()).musicOff = off;
        SocialStore.savePlayers();
        hear(p, w);
    }

    /** The song this island plays, or "". */
    @Nonnull
    static String songOf(@Nonnull IslandPlot plot) {
        SocialStore.IslandData d = SocialStore.islandIfKnown(plot.id());
        return d == null || d.song == null ? "" : d.song;
    }

    /** World thread: this song comes first on the island from now on, and is in its playlist; "" = none does. */
    static void play(@Nonnull IslandPlot plot, @Nonnull String song) {
        MusicChoice.Side side = side(song);
        if (side != null) playlist(plot, side, song, true);
        SocialStore.island(plot.id()).song = song;
        SocialStore.saveIslands();
        // the song starts now for everybody who stands there, also when it was the last one they heard
        if (!song.isEmpty()) for (Mine m : TURNS.values()) {
            IslandPlot there = Chat.islandUnder(m.player());
            if (there != null && there.id().equals(plot.id()) && !song.equals(heard(m.player()))) m.turns().again();
        }
    }

    /** Whether the game has this container. */
    public static boolean known(@Nonnull String container) {
        return MusicContainer.getAssetMap().getIndex(container) > 0;
    }

    /** The songs this server really has. */
    @Nonnull
    static List<Songs.Song> list() {
        return Songs.all().stream().filter(s -> MusicContainer.getAssetMap().getIndex(s.id()) > 0).toList();
    }
}
