package com.skyislands.protect;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.skyislands.grid.IslandPlot;
import com.skyislands.worldgen.IslandShaper;
import com.skyislands.worldgen.ShaperCache;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/**
 * One chest of survival basics placed on the ground a couple of blocks from an island's spawn
 * point (no bed). Given once per island; recorded in island-flags.json.
 */
public final class StarterChest {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();

    /** Chest block candidates, first match wins (names from the server's item list). */
    private static final String[] CHEST_BLOCKS = {
            "Furniture_Crude_Chest_Small", "Furniture_Village_Chest_Small", "Furniture_Lumberjack_Chest_Small",
            "Furniture_Kweebec_Chest_Small", "Furniture_Tavern_Chest_Small"
    };

    /** The only glider item in the game assets (Server/Item/Items/Glider). Also given by /island glider. */
    public static final String GLIDER_ID = "Glider_Scrap";

    /** Item id, amount. Ids that don't exist on this server are skipped (and logged). */
    private static final Object[][] CONTENTS = {
            {"Tool_Pickaxe_Crude", 1},
            {"Tool_Hatchet_Crude", 1},
            {"Tool_Shovel_Crude", 1},
            {"Tool_Hoe_Crude", 1},
            {"Weapon_Sword_Crude", 1},
            {GLIDER_ID, 1},
            {"Furniture_Crude_Torch", 16},
            {"Plant_Sapling_Oak", 4},
            {"Plant_Sapling_Apple", 2},
            {"Plant_Seeds_Wheat", 8},
            {"Plant_Seeds_Carrot", 4},
            {"Plant_Seeds_Potato", 4},
            {"Food_Bread", 8},
            {"Plant_Fruit_Apple", 6},
            {"*Container_Bucket_State_Filled_Water", 1},   // Pull #22: the game's name for a full water bucket (seen in a player's saved inventory)
            {"Soil_Dirt", 32},
            {"Rock_Stone_Cobble", 32},
            {"Wood_Softwood_Planks", 16},
            {"Ingredient_Stick", 8},
            {"Ingredient_Fibre", 8},
    };

    /** Block-set flags: 0 = normal placement, so the chest's block entity (container) is created. */
    private static final int SET_FLAGS = 0;
    private static final int MAX_FILL_ATTEMPTS = 40; // world-thread tasks; container appears almost at once
    private static final int[][] OFFSETS = {
            {2, 0}, {0, 2}, {-2, 0}, {0, -2}, {2, 1}, {1, 2}, {-2, 1}, {-1, 2}, {2, -1}, {1, -2}, {-2, -1}, {-1, -2},
            {3, 0}, {0, 3}, {-3, 0}, {0, -3}, {2, 2}, {-2, 2}, {2, -2}, {-2, -2}, {3, 1}, {1, 3}, {-3, 1}, {1, -3},
    };

    private StarterChest() {
    }

    /**
     * Place and fill the starter chest for this island, unless it already got one. Call on the
     * world thread (world.execute) after the island has finished building. Does nothing for the
     * Starter Lobby.
     *
     * @return true if a chest was placed now
     */
    public static boolean place(@Nonnull World world, @Nonnull IslandPlot plot) {
        if (!needsChest(plot)) return false;
        if (chestBlockName() == null) {
            LOG.at(Level.WARNING).log("Starter chest: no chest block found on this server; skipped for " + plot.id());
            return false;
        }
        ChunkStore chunkStore = world.getChunkStore();
        IslandShaper shaper = ShaperCache.get(plot);
        double[] spawn = shaper.spawnPoint();
        int sx = (int) Math.floor(spawn[0]);
        int sz = (int) Math.floor(spawn[2]);
        int groundGuess = (int) Math.floor(spawn[1]) - 2;

        int[] spot = null;
        for (int[] o : OFFSETS) {
            int x = sx + o[0], z = sz + o[1];
            if (shaper.column(x, z) == null) continue; // off the island
            Integer ground = findGround(chunkStore, x, groundGuess, z);
            if (ground != null) {
                spot = new int[]{x, ground + 1, z};
                break;
            }
        }
        if (spot == null) {
            LOG.at(Level.WARNING).log("Starter chest: no free solid ground near spawn of " + plot.id() + "; skipped");
            return false;
        }
        return placeAt(world, plot, spot);
    }

    /** True if this island still has to get its starter chest. */
    public static boolean needsChest(@Nonnull IslandPlot plot) {
        return !plot.isStarter() && !IslandFlags.get().starterChestGiven(plot.id());
    }

    /** The chest block id used on this server (also an item id), or null if none exists. */
    public static String chestBlockName() {
        var blockMap = BlockType.getAssetMap();
        if (blockMap == null) return null;
        for (String name : CHEST_BLOCKS) {
            if (blockMap.getIndexOrDefault(name, -1) > 0) return name;
        }
        return null;
    }

    /**
     * A free spot on solid island ground 2-4 blocks in front of (px, py, pz) along (dirX, dirZ),
     * or null. World thread.
     */
    public static int[] findSpotNear(@Nonnull World world, @Nonnull IslandPlot plot, double px, double py, double pz,
                                     double dirX, double dirZ) {
        ChunkStore chunkStore = world.getChunkStore();
        IslandShaper shaper = ShaperCache.get(plot);
        double len = Math.sqrt(dirX * dirX + dirZ * dirZ);
        if (len < 1e-3) {
            dirX = 0;
            dirZ = -1;
        } else {
            dirX /= len;
            dirZ /= len;
        }
        int guess = (int) Math.floor(py) - 1;
        int[] lateral = {0, 1, -1, 2, -2};
        for (int dist = 2; dist <= 4; dist++) {
            for (int lat : lateral) {
                int x = (int) Math.floor(px + dirX * dist - dirZ * lat);
                int z = (int) Math.floor(pz + dirZ * dist + dirX * lat);
                if (shaper.column(x, z) == null) continue;
                Integer ground = findGround(chunkStore, x, guess, z);
                if (ground != null) return new int[]{x, ground + 1, z};
            }
        }
        return null;
    }

    /** Places and fills the chest at spot (x, y, z = the air block above ground) and records it. World thread. */
    public static boolean placeAt(@Nonnull World world, @Nonnull IslandPlot plot, @Nonnull int[] spot) {
        if (!needsChest(plot)) return false;
        var blockMap = BlockType.getAssetMap();
        String chestName = chestBlockName();
        if (blockMap == null || chestName == null) return false;
        int chestId = blockMap.getIndexOrDefault(chestName, -1);
        ChunkStore chunkStore = world.getChunkStore();
        IslandFlags flags = IslandFlags.get();
        Ref<ChunkStore> section = chunkStore.getChunkSectionReferenceAtBlock(spot[0], spot[1], spot[2]);
        if (section == null || !section.isValid()) {
            LOG.at(Level.WARNING).log("Starter chest: chunk at " + spot[0] + "," + spot[1] + "," + spot[2]
                    + " of " + plot.id() + " is not loaded; skipped");
            return false;
        }
        if (blockAt(chunkStore, spot[0], spot[1], spot[2]) != 0) return false; // spot got filled meanwhile
        BlockType chestType = blockMap.getAsset(chestId);
        boolean ok = BlockOperations.setBlock(chunkStore, section, spot[0], spot[1], spot[2], chestId, chestType,
                0, 0, SET_FLAGS);
        if (!ok) {
            LOG.at(Level.WARNING).log("Starter chest: could not place " + chestName + " at "
                    + spot[0] + "," + spot[1] + "," + spot[2]);
            return false;
        }
        flags.markStarterChestGiven(plot.id());
        fill(world, plot.id(), spot[0], spot[1], spot[2], 0);
        plate(chunkStore, spot);
        return true;
    }

    /**
     * Pull #27: a small copper plate in the ground: gold under the chest and copper on its four sides. Only where there is
     * plain island ground with nothing on it, so nothing a player placed is ever swapped.
     */
    private static void plate(ChunkStore cs, int[] spot) {
        int[][] around = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : around) {
            int x = spot[0] + d[0], y = spot[1] - 1, z = spot[2] + d[1];
            boolean middle = d[0] == 0 && d[1] == 0;
            if (!com.skyislands.util.Builds.natural(blockAt(cs, x, y, z))) continue;
            if (!middle && blockAt(cs, x, y + 1, z) != 0) continue;
            int id = com.skyislands.util.Builds.id(middle ? com.skyislands.util.Clockwork.Part.EMBLEM : com.skyislands.util.Clockwork.Part.COPPER);
            if (id > 0) com.skyislands.portals.PortalFrames.setAt(cs, x, y, z, id);
        }
    }

    /** Highest y in [guess-4, guess+4] with a solid block and two free blocks above, or null. */
    private static Integer findGround(ChunkStore chunkStore, int x, int guess, int z) {
        var blockMap = BlockType.getAssetMap();
        for (int y = guess + 4; y >= guess - 4; y--) {
            int below = blockAt(chunkStore, x, y, z);
            if (below <= 0) continue;
            if (blockAt(chunkStore, x, y + 1, z) != 0 || blockAt(chunkStore, x, y + 2, z) != 0) return null;
            BlockType t = blockMap.getAsset(below);
            if (t == null || t.getId() == null) return null;
            String id = t.getId();
            if (id.contains("Leaves") || id.contains("Water") || id.startsWith("Plant_")) return null;
            if (!t.isCubeDrawType()) return null; // no chest on a slab/plant/fence
            return y;
        }
        return null;
    }

    /** Block id at a world position (0 = air), or -1 if the section isn't loaded. World thread. */
    public static int blockIdAt(@Nonnull World world, int x, int y, int z) {
        return blockAt(world.getChunkStore(), x, y, z);
    }

    /**
     * Horizontal unit direction {dx, dz} from the island's spawn with the most open view: the one whose
     * terrain (and trees) within ~44 blocks rises least above eye height, preferring the side where the
     * island edge (open sky) is closest. Uses the island's shape only, so it is safe on any thread.
     */
    public static double[] openViewDirection(@Nonnull IslandPlot plot) {
        IslandShaper shaper = ShaperCache.get(plot);
        double[] sp = shaper.spawnPoint();
        double eye = sp[1] + 1.6;
        final int dirs = 16;
        double bestScore = Double.MAX_VALUE;
        double bx = 0, bz = -1;
        for (int i = 0; i < dirs; i++) {
            double a = i * (Math.PI * 2 / dirs);
            double dx = Math.sin(a), dz = Math.cos(a);
            double maxAngle = -Math.PI / 2;
            double edgeAt = 60;
            for (double d = 2; d <= 44; d += 1.5) {
                int x = (int) Math.floor(sp[0] + dx * d), z = (int) Math.floor(sp[2] + dz * d);
                IslandShaper.Column c;
                try {
                    c = shaper.column(x, z);
                } catch (RuntimeException e) {
                    c = null;
                }
                if (c == null || c.maxY == Integer.MIN_VALUE) {
                    if (edgeAt > d) edgeAt = d;
                    continue;
                }
                double angle = Math.atan2(c.maxY + 1 - eye, d);
                if (angle > maxAngle) maxAngle = angle;
            }
            // Blocked view dominates; among similar views the nearer edge (open sky) wins.
            double score = maxAngle + edgeAt * 0.002;
            if (score < bestScore) {
                bestScore = score;
                bx = dx;
                bz = dz;
            }
        }
        return new double[]{bx, bz};
    }

    /** Block id at a world position, or -1 if the section isn't loaded. */
    private static int blockAt(ChunkStore chunkStore, int x, int y, int z) {
        Ref<ChunkStore> ref = chunkStore.getChunkSectionReferenceAtBlock(x, y, z);
        if (ref == null || !ref.isValid()) return -1;
        Store<ChunkStore> store = chunkStore.getStore();
        BlockSection s = store.getComponent(ref, BlockSection.getComponentType());
        return s == null ? -1 : s.get(x, y, z);
    }

    /** Puts the items in. The container is created by the server when the block entity is added. */
    private static void fill(World world, String islandId, int x, int y, int z, int attempt) {
        ItemContainerBlock chest = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x, y, z);
        SimpleItemContainer box = chest == null ? null : chest.getItemContainer();
        if (box == null || box.getCapacity() <= 0) {
            if (attempt < MAX_FILL_ATTEMPTS) {
                world.execute(() -> fill(world, islandId, x, y, z, attempt + 1));
            } else {
                LOG.at(Level.WARNING).log("Starter chest for " + islandId + " was placed at " + x + "," + y + "," + z
                        + " but its container never appeared; it is empty.");
            }
            return;
        }
        List<ItemStack> items = new ArrayList<>();
        var itemMap = Item.getAssetMap();
        for (Object[] row : CONTENTS) {
            String id = (String) row[0];
            int amount = (Integer) row[1];
            if (itemMap != null && itemMap.getAsset(id) == null) {
                LOG.at(Level.INFO).log("Starter chest: item " + id + " doesn't exist on this server; left out.");
                continue;
            }
            try {
                items.add(new ItemStack(id, amount));
            } catch (RuntimeException e) {
                LOG.at(Level.INFO).log("Starter chest: couldn't make item " + id + ": " + e);
            }
        }
        for (ItemStack stack : items) {
            try {
                box.addItemStack(stack);
            } catch (RuntimeException e) {
                LOG.at(Level.INFO).log("Starter chest: couldn't add " + stack.getItemId() + ": " + e);
            }
        }
        BlockModule.BlockStateInfo info = BlockModule.getComponent(BlockModule.BlockStateInfo.getComponentType(),
                world, x, y, z);
        if (info != null) {
            info.markNeedsSaving();
        }
        LOG.at(Level.INFO).log("Starter chest for " + islandId + " filled at " + x + "," + y + "," + z);
    }
}
