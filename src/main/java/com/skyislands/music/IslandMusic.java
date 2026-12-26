package com.skyislands.music;

import com.hypixel.hytale.builtin.audio.components.ForcedMusicTracker;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.UpdateType;
import com.hypixel.hytale.protocol.packets.assets.UpdateAudioCategories;
import com.hypixel.hytale.server.core.asset.type.audiocategory.config.AudioCategory;
import com.hypixel.hytale.server.core.asset.type.musiccontainer.config.MusicContainer;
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
 * Pull #39: an island's own song. Everybody on that island hears it, and the game's usual music comes back when they leave. The owner
 * picks it in {@link MusicPage}, an admin does it for the lobby. Who doesn't want to hear any switches it off for themselves.
 */
public final class IslandMusic {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    /** What we made each player hear. Nobody here: hands off, so a song staff forces with the game's own command stays. */
    private static final Map<UUID, Integer> HEARS = new ConcurrentHashMap<>();
    /** Pull #40: the sound of the trailer goes before everything, also for who switched the islands' songs off. */
    private static final Map<UUID, Integer> FILM = new ConcurrentHashMap<>();
    /** Pull #42: the sound category of all our songs. Each player gets it with a volume of their own. */
    static final String CATEGORY = "AudioCat_SkyIslands_Songs";
    /** The volume each player's game has now. Nobody here: 100. */
    private static final Map<UUID, Sent> LEVELS = new ConcurrentHashMap<>();

    /** Pull #43: our own songs take turns, for each player apart. */
    private static final Map<UUID, Turns> TURNS = new ConcurrentHashMap<>();
    /** Pull #43: the song an admin is listening to, for them alone. */
    private static final Map<UUID, Listen> LISTEN = new ConcurrentHashMap<>();

    private record Listen(OurSongs.Tune tune, long until) {
    }

    private record Sent(PlayerRef player, int percent) {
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
    }

    public static synchronized void stop() {
        if (ticker != null) ticker.shutdownNow();
        ticker = null;
        HEARS.clear();
        FILM.clear();
        LEVELS.clear();
        TURNS.clear();
        LISTEN.clear();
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
        loudness(p);
        Integer now = HEARS.get(p.getUuid());
        int want = 0;
        Integer film = FILM.get(p.getUuid());
        OurSongs.Tune own = null, listen = listening(p);
        if (film != null) {
            want = film;
        } else if (listen != null) {
            want = container(listen);
        } else if (IslandService.isSkyWorld(w) && !SocialStore.player(p.getUuid().toString()).musicOff) {
            IslandPlot plot = Chat.islandUnder(p);
            Songs.Song s = plot == null ? null : Songs.byId(songOf(plot));
            if (s != null) want = Math.max(0, MusicContainer.getAssetMap().getIndex(s.id()));   // a song that isn't there any more: silence of ours, the game's music
            else {
                own = ourTurn(p, plot);
                if (own != null) want = container(own);
            }
            if (s != null) interrupted(p);
        } else {
            interrupted(p);
        }
        if (film != null || listen != null) interrupted(p);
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

    private static int container(OurSongs.Tune t) {
        return Math.max(0, MusicContainer.getAssetMap().getIndex(t.id()));
    }

    private static void interrupted(PlayerRef p) {
        Turns t = TURNS.get(p.getUuid());
        if (t != null) t.interrupted();
    }

    /** Pull #43: our own song this player hears now where no island song plays: the place's songs, or else the ones that play everywhere. */
    private static OurSongs.Tune ourTurn(PlayerRef p, IslandPlot plot) {
        OurSongs.Place where = plot == null ? OurSongs.Place.EVERYWHERE : Spots.isOn(Spots.Kind.MARKET, plot) ? OurSongs.Place.MARKET : Spots.isOn(Spots.Kind.LOBBY, plot) ? OurSongs.Place.LOBBY : OurSongs.Place.EVERYWHERE;
        List<OurSongs.Tune> songs = OurSongs.on(where);
        if (songs.isEmpty() && where != OurSongs.Place.EVERYWHERE) songs = OurSongs.on(where = OurSongs.Place.EVERYWHERE);
        return TURNS.computeIfAbsent(p.getUuid(), id -> new Turns()).now(where, songs, OurSongs.pauseMillis(where), System.currentTimeMillis());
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
        else LISTEN.put(p.getUuid(), new Listen(t, System.currentTimeMillis() + t.seconds() * 1000L + Turns.TAIL));
        hear(p, w);
    }

    /** Tells this player's game how loud our songs are, when it doesn't know yet. The song goes on; only its volume changes. */
    private static void loudness(PlayerRef p) {
        int want = level(p);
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
        for (int p = Loudness.LOWEST; p <= Loudness.HIGHEST; p += Loudness.STEP) {
            UpdateAudioCategories packet = volume(p);
            if (packet == null) return "Music volume: the category " + CATEGORY + " is missing";
            com.hypixel.hytale.protocol.AudioCategory c = packet.categories.values().iterator().next();
            s.append(String.format(java.util.Locale.ROOT, " %d%% = %.2f", p, c.volume));
            if (p == Loudness.HIGHEST) s.append(", number ").append(packet.categories.keySet().iterator().next()).append(" below ").append(c.parentAudioCategoryIndex).append(", ").append(packet.computeSize()).append(" bytes");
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

    /** World thread: one step louder or quieter, for this player only. */
    public static void step(@Nonnull PlayerRef p, @Nonnull World w, boolean louder) {
        SocialStore.player(p.getUuid().toString()).musicLevel = Loudness.next(level(p), louder);
        SocialStore.savePlayers();
        hear(p, w);
    }

    /** World thread: mutes the songs for this player, or brings them back. */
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

    static void play(@Nonnull IslandPlot plot, @Nonnull String song) {
        SocialStore.island(plot.id()).song = song;
        SocialStore.saveIslands();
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
