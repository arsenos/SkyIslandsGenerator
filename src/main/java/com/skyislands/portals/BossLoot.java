package com.skyislands.portals;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathSystems;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.spawn.ISpawnProvider;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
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
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * The weekly boss of each portal survival world. Once per week per world, after the world is loaded
 * and a player is inside, one boss is spawned on the surface 500-900 blocks from the world spawn and
 * its rough whereabouts are announced. The first kill of that boss in the week places a chest with
 * rare items at the spot where it fell and names the killer server-wide; later kills that week (if
 * an admin spawns another, or the same boss role is met again) drop only their normal loot.
 * <p>
 * Death is observed through a real signal: a {@link DeathSystems.OnDeathSystem} (a RefChangeSystem on
 * {@link DeathComponent}) registered on the entity store, matched against the boss's stored UUID.
 * State lives in portal_boss.json in the plugin data folder.
 */
public final class BossLoot {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final long TICK_S = 5L;
    private static final int MAX_ATTEMPTS = 12;
    private static final long RETRY_AFTER_FAIL_MS = 5L * 60L * 1000L;
    private static final int WORLD_TOP = 319;
    private static final int SECTION = 32;
    private static final int SECTION_LOAD_FLAGS = 4;   // as IslandBuilder: load (and generate) the section
    private static final double MATCH_RANGE = 96.0;     // fallback match by role near the spawn spot

    /** Strong existing roles, first available wins (checked with NPCPlugin.hasRoleName). */
    private static final String[] DEFAULT_ROLES = {"Shadow_Knight", "Yeti", "Golem_Firesteel", "Rex_Cave"};
    private static final String[] CHEST_BLOCKS = {"Furniture_Dungeon_Chest_Epic_Large", "Furniture_Ancient_Chest_Large",
            "Furniture_Kweebec_Chest_Large", "Furniture_Dungeon_Chest_Epic"};
    private static final String BOSS_NAME = "The Hollow Warden";

    private static final String[] LOOT_WEAPONS = {"Weapon_Longsword_Onyxium", "Weapon_Battleaxe_Onyxium",
            "Weapon_Staff_Onyxium", "Weapon_Shortbow_Onyxium", "Weapon_Daggers_Adamantite_Saurian",
            "Weapon_Spear_Adamantite_Saurian", "Weapon_Longsword_Adamantite_Saurian", "Weapon_Mace_Onyxium"};
    private static final String[] LOOT_ARMOR = {"Armor_Onyxium_Chest", "Armor_Onyxium_Head", "Armor_Onyxium_Legs",
            "Armor_Onyxium_Hands", "Armor_Adamantite_Chest", "Armor_Adamantite_Head"};
    private static final String[] LOOT_TOOLS = {"Tool_Pickaxe_Onyxium", "Tool_Pickaxe_Adamantite", "Tool_Hatchet_Onyxium"};
    private static final String[][] LOOT_BARS = {{"Ingredient_Bar_Onyxium", "6"}, {"Ingredient_Bar_Adamantite", "8"},
            {"Ingredient_Bar_Mithril", "10"}};

    private static Path file;
    private static ScheduledExecutorService scheduler;
    private static boolean systemRegistered;
    private static final Object LOCK = new Object();
    private static FileData data = new FileData();
    /** Worlds with a spawn attempt in flight (chunk loading). */
    private static final Set<String> ATTEMPTING = ConcurrentHashMap.newKeySet();
    private static final Map<String, Integer> ATTEMPTS = new ConcurrentHashMap<>();
    private static final Map<String, Long> FAILED_UNTIL = new ConcurrentHashMap<>();

    private BossLoot() {
    }

    // ------------------------------------------------------------------ state (portal_boss.json)

    static final class WorldState {
        long seed;
        boolean spawned;
        String role;
        String bossUuid;
        double x, y, z;
        boolean killed;
        String killer;
        boolean lootPlaced;
        int lootX, lootY, lootZ;
    }

    static final class FileData {
        long week = Long.MIN_VALUE;
        String[] roles = DEFAULT_ROLES.clone();
        Map<String, WorldState> worlds = new HashMap<>();
    }

    // ------------------------------------------------------------------ lifecycle

    public static void install(@Nonnull JavaPlugin plugin) {
        stop();
        file = plugin.getDataDirectory().resolve("portal_boss.json");
        load();
        if (!systemRegistered) {
            try {
                plugin.getEntityStoreRegistry().registerSystem(new BossDeath());
                systemRegistered = true;
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Portal boss death hook not registered; boss loot is disabled.");
                return;
            }
        }
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-PortalBoss");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(BossLoot::tick, 10L, TICK_S, TimeUnit.SECONDS);
        LOG.at(Level.INFO).log("[SkyIslands] Portal bosses enabled (roles " + String.join(", ", data.roles) + ").");
    }

    public static void stop() {
        ScheduledExecutorService s = scheduler;
        scheduler = null;
        if (s != null) s.shutdownNow();
        ATTEMPTING.clear();
        ATTEMPTS.clear();
        FAILED_UNTIL.clear();
    }

    /** Lines for an admin status command. */
    @Nonnull
    public static List<String> status() {
        List<String> out = new ArrayList<>();
        synchronized (LOCK) {
            out.add("Portal bosses, week " + data.week + ":");
            if (data.worlds.isEmpty()) out.add("  No boss has been raised this week.");
            for (Map.Entry<String, WorldState> e : data.worlds.entrySet()) {
                WorldState s = e.getValue();
                out.add("  " + e.getKey() + ": " + (!s.spawned ? "not spawned"
                        : s.role + " at " + (int) s.x + ", " + (int) s.y + ", " + (int) s.z
                        + (s.killed ? "; slain by " + s.killer + (s.lootPlaced ? ", chest at " + s.lootX + ", " + s.lootY + ", " + s.lootZ : ", loot pending")
                        : "; alive")));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ persistence

    private static void load() {
        synchronized (LOCK) {
            data = new FileData();
            try {
                if (Files.exists(file)) {
                    FileData d = new Gson().fromJson(Files.readString(file, StandardCharsets.UTF_8), FileData.class);
                    if (d != null) {
                        if (d.worlds == null) d.worlds = new HashMap<>();
                        if (d.roles == null || d.roles.length == 0) d.roles = DEFAULT_ROLES.clone();
                        data = d;
                    }
                }
            } catch (Exception e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read portal_boss.json; starting fresh.");
            }
            save();
        }
    }

    /** Caller holds LOCK. */
    private static void save() {
        if (file == null) return;
        try {
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.createDirectories(file.getParent());
            Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(data), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save portal_boss.json");
        }
    }

    /** Caller holds LOCK. Clears everything when the week has turned. */
    private static void rollWeek() {
        long week;
        try {
            week = PortalService.weekIndex();
        } catch (RuntimeException | LinkageError e) {
            return;
        }
        if (week != data.week) {
            data.week = week;
            data.worlds.clear();
            ATTEMPTS.clear();
            FAILED_UNTIL.clear();
            save();
        }
    }

    // ------------------------------------------------------------------ scheduler (spawning)

    private static void tick() {
        try {
            List<PortalService.ActivePortal> portals = PortalService.active();
            synchronized (LOCK) {
                rollWeek();
            }
            if (portals == null) return;
            long now = System.currentTimeMillis();
            for (PortalService.ActivePortal p : portals) {
                String name = p.survivalWorld();
                if (name == null) continue;
                World w = Universe.get().getWorld(name);
                if (w == null || !w.isAlive() || w.getPlayerCount() <= 0) continue;
                long seed = seedOf(w);
                synchronized (LOCK) {
                    WorldState s = data.worlds.get(name);
                    if (s != null && s.seed != seed) {   // the world was recreated: its boss went with it
                        data.worlds.remove(name);
                        ATTEMPTS.remove(name);
                        s = null;
                        save();
                    }
                    if (s != null && s.spawned) continue;
                }
                Long until = FAILED_UNTIL.get(name);
                if (until != null && now < until) continue;
                if (!ATTEMPTING.add(name)) continue;
                String gate = p.gateName();
                w.execute(() -> {
                    try {
                        beginAttempt(w, gate, seed);
                    } catch (RuntimeException e) {
                        ATTEMPTING.remove(name);
                        LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Portal boss spawn attempt failed in " + name);
                    }
                });
            }
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Portal boss tick failed");
        }
    }

    private static long seedOf(World w) {
        try {
            return w.getWorldConfig().getSeed();
        } catch (RuntimeException e) {
            return 0L;
        }
    }

    /** World thread. Picks a spot and loads its column; the rest runs when the sections are ready. */
    private static void beginAttempt(World w, String gate, long seed) {
        String name = w.getName();
        double sx = 0, sz = 0;
        try {
            ISpawnProvider sp = w.getWorldConfig().getSpawnProvider();
            Transform[] pts = sp == null ? null : sp.getSpawnPoints();
            if (pts != null && pts.length > 0 && pts[0] != null) {
                sx = pts[0].getPosition().x;
                sz = pts[0].getPosition().z;
            }
        } catch (RuntimeException ignored) {
            // spawn at the origin
        }
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        double ang = rnd.nextDouble(Math.PI * 2), dist = 500 + rnd.nextDouble(400);
        int x = (int) Math.floor(sx + Math.cos(ang) * dist);
        int z = (int) Math.floor(sz + Math.sin(ang) * dist);
        ChunkStore cs = w.getChunkStore();
        List<CompletableFuture<?>> loads = new ArrayList<>();
        for (int y = 0; y <= WORLD_TOP; y += SECTION) {
            loads.add(cs.getChunkSectionReferenceAtBlockAsync(x, y, z, SECTION_LOAD_FLAGS));
        }
        final double fsx = sx, fsz = sz;
        CompletableFuture.allOf(loads.toArray(new CompletableFuture[0]))
                .orTimeout(60, TimeUnit.SECONDS)
                .whenComplete((v, err) -> {
                    if (err != null) {
                        failAttempt(name, "chunk load failed: " + err);
                        return;
                    }
                    try {
                        w.execute(() -> {
                            try {
                                finishAttempt(w, gate, seed, x, z, fsx, fsz);
                            } catch (RuntimeException e) {
                                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Portal boss spawn failed in " + name);
                                failAttempt(name, "exception");
                            }
                        });
                    } catch (RuntimeException e) {
                        failAttempt(name, "world gone");
                    }
                });
    }

    private static void failAttempt(String name, String why) {
        ATTEMPTING.remove(name);
        int n = ATTEMPTS.merge(name, 1, Integer::sum);
        if (n >= MAX_ATTEMPTS) {
            ATTEMPTS.remove(name);
            FAILED_UNTIL.put(name, System.currentTimeMillis() + RETRY_AFTER_FAIL_MS);
            LOG.at(Level.WARNING).log("[SkyIslands] Portal boss: no spawn spot found in " + name + " after "
                    + MAX_ATTEMPTS + " tries (" + why + "); trying again in 5 minutes.");
        }
    }

    /** World thread, column loaded. Finds the surface and spawns the boss. */
    private static void finishAttempt(World w, String gate, long seed, int x, int z, double sx, double sz) {
        String name = w.getName();
        if (!w.isAlive()) {
            ATTEMPTING.remove(name);
            return;
        }
        ChunkStore cs = w.getChunkStore();
        int ground = surfaceY(cs, x, z);
        if (ground < 0) {
            failAttempt(name, "no dry ground at " + x + ", " + z);
            return;
        }
        String role = pickRole();
        if (role == null) {
            ATTEMPTING.remove(name);
            FAILED_UNTIL.put(name, Long.MAX_VALUE);
            LOG.at(Level.WARNING).log("[SkyIslands] Portal boss: none of the roles " + String.join(", ", data.roles) + " exist on this server.");
            return;
        }
        Store<EntityStore> store = w.getEntityStore().getStore();
        Vector3d pos = new Vector3d(x + 0.5, ground + 1.0, z + 0.5);
        Rotation3f rot = Rotation3f.lookAt(sx - pos.x, 0.0, sz - pos.z);
        var pair = NPCPlugin.get().spawnNPC(store, role, null, pos, rot);
        Ref<EntityStore> ref = pair == null ? null : pair.first();
        if (ref == null || !ref.isValid()) {
            failAttempt(name, "spawnNPC returned nothing for role " + role);
            return;
        }
        String uuid = null;
        try {
            UUIDComponent u = store.getComponent(ref, UUIDComponent.getComponentType());
            if (u != null && u.getUuid() != null) uuid = u.getUuid().toString();
        } catch (RuntimeException ignored) {
            // fall back to matching by role and place
        }
        try {
            store.putComponent(ref, Nameplate.getComponentType(), com.skyislands.util.Names.plate(BOSS_NAME, com.skyislands.util.Names.RED));
        } catch (RuntimeException | LinkageError ignored) {
            // keep the role's own name
        }
        synchronized (LOCK) {
            rollWeek();
            WorldState s = new WorldState();
            s.seed = seed;
            s.spawned = true;
            s.role = role;
            s.bossUuid = uuid;
            s.x = pos.x;
            s.y = pos.y;
            s.z = pos.z;
            data.worlds.put(name, s);
            save();
        }
        ATTEMPTING.remove(name);
        ATTEMPTS.remove(name);
        LOG.at(Level.INFO).log("[SkyIslands] Portal boss " + role + " (" + uuid + ") raised in " + name + " at "
                + (int) pos.x + ", " + (int) pos.y + ", " + (int) pos.z);
        String dir = PortalHints.direction(pos.x - sx, pos.z - sz);
        String where = gate == null || gate.isBlank() ? "Beyond one of the gates" : "Beyond the " + gate;
        PortalService.announce(where + ", something old has woken. It keeps to the " + dir
                + ", far from where travellers arrive. Whoever brings it down first this week claims its hoard.");
    }

    @Nullable
    private static String pickRole() {
        String[] roles;
        synchronized (LOCK) {
            roles = data.roles.clone();
        }
        NPCPlugin npc = NPCPlugin.get();
        for (String r : roles) {
            try {
                if (r != null && npc.hasRoleName(r)) return r;
            } catch (RuntimeException ignored) {
                // try the next one
            }
        }
        return null;
    }

    /** Y of the highest dry, solid ground block, or -1 (water, leaves, unloaded or too crowded). */
    private static int surfaceY(ChunkStore cs, int x, int z) {
        var map = BlockType.getAssetMap();
        for (int y = WORLD_TOP; y > 1; y--) {
            Ref<ChunkStore> ref = cs.getChunkSectionReferenceAtBlock(x, y, z);
            if (ref == null || !ref.isValid()) return -1;
            if (fluidAt(cs, ref, x, y, z)) return -1;
            BlockSection sec = cs.getStore().getComponent(ref, BlockSection.getComponentType());
            if (sec == null) return -1;
            int id = sec.get(x, y, z);
            if (id == 0) continue;
            BlockType t = map.getAsset(id);
            String n = t == null ? null : t.getId();
            if (n != null && n.startsWith("Plant_")) continue;
            if (t == null || n == null || !t.isCubeDrawType()) return -1;
            if (n.contains("Leaves") || n.contains("Water") || n.contains("Lava") || n.startsWith("Wood_")) return -1;
            // room for a large body
            for (int dy = 1; dy <= 4; dy++) {
                int a = blockAt(cs, x, y + dy, z);
                if (a == -1) return -1;
                if (a != 0) {
                    BlockType at = map.getAsset(a);
                    if (at == null || at.getId() == null || !at.getId().startsWith("Plant_")) return -1;
                }
            }
            return y;
        }
        return -1;
    }

    private static boolean fluidAt(ChunkStore cs, Ref<ChunkStore> ref, int x, int y, int z) {
        try {
            FluidSection f = cs.getStore().getComponent(ref, FluidSection.getComponentType());
            return f != null && f.getFluidId(x, y, z) != 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static int blockAt(ChunkStore cs, int x, int y, int z) {
        Ref<ChunkStore> ref = cs.getChunkSectionReferenceAtBlock(x, y, z);
        if (ref == null || !ref.isValid()) return -1;
        BlockSection s = cs.getStore().getComponent(ref, BlockSection.getComponentType());
        return s == null ? -1 : s.get(x, y, z);
    }

    // ------------------------------------------------------------------ death

    /** Called from the death system (world thread). */
    private static void onNpcDeath(World world, Ref<EntityStore> ref, DeathComponent death,
                                   CommandBuffer<EntityStore> buffer) {
        String name = world.getName();
        WorldState s;
        synchronized (LOCK) {
            s = data.worlds.get(name);
        }
        if (s == null || !s.spawned) return;
        NPCComponent npc = buffer.getComponent(ref, NPCComponent.getComponentType());
        if (npc == null) return;
        TransformComponent tc = buffer.getComponent(ref, TransformComponent.getComponentType());
        Vector3d at = tc == null ? new Vector3d(s.x, s.y, s.z) : new Vector3d(tc.getPosition());

        boolean isBoss;
        UUIDComponent u = buffer.getComponent(ref, UUIDComponent.getComponentType());
        if (s.bossUuid != null && u != null && u.getUuid() != null) {
            isBoss = s.bossUuid.equals(u.getUuid().toString());
        } else {
            double dx = at.x - s.x, dz = at.z - s.z;
            isBoss = s.role != null && s.role.equals(npc.getRoleName()) && dx * dx + dz * dz <= MATCH_RANGE * MATCH_RANGE;
        }
        if (!isBoss) return;

        String killer = killerName(death, buffer);
        int bx = (int) Math.floor(at.x), by = (int) Math.floor(at.y), bz = (int) Math.floor(at.z);
        synchronized (LOCK) {
            if (s.killed) {
                LOG.at(Level.INFO).log("[SkyIslands] Portal boss in " + name + " killed again by " + killer + "; no special loot.");
                return;
            }
            s.killed = true;
            s.killer = killer;
            s.lootX = bx;
            s.lootY = by;
            s.lootZ = bz;
            save();
        }
        LOG.at(Level.INFO).log("[SkyIslands] Portal boss in " + name + " slain by " + killer + " at " + bx + ", " + by + ", " + bz);
        if (killer != null) com.skyislands.social.Stats.bossBeaten(killer);   // batch 11: Portal Raider
        String gate = gateFor(name);
        PortalService.announce(killer + " has slain " + BOSS_NAME + (gate == null ? "" : " beyond the " + gate)
                + ". Its hoard lies where it fell, and it is claimed for this week.");
        // place the chest after the death systems have run
        world.execute(() -> placeLoot(world, s));
    }

    private static String killerName(DeathComponent death, CommandBuffer<EntityStore> buffer) {
        try {
            Damage d = death.getDeathInfo();
            if (d != null && d.getSource() instanceof Damage.EntitySource es) {
                Ref<EntityStore> k = es.getRef();
                if (k != null && k.isValid()) {
                    PlayerRef pr = buffer.getComponent(k, PlayerRef.getComponentType());
                    if (pr != null && pr.getUsername() != null) return pr.getUsername();
                }
            }
        } catch (RuntimeException ignored) {
            // unknown killer
        }
        return "An unknown hand";
    }

    @Nullable
    private static String gateFor(String survivalWorld) {
        try {
            for (PortalService.ActivePortal p : PortalService.active()) {
                if (survivalWorld.equals(p.survivalWorld())) return p.gateName();
            }
        } catch (RuntimeException | LinkageError ignored) {
            // no gate name
        }
        return null;
    }

    // ------------------------------------------------------------------ loot

    /** World thread. Places a chest at (or just above) the death spot, then fills it; falls back to item drops. */
    private static void placeLoot(World world, WorldState s) {
        List<ItemStack> items = lootItems();
        ChunkStore cs = world.getChunkStore();
        int[] spot = chestSpot(cs, s.lootX, s.lootY, s.lootZ);
        int chestId = -1;
        BlockType chestType = null;
        var map = BlockType.getAssetMap();
        for (String n : CHEST_BLOCKS) {
            int id = map.getIndexOrDefault(n, -1);
            if (id > 0) {
                chestId = id;
                chestType = map.getAsset(id);
                break;
            }
        }
        if (spot == null || chestId <= 0 || chestType == null) {
            dropItems(world, s, items);
            return;
        }
        Ref<ChunkStore> sec = cs.getChunkSectionReferenceAtBlock(spot[0], spot[1], spot[2]);
        if (sec == null || !sec.isValid() || !BlockOperations.setBlock(cs, sec, spot[0], spot[1], spot[2], chestId, chestType, 0, 0, 0)) {
            dropItems(world, s, items);
            return;
        }
        synchronized (LOCK) {
            s.lootX = spot[0];
            s.lootY = spot[1];
            s.lootZ = spot[2];
            save();
        }
        fillChest(world, s, items, 0);
    }

    /** The block entity may appear a tick after the block: retry a few times before dropping items instead. */
    private static void fillChest(World world, WorldState s, List<ItemStack> items, int tries) {
        ItemContainerBlock box = null;
        try {
            box = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, s.lootX, s.lootY, s.lootZ);
        } catch (RuntimeException ignored) {
            // not there yet
        }
        if (box == null) {
            if (tries >= 10) {
                LOG.at(Level.WARNING).log("[SkyIslands] Portal boss chest has no container; dropping the loot instead.");
                dropItems(world, s, items);
                return;
            }
            ScheduledExecutorService sch = scheduler;
            if (sch == null) {
                dropItems(world, s, items);
                return;
            }
            sch.schedule(() -> {
                try {
                    world.execute(() -> fillChest(world, s, items, tries + 1));
                } catch (RuntimeException ignored) {
                    // world gone
                }
            }, 500L, TimeUnit.MILLISECONDS);
            return;
        }
        SimpleItemContainer c = box.getItemContainer();
        List<ItemStack> left = new ArrayList<>();
        for (ItemStack it : items) {
            try {
                var tx = c.addItemStack(it);
                if (tx == null || !tx.succeeded()) left.add(it);
            } catch (RuntimeException e) {
                left.add(it);
            }
        }
        synchronized (LOCK) {
            s.lootPlaced = true;
            save();
        }
        if (!left.isEmpty()) dropItems(world, s, left);
        LOG.at(Level.INFO).log("[SkyIslands] Portal boss chest filled in " + world.getName() + " at "
                + s.lootX + ", " + s.lootY + ", " + s.lootZ + " (" + (items.size() - left.size()) + " stacks)");
    }

    /** Free air block with a solid block below, at or a little above the death spot; null if none loaded. */
    @Nullable
    private static int[] chestSpot(ChunkStore cs, int x, int y, int z) {
        for (int yy = y; yy <= Math.min(WORLD_TOP - 2, y + 8); yy++) {
            int here = blockAt(cs, x, yy, z);
            int above = blockAt(cs, x, yy + 1, z);
            int below = blockAt(cs, x, yy - 1, z);
            if (here == -1 || above == -1 || below == -1) return null;
            if (here == 0 && above == 0 && below != 0) return new int[]{x, yy, z};
        }
        for (int yy = y; yy > Math.max(1, y - 8); yy--) {
            int here = blockAt(cs, x, yy, z);
            int below = blockAt(cs, x, yy - 1, z);
            if (here == -1 || below == -1) return null;
            if (here == 0 && below != 0) return new int[]{x, yy, z};
        }
        return null;
    }

    private static void dropItems(World world, WorldState s, List<ItemStack> items) {
        try {
            Store<EntityStore> store = world.getEntityStore().getStore();
            Holder<EntityStore>[] drops = ItemComponent.generateItemDrops(store, items,
                    new Vector3d(s.lootX + 0.5, s.lootY + 0.5, s.lootZ + 0.5), Rotation3f.ZERO);
            if (drops != null && drops.length > 0) store.addEntities(drops, AddReason.SPAWN);
            synchronized (LOCK) {
                s.lootPlaced = true;
                save();
            }
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not drop the portal boss loot");
        }
    }

    /** A weapon, an armour piece, a tool and rare bars; all ids checked against the item assets. */
    private static List<ItemStack> lootItems() {
        long week;
        synchronized (LOCK) {
            week = data.week;
        }
        Random rnd = new Random(week * 31L + System.nanoTime());
        List<ItemStack> out = new ArrayList<>();
        addIfExists(out, LOOT_WEAPONS[rnd.nextInt(LOOT_WEAPONS.length)], 1);
        addIfExists(out, LOOT_ARMOR[rnd.nextInt(LOOT_ARMOR.length)], 1);
        addIfExists(out, LOOT_TOOLS[rnd.nextInt(LOOT_TOOLS.length)], 1);
        for (String[] b : LOOT_BARS) addIfExists(out, b[0], Integer.parseInt(b[1]));
        return out;
    }

    private static void addIfExists(List<ItemStack> out, String id, int qty) {
        try {
            if (Item.getAssetMap().getAsset(id) != null) out.add(new ItemStack(id, qty));
        } catch (RuntimeException ignored) {
            // skip unknown item
        }
    }

    // ------------------------------------------------------------------ death system

    /** Runs when any NPC gets a DeathComponent (it just died). Never changes the death itself. */
    static final class BossDeath extends DeathSystems.OnDeathSystem {
        @Override
        public Query<EntityStore> getQuery() {
            return NPCComponent.getComponentType();
        }

        @Override
        public void onComponentAdded(@Nonnull Ref<EntityStore> ref, @Nonnull DeathComponent death,
                                     @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
            try {
                World world = store.getExternalData().getWorld();
                if (world == null || !PortalService.isPortalWorld(world.getName())) return;
                onNpcDeath(world, ref, death, buffer);
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Portal boss death check failed");
            }
        }
    }
}
