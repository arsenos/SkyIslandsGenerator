package com.skyislands.music;

import com.hypixel.hytale.builtin.audio.components.ForcedMusicTracker;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.musiccontainer.config.MusicContainer;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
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
        if (ticker != null) return;
        ticker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Music");
            t.setDaemon(true);
            return t;
        });
        ticker.scheduleWithFixedDelay(IslandMusic::tick, 5, 1, TimeUnit.SECONDS);
    }

    public static synchronized void stop() {
        if (ticker != null) ticker.shutdownNow();
        ticker = null;
        HEARS.clear();
        FILM.clear();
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
        Integer now = HEARS.get(p.getUuid());
        int want = 0;
        Integer film = FILM.get(p.getUuid());
        if (film != null) {
            want = film;
        } else if (IslandService.isSkyWorld(w) && !SocialStore.player(p.getUuid().toString()).musicOff) {
            IslandPlot plot = Chat.islandUnder(p);
            Songs.Song s = plot == null ? null : Songs.byId(songOf(plot));
            if (s != null) want = Math.max(0, MusicContainer.getAssetMap().getIndex(s.id()));   // a song that isn't there any more: silence of ours, the game's music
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
