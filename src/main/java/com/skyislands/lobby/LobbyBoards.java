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
 *       per sky world, for Sam to build on by hand ({@code /iadmin landing} builds it again).</li>
 *   <li>Boards: welcome, rules, tutorial (quick start) and commands, in that order left to right on the north
 *       side of the landing circle, facing it; plus "top", the top voted islands, next to the waypoint board.
 *       Each board is a wooden board with floating text lines ({@link FloatingText}). The text lives in
 *       lobby-boards.json (edit it in game with /iadmin board, or in the file and /iadmin board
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
    /** The look a board gets now: 38 = with a roof. 37 = no room for that, so it stays as Pull #36 made it. */
    static final int LOOK = 38, FLAT = 37;

    public static final String WELCOME = "welcome", RULES = "rules", TUTORIAL = "tutorial", COMMANDS = "commands", TOP = "top";
    /** Board names, in their order on the lobby (left to right seen from the landing circle), then top. */
    /** Batch 13 (item 22): a French copy of each board (Pull #14: on the west side of the landing circle). */
    public static final String FR = "-fr";
    public static final List<String> NAMES = List.of(WELCOME, RULES, TUTORIAL, COMMANDS, TOP,
            WELCOME + FR, RULES + FR, TUTORIAL + FR, COMMANDS + FR, TOP + FR);

    /** Pull #61: boards an admin puts up by hand, never by themselves: the notice board, the bounties, and a sign for each of the ten shops. */
    static final String NEWS = "news", BOUNTIES = "bounties", SHOP = "shop-";

    /** Every board there is, the ones put up by hand last. */
    static List<String> names() {
        List<String> out = new ArrayList<>(NAMES);
        List<String> more = new ArrayList<>(List.of(NEWS, BOUNTIES));
        com.skyislands.market.SkyShops shops = shops();
        if (shops != null) for (com.skyislands.market.SkyShops.Shop s : shops.shops) more.add(SHOP + s.id());
        for (String b : more) {
            out.add(b);
            out.add(b + FR);
        }
        return out;
    }

    private static com.skyislands.market.SkyShops shops() {
        com.skyislands.market.SkyShops s = com.skyislands.market.MarketService.shops();
        if (s != null) return s;
        try {
            return com.skyislands.market.SkyShops.load(null);
        } catch (java.io.IOException e) {
            return null;
        }
    }

    /** What a board put up by hand says when lobby-boards.json has no words for it; null = not such a board. */
    @Nullable
    static BoardText handText(String board) {
        String base = baseOf(board);
        boolean french = !base.equals(board);
        if (NEWS.equals(base)) {
            BoardText t = new BoardText(french ? "Quoi de neuf ?" : "Notice board");
            t.lines.addAll(com.skyislands.social.NoticeBoard.boardLines(french));
            return t;
        }
        if (BOUNTIES.equals(base)) return french
                ? new BoardText("Primes du ciel", "Apporte ce que le panneau demande. Reçois de la renommée, des pièces et un prix.", "",
                "Trois primes à la fois : une facile, une moyenne, une difficile.", "De nouvelles chaque semaine. Chacune compte une fois pour toi.", "",
                "Garde les objets dans ton sac, puis tape /i turnin", "Vois les trois de la semaine : /i bounties")
                : new BoardText("Sky Bounties", "Bring what the board asks for. Get renown, coins and a prize.", "",
                "Three bounties at a time: one easy, one medium, one hard.", "New ones every week. Each one counts once for you.", "",
                "Carry the items in your bag, then type /i turnin", "See the three of this week: /i bounties");
        com.skyislands.market.SkyShops shops = base.startsWith(SHOP) ? shops() : null;
        com.skyislands.market.SkyShops.Shop s = shops == null ? null : shops.shop(base.substring(SHOP.length()));
        return s == null ? null : new BoardText(s.name(french), s.line(french), "", french ? "Prix : /market shops" : "Prices: /market shops");
    }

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
        int configVersion = 8;
        String help = "Board texts for the Starter Lobby. Each line is wrapped to wrapWidth characters on the board; "
                + "an empty line \"\" leaves a gap. Change text in game with /iadmin board, or edit here and run "
                + "/iadmin board reload. The top board's island list is filled in by the mod (topCount islands, 9 at most). "
                + "pictures: false shows floating text instead of the pictures. A changed text becomes a real picture at the next start.";
        int wrapWidth = 40;
        int topCount = 5;
        /** Pull #36: the texts as a picture on the board. False = floating text, as before. */
        Boolean pictures = true;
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
        /** Placed by the mod (default layout) rather than /iadmin board spawn. */
        boolean auto;
        /** Which look stands there: 38 = with a roof (Pull #38), 37 and 36 = flat night stone with a picture, less = older. */
        int look;
        /** The blocks of a board from a file (BoardPrefabs), "x y z name", to take down exactly those; null = a look from the code. */
        List<String> laid;
    }

    /** lobby-boards-placed.json */
    static final class State {
        int nextId = 1;
        List<Placed> placed = new ArrayList<>();
        /** Worlds where the default boards were put up. */
        List<String> autoPlaced = new ArrayList<>();
        /** Worlds where the landing circle was built. */
        List<String> landing = new ArrayList<>();
        /** Pull #15 (item 2): worlds where the default boards were moved to the new spots. */
        List<String> layout15 = new ArrayList<>();
        /** Pull #21: worlds where the ground around the boards was tidied up. */
        List<String> yards21 = new ArrayList<>();
        /** Pull #38: worlds where the default boards have their roof and stand 11 apart, and where the ground fits them. */
        List<String> layout38 = new ArrayList<>(), yards38 = new ArrayList<>();
    }

    private static IslandService service;
    private static Path configFile;
    private static Path stateFile;
    private static Config config = new Config();
    private static State state = new State();
    private static ScheduledExecutorService scheduler;
    private static final Map<Integer, FloatingText> TEXTS = new ConcurrentHashMap<>();
    private static final Map<Integer, BoardFace> FACES = new ConcurrentHashMap<>();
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
        readDesigns();
        loadConfig();
        loadState();
        // Pull #36: once the server is up and before anyone can join
        plugin.getEventRegistry().register(com.hypixel.hytale.server.core.event.events.BootEvent.class, event -> {
            List<BoardFace.Content> all = new ArrayList<>();
            for (String b : names()) all.add(content(b));
            all.add(com.skyislands.hub.HubService.boardContent(false));
            all.add(com.skyislands.hub.HubService.boardContent(true));
            String pack = plugin.getIdentifier().toString();
            BoardFace.prepare(all, (name, bytes) -> BoardFace.add(pack, name, bytes));
            islandPictures((name, bytes) -> BoardFace.add(pack, name, bytes));
        });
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
        FACES.clear();   // never saved, so they are gone with the world
        BUSY.clear();
    }

    // ------------------------------------------------------------------ config

    /** Pull #21: an island is made with the licence since Pull #17; these lines still said /i create. */
    private static final String NEW_CREATE_EN = "1. Take the Island licence in your hand and right click to summon your island. Shape it with the sliders.",
            NEW_CREATE_FR = "1. Prends la licence d'île en main et fais un clic droit pour invoquer ton île. Façonne-la avec les curseurs.",
            NEW_CMD_EN = "Island licence: hold it and right click to make your island",
            NEW_CMD_FR = "Licence d'île : prends-la en main et fais un clic droit pour créer ton île";
    /** Pull #30: F sits a player down on a platform, no grappling hook needed. */
    private static final String NEW_RIDE_EN = "Getting around: look at a sky whale's deck or a balloon's basket and press F to ride it, or pay for a ride at a balloon station.",
            NEW_RIDE_FR = "Se déplacer : regarde le pont d'une baleine du ciel ou la nacelle d'une montgolfière et appuie sur F pour y monter, "
                    + "ou paie un voyage à une station de montgolfières.";
    /** Pull #38: buying is open, and there is a way to get coins. */
    private static final String NEW_MARKET_EN = "The Sky Market: rent a stall there by clicking its sign, then sell your items, even while you're offline. "
            + "Buy from other players with coins: you get some every day, and more for Sky Bounties.",
            NEW_MARKET_FR = "Le Marché du ciel : loues-y un kiosque en cliquant sur son panneau, puis vends tes objets, même hors ligne. "
                    + "Achète aux autres joueurs avec des pièces : tu en reçois chaque jour, et plus avec les primes du ciel.";
    static final Map<String, String> CHANGED_LINES = new HashMap<>(Map.of(
            "Full rules: /rules", "Full rules: /i rules",   // Pull #22: /rules belongs to EssentialsPlus, which shows its own
            "/rules: full rules", "/i rules: full rules",
            "Toutes les règles : /rules", "Toutes les règles : /i rules",
            "/rules : toutes les règles", "/i rules : toutes les règles",
            "1. Type /i create to summon your island. Shape it with the sliders.", NEW_CREATE_EN,
            "1. Tape /i create pour invoquer ton île. Façonne-la avec les curseurs.", NEW_CREATE_FR,
            "/i create: make your island", NEW_CMD_EN,
            "/i create : crée ton île", NEW_CMD_FR,
            "Getting around: ride whales and hot air balloons between the isles. Catch one with a grappling hook, or pay for a ride at a balloon station.", NEW_RIDE_EN,
            "Se déplacer : monte sur les baleines et les montgolfières entre les îles. Attrapes-en une avec un grappin, "
                    + "ou paie un voyage à une station de montgolfières.", NEW_RIDE_FR));

    static {   // Pull #36: /i ally is its name since Pull #31
        CHANGED_LINES.put("The market: rent a stall on the market island by clicking its sign, then sell your items, even while you're offline. "
                + "Buy from other players' stalls with your coins.", NEW_MARKET_EN);
        CHANGED_LINES.put("Le marché : loue un kiosque sur l'île du marché en cliquant sur son panneau, puis vends tes objets, même hors ligne. "
                + "Achète aux kiosques des autres joueurs avec tes pièces.", NEW_MARKET_FR);
        // draft 21: the market is called Sky Market
        CHANGED_LINES.put("The market: rent a stall on the market island by clicking its sign, then sell your items, even while you're offline. "
                + "Buy from other players with coins: you get some every day, and more for Sky Bounties.", NEW_MARKET_EN);
        CHANGED_LINES.put("Le marché : loue un kiosque sur l'île du marché en cliquant sur son panneau, puis vends tes objets, même hors ligne. "
                + "Achète aux autres joueurs avec des pièces : tu en reçois chaque jour, et plus avec les primes du ciel.", NEW_MARKET_FR);
        CHANGED_LINES.put("/i partner: share the gap with a neighbor", "/i ally: share the gap with a neighbor");
        CHANGED_LINES.put("/i partner : partage l'espace avec un voisin", "/i ally : partage l'espace avec un voisin");
    }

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
                "7. No nudity, gore or hate in picture frames.",
                "",
                "See something wrong? Use /report.",
                "Full rules: /i rules"));
        c.boards.put(TUTORIAL, new BoardText("Quick start",
                NEW_CREATE_EN,
                "2. Type /i home anytime to go back to it.",
                "3. Build freely inside your island's border.",
                "4. Use /i trust to let friends build with you.",
                "5. Use /i list to find islands to visit.",
                "6. Take the survival portal for adventure. That world resets every week.",
                "",
                NEW_RIDE_EN,
                "",
                NEW_MARKET_EN,
                "",
                "Lost? Type /checklist for your next step."));
        c.boards.put(COMMANDS, new BoardText("Useful commands",
                "/help: all the help you need, start here",
                "/i opens your island menu (you can also type /island)",
                "",
                "- Your island -",
                NEW_CMD_EN,
                "/i home: go to your island",
                "/i list: see all the islands",
                "/i name: name your island",
                "/i trust: let friends visit, build or open chests",
                "/i ally: share the gap with a neighbor",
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
                "/i rules: full rules"));
        c.boards.put(TOP, new BoardText("Top islands this week",
                "Vote for your favourite with /i vote"));
        // Pull #15 (item 3): the French boards have their own full French text (the old empty copies relied on
        // the chat translations, which had no lines for the board texts, so they showed English)
        c.boards.put(WELCOME + FR, new BoardText("Bienvenue à The Floating Isles !",
                "Invoque ton île. Bâtis ton héritage. Vis ton histoire.",
                "",
                "Tu as été invoqué ici depuis un autre monde, et tu n'es pas venu les mains vides. Tu as apporté "
                        + "ta culture, tes histoires et un morceau de ta terre natale, qui flotte maintenant parmi les îles.",
                "",
                "Cette terre est à toi. Construis tout ce que tu peux imaginer et vis ta propre histoire.",
                "",
                "Nouveau ici ? Lis le panneau du tutoriel à côté de celui-ci."));
        c.boards.put(RULES + FR, new BoardText("Règles du serveur",
                "1. Sois gentil avec tout le monde.",
                "2. Pas de grief ni de vol.",
                "3. Pas de triche, de hack ni d'abus de bugs.",
                "4. Pas de spam ni de publicité.",
                "5. Reste convenable pour tous.",
                "6. Échange honnêtement.",
                "7. Pas de nudité, de gore ni de haine dans les cadres photo.",
                "",
                "Un problème ? Utilise /report.",
                "Toutes les règles : /i rules"));
        c.boards.put(TUTORIAL + FR, new BoardText("Pour bien commencer",
                NEW_CREATE_FR,
                "2. Tape /i home à tout moment pour y retourner.",
                "3. Construis librement à l'intérieur de la bordure de ton île.",
                "4. Utilise /i trust pour laisser tes amis construire avec toi.",
                "5. Utilise /i list pour trouver des îles à visiter.",
                "6. Prends le portail de survie pour l'aventure. Ce monde se réinitialise chaque semaine.",
                "",
                NEW_RIDE_FR,
                "",
                NEW_MARKET_FR,
                "",
                "Perdu ? Tape /checklist pour ta prochaine étape."));
        c.boards.put(COMMANDS + FR, new BoardText("Commandes utiles",
                "/help : toute l'aide, commence ici",
                "/i ouvre le menu de ton île (tu peux aussi taper /island)",
                "",
                "- Ton île -",
                NEW_CMD_FR,
                "/i home : va sur ton île",
                "/i list : vois toutes les îles",
                "/i name : nomme ton île",
                "/i trust : laisse tes amis visiter, construire ou ouvrir les coffres",
                "/i ally : partage l'espace avec un voisin",
                "/i visitors : vois qui est passé",
                "",
                "- Communauté -",
                "/i vote et /i top : les plus belles îles",
                "/ic : chat de l'île",
                "/stats, /achievements, /title",
                "",
                "- Aide -",
                "/unstuck : retour en lieu sûr",
                "/checklist : tes premiers pas",
                "/report : signale un problème à l'équipe",
                "/i rules : toutes les règles"));
        c.boards.put(TOP + FR, new BoardText("Meilleures îles de la semaine",
                "Vote pour ta préférée avec /i vote"));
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
        if (c.configVersion < 2) {
            // Pull #15 (items 3 and 13): French boards left empty by older versions get their French text, and the
            // rules boards get the picture frame line
            for (String n : List.of(WELCOME, RULES, TUTORIAL, COMMANDS, TOP)) {
                BoardText f = c.boards.get(n + FR);
                boolean empty = f == null || ((f.title == null || f.title.isBlank()) && (f.lines == null || f.lines.isEmpty()));
                if (empty) c.boards.put(n + FR, d.boards.get(n + FR));
            }
            addPictureLine(c.boards.get(RULES), "picture", "7. No nudity, gore or hate in picture frames.");
            addPictureLine(c.boards.get(RULES + FR), "cadres", "7. Pas de nudité, de gore ni de haine dans les cadres photo.");
            c.configVersion = 2;
            write = true;
        }
        if (c.configVersion < 7) {
            // Pull #21, #22, #30, #36 and #38: only the lines nobody changed
            for (BoardText t : c.boards.values()) {
                if (t != null && t.lines != null) t.lines.replaceAll(s -> s == null ? "" : CHANGED_LINES.getOrDefault(s, s));
            }
            c.configVersion = 7;
            write = true;
        }
        if (c.configVersion < 8) {
            // Pull #46: "bug" in French too, only on the line nobody changed
            BoardText f = c.boards.get(RULES + FR);
            f.lines.replaceAll(s -> "3. Pas de triche, de hack ni d'abus de bogues.".equals(s) ? "3. Pas de triche, de hack ni d'abus de bugs." : s);
            c.configVersion = 8;
            write = true;
        }
        if (c.wrapWidth < 16) c.wrapWidth = 40;
        if (c.topCount < 1) c.topCount = 5;
        if (c.pictures == null) c.pictures = true;
        c.help = d.help;
        synchronized (LOCK) {
            config = c;
        }
        if (write) saveConfig();
    }

    /** Pull #15 (item 13): puts the line after the last numbered rule when no line mentions the word yet. */
    private static void addPictureLine(@Nullable BoardText t, String word, String line) {
        if (t == null || t.lines == null) return;
        int at = -1;
        for (int i = 0; i < t.lines.size(); i++) {
            String l = t.lines.get(i);
            if (l.toLowerCase(Locale.ROOT).contains(word)) return;
            if (!l.isBlank() && Character.isDigit(l.strip().charAt(0))) at = i;
        }
        if (at < 0) t.lines.add(line);
        else t.lines.add(at + 1, line);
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
        if (s.layout15 == null) s.layout15 = new ArrayList<>();
        if (s.yards21 == null) s.yards21 = new ArrayList<>();
        if (s.layout38 == null) s.layout38 = new ArrayList<>();
        if (s.yards38 == null) s.yards38 = new ArrayList<>();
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

    private static Path designs() {
        return stateFile.resolveSibling("boards");
    }

    /** Reads the board designs again; a mistake is in the log and in /iadmin board looks. */
    static void readDesigns() {
        BoardPrefabs.load(designs());
        for (String p : BoardPrefabs.problems()) LOG.at(Level.WARNING).log("[SkyIslands] Board design left out: " + p);
    }

    /** World thread. Keeps what stands at this board as the design for its height. Null when it worked, else why not. An older file is kept beside it. */
    @Nullable
    static String saveDesign(World w, Placed p) {
        if (p.look < LOOK) return "Only a board with a roof can be kept as a design.";
        List<BoardPrefabs.Block> b = BoardShape.read(w.getChunkStore(), p);
        if (b == null) return "That board isn't loaded yet. Try again in a moment.";
        String wrong = BoardPrefabs.wrong(b, p.height);
        if (wrong != null) return "This board can't be kept: " + wrong + ".";
        Path f = designs().resolve("board-" + p.height + ".prefab.json");
        try {
            if (Files.exists(f)) Files.copy(f, f.resolveSibling("before-" + System.currentTimeMillis() + "-" + f.getFileName()));
        } catch (IOException e) {
            return "The older design couldn't be copied, so nothing was changed.";
        }
        write(f, BoardPrefabs.json(b), f.getFileName().toString());
        readDesigns();
        return null;
    }

    /** World thread. Gives every board with a roof here the look its height has now. {done, not loaded}. */
    static int[] restyle(World w) {
        int done = 0, waiting = 0;
        ChunkStore cs = w.getChunkStore();
        for (Placed p : placedIn(w.getName())) {
            if (p.look < LOOK) continue;
            if (!BoardShape.clear(cs, p)) {
                waiting++;
                continue;
            }
            boolean up = BoardShape.build(cs, p);
            synchronized (LOCK) {
                for (Placed q : state.placed) if (q.id == p.id) {
                    q.laid = p.laid;
                    if (!up) q.look = 0;   // down and not up again: the 5-second tick builds it
                }
            }
            done++;
        }
        saveState();
        return new int[]{done, waiting};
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
        String t = com.skyislands.command.FrenchCommands.word(typed).strip().toLowerCase(Locale.ROOT);
        if (names().contains(t)) return t;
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
            if (t == null) t = handText(board);
            if (t == null) return;
            config.boards.put(board, t);
            edit.accept(t);
        }
        saveConfig();
        if (TOP.equals(baseOf(board))) topAt = 0;
    }

    static void resetText(String board) {
        BoardText d = defaults().boards.get(board);
        if (d == null && handText(board) == null) return;
        synchronized (LOCK) {
            if (d == null) config.boards.remove(board);   // its own words again
            else config.boards.put(board, d);
        }
        saveConfig();
        topAt = 0;
    }

    private static final String FRENCH_SIDE = "French boards: west side";

    /** Pull #36: true while the boards show their texts as pictures. */
    public static boolean pictures() {
        synchronized (LOCK) {
            return !Boolean.FALSE.equals(config.pictures) && BoardFace.prepared();
        }
    }

    /** Pull #36: what a board says, for its picture. */
    @Nonnull
    static BoardFace.Content content(String board) {
        String base = baseOf(board);
        boolean french = !base.equals(board);
        BoardText t, en;
        int topCount;
        synchronized (LOCK) {
            t = config.boards.get(board);
            en = config.boards.get(base);
            topCount = config.topCount;
        }
        BoardText hand = t == null ? handText(board) : null;
        if (hand != null) t = hand;
        boolean auto = french && (t == null || ((t.title == null || t.title.isBlank()) && (t.lines == null || t.lines.isEmpty())));
        if (auto) t = en;
        if (t == null) t = new BoardText("");
        List<String> lines = new ArrayList<>();
        for (String line : t.lines) {
            String l = line == null ? "" : auto && !line.isBlank() ? com.skyislands.social.Fr.toFrench(line) : line;
            lines.add(french ? com.skyislands.command.FrenchCommands.in(l) : l);
        }
        while (!lines.isEmpty() && lines.getLast().isBlank()) lines.removeLast();
        if (TOP.equals(base)) lines.addFirst(themeLine(french));
        String title = t.title == null ? "" : auto ? com.skyislands.social.Fr.toFrench(t.title.strip()) : t.title.strip();
        return new BoardFace.Content(title, List.copyOf(lines), french || !NAMES.contains(base) ? "" : FRENCH_SIDE, TOP.equals(base) ? Math.clamp(topCount, 1, 9) : 0, false);
    }

    /** Pull #36: "Arseno's island", "L'île d'Arseno", or the island's own name; with its number when it isn't the first (0 = never). */
    @Nonnull
    public static String islandName(@Nonnull IslandPlot p, int number, boolean french) {
        String no = number > 1 ? " " + number : "";
        return com.skyislands.social.Visits.labelOr(p, french ? "L'île" + no + " " + com.skyislands.social.Fr.of(p.ownerName()) : p.ownerName() + "'s island" + no);
    }

    /** Pull #38: the top board says what this week's contest is about. A new week's theme gets its picture at the next start. */
    private static String themeLine(boolean french) {
        return (french ? "Thème de la semaine : " : "This week's theme: ") + VoteService.theme().name(french);
    }

    /** Pull #39: at the start, a picture of the islands with votes, then of the others, for the top board: a model can't get a new picture while people play. */
    private static void islandPictures(java.util.function.BiConsumer<String, byte[]> add) {
        try {
            java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>();
            for (VoteService.Entry e : VoteService.ranking()) ids.add(e.plot().id());
            for (IslandPlot p : service.registry().allPlots()) if (!p.isStarter()) ids.add(p.id());
            java.util.Map<String, java.nio.file.Path> files = new java.util.LinkedHashMap<>();
            for (String id : ids) {
                java.nio.file.Path f = com.skyislands.cards.Cards.pictureOf(id);
                if (f != null && files.size() < MOST_PICTURES) files.put(id, f);
            }
            BoardFace.preparePictures(files, add);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The top board shows no island pictures");
        }
    }

    private static final int MOST_PICTURES = 24;

    /** Pull #39: the three best voted islands, for their pictures at the bottom of the top board. */
    private static List<String> topThree() {
        try {
            return VoteService.ranking().stream().limit(3).map(e -> e.plot().id()).toList();
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    /** Pull #36: the rows of the top board. */
    private static List<BoardArt.Row> topRows(boolean french, int count) {
        List<BoardArt.Row> out = new ArrayList<>();
        try {
            List<VoteService.Entry> ranking = VoteService.ranking();
            for (int i = 0; i < Math.min(count, ranking.size()); i++) {
                VoteService.Entry e = ranking.get(i);
                out.add(new BoardArt.Row(String.valueOf(i + 1), islandName(e.plot(), 0, french), "", e.votes() + (e.votes() == 1 ? " vote" : " votes")));
            }
        } catch (RuntimeException e) {
            out.clear();
        }
        if (out.isEmpty()) out.add(new BoardArt.Row("1", french ? "Aucun vote cette semaine" : "No votes yet this week", "", ""));
        return out;
    }

    /** How many blocks high this board's panel has to be. */
    private static int rowsFor(String board) {
        return pictures() ? BoardFace.blocks(content(board)) : heightFor(displayLines(board).size());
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
        BoardText hand = t == null ? handText(board) : null;
        if (hand != null) t = hand;
        boolean auto = french && (t == null || ((t.title == null || t.title.isBlank()) && (t.lines == null || t.lines.isEmpty())));
        if (auto) t = en;
        List<String> out = new ArrayList<>();
        if (t == null) return out;
        // batch 13: each side says which language it is and where the other one is
        // Pull #14 (item 16): the first line only in the board's own language (Sam read the old mixed line as the
        // titles being swapped)
        if (!french && NAMES.contains(base)) {   // Pull #36: no such line on the French boards (Sam)
            out.add("[ English ]  " + FRENCH_SIDE);
            out.add("");
        }
        if (t.title != null && !t.title.isBlank()) {
            out.add("~ " + (auto ? com.skyislands.social.Fr.toFrench(t.title.strip()) : t.title.strip()) + " ~");
            out.add("");
        }
        if (TOP.equals(base)) {
            out.addAll(french ? topIslandsFr(topIslands(topCount, width)) : topIslands(topCount, width));
            out.add("");
        }
        if (TOP.equals(base)) out.addAll(FloatingText.wrap(themeLine(french), width));
        for (String line : t.lines) {
            String l = auto && !line.isBlank() ? com.skyislands.social.Fr.toFrench(line) : line;
            out.addAll(FloatingText.wrap(french ? com.skyislands.command.FrenchCommands.in(l) : l, width));
        }
        // no blank line at the very end
        while (!out.isEmpty() && out.getLast().isEmpty()) out.removeLast();
        return out;
    }

    /** Pull #15 (item 3): the top board's island lines in French. */
    private static List<String> topIslandsFr(List<String> en) {
        List<String> out = new ArrayList<>();
        for (String l : en) {
            if (l.equals("No votes yet this week.")) out.add("Aucun vote cette semaine pour l'instant.");
            else out.add(java.util.regex.Pattern.compile("^(\\d+\\. )(.+)'s island( \\(.*)?$").matcher(l)
                    .replaceFirst(m -> java.util.regex.Matcher.quoteReplacement(m.group(1) + "L'île " + com.skyislands.social.Fr.of(m.group(2)) + (m.group(3) == null ? "" : m.group(3)))));
        }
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
        c.look = p.look;
        c.laid = p.laid;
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
        int h = rowsFor(board);
        int floor = BoardShape.roofFloorAt(cs, x, z, fx, fz, yHint);
        if (floor == PortalFrames.UNLOADED) return null;
        boolean roof = auto || BoardYards.free(cs, x, floor, z, fx, fz, List.of());   // an admin's board may stand between things he built
        if (!roof) floor = BoardShape.floorAt(cs, x, z, fx, fz, yHint);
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
        p.look = roof ? LOOK : FLAT;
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
        BoardFace face = FACES.remove(p.id);
        if (face != null) face.despawn(w.getEntityStore().getStore());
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
        // Pull #15 (item 2): the rows touched at the corners. Both text rows now stand 24 blocks out from the
        // landing circle, so the English row (north) and the French row (west) no longer meet. Pull #38: boards are 9 wide
        // and stand 11 apart (centre to centre). Both top-island boards stay where Pull #14 put them (east).
        return switch (board) {
            case WELCOME -> new int[]{-15, -24, 0, 1};
            case RULES -> new int[]{-4, -24, 0, 1};
            case TUTORIAL -> new int[]{7, -24, 0, 1};
            case COMMANDS -> new int[]{18, -24, 0, 1};
            // French row on the west side facing east (the waypoint board keeps the south side), in reading order
            // for someone facing them (z goes down)
            case WELCOME + FR -> new int[]{-24, 18, 1, 0};
            case RULES + FR -> new int[]{-24, 7, 1, 0};
            case TUTORIAL + FR -> new int[]{-24, -4, 1, 0};
            case COMMANDS + FR -> new int[]{-24, -15, 1, 0};
            case TOP -> new int[]{26, -6, -1, 0};
            case TOP + FR -> new int[]{26, 6, -1, 0};
            default -> new int[]{26, -6, -1, 0};
        };
    }

    /**
     * Pull #15 (item 2): World thread. Moves the default text boards that still stand at an older spot to their
     * new spot (the top-island boards are left alone). True when every one is where it should be.
     */
    private static boolean relayout(World w, double[] sp) {
        int sx = (int) Math.floor(sp[0]), sy = (int) Math.floor(sp[1]), sz = (int) Math.floor(sp[2]);
        boolean all = true;
        int moved = 0;
        for (Placed p : placedIn(w.getName())) {
            if (!p.auto || TOP.equals(baseOf(p.board))) continue;
            int[] d = defaultSpot(p.board);
            int nx = sx + d[0], nz = sz + d[1];
            if (p.x == nx && p.z == nz && p.fx == d[2] && p.fz == d[3]) continue;
            if (!remove(w, p)) {
                all = false;   // old spot not loaded yet: try again later
                continue;
            }
            if (place(w, p.board, nx, sy, nz, d[2], d[3], true) == null) {
                all = false;   // autoPlace puts it up once the new spot is loaded
                synchronized (LOCK) {
                    state.autoPlaced.remove(w.getName());
                    state.autoPlaced.remove(w.getName() + "|fr");
                }
            } else {
                moved++;
            }
        }
        if (moved > 0) LOG.at(Level.INFO).log("[SkyIslands] Lobby boards: moved " + moved + " board(s) to the Pull #15 spots in " + w.getName());
        return all;
    }

    /**
     * Pull #38: World thread. Gives every default board its roof, 11 blocks apart. All in one go, when all of it is loaded. If somebody
     * built something where one of them would stand, all of them stay as they are. True when nothing is left to do.
     */
    private static boolean giveRoofs(World w, double[] sp) {
        int sx = (int) Math.floor(sp[0]), sy = (int) Math.floor(sp[1]), sz = (int) Math.floor(sp[2]);
        ChunkStore cs = w.getChunkStore();
        List<Placed> todo = new ArrayList<>();
        List<BoardYards.Spot> old = new ArrayList<>();
        for (Placed p : placedIn(w.getName())) {
            if (!p.auto || p.look >= FLAT) continue;
            todo.add(p);
            old.add(new BoardYards.Spot(p.x, p.y, p.z, p.fx, p.fz));
        }
        if (todo.isEmpty()) return true;
        if (!PortalFrames.ensureLoaded(cs, sx - 50, Math.max(0, sy - 20), sz - 50, sx + 50, Math.min(319, sy + 70), sz + 50)) return false;
        String taken = null;
        for (Placed p : todo) {
            int[] d = defaultSpot(p.board);
            int y = BoardShape.roofFloorAt(cs, sx + d[0], sz + d[1], d[2], d[3], sy);
            if (y == PortalFrames.UNLOADED) return false;
            if (!BoardYards.free(cs, sx + d[0], y, sz + d[1], d[2], d[3], old)) taken = p.board + " at " + (sx + d[0]) + ", " + y + ", " + (sz + d[1]);
        }
        if (taken != null) {
            LOG.at(Level.WARNING).log("[SkyIslands] The lobby boards keep their flat look in " + w.getName() + ": something was built where the new one would stand (" + taken + ").");
            return true;
        }
        for (Placed p : todo) if (!remove(w, p)) return false;
        for (Placed p : todo) {
            int[] d = defaultSpot(p.board);
            if (place(w, p.board, sx + d[0], sy, sz + d[1], d[2], d[3], true) == null) {
                synchronized (LOCK) {   // autoPlace puts it up later
                    state.autoPlaced.remove(w.getName());
                    state.autoPlaced.remove(w.getName() + "|fr");
                }
                saveState();
            }
        }
        LOG.at(Level.INFO).log("[SkyIslands] " + todo.size() + " lobby boards have their roof now, in " + w.getName());
        return true;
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
            boolean laidOut;
            synchronized (LOCK) {
                laidOut = state.layout15.contains(name);
            }
            if (!laidOut && relayout(w, sp)) {
                synchronized (LOCK) {
                    if (!state.layout15.contains(name)) state.layout15.add(name);
                    auto = state.autoPlaced.contains(name) && state.autoPlaced.contains(name + "|fr");
                }
                saveState();
            }
            boolean roofs;
            synchronized (LOCK) {
                roofs = state.layout38.contains(name);
            }
            if (laidOut && !roofs && giveRoofs(w, sp)) {
                synchronized (LOCK) {
                    if (!state.layout38.contains(name)) state.layout38.add(name);
                    auto = state.autoPlaced.contains(name) && state.autoPlaced.contains(name + "|fr");
                }
                saveState();
                roofs = true;
            }
            if (!auto && autoPlace(w, sp, frOnly)) {
                synchronized (LOCK) {
                    if (!state.autoPlaced.contains(name)) state.autoPlaced.add(name);
                    if (!state.autoPlaced.contains(name + "|fr")) state.autoPlaced.add(name + "|fr");
                }
                saveState();
                LOG.at(Level.INFO).log("[SkyIslands] Lobby boards put up in " + name);
            } else if (auto && laidOut && roofs) {
                tidyYards(w, sp);
            }
        }
        Store<EntityStore> store = w.getEntityStore().getStore();
        for (Placed p : placedIn(name)) {
            if (!anyPlayerNear(w, p.x + 0.5, p.z + 0.5, BOARD_RANGE)) continue;
            boolean pictures = pictures();
            int need = rowsFor(p.board);
            boolean older = p.look < FLAT;
            if (older && p.auto) {
                synchronized (LOCK) {
                    if (!state.layout38.contains(name)) continue;   // giveRoofs does these, all together
                }
            }
            if (need > p.height || pictures && need != p.height || older) {
                // another length of text, or a board in an older look: the old shape is cleared first, the spot stays
                ChunkStore cs = w.getChunkStore();
                if (!PortalFrames.ensureLoaded(cs, p.x - 6, p.y - 6, p.z - 6, p.x + 6, p.y + 24, p.z + 6)) continue;
                Placed grown = copy(p);
                grown.height = need;
                if (older) grown.look = !p.auto && BoardYards.free(cs, p.x, p.y, p.z, p.fx, p.fz, List.of(new BoardYards.Spot(p.x, p.y, p.z, p.fx, p.fz))) ? LOOK : FLAT;
                if (!BoardShape.clear(cs, p)) continue;
                if (older) LOG.at(Level.INFO).log("[SkyIslands] Lobby board " + p.board + " has the new look, at " + p.x + ", " + p.y + ", " + p.z);
                if (!BoardShape.build(w.getChunkStore(), grown)) continue;
                synchronized (LOCK) {
                    for (Placed q : state.placed) if (q.id == p.id) {
                        q.height = need;
                        q.look = grown.look;
                        q.laid = grown.laid;
                    }
                }
                saveState();
                p = grown;
            }
            FloatingText t = TEXTS.computeIfAbsent(p.id, k -> new FloatingText());
            BoardFace face = FACES.computeIfAbsent(p.id, k -> new BoardFace());
            if (pictures) {
                t.despawn(store);
                BoardFace.Content c = content(p.board);
                face.update(store, p.x, p.y, p.z, p.fx, p.fz, c, c.rows() > 0 ? topRows(p.board.endsWith(FR), c.rows()) : List.of(), BoardShape.teal(p.board), p.look >= LOOK, c.rows() > 0 ? topThree() : List.of());
                continue;
            }
            face.despawn(store);
            double[] at = BoardShape.textTop(p);
            t.update(store, at[0], at[1], at[2], p.fx, p.fz, LINE_SPACING, displayLines(p.board));
        }
    }

    /** Pull #21: World thread. Flat ground, a path and flowers around the boards, once per world, when all of them stand (once more for the wider ones of Pull #38). */
    private static void tidyYards(World w, double[] sp) {
        String name = w.getName();
        synchronized (LOCK) {
            if (state.yards38.contains(name)) return;
        }
        if (!com.skyislands.hub.HubService.waypointBoardsReady(name)) return;
        List<int[]> waypoints = com.skyislands.hub.HubService.waypointBoards(name);
        if (waypoints.size() < 2) return;   // the French one isn't up yet
        List<BoardYards.Spot> spots = new ArrayList<>();
        for (Placed p : placedIn(name)) if (p.auto) spots.add(new BoardYards.Spot(p.x, p.y, p.z, p.fx, p.fz));
        for (int[] b : waypoints) spots.add(new BoardYards.Spot(b[0], b[1], b[2], 0, -1));
        if (!BoardYards.make(w.getChunkStore(), sp, spots)) return;
        synchronized (LOCK) {
            state.yards38.add(name);
        }
        saveState();
        LOG.at(Level.INFO).log("[SkyIslands] Ground around the lobby boards tidied up in " + name);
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

    /** Status lines for /iadmin board list. */
    static List<String> status() {
        List<String> out = new ArrayList<>();
        Map<String, Integer> counts = new HashMap<>();
        List<Placed> all = allPlaced();
        for (Placed p : all) counts.merge(p.board, 1, Integer::sum);
        out.add("Boards: " + String.join(", ", names()) + ". Text in lobby-boards.json.");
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
