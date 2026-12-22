package com.skyislands.lobby;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.portals.PortalFrames;
import com.skyislands.util.FloatingText;
import com.skyislands.vote.VoteService;
import com.skyislands.worldgen.ShaperCache;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Batch 12: the Starter Lobby's landing circle and its boards.
 *
 * <ul>
 *   <li>Landing circle: a flat stone disc with a marble ring where players land (the lobby spawn), built once
 *       per sky world, for Sam to build on by hand ({@code /islandadmin landing} builds it again).</li>
 *   <li>Boards: welcome, rules, tutorial (quick start) and commands, in that order left to right on the north
 *       side of the landing circle, facing it; plus "top", the top voted islands, next to the waypoint board.
 *       Each board is a wooden board with floating text lines ({@link FloatingText}). The text lives in
 *       lobby-boards.json (edit it in game with /islandadmin board, or in the file and /islandadmin board
 *       reload). Where the boards stand is in lobby-boards-placed.json.</li>
 * </ul>
 * The block shape of a board is in {@link BoardShape} only, so a design Sam builds by hand can replace it
 * later without touching the rest. A daemon tick (5 s) does the world work on the world thread, only while a
 * player is near (chunks loaded).
 */
public final class LobbyBoards {

    static final HytaleLogger LOG = HytaleLogger.getLogger();
    static final String PREFIX = "[Sky Islands] ";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Object LOCK = new Object();
    private static final long TICK_S = 5;
    private static final long TOP_REFRESH_MS = 60_000L;
    /** A player this close to the lobby spawn builds the circle and the default boards. */
    private static final double LOBBY_RANGE = 120;
    /** A player this close to a board keeps its text up to date. */
    private static final double BOARD_RANGE = 80;
    static final double LINE_SPACING = 0.3;

    public static final String WELCOME = "welcome", RULES = "rules", TUTORIAL = "tutorial", COMMANDS = "commands", TOP = "top";
    /** Board names, in their order on the lobby (left to right seen from the landing circle), then top. */
    /** Batch 13 (item 22): a French copy of each board (Pull #14: on the west side of the landing circle). */
    public static final String FR = "-fr";
    public static final List<String> NAMES = List.of(WELCOME, RULES, TUTORIAL, COMMANDS, TOP,
            WELCOME + FR, RULES + FR, TUTORIAL + FR, COMMANDS + FR, TOP + FR);

    static String baseOf(String board) {
        return board != null && board.endsWith(FR) ? board.substring(0, board.length() - FR.length()) : board;
    }

    /** One board's text (lobby-boards.json). */
    static final class BoardText {
        String title;
        List<String> lines = new ArrayList<>();

        BoardText() {
        }

        BoardText(String title, String... lines) {
            this.title = title;
            this.lines = new ArrayList<>(List.of(lines));
        }
    }

    /** lobby-boards.json */
    static final class Config {
        int configVersion = 1;
        String help = "Board texts for the Starter Lobby. Each line is wrapped to wrapWidth characters on the board; "
                + "an empty line \"\" leaves a gap. Change text in game with /islandadmin board, or edit here and run "
                + "/islandadmin board reload. The top board's island list is filled in by the mod (topCount islands).";
        int wrapWidth = 40;
        int topCount = 5;
        LinkedHashMap<String, BoardText> boards = new LinkedHashMap<>();
    }

    /** One board standing in a world (lobby-boards-placed.json). */
    static final class Placed {
        int id;
        String board;
        String world;
        /** Centre column x/z and the floor y the board stands on. */
        int x, y, z;
        /** Direction the text faces (toward the reader): one of (0,1), (0,-1), (1,0), (-1,0). */
        int fx, fz;
        /** Board height in blocks as built (grows when the text gets longer). */
        int height;
        /** Placed by the mod (default layout) rather than /islandadmin board spawn. */
        boolean auto;
    }

    /** lobby-boards-placed.json */
    static final class State {
        int nextId = 1;
        List<Placed> placed = new ArrayList<>();
        /** Worlds where the default boards were put up. */
        List<String> autoPlaced = new ArrayList<>();
        /** Worlds where the landing circle was built. */
        List<String> landing = new ArrayList<>();
    }

    private static IslandService service;
    private static Path configFile;
    private static Path stateFile;
    private static Config config = new Config();
    private static State state = new State();
    private static ScheduledExecutorService scheduler;
    private static final Map<Integer, FloatingText> TEXTS = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> BUSY = new ConcurrentHashMap<>();
    private static volatile List<String> topLines = List.of();
    private static volatile long topAt;

    private LobbyBoards() {
    }

    // ------------------------------------------------------------------ lifecycle

    public static void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService islandService) {
        stop();
        service = islandService;
        configFile = plugin.getDataDirectory().resolve("lobby-boards.json");
        stateFile = plugin.getDataDirectory().resolve("lobby-boards-placed.json");
        loadConfig();
        loadState();
        ScheduledExecutorService s = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-LobbyBoards");
            t.setDaemon(true);
            return t;
        });
        scheduler = s;
        s.scheduleWithFixedDelay(LobbyBoards::tickSafe, 20, TICK_S, TimeUnit.SECONDS);
        LOG.at(Level.INFO).log("[SkyIslands] Lobby boards ready (" + state.placed.size() + " placed).");
    }

    public static void stop() {
        ScheduledExecutorService s = scheduler;
        scheduler = null;
        if (s != null) s.shutdownNow();
        Universe u = Universe.get();
        List<Placed> all;
        synchronized (LOCK) {
            all = new ArrayList<>(state.placed);
        }
        for (Placed p : all) {
            FloatingText t = TEXTS.remove(p.id);
            if (t == null || u == null) continue;
            World w = u.getWorld(p.world);
            if (w == null) continue;
            try {
                w.execute(() -> t.despawn(w.getEntityStore().getStore()));
            } catch (RuntimeException ignored) {
                // world shutting down
            }
        }
        TEXTS.clear();
        BUSY.clear();
    }

    // ------------------------------------------------------------------ config

    static Config defaults() {
        Config c = new Config();
        c.boards.put(WELCOME, new BoardText("Welcome to The Floating Isles!",
                "Summon your island. Build your legacy. Live your tale.",
                "",
                "You've been summoned here from another world, and you didn't come empty-handed. You brought your "
                        + "culture, your stories, and a piece of your homeland, now drifting among the isles.",
                "",
                "That land is yours. Build anything you can imagine, and live out your own story.",
                "",
                "New here? Read the tutorial board next to this one."));
        c.boards.put(RULES, new BoardText("Server rules",
                "1. Be kind to everyone.",
                "2. No griefing or stealing.",
                "3. No cheating, hacks or bug abuse.",
                "4. No spam or advertising.",
                "5. Keep it family friendly.",
                "6. Trade honestly.",
                "",
                "See something wrong? Use /report.",
                "Full rules: /rules"));
        c.boards.put(TUTORIAL, new BoardText("Quick start",
                "1. Type /i create to summon your island. Shape it with the sliders.",
                "2. Type /i home anytime to go back to it.",
                "3. Build freely inside your island's border.",
                "4. Use /i trust to let friends build with you.",
                "5. Use /i list to find islands to visit.",
                "6. Take the survival portal for adventure. That world resets every week.",
                "",
                "Getting around: ride whales and hot air balloons between the isles. Catch one with a grappling hook, "
                        + "or pay for a ride at a balloon station.",
                "",
                "The market: rent a stall on the market island by clicking its sign, then sell your items, even while "
                        + "you're offline. Buy from other players' stalls with your coins.",
                "",
                "Lost? Type /checklist for your next step."));
        c.boards.put(COMMANDS, new BoardText("Useful commands",
                "/help: all the help you need, start here",
                "/i opens your island menu (you can also type /island)",
                "",
                "- Your island -",
                "/i create: make your island",
                "/i home: go to your island",
                "/i list: see all the islands",
                "/i name: name your island",
                "/i trust: let friends visit, build or open chests",
                "/i partner: share the gap with a neighbor",
                "/i visitors: see who came by",
                "",
                "- Community -",
                "/i vote and /i top: best islands",
                "/ic: island chat",
                "/stats, /achievements, /title",
                "",
                "- Help -",
                "/unstuck: back to safety",
                "/checklist: your first steps",
                "/report: tell staff about a problem",
                "/rules: full rules"));
        c.boards.put(TOP, new BoardText("Top islands this week",
                "Vote for your favourite with /i vote"));
        // French copies: empty = the English text translated by the mod (fill one in to write your own)
        for (String n : List.of(WELCOME, RULES, TUTORIAL, COMMANDS, TOP)) c.boards.put(n + FR, new BoardText("", new String[0]));
        return c;
    }

    private static void loadConfig() {
        Config d = defaults();
        Config c = null;
        try {
            if (Files.exists(configFile)) c = GSON.fromJson(Files.readString(configFile, StandardCharsets.UTF_8), Config.class);
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read lobby-boards.json; using the default texts "
                    + "(the file is left as it is).");
            synchronized (LOCK) {
                config = d;
            }
            return;
        }
        boolean write = c == null;
        if (c == null) c = d;
        if (c.boards == null) c.boards = new LinkedHashMap<>();
        for (String n : NAMES) {
            BoardText t = c.boards.get(n);
            if (t == null) {
                c.boards.put(n, d.boards.get(n));
                write = true;
            } else {
                if (t.lines == null) t.lines = new ArrayList<>();
                if (t.title == null) t.title = "";
            }
        }
        if (c.wrapWidth < 16) c.wrapWidth = 40;
        if (c.topCount < 1) c.topCount = 5;
        c.help = d.help;
        synchronized (LOCK) {
            config = c;
        }
        if (write) saveConfig();
    }

    static void saveConfig() {
        String json;
        synchronized (LOCK) {
            json = GSON.toJson(config);
        }
        write(configFile, json, "lobby-boards.json");
    }

    private static void loadState() {
        State s = null;
        try {
            if (Files.exists(stateFile)) s = GSON.fromJson(Files.readString(stateFile, StandardCharsets.UTF_8), State.class);
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read lobby-boards-placed.json; starting fresh.");
        }
        if (s == null) s = new State();
        if (s.placed == null) s.placed = new ArrayList<>();
        if (s.autoPlaced == null) s.autoPlaced = new ArrayList<>();
        if (s.landing == null) s.landing = new ArrayList<>();
        s.placed.removeIf(p -> p == null || p.board == null || p.world == null);
        for (Placed p : s.placed) s.nextId = Math.max(s.nextId, p.id + 1);
        synchronized (LOCK) {
            state = s;
        }
    }

    static void saveState() {
        String json;
        synchronized (LOCK) {
            json = GSON.toJson(state);
        }
        write(stateFile, json, "lobby-boards-placed.json");
    }

    private static void write(Path file, String json, String label) {
        if (file == null) return;
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, json, StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save " + label);
        }
    }

    /** Re-reads lobby-boards.json (after editing it by hand). */
    static void reload() {
        loadConfig();
        topAt = 0;
    }

    /** "welcome", "rules", ... for what the admin typed (also "tut", "cmd", "leaderboard"), or null. */
    @Nullable
    static String boardName(String typed) {
        if (typed == null) return null;
        String t = typed.strip().toLowerCase(Locale.ROOT);
        if (NAMES.contains(t)) return t;
        if (t.endsWith(FR) || t.endsWith("-french")) {
            String b = boardName(t.substring(0, t.lastIndexOf('-')));
            return b == null || b.endsWith(FR) ? null : b + FR;
        }
        return switch (t) {
            case "tut", "quickstart", "quick", "start", "tuto" -> TUTORIAL;
            case "cmd", "cmds", "command" -> COMMANDS;
            case "rule" -> RULES;
            case "leaderboard", "topislands", "islands", "best" -> TOP;
            case "hello", "intro" -> WELCOME;
            default -> null;
        };
    }

    /** Copy of a board's text, or null for an unknown name. */
    @Nullable
    static BoardText text(String board) {
        synchronized (LOCK) {
            BoardText t = config.boards.get(board);
            if (t == null) return null;
            BoardText c = new BoardText();
            c.title = t.title;
            c.lines = new ArrayList<>(t.lines);
            return c;
        }
    }

    /** Changes a board's text under the lock and saves; the boards pick it up on the next tick. */
    static void editText(String board, java.util.function.Consumer<BoardText> edit) {
        synchronized (LOCK) {
            BoardText t = config.boards.get(board);
            if (t == null) return;
            edit.accept(t);
        }
        saveConfig();
        if (TOP.equals(baseOf(board))) topAt = 0;
    }

    static void resetText(String board) {
        BoardText d = defaults().boards.get(board);
        if (d == null) return;
        synchronized (LOCK) {
            config.boards.put(board, d);
        }
        saveConfig();
        topAt = 0;
    }

    /** The lines shown on a board (title, then the wrapped text; the top board gets its island list). */
    static List<String> displayLines(String board) {
        String base = baseOf(board);
        boolean french = !base.equals(board);
        BoardText t, en;
        int width, topCount;
        synchronized (LOCK) {
            t = config.boards.get(board);
            en = config.boards.get(base);
            width = config.wrapWidth;
            topCount = config.topCount;
        }
        // a French board with no text of its own shows the English text, translated
        boolean auto = french && (t == null || ((t.title == null || t.title.isBlank()) && (t.lines == null || t.lines.isEmpty())));
        if (auto) t = en;
        List<String> out = new ArrayList<>();
        if (t == null) return out;
        // batch 13: each side says which language it is and where the other one is
        // Pull #14 (item 16): the first line only in the board's own language (Sam read the old mixed line as the
        // titles being swapped)
        out.add(french ? "[ Français ]  Panneaux en anglais : côté nord" : "[ English ]  French boards: west side");
        out.add("");
        if (t.title != null && !t.title.isBlank()) {
            out.add("~ " + (auto ? com.skyislands.social.Fr.toFrench(t.title.strip()) : t.title.strip()) + " ~");
            out.add("");
        }
        if (TOP.equals(base)) {
            out.addAll(topIslands(topCount, width));
            out.add("");
        }
        for (String line : t.lines) {
            out.addAll(FloatingText.wrap(auto && !line.isBlank() ? com.skyislands.social.Fr.toFrench(line) : line, width));
        }
        // no blank line at the very end
        while (!out.isEmpty() && out.getLast().isEmpty()) out.removeLast();
        return out;
    }

    /** "1. Name (12 votes)" lines for the top board, refreshed once a minute. */
    private static List<String> topIslands(int count, int width) {
        long now = System.currentTimeMillis();
        if (now - topAt < TOP_REFRESH_MS && !topLines.isEmpty()) return topLines;
        List<String> out = new ArrayList<>();
        try {
            List<VoteService.Entry> ranking = VoteService.ranking();
            for (int i = 0; i < Math.min(count, ranking.size()); i++) {
                VoteService.Entry e = ranking.get(i);
                IslandPlot p = e.plot();
                String name = com.skyislands.social.Visits.labelOr(p, p.ownerName() + "'s island");
                out.addAll(FloatingText.wrap((i + 1) + ". " + name + " (" + e.votes() + (e.votes() == 1 ? " vote)" : " votes)"), width));
            }
            if (ranking.isEmpty()) out.add("No votes yet this week.");
        } catch (RuntimeException e) {
            out.add("No votes yet this week.");
        }
        topLines = out;
        topAt = now;
        return out;
    }

    // ------------------------------------------------------------------ placements

    @Nonnull
    static List<Placed> placedIn(String world) {
        List<Placed> out = new ArrayList<>();
        synchronized (LOCK) {
            for (Placed p : state.placed) if (p.world.equals(world)) out.add(copy(p));
        }
        return out;
    }

    @Nonnull
    static List<Placed> allPlaced() {
        List<Placed> out = new ArrayList<>();
        synchronized (LOCK) {
            for (Placed p : state.placed) out.add(copy(p));
        }
        return out;
    }

    private static Placed copy(Placed p) {
        Placed c = new Placed();
        c.id = p.id;
        c.board = p.board;
        c.world = p.world;
        c.x = p.x;
        c.y = p.y;
        c.z = p.z;
        c.fx = p.fx;
        c.fz = p.fz;
        c.height = p.height;
        c.auto = p.auto;
        return c;
    }

    /** Board height needed for this many text lines. */
    static int heightFor(int lines) {
        int h = (int) Math.ceil(Math.max(0, lines - 1) * LINE_SPACING + 0.6);
        return Math.max(4, Math.min(14, h));
    }

    /**
     * World thread. Builds a board of this kind centred on (x, z), floor found near y, facing (fx, fz), and
     * records it. Null if the chunks aren't loaded yet.
     */
    @Nullable
    static Placed place(World w, String board, int x, int yHint, int z, int fx, int fz, boolean auto) {
        ChunkStore cs = w.getChunkStore();
        int h = heightFor(displayLines(board).size());
        int floor = BoardShape.floorAt(cs, x, z, fx, fz, yHint);
        if (floor == PortalFrames.UNLOADED) return null;
        Placed p = new Placed();
        p.board = board;
        p.world = w.getName();
        p.x = x;
        p.y = floor;
        p.z = z;
        p.fx = fx;
        p.fz = fz;
        p.height = h;
        p.auto = auto;
        if (!BoardShape.build(cs, p)) return null;
        synchronized (LOCK) {
            p.id = state.nextId++;
            state.placed.add(p);
        }
        saveState();
        return copy(p);
    }

    /** World thread. Takes the board down (blocks and text) and forgets it. False if its chunks aren't loaded. */
    static boolean remove(World w, Placed p) {
        if (!BoardShape.clear(w.getChunkStore(), p)) return false;
        FloatingText t = TEXTS.remove(p.id);
        if (t != null) t.despawn(w.getEntityStore().getStore());
        synchronized (LOCK) {
            state.placed.removeIf(q -> q.id == p.id);
        }
        saveState();
        return true;
    }

    /** Forgets that the default boards were put up in this world, so the next tick puts them up again. */
    static void clearAutoPlaced(String world) {
        synchronized (LOCK) {
            state.autoPlaced.remove(world);
        }
        saveState();
    }

    static void clearLanding(String world) {
        synchronized (LOCK) {
            state.landing.remove(world);
        }
        saveState();
    }

    @Nullable
    static double[] lobbySpawn() {
        IslandService s = service;
        if (s == null) return null;
        try {
            return ShaperCache.get(s.registry().starter()).spawnPoint();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Default spot of each board around the lobby spawn: {dx, dz, fx, fz}. The four text boards stand in a row
     * 10 blocks north of the landing circle, facing it (welcome on the left as you look at them); the top board
     * stands next to the waypoint board on the south side, facing north.
     */
    private static int[] defaultSpot(String board) {
        // Pull #14 (item 16): spread out (12 blocks apart instead of 8, boards are 7 wide), one side each: English
        // row north of the landing circle, French row west, both top-island boards east, the waypoint board south,
        // so nothing stands in front of another board
        return switch (board) {
            case WELCOME -> new int[]{-18, -14, 0, 1};
            case RULES -> new int[]{-6, -14, 0, 1};
            case TUTORIAL -> new int[]{6, -14, 0, 1};
            case COMMANDS -> new int[]{18, -14, 0, 1};
            // French row on the west side facing east (the waypoint board keeps the south side), in reading order
            // for someone facing them (z goes down)
            case WELCOME + FR -> new int[]{-16, 18, 1, 0};
            case RULES + FR -> new int[]{-16, 6, 1, 0};
            case TUTORIAL + FR -> new int[]{-16, -6, 1, 0};
            case COMMANDS + FR -> new int[]{-16, -18, 1, 0};
            case TOP -> new int[]{26, -6, -1, 0};
            case TOP + FR -> new int[]{26, 6, -1, 0};
            default -> new int[]{26, -6, -1, 0};
        };
    }

    // ------------------------------------------------------------------ tick

    private static void tickSafe() {
        try {
            tick();
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Lobby boards tick failed");
        }
    }

    private static void tick() {
        if (service == null || Universe.get() == null) return;
        double[] sp = lobbySpawn();
        if (sp == null) return;
        for (World w : Universe.get().getWorlds().values()) {
            if (!IslandService.isSkyWorld(w) || !w.isAlive() || w.getPlayerCount() == 0) continue;
            if (BUSY.putIfAbsent(w.getName(), Boolean.TRUE) != null) continue;
            try {
                w.execute(() -> {
                    try {
                        worldTick(w, sp);
                    } catch (Throwable t) {
                        LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Lobby boards world tick failed in " + w.getName());
                    } finally {
                        BUSY.remove(w.getName());
                    }
                });
            } catch (RuntimeException e) {
                BUSY.remove(w.getName());
            }
        }
    }

    /** World thread. */
    private static void worldTick(World w, double[] sp) {
        String name = w.getName();
        boolean nearLobby = anyPlayerNear(w, sp[0], sp[2], LOBBY_RANGE);
        if (nearLobby) {
            boolean landed, auto;
            synchronized (LOCK) {
                landed = state.landing.contains(name);
                // batch 13: "<world>|fr" = the French copies went up too (worlds made before batch 13 get only those)
                auto = state.autoPlaced.contains(name) && state.autoPlaced.contains(name + "|fr");
            }
            if (!landed && BoardShape.buildLanding(w.getChunkStore(), sp)) {
                synchronized (LOCK) {
                    if (!state.landing.contains(name)) state.landing.add(name);
                }
                saveState();
                LOG.at(Level.INFO).log("[SkyIslands] Landing circle built at the lobby spawn in " + name);
            }
            boolean frOnly;
            synchronized (LOCK) {
                frOnly = state.autoPlaced.contains(name);
            }
            if (!auto && autoPlace(w, sp, frOnly)) {
                synchronized (LOCK) {
                    if (!state.autoPlaced.contains(name)) state.autoPlaced.add(name);
                    if (!state.autoPlaced.contains(name + "|fr")) state.autoPlaced.add(name + "|fr");
                }
                saveState();
                LOG.at(Level.INFO).log("[SkyIslands] Lobby boards put up in " + name);
            }
        }
        Store<EntityStore> store = w.getEntityStore().getStore();
        for (Placed p : placedIn(name)) {
            if (!anyPlayerNear(w, p.x + 0.5, p.z + 0.5, BOARD_RANGE)) continue;
            List<String> lines = displayLines(p.board);
            int need = heightFor(lines.size());
            if (need > p.height) {
                // longer text: rebuild taller (the old shape is cleared first)
                if (!BoardShape.clear(w.getChunkStore(), p)) continue;
                Placed grown = copy(p);
                grown.height = need;
                if (!BoardShape.build(w.getChunkStore(), grown)) continue;
                synchronized (LOCK) {
                    for (Placed q : state.placed) if (q.id == p.id) q.height = need;
                }
                saveState();
                p = grown;
            }
            FloatingText t = TEXTS.computeIfAbsent(p.id, k -> new FloatingText());
            double[] at = BoardShape.textTop(p);
            t.update(store, at[0], at[1], at[2], p.fx, p.fz, LINE_SPACING, lines);
        }
    }

    /** World thread. Puts up every default board that isn't standing yet. True when all stand. */
    private static boolean autoPlace(World w, double[] sp, boolean frOnly) {
        int sx = (int) Math.floor(sp[0]), sy = (int) Math.floor(sp[1]), sz = (int) Math.floor(sp[2]);
        List<Placed> here = placedIn(w.getName());
        boolean all = true;
        for (String board : NAMES) {
            if (frOnly && !board.endsWith(FR)) continue;   // English boards an admin removed stay removed
            boolean has = false;
            for (Placed p : here) {
                if (p.auto && p.board.equals(board)) {
                    has = true;
                    break;
                }
            }
            if (has) continue;
            int[] d = defaultSpot(board);
            if (place(w, board, sx + d[0], sy, sz + d[1], d[2], d[3], true) == null) all = false;
        }
        return all;
    }

    static boolean anyPlayerNear(World w, double x, double z, double range) {
        for (PlayerRef p : new ArrayList<PlayerRef>(w.getPlayerRefs())) {
            try {
                Vector3d v = p.getTransform().getPosition();
                double dx = v.x - x, dz = v.z - z;
                if (dx * dx + dz * dz <= range * range) return true;
            } catch (RuntimeException ignored) {
                // no position yet
            }
        }
        return false;
    }

    /** Status lines for /islandadmin board list. */
    static List<String> status() {
        List<String> out = new ArrayList<>();
        Map<String, Integer> counts = new HashMap<>();
        List<Placed> all = allPlaced();
        for (Placed p : all) counts.merge(p.board, 1, Integer::sum);
        out.add("Boards: " + String.join(", ", NAMES) + ". Text in lobby-boards.json.");
        for (Placed p : all) {
            out.add("  " + p.board + " at " + p.x + ", " + p.y + ", " + p.z + " in " + p.world
                    + " (facing " + facingName(p.fx, p.fz) + (p.auto ? ", default spot" : "") + ")");
        }
        if (all.isEmpty()) out.add("  None standing yet. They go up when someone is near the lobby spawn.");
        return out;
    }

    static String facingName(int fx, int fz) {
        if (fz > 0) return "south";
        if (fz < 0) return "north";
        return fx > 0 ? "east" : "west";
    }
}
