package com.skyislands.mounts;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;

import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;

/** Which blocks stop a mount. Plants, leaves, water and our invisible light blocks don't. */
final class MountBlocks {

    private static final Map<Integer, Boolean> SOLID = new ConcurrentHashMap<>();

    private MountBlocks() {
    }

    static boolean solid(int id) {
        return SOLID.computeIfAbsent(id, i -> {
            BlockType t = BlockType.getAssetMap().getAsset(i);
            return t != null && solid(t.getId());
        });
    }

    /** By the name, like BoardYards and WorldGround do it. */
    static boolean solid(String n) {
        return !(n == null || n.equals("Empty") || n.startsWith("Plant_") || n.contains("Leaves") || n.contains("Mushroom") || n.startsWith("Fluid") || n.contains("Water") || n.contains("Light_Invisible"));
    }
}
