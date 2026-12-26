package com.skyislands.film;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;

import javax.annotation.Nonnull;
import java.util.HashMap;
import java.util.Map;

/** Pull #39: the real land under a film's camera. World thread, one per film scene. Land that isn't loaded counts as open sky. */
final class WorldGround implements FilmShots.Ground {

    private static final int ROWS = 10;   // 320 blocks, 32 a section

    private final ChunkStore blocks;
    private final Map<Long, Long> known = new HashMap<>();   // column -> top * 2 + made
    private final Map<Integer, Boolean> madeKind = new HashMap<>();

    WorldGround(@Nonnull ChunkStore blocks) {
        this.blocks = blocks;
    }

    @Override
    public int top(int x, int z) {
        long k = column(x, z);
        return k == Long.MIN_VALUE ? NONE : (int) (k >> 1);
    }

    @Override
    public boolean made(int x, int z) {
        long k = column(x, z);
        return k != Long.MIN_VALUE && (k & 1) == 1;
    }

    private long column(int x, int z) {
        return known.computeIfAbsent(((long) x << 32) ^ (z & 0xFFFFFFFFL), k -> {
            for (int row = ROWS - 1; row >= 0; row--) {
                Ref<ChunkStore> ref = blocks.getChunkSectionReferenceAtBlock(x, row << 5, z);
                if (ref == null || !ref.isValid()) continue;
                BlockSection s = blocks.getStore().getComponent(ref, BlockSection.getComponentType());
                if (s == null || s.isSolidAir()) continue;
                for (int y = (row << 5) + 31; y >= row << 5; y--) {
                    int id = s.get(x, y, z);
                    if (id > 0) return (long) y << 1 | (madeKind.computeIfAbsent(id, WorldGround::builders) ? 1 : 0);
                }
            }
            return Long.MIN_VALUE;
        });
    }

    /** Planks, bricks, furniture, lamps: things that don't grow and don't lie around. */
    private static boolean builders(int id) {
        BlockType t = BlockType.getAssetMap().getAsset(id);
        String n = t == null ? null : t.getId();
        return n != null && builders(n);
    }

    static boolean builders(@Nonnull String n) {
        if (n.startsWith("Plant_") || n.startsWith("Ore_") || n.startsWith("Rubble") || n.contains("Leaves") || n.contains("Cloud")) return false;
        if (n.startsWith("Soil_")) return n.contains("Pathway") || n.contains("Brick");
        if (n.startsWith("Wood_")) return !n.matches("Wood_[A-Za-z]+_(Trunk|Branch|Roots|Log|Stump).*");
        return !n.matches("Rock_[A-Za-z]+(_(Mossy|Stalactite|Stalagmite|Crystal|Cracked)[A-Za-z_]*)?");
    }
}
