package com.skyislands.portals;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.prefab.PrefabStore;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.skyislands.util.Builds;

import javax.annotation.Nonnull;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The World portal's real blocks (Pull #60): the walkway with its stairs, the bridge and the paths to the goblins. Hytale's own paste leaves what stands in the way, and a
 * plant of two blocks took two steps of the stairs with it (Samuel's picture): here the plants go first, and a second call mends what is still wrong. World thread.
 */
public final class WorldPortalBlocks {

    private static final List<String> PLANS = List.of("Walkway", "Bridge", "Paths");
    /** A player's head stays free of leaves above every block. */
    private static final int HEAD = 2;

    private record Cell(int x, int y, int z, int id, int turn) {
    }

    private WorldPortalBlocks() {
    }

    /** Builds it, or mends it: how many blocks were not right before. -1: a spot isn't loaded yet, call again. x, y, z = the walkway's floor block under the swirl. */
    public static int build(@Nonnull ChunkStore cs, int x, int y, int z, int fx, int fz) throws IOException {
        List<Cell> wrong = new ArrayList<>(), all = cells(x, y, z, fx, fz);
        for (Cell c : all) {
            int id = PortalFrames.blockAt(cs, c.x, c.y, c.z);
            if (id < 0) return -1;
            if (id != c.id || PortalFrames.rotationAt(cs, c.x, c.y, c.z) != c.turn) wrong.add(c);
        }
        if (wrong.isEmpty()) return 0;
        for (Cell c : all) {
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) plant(cs, c.x + d[0], c.y, c.z + d[1]);
            for (int up = 1; up <= HEAD; up++) plant(cs, c.x, c.y + up, c.z);
        }
        for (Cell c : wrong) PortalFrames.setAt(cs, c.x, c.y, c.z, 0);
        for (Cell c : all) if (PortalFrames.blockAt(cs, c.x, c.y, c.z) != c.id || PortalFrames.rotationAt(cs, c.x, c.y, c.z) != c.turn) PortalFrames.setAtIndex(cs, c.x, c.y, c.z, c.id, c.turn);
        return wrong.size();
    }

    /** Takes it away. What a player put in its place stays. */
    public static void remove(@Nonnull ChunkStore cs, int x, int y, int z, int fx, int fz) throws IOException {
        for (Cell c : cells(x, y, z, fx, fz)) if (PortalFrames.blockAt(cs, c.x, c.y, c.z) == c.id) PortalFrames.setAt(cs, c.x, c.y, c.z, 0);
    }

    private static void plant(ChunkStore cs, int x, int y, int z) {
        int id = PortalFrames.blockAt(cs, x, y, z);
        if (id <= 0) return;
        BlockType t = BlockType.getAssetMap().getAsset(id);
        if (t != null && t.getMaterial() == BlockMaterial.Empty) PortalFrames.setAt(cs, x, y, z, 0);
    }

    private static List<Cell> cells(int x, int y, int z, int fx, int fz) throws IOException {
        List<Cell> all = new ArrayList<>();
        for (String n : PLANS) {
            Path file = PrefabStore.get().findAssetPrefabPath("SkyIslands/SkyIslands_World_Portal_" + n + ".prefab.json");
            if (file == null) throw new IOException("no plan " + n);
            JsonArray blocks = JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonArray("blocks");
            for (JsonElement e : blocks) {
                JsonObject b = e.getAsJsonObject();
                int[] at = Builds.facing(b.get("x").getAsInt(), b.get("z").getAsInt(), fx, fz);
                int id = PortalFrames.blockIdByName(new String[]{b.get("name").getAsString()});
                if (id <= 0) throw new IOException("no block " + b.get("name").getAsString());
                // only what has a front is turned: a plain block stays as it is
                int turn = b.has("rotation") || b.get("name").getAsString().contains("Stairs") || b.get("name").getAsString().contains("_Rail") ? Builds.turn(b.has("rotation") ? b.get("rotation").getAsInt() : 0, fx, fz) : 0;
                all.add(new Cell(x + at[0], y + b.get("y").getAsInt(), z + at[1], id, turn));
            }
        }
        return all;
    }
}
