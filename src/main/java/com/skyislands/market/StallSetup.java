package com.skyislands.market;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hypixel.hytale.component.Archetype;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.portals.PortalFrames;
import com.skyislands.protect.IslandProtection;
import com.skyislands.util.FloatingText;
import com.skyislands.worldgen.ShaperCache;
import org.joml.Vector3d;
import org.joml.Vector3i;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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
 * Batch 12: market stalls set up by hand.
 *
 * <pre>
 * /iadmin stall select     then hit two blocks: the two opposite corners of the stall (blocks aren't broken)
 * /iadmin stall corner     use the block under your feet as the next corner instead
 * /iadmin stall create     saves the stall between the two corners and puts up its rent sign
 * /iadmin stall list       every hand-made stall, its area and renter
 * /iadmin stall delete &lt;n&gt; takes stall n down (its renter, if any, loses it; the number isn't reused)
 * /iadmin stall cancel     forget the corners picked so far
 * /iadmin stall turn       turn every post and picture frame a quarter (Pull #21)
 * </pre>
 * The first stall made this way replaces the automatic stall grid (claimed grid stalls are released then).
 * Players rent a stall by hitting or using its sign; /market claim still takes the nearest free one.
 * Floating text over each sign says whether it's free. File: market-stalls.json.
 */
public final class StallSetup {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Object LOCK = new Object();
    static final int MIN_SIZE = 3, MAX_SIZE = 40;
    private static final long CLICK_COOLDOWN_MS = 1500;
    private static final long TICK_S = 5;
    private static final double TEXT_RANGE = 64;
    /** Sign blocks to try first; otherwise any block whose id has "Sign" in it; otherwise a wooden post. */
    static final String[] SIGN_BLOCKS = {"Furniture_Lumberjack_Sign", "Furniture_Village_Sign",
            "Furniture_Crude_Sign", "Deco_Sign", "Furniture_Human_Ruins_Sign", "Furniture_Tavern_Sign", "Wood_Sign"};
    static final String[] POST_FALLBACK = {"Wood_Oak_Trunk", "Wood_Hardwood_Planks"};

    /** One stall set up by hand (market-stalls.json). */
    static final class Custom {
        /** {minX, minZ, maxX, maxZ}, inclusive. */
        int[] rect;
        String world;
        int floorY;
        /** Rent sign block {x, y, z}. */
        int[] sign;
        boolean deleted;
        /** Pull #15 (item 12): the hardwood floor was laid (once, so a renter's own floor is never replaced). */
        boolean floored;
        /** Pull #15 (items 11, 14): rented, so the rent sign is down and the wall post with its picture frame stands there. */
        boolean decorated;
        /** Pull #21: the sign or post was put right on top of the stall's floor, with solid floor under it. */
        boolean seated;
    }

    /** Pull #15 (item 11): the post under the stall's picture frame, and the frame (Online Picture Frames mod). */
    static final String[] POST_BLOCKS = {"Wood_Village_Wall_Full"};
    static final String[] FRAME_BLOCKS = {"Boff_Frame_1x1"};
    /** Pull #15 (item 12): stall floor. */
    static final String[] FLOOR_BLOCKS = {"Wood_Hardwood_Floor"};
    private static volatile boolean postWarned, frameWarned, floorWarned;

    static final class FileData {
        String help = "Market stalls set up with /iadmin stall. A stall's number is its place in this list (+1); "
                + "deleted ones keep their place so numbers never change.";
        /** Pull #21: quarter turns added to every stall post and picture frame (/iadmin stall turn). */
        int postTurn;
        List<Custom> stalls = new ArrayList<>();
    }

    /** Corners picked by an admin. */
    private static final class Selection {
        boolean listening;
        String world;
        final List<int[]> corners = new ArrayList<>();
        long lastHit;
        int[] lastBlock;
    }

    private static Path file;
    private static FileData data = new FileData();
    private static ScheduledExecutorService scheduler;
    private static final Map<UUID, Selection> SELECTIONS = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_CLICK = new ConcurrentHashMap<>();
    private static final Map<Integer, FloatingText> TEXTS = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> BUSY = new ConcurrentHashMap<>();
    private static volatile int signId = -2;

    private StallSetup() {
    }

    // ------------------------------------------------------------------ lifecycle

    public static void install(@Nonnull JavaPlugin plugin) {
        stop();
        file = plugin.getDataDirectory().resolve("market-stalls.json");
        load();
        ScheduledExecutorService s = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Stalls");
            t.setDaemon(true);
            return t;
        });
        scheduler = s;
        s.scheduleWithFixedDelay(StallSetup::tickSafe, 15, TICK_S, TimeUnit.SECONDS);
    }

    public static void stop() {
        ScheduledExecutorService s = scheduler;
        scheduler = null;
        if (s != null) s.shutdownNow();
        Universe u = Universe.get();
        List<Custom> all = all();
        for (int i = 0; i < all.size(); i++) {
            FloatingText t = TEXTS.remove(i);
            Custom c = all.get(i);
            if (t == null || u == null || c.world == null) continue;
            World w = u.getWorld(c.world);
            if (w == null) continue;
            try {
                w.execute(() -> t.despawn(w.getEntityStore().getStore()));
            } catch (RuntimeException ignored) {
                // shutting down
            }
        }
        TEXTS.clear();
        BUSY.clear();
    }

    /** Registers the corner-picking and rent-sign systems. Call once from the plugin's setup(). */
    public static void registerSystems(@Nonnull ComponentRegistryProxy<EntityStore> registry) {
        // batch 13: the island protection calls intercept() first in its own block handlers, so these two
        // stay out (registering them too would answer every click twice)
    }

    private static void load() {
        FileData d = null;
        try {
            if (file != null && Files.exists(file)) d = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), FileData.class);
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read market-stalls.json; no hand-made stalls loaded.");
        }
        if (d == null) d = new FileData();
        if (d.stalls == null) d.stalls = new ArrayList<>();
        for (Custom c : d.stalls) if (c != null && (c.rect == null || c.rect.length != 4)) c.deleted = true;
        d.stalls.removeIf(java.util.Objects::isNull);
        synchronized (LOCK) {
            data = d;
        }
    }

    private static void save() {
        if (file == null) return;
        String json;
        synchronized (LOCK) {
            json = GSON.toJson(data);
        }
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, json, StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save market-stalls.json");
        }
    }

    /** Stall rectangles by index (null for deleted ones); empty when no stall was set up by hand. */
    @Nonnull
    static List<int[]> rects() {
        List<int[]> out = new ArrayList<>();
        synchronized (LOCK) {
            boolean any = false;
            for (Custom c : data.stalls) {
                out.add(c.deleted ? null : c.rect.clone());
                any |= !c.deleted;
            }
            // only deleted ones left: keep the numbering (the grid stays hand-made, with no free stall)
            if (!any && out.isEmpty()) return List.of();
        }
        return out;
    }

    private static List<Custom> all() {
        synchronized (LOCK) {
            return new ArrayList<>(data.stalls);
        }
    }

    // ------------------------------------------------------------------ sign block

    /** The block used for rent signs (looked up once). */
    static int signBlock() {
        int id = signId;
        if (id != -2) return id;
        id = PortalFrames.blockIdByName(SIGN_BLOCKS);
        if (id <= 0) {
            String found = findBlockNamed("Sign");
            if (found != null) {
                id = PortalFrames.blockIdByName(new String[]{found});
                LOG.at(Level.INFO).log("[SkyIslands] Market rent signs use block " + found + ".");
            }
        }
        if (id <= 0) {
            id = PortalFrames.blockIdByName(POST_FALLBACK);
            LOG.at(Level.INFO).log("[SkyIslands] No sign block found on this server; market rent signs are wooden posts.");
        }
        signId = id;
        return id;
    }

    /** First block id containing the word (reads the block list by reflection), or null. */
    @Nullable
    public static String findBlockNamed(String word) {
        try {
            Object map = BlockType.getAssetMap();
            if (map == null) return null;
            for (String mName : new String[]{"getAssetMap", "getAssets", "getMap"}) {
                Method m;
                try {
                    m = map.getClass().getMethod(mName);
                } catch (NoSuchMethodException e) {
                    continue;
                }
                Object v = m.invoke(map);
                if (v instanceof Map<?, ?> mm) {
                    String best = null;
                    for (Object k : mm.keySet()) {
                        String n = String.valueOf(k);
                        if (!n.contains(word) || n.contains("Hanging") || n.contains("Wall")) continue;
                        if (best == null || n.length() < best.length()) best = n;
                    }
                    if (best != null) return best;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not list block types");
        }
        return null;
    }

    // ------------------------------------------------------------------ create / delete

    /** Admin picked a corner. Returns the message. */
    static String addCorner(PlayerRef p, String world, int x, int y, int z) {
        Selection s = SELECTIONS.computeIfAbsent(p.getUuid(), k -> new Selection());
        synchronized (s) {
            if (s.world != null && !s.world.equals(world)) s.corners.clear();
            s.world = world;
            if (s.corners.size() >= 2) s.corners.clear();
            s.corners.add(new int[]{x, y, z});
            if (s.corners.size() == 1) {
                return "Corner 1 set at " + x + ", " + y + ", " + z + ". Now the opposite corner.";
            }
            s.listening = false;
            int[] a = s.corners.get(0);
            int w = Math.abs(a[0] - x) + 1, d = Math.abs(a[2] - z) + 1;
            return "Corner 2 set at " + x + ", " + y + ", " + z + " (" + w + " x " + d + " blocks). "
                    + "/iadmin stall create saves the stall.";
        }
    }

    private static boolean holds(IslandPlot p, int minX, int minZ, int maxX, int maxZ) {
        return IslandProtection.inClaim(p, minX, minZ) && IslandProtection.inClaim(p, maxX, maxZ);
    }

    /** /iadmin stall create. World thread. Returns the message. */
    static String create(PlayerRef player, World world) {
        Selection s = SELECTIONS.get(player.getUuid());
        int[] a, b;
        if (s == null) return "Pick two corners first: /iadmin stall select, then hit the two corner blocks.";
        synchronized (s) {
            if (s.corners.size() < 2 || !world.getName().equals(s.world)) {
                return "Pick two corners first: /iadmin stall select, then hit the two corner blocks.";
            }
            a = s.corners.get(0);
            b = s.corners.get(1);
        }
        int minX = Math.min(a[0], b[0]), maxX = Math.max(a[0], b[0]);
        int minZ = Math.min(a[2], b[2]), maxZ = Math.max(a[2], b[2]);
        int w = maxX - minX + 1, d = maxZ - minZ + 1;
        if (w < MIN_SIZE || d < MIN_SIZE || w > MAX_SIZE || d > MAX_SIZE) {
            return "A stall must be " + MIN_SIZE + " to " + MAX_SIZE + " blocks on each side; this one is " + w + " x " + d + ".";
        }
        IslandPlot market = MarketService.plot();
        if (market == null) return "The market island isn't placed yet.";
        IslandPlot moved = MarketService.here();   // Pull #58: the market can be on another island now
        if (!holds(market, minX, minZ, maxX, maxZ) && (moved == null || !holds(moved, minX, minZ, maxX, maxZ))) {
            return "Stalls go on the market island (/i market); part of this area is outside it.";
        }
        List<Custom> existing = all();
        for (int i = 0; i < existing.size(); i++) {
            Custom c = existing.get(i);
            if (c.deleted || !world.getName().equals(c.world)) continue;
            if (minX <= c.rect[2] && maxX >= c.rect[0] && minZ <= c.rect[3] && maxZ >= c.rect[1]) {
                return "That area overlaps stall #" + (i + 1) + ". Pick other corners, or /iadmin stall delete " + (i + 1) + " first.";
            }
        }
        int floor = Math.max(a[1], b[1]);
        int[] sign = signSpot(world.getChunkStore(), minX, minZ, maxX, maxZ, floor);
        if (sign == null) return "That spot isn't loaded yet. Try again in a moment.";
        int id = signBlock();
        if (id > 0) PortalFrames.setAt(world.getChunkStore(), sign[0], sign[1], sign[2], id);
        Custom c = new Custom();
        c.rect = new int[]{minX, minZ, maxX, maxZ};
        c.world = world.getName();
        c.floorY = floor;
        c.sign = sign;
        c.floored = layFloor(world, c);   // Pull #15 (item 12); retried by the sign tick if not loaded yet
        if (c.floored) c.seated = seatSign(world, c);   // Pull #21
        int number;
        synchronized (LOCK) {
            data.stalls.add(c);
            number = data.stalls.size();
        }
        save();
        synchronized (s) {
            s.corners.clear();
            s.listening = false;
        }
        MarketService.invalidateGrid();
        LOG.at(Level.INFO).log("[SkyIslands] Market: stall #" + number + " set up by " + player.getUsername() + " at x "
                + minX + " to " + maxX + ", z " + minZ + " to " + maxZ);
        boolean first = existing.stream().noneMatch(x -> !x.deleted);
        return "Stall #" + number + " saved (" + w + " x " + d + "), rent sign at " + sign[0] + ", " + sign[1] + ", " + sign[2] + "."
                + (first ? " This is the first stall set up by hand, so the automatic stall grid is off from now on." : "")
                + " Players rent it by clicking the sign.";
    }

    /**
     * Where the rent sign goes: the middle of the stall's edge that faces the plaza centre, on the ground there.
     * Null if not loaded.
     */
    @Nullable
    private static int[] signSpot(ChunkStore cs, int minX, int minZ, int maxX, int maxZ, int floor) {
        double ox = (minX + maxX) / 2.0, oz = (minZ + maxZ) / 2.0;
        IslandPlot market = MarketService.plot();
        if (market != null) {
            try {
                double[] sp = ShaperCache.get(market).spawnPoint();
                ox = sp[0];
                oz = sp[2];
            } catch (RuntimeException ignored) {
                // stall centre
            }
        }
        double cx = (minX + maxX) / 2.0, cz = (minZ + maxZ) / 2.0;
        double dx = ox - cx, dz = oz - cz;
        int x, z;
        if (Math.abs(dx) > Math.abs(dz)) {
            x = dx > 0 ? maxX : minX;
            z = (int) Math.floor(cz);
        } else {
            z = dz > 0 ? maxZ : minZ;
            x = (int) Math.floor(cx);
        }
        if (!PortalFrames.ensureLoaded(cs, x - 1, floor - 6, z - 1, x + 1, floor + 8, z + 1)) return null;
        int g = PortalFrames.groundY(cs, x, z, floor + 4, floor - 4);
        if (g == PortalFrames.UNLOADED) return null;
        int y = (g == PortalFrames.NONE ? floor : g) + 1;
        return new int[]{x, y, z};
    }

    /** /iadmin stall delete n. World thread. */
    static String delete(World world, int number) {
        int idx = number - 1;
        Custom c;
        synchronized (LOCK) {
            if (idx < 0 || idx >= data.stalls.size() || data.stalls.get(idx).deleted) return "There's no stall #" + number + ".";
            c = data.stalls.get(idx);
        }
        String renter = MarketService.ownerNameOf(idx);
        if (renter != null) MarketService.release(number);
        if (c.sign != null && world.getName().equals(c.world)) {
            int cur = PortalFrames.blockAt(world.getChunkStore(), c.sign[0], c.sign[1], c.sign[2]);
            if (cur > 0 && cur == signBlock()) PortalFrames.setAt(world.getChunkStore(), c.sign[0], c.sign[1], c.sign[2], 0);
            if (c.decorated) removePost(world, c);
        }
        FloatingText t = TEXTS.remove(idx);
        if (t != null && world.getName().equals(c.world)) t.despawn(world.getEntityStore().getStore());
        synchronized (LOCK) {
            data.stalls.get(idx).deleted = true;
        }
        save();
        MarketService.invalidateGrid();
        return "Stall #" + number + " deleted" + (renter != null ? " (" + renter + " no longer rents it)" : "") + ".";
    }

    static List<String> list() {
        List<String> out = new ArrayList<>();
        List<Custom> all = all();
        int live = 0;
        for (int i = 0; i < all.size(); i++) {
            Custom c = all.get(i);
            if (c.deleted) continue;
            live++;
            String renter = MarketService.ownerNameOf(i);
            out.add("#" + (i + 1) + ": x " + c.rect[0] + " to " + c.rect[2] + ", z " + c.rect[1] + " to " + c.rect[3]
                    + " (" + (c.rect[2] - c.rect[0] + 1) + " x " + (c.rect[3] - c.rect[1] + 1) + "), "
                    + (renter == null ? "free" : "rented by " + renter));
        }
        out.addFirst(live == 0 ? "No stalls set up by hand yet; the market uses its automatic grid. /iadmin stall select starts one."
                : live + " stall(s) set up by hand:");
        return out;
    }

    // ------------------------------------------------------------------ rent sign

    /** Index of the stall whose sign is at this block, or -1. */
    static int signAt(String world, int x, int y, int z) {
        // batch 13: the exact block first, then the nearest sign within one block (signs can sit a block off
        // where the floor was uneven, and the post below or the top of a tall sign counts too)
        int best = -1;
        int bestD = Integer.MAX_VALUE;
        synchronized (LOCK) {
            for (int i = 0; i < data.stalls.size(); i++) {
                Custom c = data.stalls.get(i);
                if (c.deleted || c.sign == null || !world.equals(c.world)) continue;
                // Pull #15 (item 11): a rented stall has no rent sign any more; its post and picture frame are the
                // renter's (they use the frame to upload a picture), so clicks there aren't caught
                if (c.decorated) continue;
                int dx = Math.abs(c.sign[0] - x), dy = Math.abs(c.sign[1] - y), dz = Math.abs(c.sign[2] - z);
                if (dx > 1 || dz > 1 || dy > 2) continue;
                int d = dx * 4 + dz * 4 + dy;
                if (d < bestD) {
                    bestD = d;
                    best = i;
                }
            }
        }
        return best;
    }

    /**
     * Batch 13 (item 18): called first by the island protection's block handlers, so stall corner picking
     * and rent signs work before any "you can't break blocks here" check. {@code use} = the F key (else a hit
     * or a break, Creative's instant break included). Returns true when the event was handled here and must be
     * cancelled (an admin using a sign with F is let through, to edit it).
     */
    public static boolean intercept(@Nonnull PlayerRef player, @Nonnull World world, @Nullable Vector3i t, boolean use) {
        if (t == null) return false;
        if (!use) {
            Selection s = SELECTIONS.get(player.getUuid());
            if (s != null && s.listening) {
                long now = System.currentTimeMillis();
                int[] blk = {t.x, t.y, t.z};
                synchronized (s) {
                    // holding the button repeats the hit (and a Creative break also sends a hit): count each block once
                    if (java.util.Arrays.equals(blk, s.lastBlock) || now - s.lastHit < 400) return true;
                    s.lastBlock = blk;
                    s.lastHit = now;
                }
                player.sendMessage(com.skyislands.social.Fr.raw(player, MarketService.PREFIX + addCorner(player, world.getName(), t.x, t.y, t.z)));
                return true;
            }
        }
        int idx = signAt(world.getName(), t.x, t.y, t.z);
        if (idx < 0) return false;
        clickSign(player, world, idx);
        return !use || !IslandProtection.isAdmin(player);
    }

    /** A player clicked stall idx's sign. World thread. */
    private static void clickSign(PlayerRef player, World world, int idx) {
        long now = System.currentTimeMillis();
        Long last = LAST_CLICK.get(player.getUuid());
        if (last != null && now - last < CLICK_COOLDOWN_MS) return;
        LAST_CLICK.put(player.getUuid(), now);
        String owner = MarketService.ownerOf(idx);
        String msg;
        if (owner == null) {
            msg = MarketService.claim(player, world, idx);
        } else if (owner.equals(player.getUuid().toString())) {
            msg = "This is your stall #" + (idx + 1) + ". Place a chest in it to sell from, then /market price <item> <price>. "
                    + "/market unclaim gives it up.";
        } else {
            msg = "Stall #" + (idx + 1) + " is rented by " + MarketService.ownerNameOf(idx) + ". Stand at their chest and use it to shop.";
        }
        player.sendMessage(com.skyislands.social.Fr.raw(player, MarketService.PREFIX + msg));
    }

    /** Hit a block: an admin picking corners, or anyone hitting a rent sign (the block isn't damaged). */
    static final class HitBlock extends EntityEventSystem<EntityStore, DamageBlockEvent> {
        HitBlock() {
            super(DamageBlockEvent.class);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return Archetype.empty();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull DamageBlockEvent event) {
            Vector3i t = event.getTargetBlock();
            if (t == null) return;
            PlayerRef player = chunk.getComponent(index, PlayerRef.getComponentType());
            if (player == null) return;
            World world = store.getExternalData().getWorld();
            if (world == null) return;
            if (intercept(player, world, t, false)) event.setCancelled(true);
        }
    }

    /** Use (F) a rent sign. Admins can still use it normally (e.g. to edit sign text). */
    static final class UseSign extends EntityEventSystem<EntityStore, UseBlockEvent.Pre> {
        UseSign() {
            super(UseBlockEvent.Pre.class);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return Archetype.empty();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull UseBlockEvent.Pre event) {
            Vector3i t = event.getTargetBlock();
            if (t == null) return;
            PlayerRef player = chunk.getComponent(index, PlayerRef.getComponentType());
            if (player == null) return;
            World world = store.getExternalData().getWorld();
            if (world == null) return;
            if (intercept(player, world, t, true)) event.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ sign text tick

    private static void tickSafe() {
        try {
            tick();
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Stall sign tick failed");
        }
    }

    private static void tick() {
        Universe u = Universe.get();
        if (u == null) return;
        List<Custom> all = all();
        if (all.isEmpty()) return;
        for (World w : u.getWorlds().values()) {
            if (!IslandService.isSkyWorld(w) || !w.isAlive() || w.getPlayerCount() == 0) continue;
            if (BUSY.putIfAbsent(w.getName(), Boolean.TRUE) != null) continue;
            try {
                w.execute(() -> {
                    try {
                        signTick(w, all);
                    } finally {
                        BUSY.remove(w.getName());
                    }
                });
            } catch (RuntimeException e) {
                BUSY.remove(w.getName());
            }
        }
    }

    /**
     * World thread, every 5 s for stalls someone is near. Pull #15:
     * <ul>
     * <li>item 12: lays the hardwood floor once (stalls made before this pull get it the first time);</li>
     * <li>items 11 and 14: a free stall shows its rent sign; once rented the sign goes and a post of two wooden wall
     * blocks with a 1x1 online picture frame on top stands in its place; when the stall is free again the post and
     * frame go and the rent sign comes back;</li>
     * <li>item 15: the "rent this stall" text is two short lines sitting just over the sign, not high above it.</li>
     * </ul>
     */
    private static void signTick(World w, List<Custom> all) {
        Store<EntityStore> store = w.getEntityStore().getStore();
        boolean dirty = false;
        for (int i = 0; i < all.size(); i++) {
            Custom c = all.get(i);
            if (c.deleted || c.sign == null || !w.getName().equals(c.world)) continue;
            if (!near(w, c.sign[0] + 0.5, c.sign[2] + 0.5)) continue;
            if (!c.floored && layFloor(w, c)) {
                c.floored = true;
                dirty = true;
            }
            if (c.floored && !c.seated && seatSign(w, c)) {
                c.seated = true;
                dirty = true;
            }
            String renter = MarketService.ownerNameOf(i);
            if (renter != null && !c.decorated) {
                FloatingText old = TEXTS.remove(i);
                if (old != null) old.despawn(store);
                if (placePost(w, c)) {
                    c.decorated = true;
                    dirty = true;
                    LOG.at(Level.INFO).log("[SkyIslands] Market: stall #" + (i + 1) + " rented by " + renter
                            + ": rent sign taken down, picture frame post put up.");
                }
                continue;
            }
            if (renter == null && c.decorated) {
                if (removePost(w, c)) {
                    int id = signBlock();
                    if (id > 0) PortalFrames.setAt(w.getChunkStore(), c.sign[0], c.sign[1], c.sign[2], id);
                    c.decorated = false;
                    dirty = true;
                    LOG.at(Level.INFO).log("[SkyIslands] Market: stall #" + (i + 1) + " is free again: rent sign back up.");
                }
            }
            if (renter != null) continue;   // rented: no floating text
            List<String> lines = List.of("Stall #" + (i + 1) + ": click to rent", "Kiosque n°" + (i + 1) + " : clique pour louer");
            double ox = 0, oz = 0;
            if (c.rect != null) {
                double cx = (c.rect[0] + c.rect[2] + 1) / 2.0, cz = (c.rect[1] + c.rect[3] + 1) / 2.0;
                double dx = c.sign[0] + 0.5 - cx, dz = c.sign[2] + 0.5 - cz;
                double len = Math.hypot(dx, dz);
                if (len > 0.01) {
                    ox = dx / len * 0.55;
                    oz = dz / len * 0.55;
                }
            }
            FloatingText t = TEXTS.computeIfAbsent(i, k -> new FloatingText());
            t.update(store, c.sign[0] + 0.5 + ox, c.sign[1] + 1.45, c.sign[2] + 0.5 + oz, ox, oz, 0.25, lines);
        }
        if (dirty) save();
    }

    /** Which way the walkway is from the stall's sign, as yaw quarter turns (0 +z, 1 +x, 2 -z, 3 -x). */
    private static int walkwayYaw(Custom c) {
        double cx = (c.rect[0] + c.rect[2] + 1) / 2.0, cz = (c.rect[1] + c.rect[3] + 1) / 2.0;
        double dx = c.sign[0] + 0.5 - cx, dz = c.sign[2] + 0.5 - cz;
        if (Math.abs(dx) > Math.abs(dz)) return Math.floorMod((dx > 0 ? 1 : 3) + data.postTurn, 4);
        return Math.floorMod((dz > 0 ? 0 : 2) + data.postTurn, 4);
    }

    /**
     * Pull #21: puts the rent sign (or the post) on top of the stall's floor. The floor used to be laid under the sign
     * wherever the sign stood, one block lower than the rest when the sign had ended up in the floor itself, which left a
     * hole there. Now the sign's own column gets the same floor at the same height, solid underneath. False if not loaded.
     */
    private static boolean seatSign(World w, Custom c) {
        var cs = w.getChunkStore();
        int x = c.sign[0], z = c.sign[2];
        if (!PortalFrames.ensureLoaded(cs, c.rect[0], c.floorY - 8, c.rect[1], c.rect[2], c.floorY + 8, c.rect[3])) return false;
        int floor = PortalFrames.blockIdByName(FLOOR_BLOCKS);
        if (floor <= 0) return true;   // no floor on this server, so nothing to line up with
        java.util.Map<Integer, Integer> levels = new java.util.HashMap<>();
        for (int fx = c.rect[0]; fx <= c.rect[2]; fx++) {
            for (int fz = c.rect[1]; fz <= c.rect[3]; fz++) {
                if (fx == x && fz == z) continue;
                for (int y = c.floorY + 1; y >= c.floorY - 2; y--) {
                    if (PortalFrames.blockAt(cs, fx, y, fz) == floor) {
                        levels.merge(y, 1, Integer::sum);
                        break;
                    }
                }
            }
        }
        if (levels.isEmpty()) return true;
        int level = java.util.Collections.max(levels.entrySet(), java.util.Map.Entry.comparingByValue()).getKey();
        boolean moves = c.sign[1] != level + 1;
        if (moves) {
            if (c.decorated) {
                if (!removePost(w, c)) return false;
            } else if (PortalFrames.blockAt(cs, x, c.sign[1], z) == signBlock()) {
                PortalFrames.setAt(cs, x, c.sign[1], z, 0);
            }
        }
        for (int y = level; y > level - 6; y--) {
            int b = PortalFrames.blockAt(cs, x, y, z);
            if (y < level && b > 0 && b != signBlock() && !isPlant(b)) break;
            if (b != floor) PortalFrames.setAt(cs, x, y, z, floor);
        }
        if (moves) {
            int from = c.sign[1];
            c.sign[1] = level + 1;
            if (c.decorated) placePost(w, c);
            else if (signBlock() > 0 && PortalFrames.blockAt(cs, x, level + 1, z) <= 0) PortalFrames.setAt(cs, x, level + 1, z, signBlock());
            LOG.at(Level.INFO).log("[SkyIslands] Market: the sign spot at " + x + ", " + z + " moved from y " + from + " to y " + (level + 1)
                    + ", on top of the stall's floor.");
        }
        return true;
    }

    /** Pull #21: /iadmin stall turn. World thread. Turns every post and picture frame a quarter further. */
    static String turnPosts(World w) {
        int turn;
        synchronized (LOCK) {
            turn = data.postTurn = Math.floorMod(data.postTurn + 1, 4);
        }
        save();
        int post = PortalFrames.blockIdByName(POST_BLOCKS), frame = PortalFrames.blockIdByName(FRAME_BLOCKS), n = 0;
        var cs = w.getChunkStore();
        for (Custom c : all()) {
            if (c.deleted || !c.decorated || c.sign == null || !w.getName().equals(c.world)) continue;
            for (int dy = 0; dy <= 2; dy++) {
                int b = PortalFrames.blockAt(cs, c.sign[0], c.sign[1] + dy, c.sign[2]);
                if (b > 0 && (b == post || b == frame)) PortalFrames.setAtRotated(cs, c.sign[0], c.sign[1] + dy, c.sign[2], b, walkwayYaw(c));
            }
            n++;
        }
        return "Stall posts and frames are turned a quarter further (" + turn + " of 3). Changed " + n + " rented stall(s) near you; new ones follow.";
    }

    /** Pull #15 (item 11): rent sign down, two wall blocks and the picture frame up. False if not loaded / missing blocks. */
    private static boolean placePost(World w, Custom c) {
        var cs = w.getChunkStore();
        int x = c.sign[0], y = c.sign[1], z = c.sign[2];
        if (!PortalFrames.ensureLoaded(cs, x, y, z, x, y + 2, z)) return false;
        int post = PortalFrames.blockIdByName(POST_BLOCKS);
        int frame = PortalFrames.blockIdByName(FRAME_BLOCKS);
        if (post <= 0 && !postWarned) {
            postWarned = true;
            LOG.at(Level.WARNING).log("[SkyIslands] Market: block Wood_Village_Wall_Full not found; stall posts use the rent sign spot without a post.");
        }
        if (frame <= 0 && !frameWarned) {
            frameWarned = true;
            LOG.at(Level.WARNING).log("[SkyIslands] Market: block Boff_Frame_1x1 (Online Picture Frames mod) not found; rented stalls get no picture frame.");
        }
        int cur = PortalFrames.blockAt(cs, x, y, z);
        if (cur == -1) return false;
        if (cur > 0 && cur == signBlock()) PortalFrames.setAt(cs, x, y, z, 0);
        int yaw = walkwayYaw(c);
        if (post > 0) {
            for (int dy = 0; dy <= 1; dy++) {
                int b = PortalFrames.blockAt(cs, x, y + dy, z);
                if (b == 0 || b == signBlock()) PortalFrames.setAtRotated(cs, x, y + dy, z, post, yaw);
            }
        }
        if (frame > 0) {
            int fy = post > 0 ? y + 2 : y;
            if (PortalFrames.blockAt(cs, x, fy, z) == 0) PortalFrames.setAtRotated(cs, x, fy, z, frame, yaw);
        }
        return true;
    }

    /** Pull #15 (item 14): takes the post and frame down (only if they're still ours). False if not loaded. */
    private static boolean removePost(World w, Custom c) {
        var cs = w.getChunkStore();
        int x = c.sign[0], y = c.sign[1], z = c.sign[2];
        if (!PortalFrames.ensureLoaded(cs, x, y, z, x, y + 2, z)) return false;
        int post = PortalFrames.blockIdByName(POST_BLOCKS);
        int frame = PortalFrames.blockIdByName(FRAME_BLOCKS);
        for (int dy = 2; dy >= 0; dy--) {
            int b = PortalFrames.blockAt(cs, x, y + dy, z);
            if (b == -1) return false;
            if (b > 0 && (b == post || b == frame)) PortalFrames.setAt(cs, x, y + dy, z, 0);
        }
        return true;
    }

    private static boolean isPlant(int id) {
        try {
            BlockType t = BlockType.getAssetMap().getAsset(id);
            return t != null && t.getId() != null && t.getId().startsWith("Plant_");
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Pull #15 (item 12): hardwood floor over the whole stall: the ground block of every column (at the stall's
     * floor level or up to 2 below it, so nothing built above is touched) becomes Wood_Hardwood_Floor.
     * False if part of the stall isn't loaded or the block is missing (tried again later).
     */
    static boolean layFloor(World w, Custom c) {
        int floor = PortalFrames.blockIdByName(FLOOR_BLOCKS);
        if (floor <= 0) {
            if (!floorWarned) {
                floorWarned = true;
                LOG.at(Level.WARNING).log("[SkyIslands] Market: block Wood_Hardwood_Floor not found; stalls get no floor.");
            }
            return false;
        }
        var cs = w.getChunkStore();
        if (!PortalFrames.ensureLoaded(cs, c.rect[0], c.floorY - 3, c.rect[1], c.rect[2], c.floorY + 1, c.rect[3])) return false;
        int laid = 0;
        for (int x = c.rect[0]; x <= c.rect[2]; x++) {
            for (int z = c.rect[1]; z <= c.rect[3]; z++) {
                int g = Integer.MIN_VALUE;
                for (int y = c.floorY; y >= c.floorY - 2; y--) {
                    int b = PortalFrames.blockAt(cs, x, y, z);
                    if (b == -1) return false;
                    if (b == 0 || b == signBlock() || isPlant(b)) continue;
                    g = y;
                    break;
                }
                if (g == Integer.MIN_VALUE) continue;
                if (PortalFrames.blockAt(cs, x, g, z) == floor) continue;
                if (PortalFrames.setAt(cs, x, g, z, floor)) laid++;
            }
        }
        LOG.at(Level.INFO).log("[SkyIslands] Market: hardwood floor laid in the stall at x " + c.rect[0] + " to " + c.rect[2]
                + ", z " + c.rect[1] + " to " + c.rect[3] + " (" + laid + " blocks).");
        return true;
    }

    private static boolean near(World w, double x, double z) {
        for (PlayerRef p : new ArrayList<PlayerRef>(w.getPlayerRefs())) {
            try {
                Vector3d v = p.getTransform().getPosition();
                if (Math.hypot(v.x - x, v.z - z) <= TEXT_RANGE) return true;
            } catch (RuntimeException ignored) {
                // no position yet
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ commands

    /** Adds "stall" to /iadmin. */
    public static void addToAdmin(@Nonnull AbstractCommandCollection admin) {
        admin.addSubCommand(new StallCmd());
    }

    static void say(CommandContext ctx, String text) {
        ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, MarketService.PREFIX + text));
    }

    static final class StallCmd extends AbstractCommandCollection {
        StallCmd() {
            super("stall", "Set up market stalls by hand: select, corner, create, list, delete, cancel");
            addSubCommand(new Select());
            addSubCommand(new Corner());
            addSubCommand(new Create());
            addSubCommand(new ListCmd());
            addSubCommand(new Delete());
            addSubCommand(new Cancel());
            addSubCommand(new Turn());   // Pull #21
        }
    }

    static final class Select extends AbstractPlayerCommand {
        Select() {
            super("select", "Hit two blocks next: the opposite corners of a new stall");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            Selection s = SELECTIONS.computeIfAbsent(player.getUuid(), k -> new Selection());
            synchronized (s) {
                s.corners.clear();
                s.listening = true;
                s.world = world.getName();
                s.lastBlock = null;
            }
            say(ctx, "Hit the first corner block of the stall, then the opposite corner (the blocks won't break). "
                    + "Then /iadmin stall create. /iadmin stall cancel stops.");
        }
    }

    static final class Corner extends AbstractPlayerCommand {
        Corner() {
            super("corner", "Use the block under your feet as the next stall corner");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            Vector3d pos = player.getTransform().getPosition();
            say(ctx, addCorner(player, world.getName(), (int) Math.floor(pos.x), (int) Math.floor(pos.y) - 1, (int) Math.floor(pos.z)));
        }
    }

    static final class Create extends AbstractPlayerCommand {
        Create() {
            super("create", "Save the stall between the two corners and put up its rent sign");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            world.execute(() -> {
                try {
                    player.sendMessage(com.skyislands.social.Fr.raw(player, MarketService.PREFIX + create(player, world)));
                } catch (RuntimeException e) {
                    LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] stall create failed");
                    player.sendMessage(com.skyislands.social.Fr.raw(player, MarketService.PREFIX + "Could not create the stall: " + e.getMessage()));
                }
            });
        }
    }

    static final class ListCmd extends CommandBase {
        ListCmd() {
            super("list", "List the market stalls set up by hand");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            List<String> lines = list();
            for (int i = 0; i < lines.size(); i++) ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, i == 0 ? MarketService.PREFIX + lines.get(i) : lines.get(i)));
        }
    }

    static final class Delete extends AbstractPlayerCommand {
        private final RequiredArg<Integer> number;

        Delete() {
            super("delete", "Take a hand-made stall down (its renter loses it)");
            number = withRequiredArg("number", "Stall number (see /iadmin stall list)", ArgTypes.INTEGER);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            int n = ctx.get(number);
            world.execute(() -> player.sendMessage(com.skyislands.social.Fr.raw(player, MarketService.PREFIX + delete(world, n))));
        }
    }

    /** Pull #21 */
    static final class Turn extends AbstractPlayerCommand {
        Turn() {
            super("turn", "Turn every stall post and picture frame a quarter, if they face the wrong way");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            world.execute(() -> say(ctx, turnPosts(world)));
        }
    }

    static final class Cancel extends AbstractPlayerCommand {
        Cancel() {
            super("cancel", "Forget the stall corners picked so far");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            SELECTIONS.remove(player.getUuid());
            say(ctx, "Stall corners cleared.");
        }
    }
}
