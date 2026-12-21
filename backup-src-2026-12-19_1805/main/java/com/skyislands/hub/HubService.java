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
 *       small market (plaza + stalls) and merchant NPCs at the stalls ({@code /island trade});</li>
 *   <li>a waypoint board next to the lobby spawn: a wooden board with floating text lines (frozen,
 *       tiny, invulnerable, never-saved NPCs carrying a Nameplate) listing found portal islands, the
 *       trading island and the top 3 voted islands with distance and compass direction
 *       ({@code /island waypoints} prints the same list).</li>
 * </ul>
 * A daemon scheduler ticks every 5 s; work that touches blocks or entities is posted to the world
 * thread and only done while a player is nearby (so the chunks are loaded). State in hub.json.
 */
public final class HubService {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    public static final String TRADING_ID = "hub-trading";
    static final String TRADING_NAME = "Trading Island";
    private static final int TRADING_WIDTH = 200;
    private static final int MIN_DISTANCE = 250;
    private static final int PREFERRED_DISTANCE = 300;
    private static final long TICK_S = 5;
    private static final long REFRESH_MS = 60_000L;
    /** A player this close (blocks) to the lobby spawn / trading island keeps that part alive. */
    private static final double BOARD_RANGE = 96;
    private static final double MARKET_RANGE = 160;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Object LOCK = new Object();

    private static IslandService service;
    private static Path file;
    private static State state = new State();
    private static ScheduledExecutorService scheduler;
    private static volatile List<String> cachedLines = List.of();
    private static volatile long linesAt;
    /** Worlds with a world-thread job in flight (no piling up). */
    private static final Map<String, Boolean> BUSY = new ConcurrentHashMap<>();
    private static final Map<String, WaypointBoard> BOARDS = new ConcurrentHashMap<>();
    private static final Map<String, Merchants> MERCHANTS = new ConcurrentHashMap<>();
    private static long lastPlaceAttempt;

    /** Saved in hub.json. */
    static final class State {
        String tradingPlotId;
        /** world name -> market built there */
        Map<String, Boolean> marketBuilt = new HashMap<>();
        /** world name -> board structure position {x, y, z} (floor y) */
        Map<String, int[]> board = new HashMap<>();
    }

    private HubService() {
    }

    public static void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService islandService) {
        stop();
        service = islandService;
        file = plugin.getDataDirectory().resolve("hub.json");
        load();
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
        BOARDS.clear();
        MERCHANTS.clear();
        BUSY.clear();
    }

    // ------------------------------------------------------------------ state

    private static void load() {
        try {
            if (file != null && Files.exists(file)) {
                State s = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), State.class);
                if (s != null) {
                    if (s.marketBuilt == null) s.marketBuilt = new HashMap<>();
                    if (s.board == null) s.board = new HashMap<>();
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

    /** Claims the trading island's spot once: the free spot closest to ~300 blocks from the lobby (at least 250). */
    @Nullable
    private static IslandPlot ensureTradingPlot() {
        IslandPlot existing = tradingPlot();
        if (existing != null) return existing;
        long now = System.currentTimeMillis();
        if (now - lastPlaceAttempt < 60_000L) return null;
        lastPlaceAttempt = now;
        IslandRegistry reg = service.registry();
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
        for (int step = 0; step < 160; step++) {
            int d = PREFERRED_DISTANCE + ((step % 2 == 0) ? (step / 2) * 25 : -((step + 1) / 2) * 25);
            if (d < MIN_DISTANCE) continue;
            int dirs = Math.max(24, (int) (2 * Math.PI * d / 60));
            for (int i = 0; i < dirs; i++) {
                double ang = 2 * Math.PI * i / dirs;
                int cx = lx + (int) Math.round(Math.cos(ang) * d);
                int cz = lz + (int) Math.round(Math.sin(ang) * d);
                if (!reg.isSpotFree(cx, cz, TRADING_WIDTH)) continue;
                IslandPlot plot = reg.createAndRegisterPlotAtBlock(TRADING_ID, IslandPlot.SYSTEM_OWNER, TRADING_NAME,
                        seed, settings, cx, cz);
                if (plot == null) continue;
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
        World cur = IslandService.currentSkyWorld();
        if (cur != null) busiest = cur;   // the new SkyIslands world hosts it
        if (trading != null && !trading.built() && busiest != null && !service.builder().isQueued(trading.id())) {
            final World host = busiest;
            final IslandPlot plot = trading;
            host.execute(() -> service.resumeBuildIfNeeded(host, plot, false));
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
            int[] pos;
            synchronized (LOCK) {
                pos = state.board.get(name);
            }
            if (pos == null) {
                int[] built = MarketBuilder.buildBoard(w.getChunkStore(), sp);
                if (built != null) {
                    synchronized (LOCK) {
                        state.board.put(name, built);
                    }
                    save();
                    LOG.at(Level.INFO).log("[SkyIslands] Waypoint board built at " + built[0] + ", " + built[1] + ", " + built[2] + " in " + name);
                    pos = built;
                }
            }
            if (pos != null) {
                WaypointBoard board = BOARDS.computeIfAbsent(name, k -> new WaypointBoard());
                board.update(store, pos, lines);
            }
        }
        // --- market + merchants on the trading island
        if (trading != null && trading.built()) {
            double[] tsp = ShaperCache.get(trading).spawnPoint();
            if (anyPlayerNear(w, tsp[0], tsp[2], MARKET_RANGE)) {
                boolean built;
                synchronized (LOCK) {
                    built = Boolean.TRUE.equals(state.marketBuilt.get(name));
                }
                if (!built) {
                    int floor = MarketBuilder.buildMarket(w.getChunkStore(), tsp);
                    if (floor != Integer.MIN_VALUE) {
                        synchronized (LOCK) {
                            state.marketBuilt.put(name, Boolean.TRUE);
                        }
                        save();
                        built = true;
                        LOG.at(Level.INFO).log("[SkyIslands] Trading island market built in " + name + " (plaza Y " + floor + ")");
                    }
                }
                if (built) {
                    Merchants m = MERCHANTS.computeIfAbsent(name, k -> new Merchants());
                    m.ensure(w, store, tsp);
                }
            }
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
            out.add(TRADING_NAME + ": " + where(from, trading.centerWorldX(), trading.centerWorldZ())
                    + (trading.built() ? "  (/island trade)" : "  (being built)"));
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
                out.add("#" + (i + 1) + " " + p.ownerName() + "'s island " + e.number() + " (" + e.votes()
                        + (e.votes() == 1 ? " vote" : " votes") + "): " + where(from, p.centerWorldX(), p.centerWorldZ()));
            }
            if (ranking.isEmpty()) out.add("Top islands: no votes yet (/island vote)");
        } catch (RuntimeException ignored) {
            // vote service not running
        }
        return out;
    }

    // ------------------------------------------------------------------ commands

    /** /island trade, /island waypoints */
    public static void addTo(@Nonnull AbstractCommandCollection island, @Nonnull IslandService svc) {
        island.addSubCommand(new Trade(svc));
        island.addSubCommand(new Waypoints());
    }

    /** /islandadmin hub status|rebuild|refresh */
    public static void addToAdmin(@Nonnull AbstractCommandCollection admin, @Nonnull IslandService svc) {
        admin.addSubCommand(new Admin());
    }

    private static void say(CommandContext ctx, String text) {
        ctx.sendMessage(Message.raw("[Sky Islands] " + text));
    }

    static final class Trade extends AbstractPlayerCommand {
        private final IslandService svc;

        Trade(IslandService svc) {
            super("trade", "Go to the Trading Island near the lobby");
            setPermissionGroup(GameMode.Adventure);
            this.svc = svc;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot p = tradingPlot();
            if (p == null || !p.built()) {
                say(ctx, "The Trading Island is still being built. Try again in a minute.");
                return;
            }
            svc.teleportToIsland(player, p);
        }
    }

    static final class Waypoints extends AbstractPlayerCommand {
        Waypoints() {
            super("waypoints", "Where the trading island, found gates and top voted islands are");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            List<String> lines = computeLines();
            if (lines.isEmpty()) {
                say(ctx, "No waypoints yet.");
                return;
            }
            for (String l : lines) say(ctx, l);
            say(ctx, "(distances from the Starter Lobby spawn)");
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
            String a = ctx.get(action).trim().toLowerCase(Locale.ROOT);
            switch (a) {
                case "rebuild" -> {
                    synchronized (LOCK) {
                        state.marketBuilt.clear();
                        state.board.clear();
                    }
                    save();
                    linesAt = 0;
                    say(ctx, "Market and waypoint board will be rebuilt when a player is near them.");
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
                    for (Map.Entry<String, Merchants> e : MERCHANTS.entrySet()) {
                        say(ctx, "Merchants in " + e.getKey() + ": " + e.getValue().describe());
                    }
                    for (String l : computeLines()) say(ctx, "  " + l);
                }
            }
        }
    }
}
