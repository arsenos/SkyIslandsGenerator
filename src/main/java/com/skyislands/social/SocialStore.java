package com.skyislands.social;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import com.hypixel.hytale.logger.HytaleLogger;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Batch 11: one small store for everything players and islands carry between sessions that isn't
 * part of the island registry: language, stats, achievements, titles, login streak, checklist,
 * last "what's new" seen (player-data.json); island names, visitor landing spots and visitor logs
 * (island-social.json). Both live in the plugin data folder and are written on a background thread.
 */
public final class SocialStore {

    static final HytaleLogger LOG = HytaleLogger.getLogger();
    static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    public static final String PREFIX = "[Sky Islands] ";

    /** Everything kept per player. Field names are the JSON keys. */
    public static final class PlayerData {
        public String name = "";
        /** "en" or "fr"; empty = not asked yet. */
        public String lang = "";
        public long firstSeen;
        public long lastSeen;
        public long playedMillis;
        /** Draft 18: minutes they really played (progress/ActiveTime), for the free Founder places. */
        public int activeMinutes;
        public int blocksPlaced;
        public int blocksBroken;
        public int islandsVisited;
        public int bossesBeaten;
        public int votesReceived;
        public int visitsReceived;
        public int marketSales;
        /** Pull #61: which of the three wild ghosts they met (ghosts/WildGhosts). */
        public Set<String> ghostsMet = new LinkedHashSet<>();
        public Set<String> visitedIslands = new LinkedHashSet<>();
        public Set<String> achievements = new LinkedHashSet<>();
        /** Up to 2 achievement ids whose titles are shown. */
        public List<String> shownTitles = new ArrayList<>();
        public Set<String> checklist = new LinkedHashSet<>();
        public boolean checklistDone;
        /** Day number (server-local days since epoch) of the last daily reward, and the streak length. */
        public long lastRewardDay = -1;
        public int streak;
        public String lastWhatsNew = "";
        /** Visits and votes to this player's islands since they last logged in (the "while you were away" line). */
        public int awayVisits;
        public int awayVotes;
        /** Pull #33: friends, and who asked to become one (uuids). social/Friends keeps both sides in step. */
        public Set<String> friends = new LinkedHashSet<>();
        public Set<String> friendAsks = new LinkedHashSet<>();
        /** Pull #39: Mute. No music at all for this player. */
        public boolean musicOff;
        /** Pull #42: how loud these songs are for them, in percent (music/Loudness). null = never changed. */
        public Integer musicLevel;
        /** Pull #49: which songs they hear. null = never changed: ours on, Hytale's off. */
        public com.skyislands.music.MusicChoice music;
        /** Pull #51: "Auto-hide chat" turned off: the chat never goes see-through. On for everyone until they turn it off (chatFades of Pull #49 counts no more). */
        public boolean chatFull;
        /** Pull #51: the chat as they set it up: which of the five widths and heights (0 to 4), the size of its letters (0 to 2) and how dark it is behind them, in percent. null = as it comes. */
        public Integer chatWide, chatHigh, chatText, chatDark;
        /** Pull #51: the tabs they turned off (names of ChatTab; FR and EN are in chat-channels.json). */
        public Set<String> chatsOff = new LinkedHashSet<>();
        /** Pull #51: no sound for a new private message. */
        public boolean psstQuiet;
        /** Pull #51: they opened Chat settings before, so the gear needs no hint anymore. */
        public boolean chatGearKnown;
        /** Pull #45: this player turned the key hints at the bottom right off. */
        public boolean promptsOff;
        /** Pull #62: the highest of the ten ranks they ever had (progress/SkyRanks); null = never counted. And the market and the survival world, once each. */
        public Integer rank;
        public Set<String> rankPlaces = new LinkedHashSet<>();
        /** Pull #62: the day a missed day was last forgiven (social/DailyReward). */
        public long forgivenOn;
    }

    /** Everything kept per island (by plot id). */
    public static final class IslandData {
        public String name = "";
        /** Visitor landing spot {x, y, z}, or null for the island spawn. */
        public double[] landing;
        /** Newest first: "epochMillis|uuid|name". At most {@link Visits#LOG_SIZE}. */
        public List<String> visitors = new ArrayList<>();
        /** Pull #39: the song of this island (music/Songs), or "". Pull #57: visitors hear it first, once. */
        public String song = "";
        /** Pull #57: the songs that follow it, picked by the owner. Null = never touched. */
        public com.skyislands.music.MusicChoice playlist;
    }

    private static Path playersFile;
    private static Path islandsFile;
    private static final Map<String, PlayerData> PLAYERS = new ConcurrentHashMap<>();
    private static final Map<String, IslandData> ISLANDS = new ConcurrentHashMap<>();
    private static ExecutorService writer;
    private static volatile boolean dirtyPlayers, dirtyIslands;

    private SocialStore() {
    }

    public static synchronized void load(@Nonnull Path dataDir) {
        playersFile = dataDir.resolve("player-data.json");
        islandsFile = dataDir.resolve("island-social.json");
        PLAYERS.clear();
        ISLANDS.clear();
        Map<String, PlayerData> p = read(playersFile, new TypeToken<LinkedHashMap<String, PlayerData>>() {}.getType());
        if (p != null) p.forEach((k, v) -> { if (v != null) PLAYERS.put(k, fix(v)); });
        Map<String, IslandData> i = read(islandsFile, new TypeToken<LinkedHashMap<String, IslandData>>() {}.getType());
        if (i != null) i.forEach((k, v) -> { if (v != null) ISLANDS.put(k, fix(v)); });
        if (writer == null || writer.isShutdown()) {
            writer = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "SkyIslands-SocialSave");
                t.setDaemon(true);
                return t;
            });
        }
        LOG.at(Level.INFO).log("[SkyIslands] Player data: " + PLAYERS.size() + " players, " + ISLANDS.size() + " islands with names/visitors.");
    }

    private static PlayerData fix(PlayerData d) {
        if (d.visitedIslands == null) d.visitedIslands = new LinkedHashSet<>();
        if (d.achievements == null) d.achievements = new LinkedHashSet<>();
        if (d.shownTitles == null) d.shownTitles = new ArrayList<>();
        if (d.checklist == null) d.checklist = new LinkedHashSet<>();
        if (d.rankPlaces == null) d.rankPlaces = new LinkedHashSet<>();
        if (d.name == null) d.name = "";
        if (d.lang == null) d.lang = "";
        if (d.lastWhatsNew == null) d.lastWhatsNew = "";
        return d;
    }

    private static IslandData fix(IslandData d) {
        if (d.visitors == null) d.visitors = new ArrayList<>();
        if (d.name == null) d.name = "";
        return d;
    }

    @Nullable
    private static <T> T read(Path file, Type type) {
        try {
            if (file == null || !Files.exists(file)) return null;
            JsonElement e = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            return GSON.fromJson(e, type);
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read " + file + "; starting it empty (the old file is kept as .broken).");
            try {
                Files.copy(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
            } catch (Exception ignored) {
                // nothing more to do
            }
            return null;
        }
    }

    /** The player's record, created on first use. */
    @Nonnull
    public static PlayerData player(@Nonnull String uuid) {
        return PLAYERS.computeIfAbsent(uuid, k -> new PlayerData());
    }

    @Nullable
    public static PlayerData playerIfKnown(@Nonnull String uuid) {
        return PLAYERS.get(uuid);
    }

    public static Map<String, PlayerData> players() {
        return PLAYERS;
    }

    @Nonnull
    public static IslandData island(@Nonnull String plotId) {
        return ISLANDS.computeIfAbsent(plotId, k -> new IslandData());
    }

    @Nullable
    public static IslandData islandIfKnown(@Nonnull String plotId) {
        return ISLANDS.get(plotId);
    }

    public static void forgetIsland(@Nonnull String plotId) {
        if (ISLANDS.remove(plotId) != null) saveIslands();
    }

    public static void savePlayers() {
        dirtyPlayers = true;
        schedule();
    }

    public static void saveIslands() {
        dirtyIslands = true;
        schedule();
    }

    private static synchronized void schedule() {
        ExecutorService w = writer;
        if (w == null || w.isShutdown()) return;
        w.execute(SocialStore::flush);
    }

    private static void flush() {
        try {
            if (dirtyPlayers && playersFile != null) {
                dirtyPlayers = false;
                write(playersFile, GSON.toJson(new LinkedHashMap<>(PLAYERS)));
            }
            if (dirtyIslands && islandsFile != null) {
                dirtyIslands = false;
                write(islandsFile, GSON.toJson(new LinkedHashMap<>(ISLANDS)));
            }
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save player data");
        }
    }

    private static void write(Path file, String text) throws Exception {
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, text, StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    /** Plugin shutdown: write what's pending and stop the writer. */
    public static synchronized void stop() {
        ExecutorService w = writer;
        writer = null;
        if (w == null) return;
        dirtyPlayers = true;
        dirtyIslands = true;
        w.execute(SocialStore::flush);
        w.shutdown();
        try {
            w.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Days since the epoch in the server's time zone (Sam's PC: Toronto), for once-a-day things. */
    public static long today() {
        return java.time.LocalDate.now().toEpochDay();
    }
}
