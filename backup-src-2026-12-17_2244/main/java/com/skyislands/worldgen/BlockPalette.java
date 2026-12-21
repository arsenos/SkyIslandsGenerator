package com.skyislands.worldgen;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.skyislands.grid.CuratedBiome;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import com.hypixel.hytale.logger.HytaleLogger;

/**
 * The blocks each biome is made of. Block names are looked up at runtime; each slot lists
 * several candidate names (newest first) because asset names change between Hytale versions.
 * A slot with no match falls back to the previous slot, so an island is never left with holes.
 */
public final class BlockPalette {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final Map<CuratedBiome, BlockPalette> CACHE = new EnumMap<>(CuratedBiome.class);
    private static final Map<String, Boolean> WARNED = new ConcurrentHashMap<>();

    public final int surface;
    public final int subsurface;
    public final int stone;
    public final int deepStone;
    public final int trunk;      // 0 = no trees
    public final int leaves;     // 0 = bare trunks
    public final double treeChance;
    public final TreeStyle treeStyle;

    public enum TreeStyle { ROUND, CONE, PALM, TALL }

    private BlockPalette(int surface, int subsurface, int stone, int deepStone, int trunk, int leaves,
                         double treeChance, TreeStyle treeStyle) {
        this.surface = surface;
        this.subsurface = subsurface;
        this.stone = stone;
        this.deepStone = deepStone;
        this.trunk = trunk;
        this.leaves = leaves;
        this.treeChance = trunk == 0 ? 0 : treeChance;
        this.treeStyle = treeStyle;
    }

    @Nonnull
    public static synchronized BlockPalette forBiome(@Nonnull CuratedBiome biome) {
        BlockPalette cached = CACHE.get(biome);
        if (cached != null) {
            return cached;
        }
        BlockPalette palette = build(biome);
        // Only cache once assets are loaded, otherwise we'd lock in fallback ids.
        if (BlockType.getAssetMap() != null && palette.surface > 0) {
            CACHE.put(biome, palette);
        }
        return palette;
    }

    private static BlockPalette build(CuratedBiome biome) {
        int stone = id("Rock_Stone", "Stone");
        int dirt = or(id("Soil_Dirt", "Dirt"), stone);
        int grass = or(id("Soil_Grass", "Grass"), dirt);
        return switch (biome) {
            case EMERALD_FOREST -> new BlockPalette(grass, dirt, stone, or(id("Rock_Shale"), stone),
                    id("Wood_Oak_Trunk"), id("Plant_Oak_Leaves", "Plant_Leaves_Oak"), 0.55, TreeStyle.ROUND);
            case TAIGA_HIGHLANDS -> {
                int cold = or(id("Soil_Grass_Cold"), grass);
                yield new BlockPalette(cold, or(id("Soil_Dirt_Cold"), dirt), stone,
                        or(id("Rock_Slate", "Rock_Shale"), stone),
                        id("Wood_Fir_Trunk"), id("Plant_Fir_Leaves", "Plant_Leaves_Fir"), 0.6, TreeStyle.CONE);
            }
            case DESERT_OASIS -> {
                int sandstone = or(id("Rock_Sandstone", "Rock_SandStone"), stone);
                int sand = or(id("Soil_Sand", "Sand", "Soil_Sand_Default"), sandstone);
                yield new BlockPalette(sand, sand, sandstone, sandstone,
                        id("Wood_Palm_Trunk"), id("Plant_Palm_Leaves", "Plant_Leaves_Palm"), 0.07, TreeStyle.PALM);
            }
            case VOLCANIC_DEVASTATED -> {
                int basalt = or(id("Rock_Basalt"), stone);
                int volcanic = or(id("Rock_Volcanic"), basalt);
                yield new BlockPalette(or(id("Soil_Ash"), volcanic), volcanic, basalt, volcanic,
                        id("Wood_Burnt_Trunk"), 0, 0.05, TreeStyle.TALL);
            }
            case FROZEN_TUNDRA -> {
                int snow = or(id("Soil_Snow", "Snow"), or(id("Soil_Grass_Winter", "Soil_Grass_Cold"), grass));
                yield new BlockPalette(snow, or(id("Soil_Dirt_Winter", "Soil_Dirt_Cold"), dirt), stone,
                        or(id("Rock_Ice", "Ice"), stone),
                        id("Wood_Fir_Trunk"), id("Plant_Fir_Leaves_Snow", "Plant_Fir_Leaves"), 0.15, TreeStyle.CONE);
            }
            case TROPICAL_JUNGLE -> new BlockPalette(grass, dirt, stone, or(id("Rock_Shale"), stone),
                    id("Wood_Jungle_Trunk", "Wood_Oak_Trunk"),
                    id("Plant_Jungle_Leaves", "Plant_Tropical_Leaves", "Plant_Oak_Leaves"), 0.8, TreeStyle.TALL);
            case SAVANNA_MESA -> {
                int red = or(id("Rock_Sandstone_Red", "Rock_Sandstone"), stone);
                yield new BlockPalette(or(id("Soil_Grass_Dry", "Soil_Grass"), grass), dirt, red,
                        or(id("Rock_Sandstone"), red),
                        id("Wood_Gumboab_Trunk", "Wood_Oak_Trunk"),
                        id("Plant_Gumboab_Leaves", "Plant_Oak_Leaves"), 0.1, TreeStyle.ROUND);
            }
            case CRYSTAL_MYSTIC -> {
                int marble = or(id("Rock_Marble"), stone);
                yield new BlockPalette(grass, dirt, marble, or(id("Rock_Quartzite"), marble),
                        id("Wood_Crystal_Trunk", "Wood_Birch_Trunk"),
                        id("Plant_Crystal_Leaves", "Plant_Birch_Leaves"), 0.3, TreeStyle.ROUND);
            }
        };
    }

    private static int or(int value, int fallback) {
        return value > 0 ? value : fallback;
    }

    /** Index of the first block name that exists, or 0 if none do. */
    static int id(String... candidates) {
        var map = BlockType.getAssetMap();
        if (map == null) {
            return 0;
        }
        for (String name : candidates) {
            int idx = map.getIndexOrDefault(name, -1);
            if (idx > 0) {
                return idx;
            }
        }
        String key = String.join("/", candidates);
        if (WARNED.putIfAbsent(key, Boolean.TRUE) == null) {
            LOG.at(Level.WARNING).log("[SkyIslands] No block found for any of: " + key + " (using a fallback)");
        }
        return 0;
    }

    @Nullable
    public static BlockType blockType(int id) {
        var map = BlockType.getAssetMap();
        return map == null ? null : map.getAsset(id);
    }
}
