package com.skyislands.market;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hypixel.hytale.component.Archetype;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.Frozen;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.hub.HubService;
import com.skyislands.portals.PortalFrames;
import com.skyislands.protect.IslandProtection;
import com.skyislands.worldgen.ShaperCache;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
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
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * The player market on the market island (the trading island, {@code hub-trading} by default).
 *
 * <ul>
 *   <li>Stalls: 12 x 12 squares on a grid around the plaza ({@link StallGrid}), all heights. /market claim takes
 *       the nearest free one (1 per player by default). Only the owner (and admins) build inside it: the rule is
 *       put into IslandProtection.MARKET_RULE by reflection ({@link #installRule()}).</li>
 *   <li>Selling: the owner places a container in the stall (the first one they open there becomes the stall
 *       chest, or /market chest), stocks it, and sets prices with /market price. Anyone else who uses that chest,
 *       or types /market shop at the stall, gets the shop page instead. A keeper NPC with the owner's name
 *       stands in each claimed stall.</li>
 *   <li>Buying works while the owner is offline: the buyer pays, the item moves from the stall chest to the
 *       buyer, the money goes to the owner (or waits as pending earnings until they're online). Behind the
 *       currency switch: with "currency": "none" (default) the page shows offers but says "Buying opens soon".</li>
 * </ul>
 * Files: market-config.json (settings), market.json (stalls, offers, pending earnings, notes for offline owners).
 */
public final class MarketService {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    static final String PREFIX = "[Sky Islands] ";
    static final String ISLAND = "Sky Market";
    static final int MAX_OFFERS = 45;
    static final long MAX_PRICE = 1_000_000L;
    private static final long TICK_S = 5;
    private static final long NPC_RETRY_MS = 30_000L;
    private static final int MAX_NOTES = 20;
    private static final Object LOCK = new Object();

    /** One claimed stall (saved). */
    static final class Stall {
        int index;
        String owner;
        String ownerName;
        long claimedAt;
        long lastSeen;
        /** Stall chest: world name and {x, y, z}, or null until set. */
        String chestWorld;
        int[] chest;
        /** Keeper NPC spot {x, y, z} chosen with /market npc, or null (stall centre). */
        double[] npc;
        /** item id -> price per item */
        LinkedHashMap<String, Long> prices = new LinkedHashMap<>();
    }

    /** market.json */
    static final class State {
        String plotId;
        /** Batch 12: "grid" (laid out by the mod) or "custom" (stalls set up by hand with /iadmin stall). */
        String mode;
        int originX, originZ, size, pitch, count;
        List<Stall> stalls = new ArrayList<>();
        /** owner uuid -> money earned while it couldn't be paid (currency off for deposits / owner offline) */
        Map<String, Long> pending = new HashMap<>();
        /** owner uuid -> sale lines to show when they're next online */
        Map<String, List<String>> notes = new HashMap<>();
        /** Job 98: what the ten shops paid each player on the day {@link #soldDay} (uuid -> coins). */
        String soldDay;
        Map<String, Long> sold = new HashMap<>();
    }

    private static IslandService service;
    private static MarketConfig cfg = new MarketConfig();
    private static volatile SkyShops shops;
    private static Currency currency = new Currency.None();
    private static Path dataDir;
    private static Path file;
    private static State state = new State();
    private static volatile StallGrid grid;
    /** index -> owner uuid (snapshot for the build rule). */
    private static volatile String[] owners = new String[0];
    private static ScheduledExecutorService scheduler;
    private static ExecutorService saver;
    private static final Map<String, Boolean> BUSY = new ConcurrentHashMap<>();
    /** stall index -> keeper NPC (current sky world only) */
    private static final Map<Integer, Ref<EntityStore>> NPCS = new ConcurrentHashMap<>();
    private static final Map<Integer, String> NPC_KEY = new ConcurrentHashMap<>();
    private static final Map<Integer, Long> NPC_NEXT_TRY = new ConcurrentHashMap<>();
    private static volatile String npcWorld;
    private static volatile boolean warnedRole;
    private static Field ruleField;

    private MarketService() {
    }

    // ------------------------------------------------------------------ lifecycle

    /** Loads market-config.json and market.json, puts the build rule in place and starts the 5 s tick. */
    public static void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService islandService) {
        stop();
        service = islandService;
        dataDir = plugin.getDataDirectory();
        file = dataDir.resolve("market.json");
        cfg = MarketConfig.load(dataDir.resolve("market-config.json"));
        currency = cfg.makeCurrency();
        loadShops();
        load();
        installRule();
        saver = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Market-Save");
            t.setDaemon(true);
            return t;
        });
        ScheduledExecutorService s = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Market");
            t.setDaemon(true);
            return t;
        });
        scheduler = s;
        s.scheduleWithFixedDelay(MarketService::tickSafe, 10, TICK_S, TimeUnit.SECONDS);
        LOG.at(Level.INFO).log("[SkyIslands] Market: " + state.stalls.size() + " claimed stall(s), currency \""
                + currency.id() + "\"" + (currency.enabled() ? "" : " (buying off)") + ".");
    }

    public static void stop() {
        ScheduledExecutorService s = scheduler;
        scheduler = null;
        if (s != null) s.shutdownNow();
        despawnAllNpcs();
        clearRule();
        ExecutorService sv = saver;
        saver = null;
        if (sv != null) {
            sv.shutdown();
            try {
                sv.awaitTermination(3, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Registers the "use a stall chest" system. Call once from the plugin's setup(). */
    public static void registerSystems(@Nonnull ComponentRegistryProxy<EntityStore> registry) {
        registry.registerSystem(new UseStallChest());
    }

    // ------------------------------------------------------------------ build rule hook

    /** TRUE owner inside their stall, FALSE anyone else inside any stall, null outside stalls (and for admins). */
    @Nullable
    static Boolean canBuild(@Nonnull PlayerRef player, int x, int y, int z) {
        StallGrid g = grid;
        if (g == null) return null;
        int idx = g.indexAt(x, z);
        if (idx < 0) return null;
        if (IslandProtection.isAdmin(player)) return null;   // normal rules: admins build anywhere
        String[] o = owners;
        String own = idx < o.length ? o[idx] : null;
        return own != null && own.equals(player.getUuid().toString()) ? Boolean.TRUE : Boolean.FALSE;
    }

    /**
     * Sets IslandProtection.MARKET_RULE (a field of the protection's own BuildRule interface type) to a Proxy
     * that calls {@link #canBuild}. Reflection, so this compiles and loads whether or not that field exists.
     */
    private static void installRule() {
        MarketBuildRule rule = MarketService::canBuild;
        try {
            Field f = IslandProtection.class.getField("MARKET_RULE");
            Class<?> type = f.getType();
            if (!type.isInterface()) throw new NoSuchFieldException("MARKET_RULE is not an interface type");
            Object proxy = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (p, m, args) -> {
                switch (m.getName()) {
                    case "canBuild" -> {
                        if (args != null && args.length == 4 && args[0] instanceof PlayerRef pr) {
                            return rule.canBuild(pr, ((Number) args[1]).intValue(), ((Number) args[2]).intValue(),
                                    ((Number) args[3]).intValue());
                        }
                        return null;
                    }
                    case "equals" -> {
                        return args != null && args.length == 1 && p == args[0];
                    }
                    case "hashCode" -> {
                        return System.identityHashCode(p);
                    }
                    case "toString" -> {
                        return "SkyIslands market stall rule";
                    }
                    default -> {
                        return null;
                    }
                }
            });
            f.set(null, proxy);
            ruleField = f;
            LOG.at(Level.INFO).log("[SkyIslands] Market: stall build rule installed.");
        } catch (Throwable t) {
            ruleField = null;
            LOG.at(Level.WARNING).log("[SkyIslands] Market: IslandProtection.MARKET_RULE not found (" + t
                    + "); stalls stay admin-only like the rest of the Sky Market.");
        }
    }

    private static void clearRule() {
        Field f = ruleField;
        ruleField = null;
        if (f == null) return;
        try {
            f.set(null, null);
        } catch (Throwable ignored) {
            // shutting down
        }
    }

    // ------------------------------------------------------------------ state

    private static void load() {
        try {
            if (file != null && Files.exists(file)) {
                State s = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), State.class);
                if (s != null) {
                    if (s.stalls == null) s.stalls = new ArrayList<>();
                    if (s.pending == null) s.pending = new HashMap<>();
                    if (s.notes == null) s.notes = new HashMap<>();
                    if (s.sold == null) s.sold = new HashMap<>();
                    s.stalls.removeIf(st -> st == null || st.owner == null);
                    for (Stall st : s.stalls) {
                        if (st.prices == null) st.prices = new LinkedHashMap<>();
                        if (st.ownerName == null) st.ownerName = "?";
                    }
                    state = s;
                }
            }
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read market.json; starting with no stalls.");
        }
        rebuildOwners();
    }

    /** Snapshot under the lock, written on the save thread (never blocks a world thread). */
    static void saveAsync() {
        if (file == null) return;
        String json;
        synchronized (LOCK) {
            json = GSON.toJson(state);
        }
        Runnable write = () -> {
            try {
                Files.createDirectories(file.getParent());
                Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
                Files.writeString(tmp, json, StandardCharsets.UTF_8);
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            } catch (Exception e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save market.json");
            }
        };
        ExecutorService sv = saver;
        if (sv != null && !sv.isShutdown()) sv.execute(write);
        else write.run();
    }

    /** Caller holds LOCK or is loading. */
    private static void rebuildOwners() {
        StallGrid g = grid;
        int n = Math.max(g == null ? 0 : g.count(), state.count);
        for (Stall s : state.stalls) n = Math.max(n, s.index + 1);
        String[] o = new String[n];
        for (Stall s : state.stalls) o[s.index] = s.owner;
        owners = o;
    }

    /** The market island's plot, or null (not placed yet). */
    @Nullable
    static IslandPlot plot() {
        IslandService s = service;
        return s == null ? null : s.registry().findById(cfg.islandId).orElse(null);
    }

    /** Pull #58: the island an admin made the market with /iadmin set market, or null when it never moved. */
    @Nullable
    static IslandPlot here() {
        IslandService s = service;
        com.skyislands.hub.Spots.Spot m = com.skyislands.hub.Spots.get(com.skyislands.hub.Spots.Kind.MARKET);
        return s == null || m == null ? null : s.registry().findById(m.island()).orElse(null);
    }

    /** The stall grid, laid out once the market island is built; null before that. */
    @Nullable
    static StallGrid ensureGrid() {
        IslandPlot p = plot();
        if (p == null || !p.built()) return grid;
        StallGrid cur = grid;
        if (cur != null && cur.plotId.equals(p.id())) return cur;
        double[] sp;
        try {
            sp = ShaperCache.get(p).spawnPoint();
        } catch (RuntimeException e) {
            return cur;
        }
        List<int[]> custom = StallSetup.rects();
        StallGrid g = custom.isEmpty()
                ? StallGrid.layout(p.id(), (int) Math.floor(sp[0]), (int) Math.floor(sp[2]),
                p.centerWorldX(), p.centerWorldZ(), p.islandWidth(), cfg)
                : StallGrid.fromCustom(p.id(), (int) Math.floor(sp[0]), (int) Math.floor(sp[2]), cfg.stallSize, custom);
        String mode = g.isCustom() ? "custom" : "grid";
        synchronized (LOCK) {
            boolean had = state.plotId != null;
            String oldMode = state.mode == null ? "grid" : state.mode;
            boolean changed;
            if (g.isCustom() && "custom".equals(oldMode) && p.id().equals(state.plotId)) {
                // hand-made stalls keep their numbers: a new one is only added at the end
                changed = state.count != g.count() || state.originX != g.originX || state.originZ != g.originZ;
                if (changed) {
                    state.originX = g.originX;
                    state.originZ = g.originZ;
                    state.size = g.size;
                    state.pitch = 0;
                    state.count = g.count();
                    state.stalls.removeIf(s -> !g.exists(s.index));
                }
            } else {
                changed = !p.id().equals(state.plotId) || !mode.equals(oldMode) || state.originX != g.originX
                        || state.originZ != g.originZ || state.size != g.size || state.pitch != g.pitch || state.count != g.count();
                if (changed) {
                    if (!mode.equals(oldMode) && !state.stalls.isEmpty()) {
                        LOG.at(Level.WARNING).log("[SkyIslands] Market: switched to " + (g.isCustom() ? "the stalls set up by hand"
                                : "the automatic stall grid") + "; the " + state.stalls.size() + " claimed stall(s) of the old layout were released.");
                        state.stalls.clear();
                    } else if (had && !state.stalls.isEmpty()) {
                        LOG.at(Level.WARNING).log("[SkyIslands] Market: the stall layout changed (island moved or stall settings edited). "
                                + "Claimed stalls keep their numbers; a stall that is at another spot now lost its chest and seller.");
                        for (Stall s : state.stalls) {   // Pull #60: more stalls in the settings used to take every chest away
                            if (s.chest != null && g.indexAt(s.chest[0], s.chest[2]) != s.index) s.chest = null;
                            if (s.chest == null) s.chestWorld = null;
                            if (s.npc != null && g.indexAt((int) Math.floor(s.npc[0]), (int) Math.floor(s.npc[2])) != s.index) s.npc = null;
                        }
                    }
                    state.plotId = p.id();
                    state.mode = mode;
                    state.originX = g.originX;
                    state.originZ = g.originZ;
                    state.size = g.size;
                    state.pitch = g.pitch;
                    state.count = g.count();
                    int before = state.stalls.size();
                    state.stalls.removeIf(s -> !g.exists(s.index));
                    if (state.stalls.size() < before) {
                        LOG.at(Level.WARNING).log("[SkyIslands] Market: " + (before - state.stalls.size())
                                + " claimed stall(s) no longer exist in the new layout and were released.");
                    }
                }
            }
            grid = g;
            rebuildOwners();
            if (changed) saveAsync();
        }
        LOG.at(Level.INFO).log("[SkyIslands] Market: " + (g.isCustom() ? g.count() + " stall slot(s) set up by hand"
                : g.count() + " stalls of " + g.size + " x " + g.size + " laid out") + " at the " + ISLAND + " around "
                + g.originX + ", " + g.originZ + ".");
        return g;
    }

    /** Batch 12: the hand-made stalls changed; the grid is made again on next use. */
    static void invalidateGrid() {
        grid = null;
        ensureGrid();
    }

    /** Owner's name of a claimed stall, or null when it's free. */
    @Nullable
    static String ownerNameOf(int index) {
        synchronized (LOCK) {
            Stall s = live(index);
            return s == null ? null : s.ownerName;
        }
    }

    /** Owner uuid of a claimed stall, or null when it's free. */
    @Nullable
    static String ownerOf(int index) {
        synchronized (LOCK) {
            Stall s = live(index);
            return s == null ? null : s.owner;
        }
    }

    /** Re-reads market-config.json (admin reload). */
    static void reload() {
        if (dataDir == null) return;
        cfg = MarketConfig.load(dataDir.resolve("market-config.json"));
        currency = cfg.makeCurrency();
        loadShops();
        grid = null;
        despawnAllNpcs();
        ensureGrid();
    }

    static MarketConfig config() {
        return cfg;
    }

    static Currency currency() {
        return currency;
    }

    @Nullable
    static Stall stall(int index) {
        synchronized (LOCK) {
            for (Stall s : state.stalls) if (s.index == index) return copy(s);
        }
        return null;
    }

    @Nullable
    private static Stall live(int index) {
        for (Stall s : state.stalls) if (s.index == index) return s;
        return null;
    }

    private static Stall copy(Stall s) {
        Stall c = new Stall();
        c.index = s.index;
        c.owner = s.owner;
        c.ownerName = s.ownerName;
        c.claimedAt = s.claimedAt;
        c.lastSeen = s.lastSeen;
        c.chestWorld = s.chestWorld;
        c.chest = s.chest == null ? null : s.chest.clone();
        c.npc = s.npc == null ? null : s.npc.clone();
        c.prices = new LinkedHashMap<>(s.prices);
        return c;
    }

    @Nonnull
    static List<Stall> stallsOf(@Nonnull String uuid) {
        List<Stall> out = new ArrayList<>();
        synchronized (LOCK) {
            for (Stall s : state.stalls) if (s.owner.equals(uuid)) out.add(copy(s));
        }
        out.sort((a, b) -> Integer.compare(a.index, b.index));
        return out;
    }

    @Nonnull
    /** Pull #31: how many stalls are rented. */
    public static int rented() {
        synchronized (LOCK) {
            return state.stalls.size();
        }
    }

    static List<Stall> allStalls() {
        List<Stall> out = new ArrayList<>();
        synchronized (LOCK) {
            for (Stall s : state.stalls) out.add(copy(s));
        }
        out.sort((a, b) -> Integer.compare(a.index, b.index));
        return out;
    }

    // ------------------------------------------------------------------ text helpers

    /** "Ingredient_Bar_Iron" -> "Iron Bar"-ish readable text. */
    static String pretty(String id) {
        if (id.startsWith("SkyIslands_Egg_")) return id.substring(15) + " Egg";   // Pull #38
        String s = id;
        int colon = s.lastIndexOf(':');
        if (colon >= 0) s = s.substring(colon + 1);
        for (String pre : new String[]{"Ingredient_", "Plant_", "Food_", "Tool_", "Weapon_", "Armor_", "Furniture_", "Deco_"}) {
            if (s.startsWith(pre)) {
                s = s.substring(pre.length());
                break;
            }
        }
        String[] parts = s.split("_");
        if (parts.length == 2 && parts[0].equals("Bar")) return parts[1] + " Bar";
        return String.join(" ", parts);
    }

    static String where(StallGrid g, int index, @Nullable double[] from) {
        // Pull #31: how far and which way, never coordinates
        if (from == null) return "at the " + ISLAND;
        double[] c = g.centre(index);
        return g.distance(index, from[0], from[2]) < 0.5 ? "you're standing in it" : com.skyislands.util.Where.of(from[0], from[2], c[0], c[1]);
    }

    @Nullable
    /** Pull #31: puts a player in front of a stall, on the side of the middle of the market. To the market itself when the ground isn't loaded. */
    static void goTo(@Nonnull PlayerRef player, int index) {
        IslandPlot p = plot();
        StallGrid g = ensureGrid();
        World world = service.skyWorldFor(player);
        if (p == null || g == null || world == null) return;
        double[] c = g.centre(index), home = com.skyislands.worldgen.ShaperCache.get(p).spawnPoint();
        int[] b = g.bounds(index);
        double far = Math.max(1, Math.hypot(home[0] - c[0], home[2] - c[1])), out = Math.max(b[2] - b[0], b[3] - b[1]) / 2.0 + 2;
        double x = c[0] + (home[0] - c[0]) / far * out, z = c[1] + (home[2] - c[1]) / far * out;
        world.execute(() -> {
            int y = com.skyislands.util.Builds.groundUnder(world.getChunkStore(), (int) Math.floor(x), (int) Math.floor(z), (int) home[1] + 12, (int) home[1] - 24);
            if (y == com.skyislands.portals.PortalFrames.NONE || y == com.skyislands.portals.PortalFrames.UNLOADED) {
                service.teleportToIsland(player, p);
                return;
            }
            var look = com.hypixel.hytale.math.vector.Rotation3f.lookAt(c[0] - x, -0.12, c[1] - z);
            IslandService.teleport(player, world, new com.hypixel.hytale.math.vector.Transform(new org.joml.Vector3d(x, y + 1.1, z), look));
        });
    }

    static double[] position(@Nonnull PlayerRef p) {
        try {
            Vector3d v = p.getTransform().getPosition();
            return new double[]{v.x, v.y, v.z};
        } catch (RuntimeException e) {
            return null;
        }
    }

    static boolean itemExists(String id) {
        var items = Item.getAssetMap();
        return items == null || items.getAsset(id) != null;
    }

    // ------------------------------------------------------------------ player actions (world thread)

    /** /market claim. Returns the message. */
    @Nonnull
    static String claim(@Nonnull PlayerRef player, @Nonnull World world) {
        return claim(player, world, -1);
    }

    /**
     * Batch 12: claims stall {@code wanted} (index) when it's free, as the rent sign does; -1 takes the nearest
     * free one (/market claim). Returns the message.
     */
    @Nonnull
    static String claim(@Nonnull PlayerRef player, @Nonnull World world, int wanted) {
        if (!IslandService.isSkyWorld(world)) return "Go to the sky world first (/i lobby).";
        StallGrid g = ensureGrid();
        if (g == null || g.count() == 0) return "The " + ISLAND + " isn't ready yet. Try again in a minute.";
        String me = player.getUuid().toString();
        double[] pos = position(player);
        double rx = g.originX + 0.5, rz = g.originZ + 0.5;
        IslandPlot p = plot();
        if (pos != null && p != null && IslandProtection.inClaim(p, (int) Math.floor(pos[0]), (int) Math.floor(pos[2]))) {
            rx = pos[0];
            rz = pos[2];
        }
        int chosen = -1;
        synchronized (LOCK) {
            int mine = 0;
            Stall first = null;
            for (Stall s : state.stalls) {
                if (s.owner.equals(me)) {
                    mine++;
                    if (first == null || s.index < first.index) first = s;
                }
            }
            int most = mostStalls(player);
            if (mine >= most) {
                return (mine == 1 ? "You already have stall #" + (first.index + 1) + "."
                        : "You already have " + mine + " stalls (the most allowed).") + " /market where shows it, /market unclaim gives it up.";
            }
            boolean[] taken = new boolean[g.count()];
            for (Stall s : state.stalls) if (s.index < taken.length) taken[s.index] = true;
            if (wanted >= 0) {
                if (!g.exists(wanted)) return "That stall doesn't exist anymore.";
                if (taken[wanted]) {
                    Stall o = live(wanted);
                    return "Stall #" + (wanted + 1) + " is already rented" + (o == null ? "." : " by " + o.ownerName + ".");
                }
                chosen = wanted;
            } else {
                double best = Double.MAX_VALUE;
                for (int i = 0; i < g.count(); i++) {
                    if (taken[i]) continue;
                    double d = g.distance(i, rx, rz);
                    if (d < best) {
                        best = d;
                        chosen = i;
                    }
                }
            }
            if (chosen < 0) return "Every stall at the " + ISLAND + " is taken. Try again later.";
            Stall s = new Stall();
            s.index = chosen;
            s.owner = me;
            s.ownerName = player.getUsername();
            s.claimedAt = System.currentTimeMillis();
            s.lastSeen = s.claimedAt;
            state.stalls.add(s);
            rebuildOwners();
        }
        saveAsync();
        LOG.at(Level.INFO).log("[SkyIslands] Market: " + player.getUsername() + " claimed stall #" + (chosen + 1));
        // Pull #15 (item 10): no corner posts any more (Sam: renters build walls one block in and decorate the
        // outer edge). The cornerPosts setting in market.json is ignored.
        return "You claimed stall #" + (chosen + 1) + " at the " + ISLAND + ": " + where(g, chosen, pos)
                + ". Only you can build there. Place a chest in it to sell from, then /market price <item> <price>.";
    }

    /** Pull #36: how many stalls this player's rank may rent. */
    static int mostStalls(@Nonnull PlayerRef player) {
        int most = Math.max(cfg.stallsPerPlayer, com.skyislands.grid.Tiers.tierFor(player).maxStalls()) + com.skyislands.progress.Founders.moreStalls(player);   // draft 18: everybody 1, a Founder 2
        boolean staff = IslandProtection.isAdmin(player) || player.hasPermission(com.skyislands.moderation.Moderation.MODERATOR_PERMISSION);
        return staff ? Math.max(most, cfg.stallsForStaff) : most;
    }

    /** Pull #36: World thread: true when a stall is free and this player may rent one (more). */
    static boolean mayRent(@Nonnull PlayerRef player) {
        return stallsOf(player.getUuid().toString()).size() < mostStalls(player) && stallFree();
    }

    /** /market unclaim. */
    @Nonnull
    static String unclaim(@Nonnull PlayerRef player, @Nonnull World world) {
        return unclaim(player, world, -1);
    }

    /** Pull #36: {@code index} is the stall picked in the menu; -1 = the one they stand in, else their first. The same for the methods below. */
    @Nonnull
    static String unclaim(@Nonnull PlayerRef player, @Nonnull World world, int index) {
        String me = player.getUuid().toString();
        Stall target = pickOwn(player, me, index);
        if (target == null) return "You don't have a stall.";
        if (target.chest != null && target.chestWorld != null) {
            World cw = Universe.get().getWorld(target.chestWorld);
            if (cw == world) {
                SimpleItemContainer c = ChestAccess.container(world, target.chest[0], target.chest[1], target.chest[2]);
                if (c != null) {
                    Map<String, Integer> in = ChestAccess.contents(c);
                    int total = 0;
                    if (in != null) for (int n : in.values()) total += n;
                    if (total > 0) return "Empty your stall chest first (it still holds " + total + " item(s)).";
                } else if (ChestAccess.isContainerAt(world, target.chest[0], target.chest[1], target.chest[2])) {
                    return "Your stall chest isn't loaded. Go to your stall and try again.";
                }
            } else if (cw != null) {
                return "Go to the " + ISLAND + " to give up your stall (its chest is checked first).";
            }
        }
        synchronized (LOCK) {
            state.stalls.removeIf(s -> s.index == target.index && s.owner.equals(me));
            rebuildOwners();
        }
        saveAsync();
        removeNpc(target.index);
        LOG.at(Level.INFO).log("[SkyIslands] Market: " + player.getUsername() + " gave up stall #" + (target.index + 1));
        return "Stall #" + (target.index + 1) + " is free again. What you built there stays until someone else claims it.";
    }

    /** The player's own stall (the one they stand in, else their first), or null. */
    @Nullable
    static Stall mine(@Nonnull PlayerRef player) {
        return pickOwn(player, player.getUuid().toString());
    }

    /** Money from sales that waits for this player. */
    static long owed(@Nonnull PlayerRef player) {
        synchronized (LOCK) {
            return state.pending.getOrDefault(player.getUuid().toString(), 0L);
        }
    }

    /** Pull #36: this stall, when it is this player's, else null; -1 as {@link #mine}. */
    @Nullable
    static Stall own(@Nonnull PlayerRef player, int index) {
        return pickOwn(player, player.getUuid().toString(), index);
    }

    /** The owner's stall they stand in, else their first one. */
    @Nullable
    private static Stall pickOwn(PlayerRef player, String me) {
        return pickOwn(player, me, -1);
    }

    @Nullable
    private static Stall pickOwn(PlayerRef player, String me, int index) {
        List<Stall> mine = stallsOf(me);
        if (index >= 0) {
            for (Stall s : mine) if (s.index == index) return s;
            return null;   // never another one than the one that was picked
        }
        if (mine.isEmpty()) return null;
        StallGrid g = grid;
        double[] pos = position(player);
        if (g != null && pos != null) {
            int here = g.indexAt((int) Math.floor(pos[0]), (int) Math.floor(pos[2]));
            for (Stall s : mine) if (s.index == here) return s;
        }
        return mine.getFirst();
    }

    /** /market where */
    @Nonnull
    static List<String> whereText(@Nonnull PlayerRef player) {
        List<String> out = new ArrayList<>();
        StallGrid g = ensureGrid();
        if (g == null) {
            out.add("The " + ISLAND + " isn't ready yet. Try again in a minute.");
            return out;
        }
        double[] pos = position(player);
        List<Stall> mine = stallsOf(player.getUuid().toString());
        if (mine.isEmpty()) {
            int free = nearestFree(g, pos);
            out.add("You don't have a stall." + (free >= 0 ? " Nearest free one: #" + (free + 1) + ": " + where(g, free, pos)
                    + ". /market claim takes the nearest free stall." : " Every stall is taken right now."));
            out.add("Get to the " + ISLAND + " with /i market.");
            return out;
        }
        for (Stall s : mine) {
            out.add("Your stall #" + (s.index + 1) + ": " + where(g, s.index, pos) + ", any height.");
            out.add("  Chest: " + (s.chest == null ? "not set (place one in your stall and open it, or /market chest)"
                    : s.chest[0] + ", " + s.chest[1] + ", " + s.chest[2]) + ". Offers: " + s.prices.size() + ".");
        }
        return out;
    }

    /** Pull #35: true when there is a stall to rent. World thread. */
    static boolean stallFree() {
        StallGrid g = ensureGrid();
        return g != null && nearestFree(g, null) >= 0;
    }

    private static int nearestFree(StallGrid g, @Nullable double[] pos) {
        double rx = pos == null ? g.originX : pos[0], rz = pos == null ? g.originZ : pos[2];
        boolean[] taken = new boolean[g.count()];
        synchronized (LOCK) {
            for (Stall s : state.stalls) if (s.index < taken.length) taken[s.index] = true;
        }
        int best = -1;
        double bd = Double.MAX_VALUE;
        for (int i = 0; i < g.count(); i++) {
            if (taken[i]) continue;
            double d = g.distance(i, rx, rz);
            if (d < bd) {
                bd = d;
                best = i;
            }
        }
        return best;
    }

    /** /market chest: the container next to the owner (or the first one in their stall) becomes the stall chest. */
    @Nonnull
    static String setChest(@Nonnull PlayerRef player, @Nonnull World world) {
        return setChest(player, world, -1);
    }

    @Nonnull
    static String setChest(@Nonnull PlayerRef player, @Nonnull World world, int index) {
        String me = player.getUuid().toString();
        StallGrid g = ensureGrid();
        Stall s = pickOwn(player, me, index);
        if (s == null || g == null) return "You don't have a stall. /market claim takes one.";
        double[] pos = position(player);
        if (pos == null || g.indexAt((int) Math.floor(pos[0]), (int) Math.floor(pos[2])) != s.index) {
            return "Stand in your stall #" + (s.index + 1) + " (" + where(g, s.index, pos) + ") next to the chest.";
        }
        int[] b = g.bounds(s.index);
        int px = (int) Math.floor(pos[0]), py = (int) Math.floor(pos[1]), pz = (int) Math.floor(pos[2]);
        int[] found = null;
        double bestD = Double.MAX_VALUE;
        // next to the player first, then anywhere in the stall around their height
        for (int pass = 0; pass < 2 && found == null; pass++) {
            int r = pass == 0 ? 3 : cfg.stallSize;
            int y0 = pass == 0 ? py - 3 : py - 12, y1 = pass == 0 ? py + 3 : py + 24;
            for (int x = Math.max(b[0], px - r); x <= Math.min(b[2], px + r); x++) {
                for (int z = Math.max(b[1], pz - r); z <= Math.min(b[3], pz + r); z++) {
                    for (int y = Math.max(0, y0); y <= Math.min(319, y1); y++) {
                        if (!ChestAccess.isContainerAt(world, x, y, z)) continue;
                        double d = Math.hypot(Math.hypot(x + 0.5 - pos[0], z + 0.5 - pos[2]), y + 0.5 - pos[1]);
                        if (d < bestD) {
                            bestD = d;
                            found = new int[]{x, y, z};
                        }
                    }
                }
            }
        }
        if (found == null) return "No chest found in your stall. Place a chest (or barrel) inside it and try again.";
        registerChest(s.index, me, world.getName(), found);
        return "Your stall chest is set. Put what you sell in it, then /market price <item> <price> (/market stock lists what's inside).";
    }

    private static void registerChest(int index, String owner, String worldName, int[] pos) {
        synchronized (LOCK) {
            Stall s = live(index);
            if (s == null || !s.owner.equals(owner)) return;
            s.chest = pos.clone();
            s.chestWorld = worldName;
        }
        saveAsync();
    }

    /** Reads a stall's chest; null if it isn't set, in another world or not loaded. World thread of {@code world}. */
    @Nullable
    static Map<String, Integer> stock(@Nonnull Stall s, @Nonnull World world) {
        if (s.chest == null || s.chestWorld == null || !s.chestWorld.equals(world.getName())) return null;
        SimpleItemContainer c = ChestAccess.container(world, s.chest[0], s.chest[1], s.chest[2]);
        Map<String, Integer> in = c == null ? null : ChestAccess.contents(c);
        if (in != null) in.remove(com.skyislands.licence.IslandLicences.ITEM);   // Pull #17: licences are never for sale
        return in;
    }

    /** /market stock: what's in the owner's stall chest, numbered (the numbers work in /market price). */
    @Nonnull
    static List<String> stockText(@Nonnull PlayerRef player, @Nonnull World world) {
        List<String> out = new ArrayList<>();
        Stall s = pickOwn(player, player.getUuid().toString());
        if (s == null) {
            out.add("You don't have a stall. /market claim takes one.");
            return out;
        }
        List<Map.Entry<String, Integer>> list = sortedStock(s, world);
        if (list == null) {
            out.add(s.chest == null ? "Your stall has no chest yet: place one in it and open it (or /market chest)."
                    : "Your stall chest can't be read from here. Go to your stall and try again.");
            return out;
        }
        out.add("=== Stall #" + (s.index + 1) + " chest ===");
        if (list.isEmpty()) out.add("Empty. Put items in it to sell them.");
        for (int i = 0; i < list.size(); i++) {
            var e = list.get(i);
            Long price = s.prices.get(e.getKey());
            out.add((i + 1) + ". " + pretty(e.getKey()) + " x " + e.getValue() + "  ("
                    + (price == null ? "not for sale" : currency.format(price) + " each") + ")  id " + e.getKey());
        }
        for (var e : s.prices.entrySet()) {
            boolean inChest = false;
            for (var x : list) if (x.getKey().equals(e.getKey())) inChest = true;
            if (!inChest) out.add("- " + pretty(e.getKey()) + ": " + currency.format(e.getValue()) + " each, sold out");
        }
        out.add("Set a price: /market price <number or item id> <price>. Stop selling: /market unprice <number or item id>.");
        return out;
    }

    @Nullable
    private static List<Map.Entry<String, Integer>> sortedStock(Stall s, World world) {
        Map<String, Integer> in = stock(s, world);
        if (in == null) return null;
        List<Map.Entry<String, Integer>> list = new ArrayList<>(new TreeMap<>(in).entrySet());
        return list;
    }

    /** Resolves "3" (a /market stock number), an exact item id, or an id typed in another case. */
    @Nullable
    private static String resolveItem(String arg, Stall s, World world) {
        String a = arg.trim();
        List<Map.Entry<String, Integer>> list = sortedStock(s, world);
        try {
            int n = Integer.parseInt(a);
            if (list != null && n >= 1 && n <= list.size()) return list.get(n - 1).getKey();
            return null;
        } catch (NumberFormatException ignored) {
            // an id
        }
        if (s.prices.containsKey(a)) return a;
        if (list != null) for (var e : list) if (e.getKey().equalsIgnoreCase(a)) return e.getKey();
        for (String k : s.prices.keySet()) if (k.equalsIgnoreCase(a)) return k;
        return itemExists(a) && !a.isEmpty() ? a : null;
    }

    /** /market price */
    @Nonnull
    static String setPrice(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull String itemArg, int price) {
        return setPrice(player, world, itemArg, price, -1);
    }

    @Nonnull
    static String setPrice(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull String itemArg, int price, int index) {
        String me = player.getUuid().toString();
        Stall s = pickOwn(player, me, index);
        if (s == null) return "You don't have a stall. /market claim takes one.";
        if (price < 1 || price > MAX_PRICE) return "Price must be between 1 and " + MAX_PRICE + ".";
        String item = resolveItem(itemArg, s, world);
        if (item == null) return "Unknown item \"" + itemArg + "\". Use a number from /market stock, or the item's id.";
        synchronized (LOCK) {
            Stall live = live(s.index);
            if (live == null || !live.owner.equals(me)) return "You don't have that stall any more.";
            if (!live.prices.containsKey(item) && live.prices.size() >= MAX_OFFERS) return "A stall can have at most " + MAX_OFFERS + " offers.";
            live.prices.put(item, (long) price);
        }
        saveAsync();
        return pretty(item) + " now sells for " + currency.format(price) + " each at stall #" + (s.index + 1) + ".";
    }

    /** /market unprice */
    @Nonnull
    static String removePrice(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull String itemArg) {
        return removePrice(player, world, itemArg, -1);
    }

    @Nonnull
    static String removePrice(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull String itemArg, int index) {
        String me = player.getUuid().toString();
        Stall s = pickOwn(player, me, index);
        if (s == null) return "You don't have a stall.";
        String item = resolveItem(itemArg, s, world);
        boolean removed;
        synchronized (LOCK) {
            Stall live = live(s.index);
            removed = live != null && live.owner.equals(me) && item != null && live.prices.remove(item) != null;
        }
        if (!removed) return "That item isn't for sale at your stall.";
        saveAsync();
        return pretty(item) + " is no longer for sale.";
    }

    /** /market npc: the keeper stands where the owner stands (inside their stall). */
    @Nonnull
    static String setNpcSpot(@Nonnull PlayerRef player) {
        return setNpcSpot(player, -1);
    }

    @Nonnull
    static String setNpcSpot(@Nonnull PlayerRef player, int index) {
        String me = player.getUuid().toString();
        StallGrid g = grid;
        Stall s = pickOwn(player, me, index);
        double[] pos = position(player);
        if (s == null || g == null) return "You don't have a stall.";
        if (pos == null || g.indexAt((int) Math.floor(pos[0]), (int) Math.floor(pos[2])) != s.index) {
            return "Stand in your stall where the keeper should be.";
        }
        synchronized (LOCK) {
            Stall live = live(s.index);
            if (live == null) return "You don't have that stall any more.";
            live.npc = pos.clone();
        }
        saveAsync();
        removeNpc(s.index);
        return "Your stall keeper will stand here.";
    }

    /** Which stall /market shop (no number) means: the one you're in, else the nearest within shopRange. */
    static int stallNear(@Nonnull PlayerRef player) {
        StallGrid g = grid;
        double[] pos = position(player);
        if (g == null || pos == null) return -1;
        int here = g.indexAt((int) Math.floor(pos[0]), (int) Math.floor(pos[2]));
        if (here >= 0) return here;
        int best = -1;
        double bd = cfg.shopRange + 0.001;
        synchronized (LOCK) {
            for (Stall s : state.stalls) {
                double d = g.distance(s.index, pos[0], pos[2]);
                if (d < bd) {
                    bd = d;
                    best = s.index;
                }
            }
        }
        return best;
    }

    /** /market earnings: starts paying out pending money; the text to show now. The owner is told when it's done. */
    @Nonnull
    static String earnings(@Nonnull PlayerRef player) {
        deliverNotes(player);
        String me = player.getUuid().toString();
        long owed;
        synchronized (LOCK) {
            owed = state.pending.getOrDefault(me, 0L);
        }
        if (owed <= 0) return "No earnings waiting.";
        if (!currency.enabled()) return currency.format(owed) + " from your stall sales is waiting (paid out once buying opens).";
        payOut(player);
        return "Paying out " + currency.format(owed) + " from your stall sales...";
    }

    /** Pull #38: "25 coins", or "" for none. */
    @Nonnull
    public static String coins(long amount) {
        return amount <= 0 ? "" : currency.format(amount);
    }

    /** Pull #38: the coins that come with the daily reward, 0 while there is no money on the server. */
    public static long dayCoins() {
        return currency.enabled() ? cfg.coinsPerDay : 0;
    }

    /** Pull #38: the coins of a bounty with this many points, 0 while there is no money on the server. */
    public static long bountyCoins(int points) {
        return currency.enabled() ? (long) cfg.coinsPerBountyPoint * Math.max(0, points) : 0;
    }

    /** Draft 21: the coins of the first vote of the week, 0 while there is no money on the server. */
    public static long voteCoins() {
        return currency.enabled() ? cfg.coinsPerVote : 0;
    }

    /** Draft 21: the Sky Renown of the first vote of the week. */
    public static int voteRenown() {
        return cfg.renownPerVote;
    }

    /** Pull #38: coins somebody earned with something they did. One that fails waits with their stall money and is tried again. Any thread. */
    public static void earn(@Nonnull PlayerRef player, long amount, @Nonnull String what) {
        if (amount <= 0) return;
        pay(player.getUuid(), player.getUsername(), amount, what).whenComplete((ok, err) -> {
            if (!(err == null && Boolean.TRUE.equals(ok))) addPending(player.getUuid().toString(), amount);
        });
    }

    /** Pull #38: the player stands on the market island. */
    static boolean atMarket(@Nonnull PlayerRef player, @Nonnull World world) {
        IslandPlot p = plot();
        double[] at = position(player);
        IslandPlot now = here();   // Pull #58: the island the market moved to counts too
        if (now != null && at != null && IslandService.isSkyWorld(world) && IslandProtection.inClaim(now, (int) Math.floor(at[0]), (int) Math.floor(at[2]))) return true;
        return p != null && at != null && IslandService.isSkyWorld(world)
                && Math.hypot(at[0] - p.centerWorldX(), at[2] - p.centerWorldZ()) <= p.islandWidth() / 2.0 + 30;
    }

    /** Pull #38: buys one animal egg from the server's egg shop. Paid like a stall item, only nobody gets the money. World thread. */
    @Nonnull
    static String buyEgg(@Nonnull PlayerRef buyer, @Nonnull Ref<EntityStore> ref, @Nonnull World world, @Nonnull com.skyislands.eggs.AnimalEggs.Egg egg,
                         long shownPrice, @Nonnull Consumer<String> told) {
        if (!currency.enabled()) return "Buying opens soon.";
        if (!atMarket(buyer, world)) return "Go to the " + ISLAND + " to buy an egg.";
        long price = eggPrice(egg);
        if (price <= 0) return "That item isn't for sale any more.";
        if (price != shownPrice) return "The price just changed to " + currency.format(price) + ". Check and buy again.";
        if (!com.skyislands.eggs.AnimalEggs.room(ref, egg)) return "Your inventory is full.";
        return charge(buyer, world, price, pretty(egg.item()), told, (paid, late) -> {
            if (!paid) {
                told.accept("You don't have " + currency.format(price) + ", or the payment didn't go through. Nothing was taken.");
                return;
            }
            Sale sale = new Sale(() -> {
            }, () -> refund(buyer.getUuid(), buyer.getUsername(), price));
            String answer;
            try {
                if (late) {
                    answer = "The payment came back too late, so nothing was bought. It has been given back to you.";
                } else if (ref.isValid() && com.skyislands.eggs.AnimalEggs.sell(ref, egg)) {
                    sale.given();
                    answer = "Bought 1 " + pretty(egg.item()) + " for " + currency.format(price) + ".";
                    LOG.at(Level.INFO).log("[SkyIslands] Egg shop: " + buyer.getUsername() + " bought 1 " + egg.item() + " for " + currency.format(price));
                    refreshBalance(buyer.getUuid());
                    com.skyislands.util.Bursts.on(buyer, com.skyislands.util.Bursts.GOLD);
                } else {
                    answer = "Your inventory is full. Your money was given back.";
                }
            } catch (Throwable t) {
                LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Egg shop: a purchase of " + buyer.getUsername() + " stopped halfway");
                answer = "Something went wrong with this purchase. Your money was given back.";
            }
            sale.undo();   // nothing when the egg was given
            told.accept(answer);
        });
    }

    // ------------------------------------------------------------------ job 98: the ten shops

    /** An admin's file with a mistake in it never closes the shops: they keep the list they had, or the mod's own. */
    private static void loadShops() {
        try {
            shops = SkyShops.load(dataDir);
        } catch (java.io.IOException e) {
            LOG.at(Level.WARNING).log("[SkyIslands] " + e.getMessage() + ". The shops keep the list they had.");
            try {
                if (shops == null) shops = SkyShops.load(null);
            } catch (java.io.IOException worse) {
                LOG.at(Level.WARNING).withCause(worse).log("[SkyIslands] The shops of the Sky Market are closed");
            }
        }
    }

    /** Null when even the mod's own list can't be read. */
    @Nullable
    public static SkyShops shops() {
        return shops;
    }

    /** Coins the shops may still pay this player today. */
    static int shopCoinsLeft(@Nonnull UUID who) {
        SkyShops all = shops;
        if (all == null) return 0;
        synchronized (LOCK) {
            return all.left(java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString().equals(state.soldDay) ? state.sold.getOrDefault(who.toString(), 0L) : 0);
        }
    }

    @Nullable
    private static com.hypixel.hytale.server.core.inventory.container.ItemContainer bag(@Nonnull Ref<EntityStore> ref) {
        if (!ref.isValid()) return null;
        Player p = ref.getStore().getComponent(ref, Player.getComponentType());
        return p == null || p.getInventory() == null ? null : p.getInventory().getCombinedHotbarFirst();
    }

    /** How many of this item are in the bag. World thread. */
    static int inBag(@Nonnull Ref<EntityStore> ref, @Nonnull String item) {
        var bag = bag(ref);
        return bag == null ? 0 : bag.countItemStacks(s -> item.equals(s.getItemId()));
    }

    /** "3 Bread", "Oak Table". */
    static String some(@Nonnull SkyShops.Good g) {
        return g.amount() == 1 ? pretty(g.item()) : g.amount() + " " + pretty(g.item());
    }

    /** Buys from one of the ten shops. Paid like an egg: nobody gets the money. World thread. */
    static String buyGood(@Nonnull PlayerRef buyer, @Nonnull Ref<EntityStore> ref, @Nonnull World world, @Nonnull SkyShops.Good g, long shownPrice, @Nonnull Consumer<String> told) {
        if (!currency.enabled()) return "Buying opens soon.";
        if (!atMarket(buyer, world)) return "Go to the " + ISLAND + " to buy and sell.";
        long price = g.buy();
        if (price <= 0 || !itemExists(g.item())) return "That item isn't for sale any more.";
        if (price != shownPrice) return "The price just changed to " + currency.format(price) + ". Check and buy again.";
        var bag = bag(ref);
        if (bag == null || !bag.canAddItemStack(new ItemStack(g.item(), g.amount()))) return "Your inventory is full.";
        return charge(buyer, world, price, some(g), told, (paid, late) -> {
            if (!paid) {
                told.accept("You don't have " + currency.format(price) + ", or the payment didn't go through. Nothing was taken.");
                return;
            }
            Sale sale = new Sale(() -> {
            }, () -> refund(buyer.getUuid(), buyer.getUsername(), price));
            String answer;
            try {
                var now = bag(ref);
                ItemStack stack = new ItemStack(g.item(), g.amount());
                if (late) {
                    answer = "The payment came back too late, so nothing was bought. It has been given back to you.";
                } else if (now != null && now.canAddItemStack(stack) && given(Player.giveItem(stack, ref, ref.getStore()))) {
                    sale.given();
                    answer = "Bought " + some(g) + " for " + currency.format(price) + ".";
                    LOG.at(Level.INFO).log("[SkyIslands] Shop: " + buyer.getUsername() + " bought " + g.amount() + " " + g.item() + " for " + currency.format(price));
                    refreshBalance(buyer.getUuid());
                } else {
                    answer = "Your inventory is full. Your money was given back.";
                }
            } catch (Throwable t) {
                LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Shop: a purchase of " + buyer.getUsername() + " stopped halfway");
                answer = "Something went wrong with this purchase. Your money was given back.";
            }
            sale.undo();   // nothing when the goods were given
            told.accept(answer);
        });
    }

    private static boolean given(@Nullable com.hypixel.hytale.server.core.inventory.transaction.ItemStackTransaction tx) {
        return tx != null && tx.succeeded();
    }

    /** Sells to one of the ten shops: the goods leave the bag first, then the coins come. World thread. */
    static String sellGood(@Nonnull PlayerRef seller, @Nonnull Ref<EntityStore> ref, @Nonnull World world, @Nonnull SkyShops.Good g, long shownPrice) {
        if (!currency.enabled()) return "Buying opens soon.";
        if (!atMarket(seller, world)) return "Go to the " + ISLAND + " to buy and sell.";
        long price = g.sell();
        if (price <= 0) return "This shop doesn't buy that.";
        if (price != shownPrice) return "The price just changed to " + currency.format(price) + ". Check and sell again.";
        if (inBag(ref, g.item()) < g.amount()) return "You don't have " + some(g) + ".";
        String me = seller.getUuid().toString(), today = java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString();
        SkyShops all = shops;
        var bag = bag(ref);
        if (all == null || bag == null) return "Your inventory isn't available right now.";
        synchronized (LOCK) {
            if (!today.equals(state.soldDay)) {
                state.soldDay = today;
                state.sold.clear();
            }
            if (price > all.left(state.sold.getOrDefault(me, 0L))) return "The shops have paid you enough for today. Come back tomorrow.";
            if (!com.skyislands.economy.Bounties.take(bag, g.item(), g.amount())) return "You don't have " + some(g) + ".";
            state.sold.merge(me, price, Long::sum);
        }
        saveAsync();
        earn(seller, price, "sold " + g.amount() + " " + g.item() + " to a shop");
        LOG.at(Level.INFO).log("[SkyIslands] Shop: " + seller.getUsername() + " sold " + g.amount() + " " + g.item() + " for " + currency.format(price));
        refreshBalance(seller.getUuid());
        return "Sold " + some(g) + " for " + currency.format(price) + ".";
    }

    /** Pull #38: what an egg costs, 0 = not for sale. */
    static long eggPrice(@Nonnull com.skyislands.eggs.AnimalEggs.Egg egg) {
        return Math.max(0, cfg.eggPrices.getOrDefault(egg.name(), 0));
    }

    /** Adds money the market owes someone (a real failure: a refund or payment that didn't go through). */
    private static void addPending(@Nonnull String who, long amount) {
        synchronized (LOCK) {
            state.pending.merge(who, amount, Long::sum);
        }
        saveAsync();
    }

    /**
     * Pays the owner's pending earnings. The amount leaves "pending" while the payment is on its way. Only a real
     * failure puts it back; a payment that is only slow to answer is waited for, so it is never paid twice.
     * Tells the owner when it's paid. Does not block: safe on any thread.
     */
    private static void payOut(@Nonnull PlayerRef owner) {
        if (!currency.enabled()) return;
        UUID id = owner.getUuid();
        String me = id.toString();
        long owed;
        synchronized (LOCK) {
            owed = state.pending.getOrDefault(me, 0L);
            if (owed <= 0) return;
            state.pending.remove(me);
        }
        pay(id, owner.getUsername(), owed, "stall earnings").whenComplete((ok, err) -> {
            if (err == null && Boolean.TRUE.equals(ok)) {
                saveAsync();
                com.skyislands.social.Notice.COIN.show(owner, "Paid out " + currency.format(owed) + " from your stall sales.");
            } else {
                addPending(me, owed);   // a real failure: it waits and is tried again
            }
        });
    }

    /** Gives money back to a buyer. A refund that fails goes to the buyer's pending earnings (tried again later). */
    private static void refund(@Nonnull UUID who, @Nonnull String name, long amount) {
        pay(who, name, amount, "a refund").whenComplete((ok, err) -> {
            if (!(err == null && Boolean.TRUE.equals(ok))) addPending(who.toString(), amount);
        });
    }

    /**
     * Every payment to a player goes through here. Never throws. One that has no answer after 2 minutes is written to the
     * log with the player and the amount, so staff can check it; it isn't paid again by itself, or it could be paid twice.
     */
    private static CompletableFuture<Boolean> pay(@Nonnull UUID who, @Nonnull String name, long amount, @Nonnull String what) {
        CompletableFuture<Boolean> f = Sale.start(() -> currency.deposit(who, amount));
        Sale.ifSilent(f, SILENT_MS, () -> silent("paying " + what + " to", name, who, amount));
        return f;
    }

    private static void silent(String what, String name, UUID who, long amount) {
        LOG.at(Level.WARNING).log("[SkyIslands] Market: no answer after 2 minutes, " + what + " " + name + " (" + who + "): "
                + currency.format(amount) + ". Check their balance.");
    }

    private static void deliverNotes(PlayerRef player) {
        List<String> notes;
        synchronized (LOCK) {
            notes = state.notes.remove(player.getUuid().toString());
        }
        if (notes == null || notes.isEmpty()) return;
        saveAsync();
        player.sendMessage(com.skyislands.social.Fr.raw(player, PREFIX + "While you were away, your stall sold:").color(com.skyislands.social.Tone.NEWS.hex));
        for (String n : notes) player.sendMessage(com.skyislands.social.Fr.raw(player, "  " + n));
    }

    // ------------------------------------------------------------------ balances (never waited for on a world thread)

    /** Last balance read per player, for the shop page's hint. Refreshed in the background. */
    private static final Map<UUID, Long> BALANCES = new ConcurrentHashMap<>();

    /** Reads the balance in the background; the next page open shows it. Any thread. */
    static void refreshBalance(@Nonnull UUID who) {
        currency.balance(who).whenComplete((b, err) -> {
            if (err == null && b != null && b >= 0) BALANCES.put(who, b);
            else BALANCES.remove(who);
        });
    }

    /** The last balance read, or -1 when unknown. Any thread. */
    static long cachedBalance(@Nonnull UUID who) {
        return BALANCES.getOrDefault(who, -1L);
    }

    // ------------------------------------------------------------------ buying (world thread, from the shop page)

    /** Buyers with a purchase still running (each has its own mark): a second click waits, so one click never pays twice. */
    private static final Map<UUID, Object> BUYING = new ConcurrentHashMap<>();

    /** A payment without an answer for this long is logged, and its buyer may buy again. */
    static final long SILENT_MS = 120_000L;

    /** After this long the buyer is told the payment is still being checked. Nothing is cancelled. */
    static final long PAY_WAIT_MS = 10_000L;

    /**
     * Buys one item from a stall. The buyer pays, the item moves from the stall chest to the buyer, the money goes
     * to the owner (or waits as pending earnings). Returns at once with the first status line. The result comes
     * later through {@code told} (on a world thread of the buyer's world).
     *
     * <p>Nothing is handed out unless the payment really went through. A payment that comes back late is given
     * back, not used. The item is only given on the buyer's world thread; a failed give is refunded.
     */
    @Nonnull
    static String buy(@Nonnull PlayerRef buyer, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
                      int index, @Nonnull String item, long shownPrice, @Nonnull Consumer<String> told) {
        if (!currency.enabled()) return "Buying opens soon.";
        Stall s = stall(index);
        if (s == null) return "That stall is free now.";
        UUID me = buyer.getUuid();
        if (s.owner.equals(me.toString())) return "That's your own stall.";
        if (BUYING.containsKey(me)) return "Your last purchase is still running. Wait a moment.";
        Long price = s.prices.get(item);
        if (price == null) return "That item isn't for sale any more.";
        if (price != shownPrice) return "The price just changed to " + currency.format(price) + ". Check and buy again.";
        World world = store.getExternalData().getWorld();
        if (s.chest == null || s.chestWorld == null || !s.chestWorld.equals(world.getName())) {
            return "Go to the " + ISLAND + " to buy from this stall.";
        }
        SimpleItemContainer chest = ChestAccess.container(world, s.chest[0], s.chest[1], s.chest[2]);
        if (chest == null) return "The stall's chest can't be reached from here. Walk closer.";
        Map<String, Integer> in = ChestAccess.contents(chest);
        if (in == null || in.getOrDefault(item, 0) < 1) return "Sold out.";
        Player p = store.getComponent(ref, Player.getComponentType());
        if (p == null || p.getInventory() == null) return "Your inventory isn't available right now.";
        if (!p.getInventory().getCombinedHotbarFirst().canAddItemStack(new ItemStack(item, 1))) return "Your inventory is full.";
        String seller = s.owner;
        return charge(buyer, world, price, pretty(item), told, (paid, late) -> finishBuy(buyer, ref, store, world, index, item, price, seller, paid, late, told));
    }

    /**
     * Takes the money for one purchase, one at a time per player. Returns at once with the first status line; {@code finish}
     * (was it paid, did it come too late) runs on the thread of {@code world}, and has to give the money back if it isn't used.
     */
    @Nonnull
    private static String charge(@Nonnull PlayerRef buyer, @Nonnull World world, long price, @Nonnull String what,
                                 @Nonnull Consumer<String> told, @Nonnull java.util.function.BiConsumer<Boolean, Boolean> finish) {
        UUID me = buyer.getUuid();
        Object mark = new Object();
        if (BUYING.putIfAbsent(me, mark) != null) return "Your last purchase is still running. Wait a moment.";

        Consumer<String> safeTold = msg -> {
            try {
                world.execute(() -> told.accept(msg));
            } catch (RuntimeException ignored) {
                // world shutting down
            }
        };
        AtomicBoolean late = new AtomicBoolean();
        CompletableFuture<Boolean> take;
        try {
            take = currency.withdraw(me, price);
        } catch (RuntimeException | LinkageError e) {
            BUYING.remove(me, mark);
            return "Payment didn't go through. Nothing was taken.";
        }
        // a slow answer is not a failure: the purchase waits for it, and the buyer is told it is still being checked
        CompletableFuture.delayedExecutor(PAY_WAIT_MS, TimeUnit.MILLISECONDS).execute(() -> {
            if (!take.isDone()) {
                late.set(true);
                safeTold.accept("EssentialsPlus is slow to answer. If the payment goes through late, it is given back.");
            }
        });
        Sale.ifSilent(take, SILENT_MS, () -> {
            late.set(true);
            BUYING.remove(me, mark);   // the buyer isn't locked out for good; a late payment is still given back
            silent("taking money from", buyer.getUsername(), me, price);
        });
        take.whenComplete((paid, err) -> {
            boolean ok = err == null && Boolean.TRUE.equals(paid);
            try {
                world.execute(() -> {
                    try {
                        finish.accept(ok, late.get());
                    } finally {
                        BUYING.remove(me, mark);
                    }
                });
            } catch (RuntimeException e) {
                // world shutting down: the money can't be used, so it goes back
                if (ok) refund(me, buyer.getUsername(), price);
                BUYING.remove(me, mark);
            }
        });
        return "Paying " + currency.format(price) + " for 1 " + what + "...";
    }

    /**
     * World thread of {@code world}: the payment answered. Gives the item (or puts everything back) and tells the buyer.
     * {@code seller} and {@code price} are what the buyer agreed to: a stall that changed hands or price meanwhile sells
     * nothing.
     */
    private static void finishBuy(PlayerRef buyer, Ref<EntityStore> ref, Store<EntityStore> store, World world, int index,
                                  String item, long price, String seller, boolean paid, boolean late, Consumer<String> told) {
        UUID me = buyer.getUuid();
        if (!paid) {
            told.accept("You don't have " + currency.format(price) + ", or the payment didn't go through. Nothing was taken.");
            return;
        }
        SimpleItemContainer[] chest = {null};
        Sale sale = new Sale(() -> putBack(chest[0], item, index), () -> refund(me, buyer.getUsername(), price));
        String answer;
        try {
            answer = late ? "The payment came back too late, so nothing was bought. It has been given back to you."
                    : hand(buyer, ref, store, world, index, item, price, seller, chest, sale);
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Market: a purchase of " + buyer.getUsername() + " at stall #" + (index + 1) + " stopped halfway");
            answer = "Something went wrong with this purchase. Your money was given back.";
        }
        if (answer != null) {
            sale.undo();
        } else {
            answer = "Bought 1 " + pretty(item) + " for " + currency.format(price) + ".";
            paySeller(buyer.getUsername() + " bought 1 " + pretty(item) + " for " + currency.format(price) + ".", seller, price, index);
            refreshBalance(me);
            com.skyislands.util.Bursts.on(buyer, com.skyislands.util.Bursts.GOLD);   // only a picture, after the money and the item are done
        }
        told.accept(answer);
    }

    private static void putBack(SimpleItemContainer chest, String item, int index) {
        boolean back = false;
        try {
            back = chest != null && ChestAccess.put(chest, new ItemStack(item, 1));
        } catch (RuntimeException | LinkageError e) {
            // told below
        }
        if (!back) LOG.at(Level.WARNING).log("[SkyIslands] Market: sale undo could not put 1 x " + item + " back in stall #" + (index + 1));
    }

    /** From the chest to the buyer. Null when the buyer has it, else why not; the caller then undoes the sale. */
    private static String hand(PlayerRef buyer, Ref<EntityStore> ref, Store<EntityStore> store, World world, int index, String item,
                               long price, String seller, SimpleItemContainer[] chest, Sale sale) {
        Stall s = stall(index);
        if (s == null || !seller.equals(s.owner) || !Long.valueOf(price).equals(s.prices.get(item))) {
            return "The stall changed while you were paying. Your money was given back.";
        }
        chest[0] = s.chest == null || !world.getName().equals(s.chestWorld) ? null : ChestAccess.container(world, s.chest[0], s.chest[1], s.chest[2]);
        if (chest[0] == null) return "The stall's chest can't be reached from here. Walk closer. Your money was given back.";
        if (!ChestAccess.take(chest[0], item, 1)) return "Sold out. Your money was given back.";
        sale.taken();
        ChestAccess.markDirty(world, s.chest[0], s.chest[1], s.chest[2]);
        Player p = ref.isValid() ? store.getComponent(ref, Player.getComponentType()) : null;
        if (p == null || p.getInventory() == null) return "Your inventory isn't available right now. Your money was given back.";
        var tx = Player.giveItem(new ItemStack(item, 1), ref, store);
        if (tx == null || !tx.succeeded()) return "Your inventory is full. Your money was given back.";
        sale.given();
        return null;
    }

    /** The owner: paid now if online, else kept as pending earnings. The buyer has the item, so nothing here may stop the sale. */
    private static void paySeller(String line, String seller, long price, int index) {
        PlayerRef owner = null;
        try {
            owner = Universe.get().getPlayer(UUID.fromString(seller));
        } catch (RuntimeException ignored) {
            // offline
        }
        if (owner == null) {
            synchronized (LOCK) {
                state.pending.merge(seller, price, Long::sum);
                List<String> notes = state.notes.computeIfAbsent(seller, k -> new ArrayList<>());
                notes.add(line);
                while (notes.size() > MAX_NOTES) notes.removeFirst();
            }
            saveAsync();
        } else {
            PlayerRef o = owner;
            pay(o.getUuid(), o.getUsername(), price, "a stall sale").whenComplete((ok, err) -> {
                boolean done = err == null && Boolean.TRUE.equals(ok);
                if (!done) addPending(seller, price);
                com.skyislands.social.Notice.COIN.show(o, "Stall sale: " + line + (done ? "" : " (kept for you: /market earnings)"));
            });
        }
        LOG.at(Level.INFO).log("[SkyIslands] Market sale at stall #" + (index + 1) + ": " + line);
        try {
            com.skyislands.social.Stats.marketSale(seller);   // batch 11: Merchant achievement
        } catch (RuntimeException e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Market: the sale isn't counted for the achievement");
        }
    }

    // ------------------------------------------------------------------ world work

    /** Two-high posts on the stall's four corners, a copper pipe on a gold foot since Pull #27 (best effort: skipped where chunks aren't loaded). */
    private static void placeCornerPosts(World world, StallGrid g, int index) {
        int[] b = g.bounds(index);
        Integer plaza = HubService.plazaY(world.getName());
        int hint = plaza != null ? plaza : (int) Math.floor(ShaperCacheSafe.spawnY(plot()));
        int foot = com.skyislands.util.Builds.id(com.skyislands.util.Clockwork.Part.GOLD), pipe = com.skyislands.util.Builds.id(com.skyislands.util.Clockwork.Part.PIPE);
        if (foot <= 0 || pipe <= 0) return;
        int[][] corners = {{b[0], b[1]}, {b[2], b[1]}, {b[0], b[3]}, {b[2], b[3]}};
        var cs = world.getChunkStore();
        for (int[] c : corners) {
            int gy = PortalFrames.groundY(cs, c[0], c[1], hint + 24, hint - 24);
            if (gy == PortalFrames.UNLOADED || gy == PortalFrames.NONE) continue;
            if (PortalFrames.blockAt(cs, c[0], gy + 1, c[1]) != 0) continue;   // something already there
            PortalFrames.setAt(cs, c[0], gy + 1, c[1], foot);
            if (PortalFrames.blockAt(cs, c[0], gy + 2, c[1]) == 0) PortalFrames.setAt(cs, c[0], gy + 2, c[1], pipe);
        }
    }

    /** Small helper so a missing shaper never breaks a command. */
    private static final class ShaperCacheSafe {
        static double spawnY(@Nullable IslandPlot p) {
            if (p == null) return 100;
            try {
                return ShaperCache.get(p).spawnPoint()[1] - 2;
            } catch (RuntimeException e) {
                return p.topElevationY();
            }
        }
    }

    private static void tickSafe() {
        try {
            tick();
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Market tick failed");
        }
    }

    private static void tick() {
        if (service == null || Universe.get() == null) return;
        StallGrid g = ensureGrid();
        long now = System.currentTimeMillis();
        // owners online: last seen, notes, payouts
        List<PlayerRef> online = new ArrayList<>(Universe.get().getPlayers());
        Map<String, PlayerRef> byId = new HashMap<>();
        for (PlayerRef pr : online) byId.put(pr.getUuid().toString(), pr);
        List<PlayerRef> toServe = new ArrayList<>();
        boolean dirty = false;
        synchronized (LOCK) {
            for (Stall s : state.stalls) {
                PlayerRef pr = byId.get(s.owner);
                if (pr != null) {
                    if (now - s.lastSeen > 60_000L) dirty = true;
                    s.lastSeen = now;
                    if (!pr.getUsername().equals(s.ownerName)) {
                        s.ownerName = pr.getUsername();
                        dirty = true;
                    }
                }
            }
            for (String id : state.notes.keySet()) if (byId.containsKey(id)) toServe.add(byId.get(id));
            if (currency.enabled()) {
                for (String id : state.pending.keySet()) {
                    PlayerRef pr = byId.get(id);
                    if (pr != null && !toServe.contains(pr)) toServe.add(pr);
                }
            }
            if (cfg.releaseAfterDaysOffline > 0) {
                long limit = cfg.releaseAfterDaysOffline * 86_400_000L;
                List<Stall> gone = new ArrayList<>();
                for (Stall s : state.stalls) if (!byId.containsKey(s.owner) && now - s.lastSeen > limit) gone.add(s);
                for (Stall s : gone) {
                    state.stalls.remove(s);
                    LOG.at(Level.INFO).log("[SkyIslands] Market: stall #" + (s.index + 1) + " of " + s.ownerName
                            + " released (offline " + cfg.releaseAfterDaysOffline + "+ days).");
                    NPC_KEY.remove(s.index);
                }
                if (!gone.isEmpty()) {
                    rebuildOwners();
                    dirty = true;
                }
            }
        }
        if (dirty) saveAsync();
        for (PlayerRef pr : toServe) {
            World w = Universe.get().getWorld(pr.getWorldUuid());
            if (w == null) continue;
            try {
                w.execute(() -> {
                    try {
                        deliverNotes(pr);
                        long owed;
                        synchronized (LOCK) {
                            owed = state.pending.getOrDefault(pr.getUuid().toString(), 0L);
                        }
                        if (owed > 0) payOut(pr);   // tells the owner itself when it's paid
                    } catch (Throwable t) {
                        LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Market payout failed");
                    }
                });
            } catch (RuntimeException ignored) {
                // world gone
            }
        }
        // keepers, in the current sky world only (where the market island stands)
        World sky = IslandService.currentSkyWorld();
        IslandPlot p = plot();
        if (g == null || sky == null || p == null || !p.built() || sky.getPlayerCount() == 0) return;
        if (npcWorld != null && !npcWorld.equals(sky.getName())) despawnAllNpcs();
        if (BUSY.putIfAbsent(sky.getName(), Boolean.TRUE) != null) return;
        List<Stall> stalls = allStalls();
        try {
            sky.execute(() -> {
                try {
                    npcTick(sky, g, stalls);
                } catch (Throwable t) {
                    LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Market keeper tick failed");
                } finally {
                    BUSY.remove(sky.getName());
                }
            });
        } catch (RuntimeException e) {
            BUSY.remove(sky.getName());
        }
    }

    /** World thread: spawn missing keepers near players, remove keepers of freed / moved stalls. */
    private static void npcTick(World w, StallGrid g, List<Stall> stalls) {
        npcWorld = w.getName();
        Store<EntityStore> store = w.getEntityStore().getStore();
        Map<Integer, Stall> byIndex = new HashMap<>();
        for (Stall s : stalls) byIndex.put(s.index, s);
        for (Integer idx : new ArrayList<>(NPCS.keySet())) {
            Stall s = byIndex.get(idx);
            if (s == null || !key(s).equals(NPC_KEY.get(idx))) removeNpcNow(store, idx);
        }
        long now = System.currentTimeMillis();
        Integer plaza = HubService.plazaY(w.getName());
        for (Stall s : stalls) {
            Ref<EntityStore> r = NPCS.get(s.index);
            if (r != null && r.isValid()) continue;
            if (now < NPC_NEXT_TRY.getOrDefault(s.index, 0L)) continue;
            double[] c = g.centre(s.index);
            double x = s.npc != null ? s.npc[0] : c[0], z = s.npc != null ? s.npc[2] : c[1];
            if (!anyPlayerNear(w, x, z, cfg.npcRange)) continue;
            NPC_NEXT_TRY.put(s.index, now + NPC_RETRY_MS);
            double y;
            if (s.npc != null) {
                y = s.npc[1];
            } else {
                int hint = plaza != null ? plaza : (int) Math.floor(ShaperCacheSafe.spawnY(plot()));
                int gy = PortalFrames.groundY(w.getChunkStore(), (int) Math.floor(x), (int) Math.floor(z), hint + 24, hint - 24);
                if (gy == PortalFrames.UNLOADED) continue;
                y = (gy == PortalFrames.NONE ? hint : gy) + 1;
            }
            // Pull #14 (item 2): hand-made stalls already say "Stall #3: Poluxa" over their sign, so their keeper
            // gets no second name plate
            Ref<EntityStore> spawned = spawnKeeper(store, new Vector3d(x, y, z),
                    StallSetup.rects().isEmpty() ? s.ownerName + "'s Stall #" + (s.index + 1) : null);
            if (spawned != null) {
                NPCS.put(s.index, spawned);
                NPC_KEY.put(s.index, key(s));
            }
        }
    }

    private static String key(Stall s) {
        return s.owner + "|" + s.ownerName + "|" + (s.npc == null ? "c" : s.npc[0] + "," + s.npc[1] + "," + s.npc[2]);
    }

    private static boolean anyPlayerNear(World w, double x, double z, double range) {
        for (PlayerRef p : new ArrayList<PlayerRef>(w.getPlayerRefs())) {
            double[] v = position(p);
            if (v == null) continue;
            double dx = v[0] - x, dz = v[2] - z;
            if (dx * dx + dz * dz <= range * range) return true;
        }
        return false;
    }

    @Nullable
    private static String keeperRole() {
        NPCPlugin npc = NPCPlugin.get();
        for (String r : cfg.npcRoles) {
            try {
                if (r != null && npc.hasRoleName(r)) return r;
            } catch (RuntimeException ignored) {
                // next
            }
        }
        if (!warnedRole) LOG.at(Level.WARNING).log("[SkyIslands] Market: none of the keeper roles " + cfg.npcRoles + " exist; stalls have no keeper.");
        warnedRole = true;
        return null;
    }

    /** Frozen, invulnerable, never-saved keeper with a name plate (like the trading island's merchants). */
    @Nullable
    private static Ref<EntityStore> spawnKeeper(Store<EntityStore> store, Vector3d pos, @Nullable String name) {
        String role = keeperRole();
        if (role == null) return null;
        NPCPlugin npc = NPCPlugin.get();
        try {
            var pair = npc.spawnEntity(store, npc.getIndex(role), pos, Rotation3f.lookAt(0.0, 0.0, 1.0), null,
                    (c, holder, st) -> {
                        holder.ensureComponent(Frozen.getComponentType());
                        holder.ensureComponent(Invulnerable.getComponentType());
                        holder.ensureComponent(EntityStore.REGISTRY.getNonSerializedComponentType());
                        if (name != null) holder.putComponent(Nameplate.getComponentType(), com.skyislands.util.Names.plate(name, com.skyislands.util.Names.GOLD));
                    }, null);
            if (pair == null) return null;
            Ref<EntityStore> ref = pair.first();
            if (ref == null || !ref.isValid()) return null;
            store.ensureComponent(ref, Frozen.getComponentType());
            store.ensureComponent(ref, Invulnerable.getComponentType());
            store.ensureComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType());
            if (name != null) store.putComponent(ref, Nameplate.getComponentType(), com.skyislands.util.Names.plate(name, com.skyislands.util.Names.GOLD));
            return ref;
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Market: could not spawn a stall keeper (" + role + ")");
            return null;
        }
    }

    private static void removeNpcNow(Store<EntityStore> store, int index) {
        Ref<EntityStore> r = NPCS.remove(index);
        NPC_KEY.remove(index);
        NPC_NEXT_TRY.remove(index);
        try {
            if (r != null && r.isValid()) store.removeEntity(r, RemoveReason.REMOVE);
        } catch (RuntimeException ignored) {
            // already gone
        }
    }

    /** Any thread: removes a stall's keeper on its world thread. */
    private static void removeNpc(int index) {
        String wn = npcWorld;
        World w = wn == null || Universe.get() == null ? null : Universe.get().getWorld(wn);
        if (w == null) {
            NPCS.remove(index);
            NPC_KEY.remove(index);
            return;
        }
        try {
            w.execute(() -> removeNpcNow(w.getEntityStore().getStore(), index));
        } catch (RuntimeException ignored) {
            // world shutting down
        }
    }

    private static void despawnAllNpcs() {
        String wn = npcWorld;
        World w = wn == null || Universe.get() == null ? null : Universe.get().getWorld(wn);
        List<Integer> all = new ArrayList<>(NPCS.keySet());
        if (w != null && !all.isEmpty()) {
            try {
                w.execute(() -> {
                    Store<EntityStore> st = w.getEntityStore().getStore();
                    for (Integer i : all) removeNpcNow(st, i);
                });
            } catch (RuntimeException ignored) {
                // world shutting down
            }
        } else {
            NPCS.clear();
            NPC_KEY.clear();
        }
        NPC_NEXT_TRY.clear();
    }

    /** Admin status lines. */
    @Nonnull
    static List<String> status() {
        List<String> out = new ArrayList<>();
        StallGrid g = ensureGrid();
        IslandPlot p = plot();
        out.add("Sky Market: " + cfg.islandId + (p == null ? " (not placed yet)" : p.built() ? " (built)" : " (being built)"));
        out.add("Stalls: " + (g == null ? "not laid out yet" : g.count() + " of " + g.size + " x " + g.size + ", "
                + allStalls().size() + " claimed") + ". Currency: " + currency.id() + (currency.enabled() ? " (buying on)" : " (buying off)") + ".");
        out.add("Build rule: " + (ruleField != null ? "installed" : "not installed (IslandProtection.MARKET_RULE missing)")
                + ". Keepers spawned: " + NPCS.size() + ".");
        long pending;
        synchronized (LOCK) {
            pending = 0;
            for (long v : state.pending.values()) pending += v;
        }
        out.add("Pending earnings (all owners): " + currency.format(pending) + ".");
        return out;
    }

    /** Admin: frees a stall (builds and chest contents stay). */
    @Nonnull
    static String release(int number) {
        int idx = number - 1;
        Stall s;
        synchronized (LOCK) {
            s = live(idx);
            if (s == null) return "Stall #" + number + " isn't claimed.";
            state.stalls.remove(s);
            rebuildOwners();
        }
        saveAsync();
        removeNpc(idx);
        LOG.at(Level.INFO).log("[SkyIslands] Market: stall #" + number + " of " + s.ownerName + " released by an admin.");
        return "Stall #" + number + " (" + s.ownerName + ") is free again.";
    }

    // ------------------------------------------------------------------ use hook

    /**
     * F on a container inside a claimed stall: the owner's first one becomes the stall chest (then opens
     * normally); anyone else (not admins) gets the shop page and the chest stays shut.
     */
    static final class UseStallChest extends EntityEventSystem<EntityStore, UseBlockEvent.Pre> {
        UseStallChest() {
            super(UseBlockEvent.Pre.class);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return Archetype.empty();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull UseBlockEvent.Pre event) {
            StallGrid g = grid;
            if (g == null) return;
            var target = event.getTargetBlock();
            if (target == null) return;
            if (event.getChunkGrid() != null && !event.getChunkGrid().isMainChunkGrid()) return;
            int idx = g.indexAt(target.x, target.z);
            if (idx < 0) return;
            PlayerRef player = chunk.getComponent(index, PlayerRef.getComponentType());
            if (player == null) return;
            if (!ChestAccess.isContainer(event.getBlockType())) return;
            World world = buffer.getExternalData().getWorld();
            if (!IslandService.isSkyWorld(world)) return;
            Stall s = stall(idx);
            if (s == null) return;
            String me = player.getUuid().toString();
            if (s.owner.equals(me)) {
                if (s.chest == null) {
                    registerChest(idx, me, world.getName(), new int[]{target.x, target.y, target.z});
                    player.sendMessage(com.skyislands.social.Fr.raw(player, PREFIX + "This is now your stall chest. Put what you sell in it, then /market price <item> <price>."));
                }
                return;
            }
            if (IslandProtection.isAdmin(player)) return;
            event.setCancelled(true);
            try {
                world.execute(() -> MarketShopPage.open(player, world, idx));
            } catch (RuntimeException ignored) {
                // world shutting down
            }
        }
    }
}
