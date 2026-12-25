package com.skyislands.lore;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hypixel.hytale.component.Archetype;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.worldgen.IslandShaper;
import com.skyislands.worldgen.ShaperCache;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import java.io.IOException;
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
import java.util.function.Function;
import java.util.logging.Level;

/**
 * Four small lore shrines on the Starter Lobby island. Built once (positions remembered in
 * shrines.json); reading is triggered by using the shrine's top block (UseBlockEvent) or, as a
 * fallback, by standing within {@value #NEAR} blocks of it.
 */
public final class ShrineService {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();

    /** Shrine index -> extra hint line appended to the lore; null by default. Set by the weekly-portal system. */
    public static Function<Integer, String> hintProvider = null;

    private static final int SHRINES = 4;
    private static final double NEAR = 4.0;
    private static final long REPEAT_MS = 10L * 60L * 1000L;
    private static final int FLAGS = SetBlockSettings.NO_SEND_PARTICLES | SetBlockSettings.NO_SEND_AUDIO
            | SetBlockSettings.NO_DROP_ITEMS;
    private static final int UNLOADED = Integer.MIN_VALUE + 1;
    private static final int REJECT = Integer.MIN_VALUE;

    private static final String[] LORE_TITLES = {
            "The Shrine of the Open Sky", "The Shrine of the Fallen Lands",
            "The Shrine of the Wardens", "The Shrine of the Long Watch"};
    private static final String[][] LORE = {
            {"Before the islands there was only the sky, and the sky was not empty. It held the winds that carried the first seeds from stone to stone.",
                    "Every island you stand on is a promise that the sky still remembers."},
            {"Far below the cloud floor lie the lands that fell. Nothing grows there now, and the fog keeps what it took.",
                    "Those who look down are told to remember the ground, not to seek it."},
            {"The wardens raised the islands when the old world broke. They lifted each one by hand and bound it to the air with their own names.",
                    "They are gone, but every island still holds one of those names."},
            {"The wardens kept a watch over the sky and asked nothing in return. They left the shrines so that the watch would not be forgotten.",
                    "Whoever rests here takes up the watch for as long as they remain."}};

    private static final String[] BASE_BLOCKS = {"Rock_Marble_Brick", "Rock_Marble", "Rock_Stone_Brick"};
    private static final String[] CAP_BLOCKS = {"Rock_Gold_Brick", "Rock_Marble_Brick"};
    private static final String[] TOP_BLOCKS = {"Furniture_Temple_Light_Brazier", "Furniture_Temple_Light_Lantern",
            "Deco_Lantern", "Rock_Gold_Brick"};

    // ------------------------------------------------------------------ state

    private static JavaPlugin plugin;
    private static IslandService service;
    private static Path file;
    /** Recorded shrine positions per sky world (each world has its own copy of the lobby island). */
    private static final Map<String, List<Pos>> BY_WORLD = new ConcurrentHashMap<>();
    /** Worlds whose shrines are complete for this server run (cleared by /islandadmin shrines rebuild). */
    private static final java.util.Set<String> DONE = ConcurrentHashMap.newKeySet();
    private static ScheduledExecutorService ticker;
    private static int tickCount;
    private static final Map<String, Long> LAST_SHOWN = new ConcurrentHashMap<>();

    /** A built shrine: centre column x/z, base level y (first block above ground), top block y. */
    private static final class Pos {
        int x, z, baseY, topY;

        Pos(int x, int z, int baseY, int topY) {
            this.x = x;
            this.z = z;
            this.baseY = baseY;
            this.topY = topY;
        }
    }

    private static final class FileData {
        Map<String, List<Pos>> worlds = new java.util.HashMap<>();
    }

    private ShrineService() {
    }

    // ------------------------------------------------------------------ install / stop

    public static synchronized void install(@Nonnull JavaPlugin p, @Nonnull IslandService s) {
        plugin = p;
        service = s;
        file = p.getDataDirectory().resolve("shrines.json");
        load();
        BY_WORLD.forEach((w, l) -> { if (l.size() >= SHRINES) DONE.add(w); });
        try {
            p.getEntityStoreRegistry().registerSystem(new UseShrine());
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Shrine use-hook not registered; proximity lore only.");
        }
        ticker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Shrines");
            t.setDaemon(true);
            return t;
        });
        ticker.scheduleWithFixedDelay(ShrineService::tick, 5, 2, TimeUnit.SECONDS);
    }

    public static synchronized void stop() {
        if (ticker != null) {
            ticker.shutdownNow();
            ticker = null;
        }
    }

    // ------------------------------------------------------------------ commands

    /** Used to add /island glider; that command was removed (kept as a no-op so callers still compile). */
    public static void addTo(@Nonnull AbstractCommandCollection island, @Nonnull IslandService s) {
        // no player commands any more
    }

    /**
     * World thread: builds the four shrines in this world now, if they aren't complete there yet. Called
     * right after the lobby was generated in a new sky world (its spawn chunks are loaded then); anything
     * that doesn't fit yet is finished by the normal tick when a player comes near.
     */
    public static void buildNow(@Nonnull World world) {
        if (service == null || DONE.contains(world.getName())) return;
        try {
            tryBuild(world);
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Shrines: build in " + world.getName() + " failed");
        }
    }

    /** Adds /islandadmin shrines rebuild. */
    public static void addToAdmin(@Nonnull AbstractCommandCollection admin, @Nonnull IslandService s) {
        admin.addSubCommand(new ShrinesAdmin());
    }

    static final class ShrinesAdmin extends AbstractCommandCollection {
        ShrinesAdmin() {
            super("shrines", "Lobby lore shrines");
            addSubCommand(new Rebuild());
        }
    }

    static final class Rebuild extends CommandBase {
        Rebuild() {
            super("rebuild", "Rebuild the lobby shrines (missing blocks are put back)");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            DONE.clear();
            ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, "[Sky Islands] The lobby shrines will be rebuilt shortly. Stay on the lobby island so its chunks are loaded."));
        }
    }

    // ------------------------------------------------------------------ persistence

    private static void load() {
        BY_WORLD.clear();
        try {
            if (Files.exists(file)) {
                FileData d = new Gson().fromJson(Files.readString(file, StandardCharsets.UTF_8), FileData.class);
                if (d != null && d.worlds != null) d.worlds.forEach((w, l) -> { if (l != null) BY_WORLD.put(w, new ArrayList<>(l)); });
            }
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read shrines.json; shrines will be recomputed.");
        }
    }

    private static void save() {
        try {
            FileData d = new FileData();
            BY_WORLD.forEach((w, l) -> d.worlds.put(w, new ArrayList<>(l)));
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.createDirectories(file.getParent());
            Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(d), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save shrines.json");
        }
    }

    // ------------------------------------------------------------------ tick

    private static void tick() {
        try {
            tickCount++;
            for (World world : Universe.get().getWorlds().values()) {
                if (!IslandService.isSkyWorld(world) || world.getPlayerCount() == 0) continue;
                boolean build = !DONE.contains(world.getName());
                world.execute(() -> {
                    try {
                        if (build) tryBuild(world);
                        checkProximity(world);
                    } catch (RuntimeException e) {
                        LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Shrine tick failed");
                    }
                });
            }
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Shrine tick failed");
        }
    }

    // ------------------------------------------------------------------ building

    private static int blockIdByName(String[] candidates) {
        var map = BlockType.getAssetMap();
        if (map == null) return -1;
        for (String n : candidates) {
            int i = map.getIndexOrDefault(n, -1);
            if (i > 0) return i;
        }
        return -1;
    }

    /** Block id at a position, or -1 if its chunk section isn't loaded. */
    private static int blockAt(ChunkStore cs, int x, int y, int z) {
        Ref<ChunkStore> ref = cs.getChunkSectionReferenceAtBlock(x, y, z);
        if (ref == null || !ref.isValid()) return -1;
        BlockSection s = cs.getStore().getComponent(ref, BlockSection.getComponentType());
        return s == null ? -1 : s.get(x, y, z);
    }

    private static boolean isPlant(BlockType t) {
        return t != null && t.getId() != null && t.getId().startsWith("Plant_");
    }

    /** Y of the highest solid ground block in this column, REJECT if unsuitable, UNLOADED if not loaded. */
    private static int groundY(ChunkStore cs, int x, int z, int fromY, int toY) {
        var map = BlockType.getAssetMap();
        for (int y = fromY; y >= toY; y--) {
            int id = blockAt(cs, x, y, z);
            if (id == -1) return UNLOADED;
            if (id == 0) continue;
            BlockType t = map.getAsset(id);
            if (isPlant(t)) continue;
            if (t == null || t.getId() == null || !t.isCubeDrawType()) return REJECT;
            String s = t.getId();
            if (s.contains("Leaves") || s.contains("Water") || s.startsWith("Wood_")) return REJECT;
            return y;
        }
        return REJECT;
    }

    private static boolean setAt(ChunkStore cs, int x, int y, int z, int id, int flags) {
        Ref<ChunkStore> ref = cs.getChunkSectionReferenceAtBlock(x, y, z);
        if (ref == null || !ref.isValid()) return false;
        BlockType type = id == 0 ? BlockType.EMPTY : BlockType.getAssetMap().getAsset(id);
        return BlockOperations.setBlock(cs, ref, x, y, z, id, type, 0, 0, flags);
    }

    private static void tryBuild(World world) {
        IslandPlot plot = service.registry().starter();
        if (plot == null) return;
        ChunkStore cs = world.getChunkStore();
        int baseId = blockIdByName(BASE_BLOCKS);
        int capId = blockIdByName(CAP_BLOCKS);
        int topId = blockIdByName(TOP_BLOCKS);
        if (baseId <= 0 || capId <= 0 || topId <= 0) {
            if (tickCount % 30 == 1) LOG.at(Level.WARNING).log("[SkyIslands] Shrines: required blocks missing on this server.");
            DONE.add(world.getName());
            return;
        }
        List<Pos> shrines = BY_WORLD.getOrDefault(world.getName(), List.of());

        List<Pos> result = new ArrayList<>();
        for (int i = 0; i < SHRINES; i++) {
            Pos known = i < shrines.size() ? shrines.get(i) : null;
            Pos p = known != null ? known : plan(cs, plot, i);
            if (p == null) {
                if (tickCount % 30 == 1) {
                    LOG.at(Level.INFO).log("[SkyIslands] Shrines (" + world.getName() + "): no loaded, level spot yet for shrine " + (i + 1) + "; waiting for a player near the lobby.");
                }
                return; // try again on the next tick; nothing is recorded until all four fit
            }
            result.add(p);
        }
        for (Pos p : result) {
            if (!buildOne(cs, p, baseId, capId, topId)) {
                if (tickCount % 30 == 1) LOG.at(Level.INFO).log("[SkyIslands] Shrines: chunk not ready, retrying.");
                return;
            }
        }
        BY_WORLD.put(world.getName(), result);
        save();
        DONE.add(world.getName());
        StringBuilder where = new StringBuilder();
        for (Pos p : result) where.append(" (").append(p.x).append(", ").append(p.topY).append(", ").append(p.z).append(")");
        LOG.at(Level.INFO).log("[SkyIslands] Lobby shrines built in " + world.getName() + " at" + where);
    }

    /** Finds a free, loaded 3x3 spot for shrine i, or null. */
    private static Pos plan(ChunkStore cs, IslandPlot plot, int i) {
        IslandShaper shaper = ShaperCache.get(plot);
        double baseAngle = Math.PI / 4 + i * (Math.PI / 2);
        double radius = plot.islandWidth() / 2.0 * 0.6;
        double[] jitter = {0, 0.12, -0.12, 0.25, -0.25, 0.4, -0.4};
        double[] shrink = {1.0, 0.85, 0.7};
        for (double sh : shrink) {
            for (double j : jitter) {
                double a = baseAngle + j;
                int cx = plot.centerWorldX() + (int) Math.round(Math.cos(a) * radius * sh);
                int cz = plot.centerWorldZ() + (int) Math.round(Math.sin(a) * radius * sh);
                Pos p = evaluate(cs, shaper, plot, cx, cz);
                if (p != null) return p;
            }
        }
        return null;
    }

    private static Pos evaluate(ChunkStore cs, IslandShaper shaper, IslandPlot plot, int cx, int cz) {
        int from = plot.topElevationY() + 12;
        int to = plot.topElevationY() - 30;
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (shaper.column(cx + dx, cz + dz) == null) return null;
                int g = groundY(cs, cx + dx, cz + dz, from, to);
                if (g == UNLOADED || g == REJECT) return null;
                min = Math.min(min, g);
                max = Math.max(max, g);
            }
        }
        if (max - min > 2) return null;
        int baseY = max + 1;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int y = baseY; y <= baseY + 6; y++) {
                    int id = blockAt(cs, cx + dx, y, cz + dz);
                    if (id == -1) return null;
                    if (id != 0 && !isPlant(BlockType.getAssetMap().getAsset(id))) return null;
                }
            }
        }
        return new Pos(cx, cz, baseY, baseY + 3);
    }

    /**
     * Base: 3x3 at baseY (columns filled down to the ground). Pillars: two 3-high columns on opposite
     * corners with gold caps. Centre: a pedestal, then the top block (brazier/lantern).
     */
    private static boolean buildOne(ChunkStore cs, Pos p, int baseId, int capId, int topId) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int y = p.baseY - 3; y <= p.baseY; y++) {
                    int cur = blockAt(cs, p.x + dx, y, p.z + dz);
                    if (cur == -1) return false;
                    if (y == p.baseY || cur == 0) {
                        if (cur != 0 && cur != baseId && !isPlant(BlockType.getAssetMap().getAsset(cur))) continue;
                        if (cur != baseId && !setAt(cs, p.x + dx, y, p.z + dz, baseId, FLAGS)) return false;   // the server says false for a block already there
                    }
                }
            }
        }
        int[][] pillars = {{-1, -1}, {1, 1}};
        for (int[] c : pillars) {
            for (int h = 1; h <= 3; h++) {
                if (!placeIfFree(cs, p.x + c[0], p.baseY + h, p.z + c[1], baseId, FLAGS)) return false;
            }
            if (!placeIfFree(cs, p.x + c[0], p.baseY + 4, p.z + c[1], capId, FLAGS)) return false;
        }
        if (!placeIfFree(cs, p.x, p.baseY + 1, p.z, baseId, FLAGS)) return false;
        if (!placeIfFree(cs, p.x, p.baseY + 2, p.z, baseId, FLAGS)) return false;
        return placeIfFree(cs, p.x, p.baseY + 3, p.z, topId, 0);
    }

    private static boolean placeIfFree(ChunkStore cs, int x, int y, int z, int id, int flags) {
        int cur = blockAt(cs, x, y, z);
        if (cur == -1) return false;
        if (cur == id) return true;
        if (cur != 0 && !isPlant(BlockType.getAssetMap().getAsset(cur))) return true; // leave foreign blocks alone
        return setAt(cs, x, y, z, id, flags);
    }

    // ------------------------------------------------------------------ lore

    private static void show(PlayerRef player, int idx) {
        List<String> lines = new ArrayList<>();
        lines.add("[" + LORE_TITLES[idx] + "]");
        for (String s : LORE[idx]) lines.add(s);
        Function<Integer, String> hp = hintProvider;
        if (hp != null) {
            try {
                String hint = hp.apply(idx);
                if (hint != null && !hint.isBlank()) lines.add(hint);
            } catch (RuntimeException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] hintProvider failed");
            }
        }
        for (String l : lines) player.sendMessage(com.skyislands.social.Fr.raw(player, l));
        LAST_SHOWN.put(player.getUuid() + ":" + idx, System.currentTimeMillis());
    }

    /** Runs on the world thread. */
    private static void checkProximity(World world) {
        List<Pos> list = BY_WORLD.getOrDefault(world.getName(), List.of());
        if (list.size() < SHRINES) return;
        long now = System.currentTimeMillis();
        for (PlayerRef pr : world.getPlayerRefs()) {
            Vector3d pos;
            try {
                pos = pr.getTransform().getPosition();
            } catch (RuntimeException e) {
                continue;
            }
            for (int i = 0; i < list.size(); i++) {
                Pos s = list.get(i);
                double dx = pos.x - (s.x + 0.5), dz = pos.z - (s.z + 0.5), dy = pos.y - s.topY;
                if (dx * dx + dz * dz > NEAR * NEAR || Math.abs(dy) > 6) continue;
                Long last = LAST_SHOWN.get(pr.getUuid() + ":" + i);
                if (last == null || now - last > REPEAT_MS) show(pr, i);
            }
        }
    }

    // ------------------------------------------------------------------ use hook

    /** F-key on a shrine's top block shows its lore at once (not rate limited). Never cancels. */
    static final class UseShrine extends EntityEventSystem<EntityStore, UseBlockEvent.Pre> {
        UseShrine() {
            super(UseBlockEvent.Pre.class);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return Archetype.empty();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull UseBlockEvent.Pre event) {
            var target = event.getTargetBlock();
            if (target == null) return;
            PlayerRef player = chunk.getComponent(index, PlayerRef.getComponentType());
            if (player == null) return;
            for (List<Pos> list : BY_WORLD.values()) {
                for (int i = 0; i < list.size(); i++) {
                    Pos s = list.get(i);
                    if (target.x == s.x && target.z == s.z && Math.abs(target.y - s.topY) <= 1) {
                        show(player, i);
                        return;
                    }
                }
            }
        }
    }
}
