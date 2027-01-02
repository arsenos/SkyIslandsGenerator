package com.skyislands.hub;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.CuratedBiome;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistry;
import com.skyislands.grid.IslandSettings;
import com.skyislands.grid.SkyGrid;
import com.skyislands.portals.PortalService;
import com.skyislands.vote.VoteService;
import com.skyislands.worldgen.ShaperCache;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * The hub features around the Starter Lobby:
 * <ul>
 *   <li>a server-owned trading island ({@link #TRADING_ID}) a few hundred blocks from the lobby, with a
 *       small market (plaza + stalls) and merchant NPCs at the stalls ({@code /i market});</li>
 *   <li>a waypoint board next to the lobby spawn: a wooden board with floating text lines (frozen,
 *       tiny, invulnerable, never-saved NPCs carrying a Nameplate) listing found portal islands, the
 *       trading island and the top 3 voted islands with distance and compass direction
 *       (Pull #29: only the board shows it; Sam doesn't want these numbers in the menu).</li>
 * </ul>
 * A daemon scheduler ticks every 5 s; work that touches blocks or entities is posted to the world
 * thread and only done while a player is nearby (so the chunks are loaded). State in hub.json.
 */
public final class HubService {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    public static final String TRADING_ID = "hub-trading";
    static final String TRADING_NAME = "Sky Market";
    private static final int TRADING_WIDTH = 200;
    /**
     * Centre-to-centre distance from the lobby. The lobby is 400 wide and the trading island 200, so
     * 350 leaves ~50 blocks of open sky between their edges. The registry's normal player buffer
     * (bufferBlocksPerSide, 500 on the server) is NOT applied against the lobby here: with it the
     * nearest legal spot was ~800 blocks out. Against every other island the full buffer still applies.
     */
    private static final int MIN_DISTANCE = 330;
    private static final int PREFERRED_DISTANCE = 350;
    /** Minimum open sky between the trading island's edge and the lobby's edge. */
    private static final int LOBBY_GAP = 30;
    /** A saved trading island farther than this from the lobby (older builds put it ~800 out) is moved. */
    private static final int RELOCATE_BEYOND = 400;
    private static final long TICK_S = 5;
    private static final long REFRESH_MS = 60_000L;
    /** A player this close (blocks) to the lobby spawn / trading island keeps that part alive. */
    private static final double BOARD_RANGE = 96;
    private static final double MARKET_RANGE = 160;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Object LOCK = new Object();

    private static IslandService service;
    private static SkyMarkers markers;
    private static Path file;
    private static State state = new State();
    private static ScheduledExecutorService scheduler;
    private static volatile List<String> cachedLines = List.of();
    private static volatile long linesAt;
    /** Worlds with a world-thread job in flight (no piling up). */
    private static final Map<String, Boolean> BUSY = new ConcurrentHashMap<>();
    private static final Map<String, WaypointBoard> BOARDS = new ConcurrentHashMap<>();
    /** Pull #36: the same boards as pictures. */
    private static final Map<String, com.skyislands.lobby.BoardFace> FACES = new ConcurrentHashMap<>();
    private static final Map<String, Merchants> MERCHANTS = new ConcurrentHashMap<>();
    private static long lastPlaceAttempt;

    /** Saved in hub.json. */
    static final class State {
        String tradingPlotId;
        /** world name -> market built there */
        Map<String, Boolean> marketBuilt = new HashMap<>();
        /** world name -> board structure position {x, y, z} (floor y) */
        Map<String, int[]> board = new HashMap<>();
        /** "world" and "world|fr" -> the look of the board that stands there (38 = with a roof, 37 = no room for one, 36 = flat night stone) */
        Map<String, Integer> look = new HashMap<>();
        /** world name -> plaza floor Y of the market there */
        Map<String, Integer> plazaY = new HashMap<>();
        /** world name -> plaza centre cleared (old builds had a trunk post right where /i market lands) */
        Map<String, Boolean> centreClear = new HashMap<>();
    }

    private HubService() {
    }

    public static void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService islandService) {
        stop();
        service = islandService;
        file = plugin.getDataDirectory().resolve("hub.json");
        load();
        WorldSetup.install(plugin.getDataDirectory(), islandService);
        ScheduledExecutorService s = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Hub");
            t.setDaemon(true);
            return t;
        });
        scheduler = s;
        s.scheduleWithFixedDelay(HubService::tickSafe, 15, TICK_S, TimeUnit.SECONDS);
    }

    public static void stop() {
        ScheduledExecutorService s = scheduler;
        scheduler = null;
        if (s != null) s.shutdownNow();
        for (Map.Entry<String, WaypointBoard> e : BOARDS.entrySet()) {
            World w = Universe.get() == null ? null : Universe.get().getWorld(e.getKey());
            if (w != null) {
                try {
                    WaypointBoard b = e.getValue();
                    w.execute(() -> b.despawn(w.getEntityStore().getStore()));
                } catch (RuntimeException ignored) {
                    // world shutting down
                }
            }
        }
        despawnMerchants();
        FACES.clear();   // never saved, so they are gone with the world
        BOARDS.clear();
        BUSY.clear();
    }

    /** The plaza floor Y of the market in this world, or null if not built there yet. */
    @Nullable
    public static Integer plazaY(@Nonnull String world) {
        synchronized (LOCK) {
            return state.plazaY.get(world);
        }
    }

    private static void despawnMerchants() {
        for (Map.Entry<String, Merchants> e : MERCHANTS.entrySet()) {
            World w = Universe.get() == null ? null : Universe.get().getWorld(e.getKey());
            if (w != null) {
                try {
                    Merchants m = e.getValue();
                    w.execute(() -> m.despawn(w.getEntityStore().getStore()));
                } catch (RuntimeException ignored) {
                    // world shutting down
                }
            }
        }
        MERCHANTS.clear();
    }

    // ------------------------------------------------------------------ state

    private static void load() {
        try {
            if (file != null && Files.exists(file)) {
                State s = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), State.class);
                if (s != null) {
                    if (s.marketBuilt == null) s.marketBuilt = new HashMap<>();
                    if (s.board == null) s.board = new HashMap<>();
                    if (s.look == null) s.look = new HashMap<>();
                    if (s.plazaY == null) s.plazaY = new HashMap<>();
                    if (s.centreClear == null) s.centreClear = new HashMap<>();
                    state = s;
                }
            }
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read hub.json; starting fresh.");
        }
    }

    static void save() {
        if (file == null) return;
        try {
            String json;
            synchronized (LOCK) {
                json = GSON.toJson(state);
            }
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, json, StandardCharsets.UTF_8);
            Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save hub.json");
        }
    }

    // ------------------------------------------------------------------ trading island

    @Nullable
    public static IslandPlot tradingPlot() {
        IslandService s = service;
        if (s == null) return null;
        return s.registry().findById(TRADING_ID).orElse(null);
    }

    /**
     * Claims the trading island's spot once: the free spot closest to ~350 blocks (centre to centre)
     * from the lobby. A saved island farther than {@link #RELOCATE_BEYOND} is cleared and placed again.
     */
    @Nullable
    private static IslandPlot ensureTradingPlot() {
        IslandRegistry reg = service.registry();
        IslandPlot existing = tradingPlot();
        if (existing != null) {
            if (IslandRegistry.DELETING.contains(existing.id())) return null; // being moved
            IslandPlot lobby0 = reg.starter();
            double dist = Math.hypot(existing.centerWorldX() - lobby0.centerWorldX(),
                    existing.centerWorldZ() - lobby0.centerWorldZ());
            if (dist <= RELOCATE_BEYOND) return existing;
            World host = IslandService.currentSkyWorld();
            if (host == null) {
                World d = Universe.get().getDefaultWorld();
                if (IslandService.isSkyWorld(d)) host = d;
            }
            if (host == null) return existing; // can't clear the old blocks yet; keep it for now
            IslandRegistry.DELETING.add(existing.id());
            despawnMerchants();
            synchronized (LOCK) {
                state.marketBuilt.clear();
            }
            save();
            LOG.at(Level.INFO).log("[SkyIslands] Trading island at " + existing.centerWorldX() + ", "
                    + existing.centerWorldZ() + " is " + (int) dist + " blocks from the lobby; clearing it in "
                    + host.getName() + " and placing it closer.");
            WorldSetup.clearElsewhere(existing, host);
            final String hostName = host.getName();
            service.builder().enqueueClear(host, existing, done -> {
                WorldSetup.forget(hostName, done.id());
                reg.remove(done.id());
                ShaperCache.forget(done.id());
                lastPlaceAttempt = 0L;
                LOG.at(Level.INFO).log("[SkyIslands] Old trading island cleared.");
            });
            return null;
        }
        long now = System.currentTimeMillis();
        if (now - lastPlaceAttempt < 60_000L) return null;
        lastPlaceAttempt = now;
        IslandPlot lobby = reg.starter();
        int lx = lobby.centerWorldX(), lz = lobby.centerWorldZ();
        IslandSettings.Builder b = IslandSettings.defaults(TRADING_WIDTH, CuratedBiome.EMERALD_FOREST, lobby.topElevationY()).toBuilder();
        b.spawnClearing = IslandSettings.SpawnClearing.FLAT_30_BLOCK_PLAZA;
        b.ruins = IslandSettings.Ruins.NONE;
        b.treeDensity = 0.25;
        b.floraDensity = 0.4;
        b.boulderDensity = 0.05;
        b.mountainHeight = 0.0;
        b.roughness = IslandSettings.MIN_ROUGHNESS;
        b.terracing = 0.0;
        b.satelliteCount = 0;
        b.edgeJaggedness = 0.3;
        IslandSettings settings = b.build().normalized();
        long seed = 0x5EED_7EADL;
        // Rings outward from the preferred distance (alternating closer / farther), 24 directions per ring.
        int width = settings.width();
        int footprint = SkyGrid.footprintTilesForWidth(width);
        int span = footprint * SkyGrid.TILE_SIZE;
        double minFromLobby = lobby.islandWidth() / 2.0 + width / 2.0 + LOBBY_GAP;
        for (int step = 0; step < 12; step++) {
            int d = PREFERRED_DISTANCE + ((step % 2 == 0) ? (step / 2) * 25 : -((step + 1) / 2) * 25);
            if (d < MIN_DISTANCE || d > RELOCATE_BEYOND) continue;
            int dirs = Math.max(24, (int) (2 * Math.PI * d / 60));
            for (int i = 0; i < dirs; i++) {
                double ang = 2 * Math.PI * i / dirs;
                int cx = lx + (int) Math.round(Math.cos(ang) * d);
                int cz = lz + (int) Math.round(Math.sin(ang) * d);
                // footprints snap to whole 100-block tiles: test where the island really lands
                int ox = Math.floorDiv(cx - span / 2, SkyGrid.TILE_SIZE);
                int oz = Math.floorDiv(cz - span / 2, SkyGrid.TILE_SIZE);
                int ax = SkyGrid.tileMinWorld(ox) + span / 2;
                int az = SkyGrid.tileMinWorld(oz) + span / 2;
                double ad = Math.hypot(ax - lx, az - lz);
                if (ad < minFromLobby || ad > RELOCATE_BEYOND) continue;
                if (!spotClear(reg, lobby, ax, az, width)) continue;
                IslandPlot plot = new IslandPlot(TRADING_ID, IslandPlot.SYSTEM_OWNER, TRADING_NAME, ox, oz, footprint,
                        width, settings.topElevationY(), seed, settings.shape(), settings.primaryBiome(),
                        settings.secondaryBiome(), settings.hydrology(), null, false, System.currentTimeMillis(), settings);
                if (reg.findById(TRADING_ID).isPresent()) return reg.findById(TRADING_ID).orElse(null);
                reg.register(plot);
                synchronized (LOCK) {
                    state.tradingPlotId = plot.id();
                    state.marketBuilt.clear();
                }
                save();
                LOG.at(Level.INFO).log("[SkyIslands] Trading island claimed at " + plot.centerWorldX() + ", "
                        + plot.centerWorldZ() + " (" + (int) Math.hypot(plot.centerWorldX() - lx, plot.centerWorldZ() - lz)
                        + " blocks from the lobby centre).");
                return plot;
            }
        }
        LOG.at(Level.WARNING).log("[SkyIslands] No free spot for the trading island near the lobby; retrying in a minute.");
        return null;
    }

    /**
     * True if a trading island centred here keeps clear of every other island: the lobby is already
     * handled by the caller (small gap only); all other islands need the full config buffer, so the
     * trading island never takes room a player island could use.
     */
    private static boolean spotClear(IslandRegistry reg, IslandPlot lobby, int cx, int cz, int width) {
        if (Math.abs(cx) + width > SkyGrid.MAX_COORD || Math.abs(cz) + width > SkyGrid.MAX_COORD) return false;
        int buffer = SkyGrid.BUFFER_BLOCKS_PER_SIDE;
        for (IslandPlot o : reg.allPlots()) {
            if (o.id().equals(lobby.id()) || o.id().equals(TRADING_ID)) continue;
            double need = width / 2.0 + o.islandWidth() / 2.0 + buffer;
            if (Math.hypot(cx - o.centerWorldX(), cz - o.centerWorldZ()) < need) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------ tick

    private static void tickSafe() {
        try {
            tick();
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Hub tick failed");
        }
    }

    private static void tick() {
        if (service == null || Universe.get() == null) return;
        long now = System.currentTimeMillis();
        if (now - linesAt >= REFRESH_MS) {
            cachedLines = computeLines();
            linesAt = now;
        }
        IslandPlot trading = ensureTradingPlot();
        try {
            WorldSetup.tick();
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] World setup tick failed");
        }
        World busiest = null;
        int bestPlayers = -1;
        List<World> sky = new ArrayList<>();
        for (World w : Universe.get().getWorlds().values()) {
            if (!IslandService.isSkyWorld(w) || !w.isAlive()) continue;
            sky.add(w);
            int n = w.getPlayerCount();
            if (n > bestPlayers) { // the busiest sky world hosts the trading island build
                busiest = w;
                bestPlayers = n;
            }
        }
        try {
            if (markers == null) markers = new SkyMarkers(service);
            markers.tick(sky);   // Pull #26: our markers on Hytale's map
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Map markers tick failed");
        }
        World cur = IslandService.currentSkyWorld();
        if (cur != null) busiest = cur;   // the new SkyIslands world hosts it
        if (trading != null && !trading.built() && busiest != null && !service.builder().isQueued(trading.id())) {
            final World host = busiest;
            final IslandPlot plot = trading;
            LOG.at(Level.INFO).log("[SkyIslands] Building the trading island in " + host.getName());
            service.builder().enqueue(host, plot, done -> {
                WorldSetup.markPresent(host, done.id());
                service.registry().replace(done.withBuilt(true));
                LOG.at(Level.INFO).log("[SkyIslands] Trading island built in " + host.getName());
                try {
                    buildMarketNow(host, done.withBuilt(true));
                } catch (Throwable t) {
                    LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Market build after the trading island failed");
                }
            });
        }
        IslandPlot lobby = service.registry().starter();
        for (World w : sky) {
            if (w.getPlayerCount() == 0) continue;
            if (BUSY.putIfAbsent(w.getName(), Boolean.TRUE) != null) continue;
            final IslandPlot tp = trading;
            final List<String> lines = cachedLines;
            try {
                w.execute(() -> {
                    try {
                        worldTick(w, lobby, tp, lines);
                    } catch (Throwable t) {
                        LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Hub world tick failed in " + w.getName());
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
    private static void worldTick(World w, IslandPlot lobby, @Nullable IslandPlot trading, List<String> lines) {
        String name = w.getName();
        Store<EntityStore> store = w.getEntityStore().getStore();
        double[] sp = ShaperCache.get(lobby).spawnPoint();
        // --- waypoint board at the lobby
        if (anyPlayerNear(w, sp[0], sp[2], BOARD_RANGE)) {
            int[] pos = ensureBoard(w, sp);
            if (pos != null) {
                pos = newLook(w, sp, name, pos);
                if (pos != null) front(store, name, pos, lines, false);
            }
            // Pull #21: the French copy next to it
            int[] fr = pos == null ? null : ensureFrenchBoard(w, sp);
            if (fr != null) {
                List<String> french = new ArrayList<>();
                for (String l : lines) french.add(french(l));
                fr = newLook(w, sp, name + "|fr", fr);
                if (fr != null) front(store, name + "|fr", fr, french, true);
            }
        }
        // --- market + merchants on the trading island
        if (trading != null && trading.built() && WorldSetup.isPresent(name, trading.id())) {
            double[] tsp = ShaperCache.get(trading).spawnPoint();
            if (anyPlayerNear(w, tsp[0], tsp[2], MARKET_RANGE)) {
                if (ensureMarket(w, tsp)) {
                    Merchants m = MERCHANTS.computeIfAbsent(name, k -> new Merchants());
                    m.ensure(w, store, tsp);
                }
            }
        }
    }

    /** World thread. Swaps a board from an older version for the one with a roof (Pull #38). Its position, or null while that waits. */
    @Nullable
    private static int[] newLook(World w, double[] sp, String key, int[] pos) {
        int look;
        synchronized (LOCK) {
            look = state.look.getOrDefault(key, 0);
        }
        if (look >= 37) return pos;
        int[] built = MarketBuilder.giveRoof(w.getChunkStore(), sp, pos, key.endsWith("|fr"));
        if (built == null) return null;
        boolean roof = built != pos;
        if (!roof && look < 36) {   // no room: at least the flat one of Pull #36
            if (!MarketBuilder.clearBoard(w.getChunkStore(), pos)) return null;
            built = MarketBuilder.stand(w.getChunkStore(), pos[0], pos[1], pos[2]);
            if (built == null) return null;
        }
        synchronized (LOCK) {
            state.look.put(key, roof ? 38 : 37);
            state.board.put(key, built);
        }
        save();
        LOG.at(Level.INFO).log("[SkyIslands] Waypoint board " + key + " has the new look, at " + built[0] + ", " + built[1] + ", " + built[2] + (roof ? "" : " (flat: something was built around it)"));
        return built;
    }

    /** Pull #36: the panel with its rows, or the floating lines when the pictures are off. */
    private static void front(Store<EntityStore> store, String key, int[] pos, List<String> lines, boolean fr) {
        WaypointBoard old = BOARDS.computeIfAbsent(key, k -> new WaypointBoard());
        com.skyislands.lobby.BoardFace face = FACES.computeIfAbsent(key, k -> new com.skyislands.lobby.BoardFace());
        if (com.skyislands.lobby.LobbyBoards.pictures()) {
            old.despawn(store);
            face.update(store, pos[0], pos[1], pos[2], 0, -1, boardContent(fr), rows(fr), fr, state.look.getOrDefault(key, 0) >= 38);
        } else {
            face.despawn(store);
            old.update(store, pos, lines);
        }
    }

    private static final int BOARD_LINES = 6, BOARD_GATES = 2;

    /** Pull #36: the title and the foot of the waypoint board, with room for its rows. */
    @Nonnull
    public static com.skyislands.lobby.BoardFace.Content boardContent(boolean fr) {
        return new com.skyislands.lobby.BoardFace.Content(fr ? "Repères du ciel" : "Sky Waypoints", List.of(), fr ? "Marché, portails et îles" : "Market, gates and top islands", BOARD_LINES, true);
    }

    /** Pull #36: the rows of the waypoint board: the market, the gates that were found, the three best islands. */
    @Nonnull
    static List<com.skyislands.lobby.BoardArt.Row> rows(boolean fr) {
        List<com.skyislands.lobby.BoardArt.Row> out = new ArrayList<>();
        IslandService s = service;
        if (s == null) return out;
        double[] from;
        try {
            from = ShaperCache.get(s.registry().starter()).spawnPoint();
        } catch (RuntimeException e) {
            return out;
        }
        IslandPlot trading = tradingPlot();
        if (trading != null) {
            Spots.Spot moved = Spots.get(Spots.Kind.MARKET);
            String how = fr ? com.skyislands.command.FrenchCommands.in("Tape /i market").replace("marche", "marché") : "Type /i market";
            out.add(new com.skyislands.lobby.BoardArt.Row("M", fr ? "Marché du ciel" : "Sky Market", trading.built() ? how : fr ? "en construction" : "being built",
                    distance(from[0], from[2], moved == null ? trading.centerWorldX() : moved.x(), moved == null ? trading.centerWorldZ() : moved.z(), fr)));
        }
        int gates = 0;
        try {
            for (PortalService.ActivePortal p : PortalService.active()) {
                if (!p.found() || gates >= BOARD_GATES) continue;
                gates++;
                String who = p.finder() == null || p.finder().isBlank() ? "" : (fr ? "trouvé par " : "found by ") + p.finder();
                out.add(new com.skyislands.lobby.BoardArt.Row("P", fr ? french(p.gateName()) : p.gateName(), who, distance(from[0], from[2], p.x(), p.z(), fr)));
            }
        } catch (RuntimeException ignored) {
            // portal service not running
        }
        if (gates == 0) out.add(new com.skyislands.lobby.BoardArt.Row("P", fr ? "Portail de survie" : "Survival Gate", fr ? "pas encore trouvé cette semaine" : "not found yet this week", ""));
        try {
            List<VoteService.Entry> ranking = VoteService.ranking();
            for (int i = 0; i < Math.min(3, ranking.size()); i++) {
                VoteService.Entry e = ranking.get(i);
                IslandPlot p = e.plot();
                out.add(new com.skyislands.lobby.BoardArt.Row(String.valueOf(i + 1), com.skyislands.lobby.LobbyBoards.islandName(p, e.number(), fr),
                        e.votes() + (e.votes() == 1 ? " vote" : " votes"), distance(from[0], from[2], p.centerWorldX(), p.centerWorldZ(), fr)));
            }
            if (ranking.isEmpty()) {
                out.add(new com.skyislands.lobby.BoardArt.Row("1", fr ? "Meilleures îles" : "Top islands",
                        fr ? com.skyislands.command.FrenchCommands.in("pas encore de votes : /i vote") : "no votes yet: /i vote", ""));
            }
        } catch (RuntimeException ignored) {
            // vote service not running
        }
        return out;
    }

    /** World thread. Builds the lobby's waypoint board in this world once; its position, or null while not loaded. */
    @Nullable
    private static int[] ensureBoard(World w, double[] sp) {
        String name = w.getName();
        int[] pos;
        synchronized (LOCK) {
            pos = state.board.get(name);
        }
        if (pos != null && pos[0] == (int) Math.floor(sp[0]) && pos[2] != (int) Math.floor(sp[2]) + MarketBuilder.BOARD_OFFSET
                && pos[2] - (int) Math.floor(sp[2]) < MarketBuilder.BOARD_OFFSET) {
            // Pull #15 (item 2): a board from an older version stands closer in: take it down and build it 5 further out
            if (!MarketBuilder.clearBoard(w.getChunkStore(), pos)) return null;
            WaypointBoard old = BOARDS.remove(name);
            if (old != null) old.despawn(w.getEntityStore().getStore());
            com.skyislands.lobby.BoardFace face = FACES.remove(name);
            if (face != null) face.despawn(w.getEntityStore().getStore());
            synchronized (LOCK) {
                state.board.remove(name);
            }
            save();
            LOG.at(Level.INFO).log("[SkyIslands] Waypoint board moved further out (old spot " + pos[0] + ", " + pos[1] + ", " + pos[2] + ") in " + name);
            pos = null;
        }
        if (pos != null) return pos;
        int[] built = MarketBuilder.buildBoard(w.getChunkStore(), sp);
        if (built == null) return null;
        synchronized (LOCK) {
            state.look.put(name, 38);
            state.board.put(name, built);
        }
        save();
        LOG.at(Level.INFO).log("[SkyIslands] Waypoint board built at " + built[0] + ", " + built[1] + ", " + built[2] + " in " + name);
        return built;
    }

    /** Pull #21: World thread. The French waypoint board, built once per world; null while not loaded. */
    @Nullable
    private static int[] ensureFrenchBoard(World w, double[] sp) {
        String key = w.getName() + "|fr";
        synchronized (LOCK) {
            int[] pos = state.board.get(key);
            if (pos != null) return pos;
        }
        int[] built = MarketBuilder.buildBoard(w.getChunkStore(), sp, MarketBuilder.FRENCH_BOARD_EAST);
        if (built == null) return null;
        synchronized (LOCK) {
            state.look.put(key, 38);
            state.board.put(key, built);
        }
        save();
        LOG.at(Level.INFO).log("[SkyIslands] French waypoint board built at " + built[0] + ", " + built[1] + ", " + built[2] + " in " + w.getName());
        return built;
    }

    /** Pull #38: true when both waypoint boards of this world stand as they stay. */
    public static boolean waypointBoardsReady(@Nonnull String world) {
        synchronized (LOCK) {
            return state.board.get(world) != null && state.board.get(world + "|fr") != null
                    && state.look.getOrDefault(world, 0) >= 37 && state.look.getOrDefault(world + "|fr", 0) >= 37;
        }
    }

    /** Pull #21: {x, floor y, z} of the waypoint boards standing in this world (English first), facing north. */
    @Nonnull
    public static List<int[]> waypointBoards(@Nonnull String world) {
        List<int[]> out = new ArrayList<>();
        synchronized (LOCK) {
            int[] en = state.board.get(world), fr = state.board.get(world + "|fr");
            if (en != null) out.add(en.clone());
            if (fr != null) out.add(fr.clone());
        }
        return out;
    }

    /**
     * World thread. Builds the market in this world once (clearing trees around the plaza first) and makes
     * sure the plaza centre, where /i market lands, is open air. True once the market stands.
     */
    private static boolean ensureMarket(World w, double[] tsp) {
        String name = w.getName();
        boolean built, centre;
        Integer y0;
        synchronized (LOCK) {
            built = Boolean.TRUE.equals(state.marketBuilt.get(name));
            centre = Boolean.TRUE.equals(state.centreClear.get(name));
            y0 = state.plazaY.get(name);
        }
        if (!built) {
            int floor = MarketBuilder.buildMarket(w.getChunkStore(), tsp);
            if (floor == MarketBuilder.NOT_READY) return false;
            synchronized (LOCK) {
                state.marketBuilt.put(name, Boolean.TRUE);
                state.plazaY.put(name, floor);
                state.centreClear.put(name, Boolean.TRUE);   // new layout keeps the centre open
            }
            save();
            LOG.at(Level.INFO).log("[SkyIslands] Trading island market built in " + name + " (plaza Y " + floor + ")");
            return true;
        }
        if (!centre || y0 == null) {
            int floor = y0 != null ? y0 : MarketBuilder.plazaY(w.getChunkStore(), tsp);
            if (floor == MarketBuilder.NOT_READY) return true;
            if (!MarketBuilder.clearArrival(w.getChunkStore(), tsp, floor)) return true;   // not loaded yet
            synchronized (LOCK) {
                state.plazaY.put(name, floor);
                state.centreClear.put(name, Boolean.TRUE);
            }
            save();
            LOG.at(Level.INFO).log("[SkyIslands] Trading island plaza centre cleared in " + name + " (plaza Y " + floor + ")");
        }
        return true;
    }

    /** World thread: right after the lobby was generated in this world (WorldSetup). */
    static void buildBoardNow(World w) {
        IslandService s = service;
        if (s == null) return;
        int[] pos = ensureBoard(w, ShaperCache.get(s.registry().starter()).spawnPoint());
        if (pos == null) LOG.at(Level.INFO).log("[SkyIslands] Waypoint board in " + w.getName() + " waits for its chunks; built when a player comes near.");
    }

    /** World thread: right after the trading island was generated in this world. */
    static void buildMarketNow(World w, IslandPlot trading) {
        if (!ensureMarket(w, ShaperCache.get(trading).spawnPoint())) {
            LOG.at(Level.INFO).log("[SkyIslands] Market in " + w.getName() + " waits for its chunks; built when a player comes near.");
        }
    }

    /** World names that already have the board or the market (WorldSetup's first-run record). */
    @Nonnull
    static java.util.Set<String> worldsWithHub() {
        synchronized (LOCK) {
            java.util.Set<String> out = new java.util.HashSet<>(state.board.keySet());
            out.addAll(state.marketBuilt.keySet());
            return out;
        }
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

    // ------------------------------------------------------------------ waypoint text

    /** "N", "NE", ... for a direction (north is -Z, east is +X). */
    static String compass(double dx, double dz) {
        double bearing = Math.toDegrees(Math.atan2(dx, -dz));
        if (bearing < 0) bearing += 360;
        return new String[]{"N", "NE", "E", "SE", "S", "SW", "W", "NW"}[(int) Math.round(bearing / 45.0) % 8];
    }

    /** Pull #21: a waypoint line in French, for the French board. */
    @Nonnull
    static String french(@Nonnull String line) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+) blocks (NE|NW|SE|SW|N|E|S|W)\\b").matcher(line);
        StringBuilder sb = new StringBuilder();
        while (m.find()) m.appendReplacement(sb, m.group(1) + " blocs " + m.group(2).replace("W", "O"));   // ouest
        m.appendTail(sb);
        return sb.toString()
                .replace("~ Sky Waypoints ~", "~ Repères du ciel ~")
                .replaceFirst("^Sky Market:", "Marché du ciel :")
                .replace("  (being built)", "  (en construction)")
                .replaceFirst("^" + java.util.regex.Pattern.quote("Survival Gate"), "Portail de survie")
                .replace("(found by ", "(trouvé par ")
                .replace("Gates: none found yet this week", "Portails : aucun trouvé cette semaine")
                .replace("Top islands: no votes yet (/i vote)", com.skyislands.command.FrenchCommands.in("Meilleures îles : pas encore de votes (/i vote)"))
                .replaceFirst("^(#\\d+ )([AEIOUYÀÂÉÈÊÎÔaeiouyàâéèêîô].*)'s island( \\d+)? \\(", "$1L'île$3 d'$2 (")
                .replaceFirst("^(#\\d+ )(.+)'s island( \\d+)? \\(", "$1L'île$3 de $2 (");
    }

    /** "320 blocks NE", "320 blocs NE". */
    @Nonnull
    public static String distance(double fromX, double fromZ, double x, double z, boolean fr) {
        String s = where(new double[]{fromX, 0, fromZ}, x, z);
        return fr ? french(s) : s;
    }

    private static String where(double[] from, double x, double z) {
        double dx = x - from[0], dz = z - from[2];
        return (int) Math.round(Math.hypot(dx, dz)) + " blocks " + compass(dx, dz);
    }

    /** The board's lines: a header, then one line per waypoint (distance and direction from the lobby spawn). */
    @Nonnull
    static List<String> computeLines() {
        List<String> out = new ArrayList<>();
        IslandService s = service;
        if (s == null) return out;
        double[] from;
        try {
            from = ShaperCache.get(s.registry().starter()).spawnPoint();
        } catch (RuntimeException e) {
            return out;
        }
        out.add("~ Sky Waypoints ~");
        IslandPlot trading = tradingPlot();
        if (trading != null) {
            Spots.Spot moved = Spots.get(Spots.Kind.MARKET);
            out.add("Sky Market: " + where(from, moved == null ? trading.centerWorldX() : moved.x(), moved == null ? trading.centerWorldZ() : moved.z())
                    + (trading.built() ? "  (/i market)" : "  (being built)"));
        }
        int gates = 0;
        try {
            for (PortalService.ActivePortal p : PortalService.active()) {
                if (!p.found()) continue;
                gates++;
                String who = p.finder() == null || p.finder().isBlank() ? "" : " (found by " + p.finder() + ")";
                out.add(p.gateName() + who + ": " + where(from, p.x(), p.z()));
            }
        } catch (RuntimeException ignored) {
            // portal service not running
        }
        if (gates == 0) out.add("Gates: none found yet this week");
        try {
            List<VoteService.Entry> ranking = VoteService.ranking();
            for (int i = 0; i < Math.min(3, ranking.size()); i++) {
                VoteService.Entry e = ranking.get(i);
                IslandPlot p = e.plot();
                out.add("#" + (i + 1) + " " + com.skyislands.social.Visits.labelOr(p, p.ownerName() + "'s island " + e.number()) + " (" + e.votes()
                        + (e.votes() == 1 ? " vote" : " votes") + "): " + where(from, p.centerWorldX(), p.centerWorldZ()));
            }
            if (ranking.isEmpty()) out.add("Top islands: no votes yet (/i vote)");
        } catch (RuntimeException ignored) {
            // vote service not running
        }
        return out;
    }

    // ------------------------------------------------------------------ commands

    /** /i market, /island waypoints */
    public static void addTo(@Nonnull com.hypixel.hytale.server.core.command.system.AbstractCommand island, @Nonnull IslandService svc) {
        island.addSubCommand(new Trade(svc));
        island.addSubCommand(new Waypoints());
    }

    /** /iadmin hub status|rebuild|refresh */
    public static void addToAdmin(@Nonnull AbstractCommandCollection admin, @Nonnull IslandService svc) {
        admin.addSubCommand(new Admin());
        SpotsPage.addToAdmin(admin, svc);   // Pull #31
    }

    private static void say(CommandContext ctx, String text) {
        ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, "[Sky Islands] " + text));
    }

    static final class Trade extends AbstractPlayerCommand {
        private final IslandService svc;

        /** Pull #62: a first step, and one island for their rank. */
        private static void saw(PlayerRef player) {
            com.skyislands.social.Checklist.tick(player, com.skyislands.social.Checklist.VISIT);
            com.skyislands.progress.SkyRanks.saw(player, com.skyislands.progress.SkyRanks.MARKET);
        }

        Trade(IslandService svc) {
            super("market", "Go to the Sky Market near the lobby");
            setPermissionGroup(GameMode.Adventure);
            this.svc = svc;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            if (Spots.send(Spots.Kind.MARKET, player)) {   // Pull #31: where an admin put it
                saw(player);
                return;
            }
            IslandPlot p = tradingPlot();
            if (p == null || !p.built()) {
                say(ctx, "The Sky Market is still being built. Try again in a minute.");
                return;
            }
            saw(player);
            World target = IslandService.skyWorldFor(player);
            Integer y0 = null;
            if (target != null) {
                synchronized (LOCK) {
                    if (Boolean.TRUE.equals(state.centreClear.get(target.getName()))) y0 = state.plazaY.get(target.getName());
                }
            }
            if (target == null || y0 == null) {
                svc.teleportToIsland(player, p);   // market not built in this world yet: the island's spawn point
                return;
            }
            // the open middle of the market plaza, standing on the floor
            double[] sp = ShaperCache.get(p).spawnPoint();
            IslandService.teleport(player, target, new com.hypixel.hytale.math.vector.Transform(
                    Math.floor(sp[0]) + 0.5, y0 + 1.0, Math.floor(sp[2]) + 0.5));
        }
    }

    static final class Waypoints extends AbstractPlayerCommand {
        Waypoints() {
            super("waypoints", "Open the Explore buttons of the menu");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            // Pull #29: no page of its own any more, only the buttons to go places
            if (service != null) com.skyislands.command.IslandMenuPage.openExplore(service, player, ref, store, ctx.sender());
        }
    }

    static final class Admin extends CommandBase {
        private final RequiredArg<String> action;

        Admin() {
            super("hub", "Trading island / waypoint board: status | rebuild | refresh");
            action = withRequiredArg("action", "status, rebuild (market + board again) or refresh (board text now)", ArgTypes.STRING);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            String a = com.skyislands.command.FrenchCommands.word(ctx.get(action)).trim().toLowerCase(Locale.ROOT);
            switch (a) {
                case "rebuild" -> {
                    synchronized (LOCK) {
                        state.marketBuilt.clear();
                        state.board.clear();
                    }
                    save();
                    linesAt = 0;
                    say(ctx, "Market and waypoint board will be rebuilt when a player is near them.");
                    Spots.warnOldLobby(ctx);
                }
                case "refresh" -> {
                    linesAt = 0;
                    say(ctx, "Board text will refresh within 5 seconds.");
                }
                default -> {
                    IslandPlot p = tradingPlot();
                    say(ctx, p == null ? "Trading island: not placed yet."
                            : "Trading island " + p.id() + " at " + p.centerWorldX() + ", " + p.centerWorldZ()
                            + " (" + p.islandWidth() + " wide, built " + p.built() + ")");
                    synchronized (LOCK) {
                        say(ctx, "Market built in: " + state.marketBuilt.keySet() + "; boards: " + state.board.keySet());
                    }
                    for (String l : WorldSetup.describe()) say(ctx, "World setup " + l);
                    for (Map.Entry<String, Merchants> e : MERCHANTS.entrySet()) {
                        say(ctx, "Merchants in " + e.getKey() + ": " + e.getValue().describe());
                    }
                    for (String l : computeLines()) say(ctx, "  " + l);
                }
            }
        }
    }
}
