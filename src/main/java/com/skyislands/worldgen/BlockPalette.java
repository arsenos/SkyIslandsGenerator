package com.skyislands.worldgen;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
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
    /** Extra blocks used only by islands made with the island creator. */
    public final Decor decor;

    /** GIANT (redwoods), BAMBOO and CAP (big mushrooms) came with Pull #19. */
    public enum TreeStyle { ROUND, CONE, PALM, TALL, GIANT, BAMBOO, CAP }

    /**
     * Decoration blocks for creator islands. Every slot falls back to something that exists
     * (or 0 = "skip this decoration"), so a missing asset name never leaves holes.
     */
    public static final class Decor {
        public final int[] flora;          // ground plants placed on top of the surface (may be empty)
        public final int vine;             // hanging from the underside (0 = none)
        public final int roots;            // hanging roots (falls back to vine)
        public final int hangTip;          // glowing tip / spore at the end of lush roots (0 = none)
        public final int sand;             // beaches and sea floor
        public final int waterFloor;       // floor under ponds and rivers
        public final int brick;            // ruins
        public final int cobble;
        public final int mossy;
        public final int pillar;
        public final int pillarBase;
        public final int rubble;           // small loose rocks (0 = none)
        public final int boulder;
        public final int boulderMossy;
        public final int ruinLeaves;       // overgrowth on ruin walls (0 = none)
        public final int[] ores;           // may be empty
        public final boolean lush;         // green biome: moss, overgrowth
        /** V4 looks: loose gravel on slopes, hanging rock drips, a second grass for patches, moss on rock. */
        public int gravel, drip, dripLarge, grassAlt, mossRock;
        /** Cave decor (batch 9): floor pieces (mushrooms, small crystals, stalagmites, loose rocks) and glowing ones. */
        public int[] caveFloor = new int[0];
        public int caveGlow;
        /** V5 meadows: tall swaying grass and wildflowers (one colour per cluster). Empty = no meadows. */
        public int[] meadowGrass = new int[0], meadowFlowers = new int[0];
        /** Pull #18: grass and flowers have their own sliders, so the ground plants are sorted. Any may be empty. */
        public int[] shortGrass = new int[0], shrubs = new int[0], accents = new int[0], flowers = new int[0];
        public int fern;
        /** Pull #18, hanging plants. 0 = this server has no such block (the next best one is used). */
        public int hangVine, hangRoots, hangLeaves, hangGlow, hangFlower, crystalBlock, crystalTip, iceBlock, iceTip;

        Decor(int[] flora, int vine, int roots, int hangTip, int sand, int waterFloor, int brick, int cobble,
              int mossy, int pillar, int pillarBase, int rubble, int boulder, int boulderMossy, int ruinLeaves,
              int[] ores, boolean lush) {
            this.flora = java.util.Arrays.stream(flora).filter(i -> i > 0).toArray();
            this.vine = vine;
            this.roots = or(roots, vine);
            this.hangTip = hangTip;
            this.sand = sand;
            this.waterFloor = waterFloor;
            this.brick = brick;
            this.cobble = or(cobble, brick);
            this.mossy = or(mossy, this.cobble);
            this.pillar = or(pillar, brick);
            this.pillarBase = or(pillarBase, this.pillar);
            this.rubble = rubble;
            this.boulder = boulder;
            this.boulderMossy = or(boulderMossy, boulder);
            this.ruinLeaves = ruinLeaves;
            this.ores = java.util.Arrays.stream(ores).filter(i -> i > 0).toArray();
            this.lush = lush;
        }
    }

    private BlockPalette(int surface, int subsurface, int stone, int deepStone, int trunk, int leaves,
                         double treeChance, TreeStyle treeStyle) {
        this(surface, subsurface, stone, deepStone, trunk, leaves, treeChance, treeStyle, null);
    }

    private BlockPalette(int surface, int subsurface, int stone, int deepStone, int trunk, int leaves,
                         double treeChance, TreeStyle treeStyle, Decor decor) {
        this.decor = decor;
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
        BlockPalette base = build(biome);
        BlockPalette palette = new BlockPalette(base.surface, base.subsurface, base.stone, base.deepStone,
                base.trunk, base.leaves, base.treeChance, base.treeStyle, decor(biome, base));
        palette.tint = tintFor(biome);
        palette.biome = biome;
        // Only cache once assets are loaded, otherwise we'd lock in fallback ids.
        if (blockMap() != null && palette.surface > 0) {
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
                    id("Wood_Oak_Trunk"), id("Plant_Leaves_Oak"), 0.55, TreeStyle.ROUND);
            case TAIGA_HIGHLANDS -> {
                int cold = or(id("Soil_Grass_Cold"), grass);
                yield new BlockPalette(cold, or(id("Soil_Dirt_Cold"), dirt), stone,
                        or(id("Rock_Slate", "Rock_Shale"), stone),
                        id("Wood_Fir_Trunk"), id("Plant_Leaves_Fir"), 0.6, TreeStyle.CONE);
            }
            case DESERT_OASIS -> {
                int sandstone = or(id("Rock_Sandstone", "Rock_SandStone"), stone);
                int sand = or(id("Soil_Sand", "Sand", "Soil_Sand_Default"), sandstone);
                yield new BlockPalette(sand, sand, sandstone, sandstone,
                        id("Wood_Palm_Trunk"), id("Plant_Leaves_Palm_Oasis", "Plant_Leaves_Palm"), 0.07, TreeStyle.PALM);
            }
            case VOLCANIC_DEVASTATED -> {
                int basalt = or(id("Rock_Basalt"), stone);
                int volcanic = or(id("Rock_Volcanic"), basalt);
                yield new BlockPalette(or(id("Soil_Ash"), volcanic), volcanic, basalt, volcanic,
                        id("Wood_Burnt_Trunk"), id("Plant_Leaves_Burnt"), 0.05, TreeStyle.TALL);
            }
            case FROZEN_TUNDRA -> {
                int snow = or(id("Soil_Snow", "Snow"), or(id("Soil_Grass_Cold"), grass));
                yield new BlockPalette(snow, or(id("Soil_Dirt_Cold"), dirt), stone,
                        or(id("Rock_Ice", "Ice"), stone),
                        id("Wood_Fir_Trunk"), id("Plant_Leaves_Fir_Snow", "Plant_Leaves_Fir"), 0.15, TreeStyle.CONE);
            }
            case TROPICAL_JUNGLE -> new BlockPalette(grass, dirt, stone, or(id("Rock_Shale"), stone),
                    id("Wood_Jungle_Trunk", "Wood_Oak_Trunk"),
                    id("Plant_Leaves_Jungle", "Plant_Leaves_Palm_Oasis", "Plant_Leaves_Oak"), 0.8, TreeStyle.TALL);
            case SAVANNA_MESA -> {
                int red = or(id("Rock_Sandstone_Red", "Rock_Sandstone"), stone);
                yield new BlockPalette(or(id("Soil_Grass_Dry", "Soil_Grass"), grass), dirt, red,
                        or(id("Rock_Sandstone"), red),
                        id("Wood_Gumboab_Trunk", "Wood_Oak_Trunk"),
                        id("Plant_Leaves_Gumboab", "Plant_Leaves_Oak"), 0.1, TreeStyle.ROUND);
            }
            case CRYSTAL_MYSTIC -> {
                int marble = or(id("Rock_Marble"), stone);
                yield new BlockPalette(grass, dirt, marble, or(id("Rock_Quartzite"), marble),
                        id("Wood_Crystal_Trunk", "Wood_Birch_Trunk"),
                        id("Plant_Leaves_Crystal", "Plant_Leaves_Birch"), 0.3, TreeStyle.ROUND);
            }
            // Open grassland: sunny grass, a lone oak here and there.
            case PLAINS -> new BlockPalette(or(id("Soil_Grass_Sunny", "Soil_Grass"), grass), dirt, stone,
                    or(id("Rock_Shale"), stone), id("Wood_Oak_Trunk"), id("Plant_Leaves_Oak"), 0.05, TreeStyle.ROUND);
            // Pull #19. Every slot falls back to a block an older biome already uses.
            case SWAMP -> new BlockPalette(or(id("Soil_Grass_Wet", "Soil_Grass_Deep"), grass), or(id("Soil_Mud"), dirt), stone,
                    or(id("Rock_Shale"), stone), id("Wood_Sallow_Trunk", "Wood_Oak_Trunk"),
                    id("Plant_Leaves_Sallow", "Plant_Leaves_Oak"), 0.35, TreeStyle.ROUND);
            case AUTUMN_FOREST -> new BlockPalette(grass, dirt, stone, or(id("Rock_Shale"), stone),
                    id("Wood_Maple_Trunk", "Wood_Oak_Trunk"), id("Plant_Leaves_Autumn", "Plant_Leaves_Maple", "Plant_Leaves_Oak"), 0.55, TreeStyle.ROUND);
            case BIRCH_FOREST -> new BlockPalette(or(id("Soil_Grass_Sunny"), grass), dirt, stone, or(id("Rock_Shale"), stone),
                    id("Wood_Birch_Trunk", "Wood_Oak_Trunk"), id("Plant_Leaves_Birch", "Plant_Leaves_Oak"), 0.55, TreeStyle.TALL);
            case AZURE_FOREST -> new BlockPalette(or(id("Soil_Grass_Deep"), grass), dirt, stone, or(id("Rock_Slate", "Rock_Shale"), stone),
                    id("Wood_Azure_Trunk", "Wood_Oak_Trunk"), id("Plant_Leaves_Azure", "Plant_Leaves_Oak"), 0.55, TreeStyle.ROUND);
            case REDWOOD_FOREST -> new BlockPalette(or(id("Soil_Grass_Cold"), grass), or(id("Soil_Dirt_Cold"), dirt), stone,
                    or(id("Rock_Slate", "Rock_Shale"), stone), id("Wood_Redwood_Trunk", "Wood_Fir_Trunk"),
                    id("Plant_Leaves_Redwood", "Plant_Leaves_Fir"), 0.5, TreeStyle.GIANT);
            case BAMBOO_GROVE -> new BlockPalette(or(id("Soil_Grass_Wet", "Soil_Grass_Deep"), grass), dirt, stone, or(id("Rock_Shale"), stone),
                    id("Wood_Bamboo_Trunk", "Wood_Jungle_Trunk", "Wood_Oak_Trunk"),
                    id("Plant_Leaves_Bamboo", "Plant_Leaves_Jungle", "Plant_Leaves_Oak"), 0.9, TreeStyle.BAMBOO);
            case MUSHROOM_GROVE -> new BlockPalette(or(id("Soil_Grass_Deep"), grass), dirt, stone, or(id("Rock_Shale"), stone),
                    id("Plant_Crop_Mushroom_Block_Red_Trunk", "Wood_Birch_Trunk", "Wood_Oak_Trunk"),
                    id("Plant_Crop_Mushroom_Block_Red", "Plant_Leaves_Autumn", "Plant_Leaves_Oak"), 0.4, TreeStyle.CAP);
            case WHITE_BEACH -> {
                int white = or(id("Soil_Sand_White", "Soil_Sand", "Sand"), dirt);
                int sandstone = or(id("Rock_Sandstone", "Rock_SandStone"), stone);
                yield new BlockPalette(white, white, sandstone, stone,
                        id("Wood_Palm_Trunk"), id("Plant_Leaves_Palm", "Plant_Leaves_Palm_Oasis"), 0.18, TreeStyle.PALM);
            }
            case BADLANDS -> {
                int red = or(id("Rock_Sandstone_Red", "Rock_Sandstone"), stone);
                yield new BlockPalette(or(id("Soil_Sand_Red", "Soil_Sand"), red), red, red, or(id("Rock_Sandstone"), red),
                        id("Wood_Dry_Trunk", "Wood_Burnt_Trunk"), id("Plant_Leaves_Dry", "Plant_Leaves_Dead"), 0.04, TreeStyle.ROUND);
            }
            case GLACIER -> {
                int ice = or(id("Rock_Ice", "Ice"), stone);
                int snow = or(id("Soil_Snow", "Snow"), ice);
                yield new BlockPalette(snow, ice, ice, stone, id("Wood_Ice_Trunk", "Wood_Fir_Trunk"),
                        id("Plant_Leaves_Fir_Snow", "Plant_Leaves_Fir"), 0.03, TreeStyle.CONE);
            }
            case CHARRED_FOREST -> {
                int basalt = or(id("Rock_Basalt"), stone);
                yield new BlockPalette(or(id("Soil_Grass_Burnt", "Soil_Ash"), basalt), or(id("Soil_Dirt_Burnt"), basalt), basalt,
                        or(id("Rock_Volcanic"), basalt), id("Wood_Burnt_Trunk"), id("Plant_Leaves_Burnt"), 0.5, TreeStyle.TALL);
            }
            case PETRIFIED_FOREST -> new BlockPalette(or(id("Soil_Dirt_Dry", "Soil_Grass_Dry"), dirt), dirt, stone, or(id("Rock_Slate", "Rock_Shale"), stone),
                    id("Wood_Petrified_Trunk", "Wood_Dry_Trunk", "Wood_Burnt_Trunk"), id("Plant_Leaves_Petrified", "Plant_Leaves_Dead", "Plant_Leaves_Burnt"),
                    0.35, TreeStyle.TALL);
        };
    }

    /** Creator-only decoration blocks. Names checked against the server's block migration lists where possible. */
    private static Decor decor(CuratedBiome biome, BlockPalette p) {
        int stone = p.stone;
        int grassTuft = id("Plant_Grass_Sharp", "Plant_Grass_Lush_Short", "Plant_Grass_Lush", "Plant_Grass_Short", "Plant_Grass");
        int fern = id("Plant_Fern", "Plant_Fern_Large", "Plant_Fern_Small");
        int bush = id("Plant_Bush", "Plant_Bush_Green", "Plant_Bush_Lush");
        int flowerA = id("Plant_Flower_Common_Yellow", "Plant_Flower_Yellow", "Plant_Flower_Dandelion");
        int flowerB = id("Plant_Flower_Common_Red", "Plant_Flower_Red", "Plant_Flower_Poppy");
        int flowerC = id("Plant_Flower_Common_Blue", "Plant_Flower_Blue", "Plant_Flower_Common_Violet");
        int mushroom = id("Plant_Crop_Mushroom_Cap_Red");
        int rubbleStone = id("Rubble_Stone", "Rock_Stone_Rubble");
        int cobble = or(id("Rock_Stone_Cobble", "Rock_Cobblestone"), stone);
        int mossyCobble = or(id("Rock_Stone_Cobble_Mossy", "Rock_Cobblestone_Mossy", "Rock_Stone_Mossy"), cobble);
        int stoneBrick = or(id("Rock_Stone_Brick", "Rock_Shale_Brick", "Rock_Stone_Cobble"), cobble);
        int pillar = id("Rock_Shale_Brick_Pillar_Middle", "Rock_Stone_Brick_Pillar_Middle");
        int pillarBase = id("Rock_Shale_Brick_Pillar_Base", "Rock_Stone_Brick_Pillar_Base");
        int vine = or(id("Plant_Vine_Hanging", "Plant_Vine", "Plant_Vines", "Plant_Vine_Wall"), p.leaves);
        int oakRoots = id("Wood_Oak_Roots", "Wood_Roots_Oak");
        int spore = id("Plant_Crop_Mushroom_Boomshroom_Small", "Plant_Crop_Mushroom_Glowing_Blue", "Plant_Crop_Mushroom_Cap_Red");
        int sand = or(id("Soil_Sand", "Sand", "Soil_Sand_Default"), p.subsurface);
        int[] stoneOres = {id("Ore_Iron_Stone", "Rock_Stone_Ore_Iron"), id("Ore_Copper_Stone", "Rock_Stone_Ore_Copper")};
        int leaves = p.leaves;
        Decor d = switch (biome) {
            case EMERALD_FOREST -> new Decor(new int[]{grassTuft, grassTuft, grassTuft, flowerA, flowerB, flowerC, fern, bush, mushroom},
                    vine, oakRoots, spore, sand, p.subsurface, stoneBrick, cobble, mossyCobble, pillar, pillarBase,
                    rubbleStone, stone, mossyCobble, leaves, stoneOres, true);
            case TAIGA_HIGHLANDS -> new Decor(new int[]{grassTuft, grassTuft, fern, fern, bush, mushroom, rubbleStone},
                    vine, or(id("Wood_Fir_Roots", "Wood_Roots_Spruce"), oakRoots), spore, sand, p.subsurface,
                    or(id("Rock_Shale_Brick", "Rock_Stone_Brick"), stoneBrick), or(id("Rock_Shale_Cobble"), cobble),
                    mossyCobble, pillar, pillarBase, or(id("Rubble_Slate", "Rubble_Shale"), rubbleStone),
                    stone, mossyCobble, leaves, new int[]{id("Ore_Iron_Shale"), id("Ore_Cobalt_Shale"), stoneOres[0]}, true);
            case DESERT_OASIS -> {
                int sandstone = p.stone;
                yield new Decor(new int[]{id("Plant_Cactus_1", "Plant_Cactus", "Plant_Cactus_Small"),
                        id("Plant_Bush_Dead", "Plant_Bush_Dry", "Plant_Shrub_Dry"), id("Plant_Grass_Dry", "Plant_Grass_Desert"),
                        id("Rubble_Sandstone", "Rock_Sandstone_Rubble")},
                        id("Plant_Vine_Dry", "Plant_Vine"), or(id("Wood_Palm_Roots", "Wood_Roots_Palm"), oakRoots), 0,
                        p.surface, p.surface, or(id("Rock_Sandstone_Brick", "Rock_Sand_Brick"), sandstone),
                        or(id("Rock_Sandstone_Cobble", "Rock_Sandstone_Brick"), sandstone), 0,
                        id("Rock_Sandstone_Brick_Pillar_Middle"), id("Rock_Sandstone_Brick_Pillar_Base"),
                        id("Rubble_Sandstone"), sandstone, sandstone, 0,
                        new int[]{id("Ore_Copper_Sandstone"), id("Ore_Gold_Sandstone")}, false);
            }
            case VOLCANIC_DEVASTATED -> {
                int basalt = p.stone;
                yield new Decor(new int[]{id("Rubble_Volcanic", "Rock_Rubble_Volcanic_Small"), id("Rubble_Basalt"),
                        id("Plant_Bush_Dead", "Plant_Bush_Burnt"), id("Rock_Volcanic_Cracked_Lava", "Rock_Volcanic_Cracked_Incandescent")},
                        0, id("Wood_Burnt_Roots", "Wood_Dry_Roots"), id("Rock_Crystal_Red_Small"),
                        or(id("Soil_Ash"), basalt), basalt,
                        or(id("Rock_Basalt_Brick", "Rock_Basalt_Cobble"), basalt), or(id("Rock_Basalt_Cobble"), basalt), 0,
                        0, 0, id("Rubble_Volcanic"), basalt, or(id("Rock_Volcanic_Cracked_Lava", "Rock_Volcanic_Cracked_Incandescent"), basalt), 0,
                        new int[]{id("Ore_Iron_Basalt"), id("Ore_Gold_Volcanic")}, false);
            }
            case FROZEN_TUNDRA -> new Decor(new int[]{id("Plant_Grass_Winter", "Plant_Grass_Cold", "Plant_Grass_Frozen"),
                    id("Rubble_Ice", "Rock_Ice_Rubble_Small"), id("Plant_Bush_Winter", "Plant_Bush_Frozen", "Plant_Bush_Dead"), rubbleStone},
                    // No hanging vines/roots on ice (these slots stack blocks into columns); icicles come in as single drips.
                    0, 0, 0,
                    or(id("Soil_Snow", "Snow"), sand), p.subsurface,
                    stoneBrick, cobble, 0, pillar, pillarBase, id("Rubble_Ice"),
                    stone, or(id("Rock_Ice", "Ice"), stone), 0,
                    new int[]{id("Ore_Iron_Stone", "Ore_Iron_Shale"), id("Ore_Cobalt_Shale")}, false);
            case TROPICAL_JUNGLE -> new Decor(new int[]{grassTuft, grassTuft, fern, fern, bush, bush,
                    id("Plant_Flower_Orchid_Pink", "Plant_Flower_Orchid_Red", "Plant_Flower_Orchid_Purple"), flowerB, mushroom},
                    vine, or(id("Wood_Jungle_Roots", "Wood_Roots_Jungle"), oakRoots), spore, sand, p.subsurface,
                    stoneBrick, cobble, mossyCobble, pillar, pillarBase, id("Rubble_Stone_Mossy", "Rock_Rubble_Mossy"),
                    stone, mossyCobble, leaves, stoneOres, true);
            case SAVANNA_MESA -> new Decor(new int[]{id("Plant_Grass_Dry", "Plant_Grass_Arid", "Plant_Grass_Dry"), id("Plant_Grass_Dry", "Plant_Grass_Arid", "Plant_Grass_Dry"),
                    id("Plant_Bush_Dry", "Plant_Bush_Dead"), id("Rubble_Sandstone"), flowerA},
                    0, or(id("Wood_Gumboab_Roots", "Wood_Dry_Roots"), oakRoots), 0, sand, p.subsurface,
                    or(id("Rock_Sandstone_Brick_Red", "Rock_Sandstone_Brick"), p.stone), or(id("Rock_Sandstone_Brick"), p.stone), 0,
                    id("Rock_Sandstone_Brick_Pillar_Middle"), id("Rock_Sandstone_Brick_Pillar_Base"), id("Rubble_Sandstone"),
                    p.stone, p.deepStone, 0, new int[]{id("Ore_Copper_Sandstone"), id("Ore_Iron_Sandstone")}, false);
            case CRYSTAL_MYSTIC -> new Decor(new int[]{grassTuft, grassTuft, flowerC, flowerA,
                    id("Rock_Crystal_Blue_Small"), id("Rock_Crystal_Purple_Small"), id("Rock_Crystal_Pink_Small")},
                    vine, or(id("Wood_Crystal_Roots", "Wood_Roots_Crystal"), oakRoots),
                    id("Rock_Crystal_Blue_Small", "Rock_Crystal_Purple_Small"), sand, p.subsurface,
                    or(id("Rock_Marble_Brick", "Rock_Stone_Brick"), stoneBrick), or(id("Rock_Marble_Cobble"), cobble), mossyCobble,
                    pillar, pillarBase, id("Rubble_Marble"), p.stone, mossyCobble, leaves,
                    new int[]{id("Ore_Silver_Stone", "Rock_Stone_Ore_Silver"), stoneOres[0]}, true);
            case PLAINS -> new Decor(new int[]{grassTuft, grassTuft, grassTuft, grassTuft,
                    id("Plant_Grass_Lush_Short", "Plant_Grass_Lush"), id("Plant_Grass_Sharp_Short", "Plant_Grass_Sharp"),
                    flowerA, flowerB, flowerC, id("Plant_Flower_Common_White", "Plant_Flower_Common_Yellow"),
                    id("Plant_Flower_Common_Pink", "Plant_Flower_Common_Red"), bush},
                    vine, oakRoots, 0, sand, p.subsurface, stoneBrick, cobble, mossyCobble, pillar, pillarBase,
                    rubbleStone, stone, mossyCobble, leaves, stoneOres, true);
            // Pull #19
            case SWAMP, AUTUMN_FOREST, BIRCH_FOREST, AZURE_FOREST, REDWOOD_FOREST, BAMBOO_GROVE, MUSHROOM_GROVE ->
                    new Decor(new int[]{grassTuft, grassTuft, fern, bush, mushroom},
                    vine, oakRoots, spore, sand, or(id(biome == CuratedBiome.SWAMP ? "Soil_Mud" : "Soil_Gravel"), p.subsurface), stoneBrick, cobble, mossyCobble,
                    pillar, pillarBase, rubbleStone, stone, mossyCobble, leaves, stoneOres, true);
            case WHITE_BEACH -> new Decor(new int[]{id("Plant_Bush_Arid_Palm", "Plant_Bush_Dry"), id("Plant_Grass_Arid", "Plant_Grass_Dry")},
                    vine, or(id("Wood_Palm_Roots", "Wood_Roots_Palm"), oakRoots), 0, p.surface, p.surface,
                    or(id("Rock_Sandstone_Brick", "Rock_Sand_Brick"), stoneBrick), or(id("Rock_Sandstone_Cobble", "Rock_Sandstone_Brick"), cobble), mossyCobble,
                    id("Rock_Sandstone_Brick_Pillar_Middle"), id("Rock_Sandstone_Brick_Pillar_Base"), id("Rubble_Sandstone"),
                    p.stone, p.stone, leaves, new int[0], false);
            case BADLANDS -> new Decor(new int[]{id("Plant_Cactus_1", "Plant_Cactus"), id("Plant_Bush_Arid_Red", "Plant_Bush_Dead"), id("Rubble_Sandstone")},
                    id("Plant_Vine_Wall_Dry", "Plant_Vine"), or(id("Wood_Dry_Roots"), oakRoots), 0, p.surface, p.stone,
                    or(id("Rock_Sandstone_Brick_Red", "Rock_Sandstone_Brick"), p.stone), or(id("Rock_Sandstone_Brick"), p.stone), 0,
                    id("Rock_Sandstone_Brick_Pillar_Middle"), id("Rock_Sandstone_Brick_Pillar_Base"), id("Rubble_Sandstone"),
                    p.stone, p.deepStone, 0, new int[0], false);
            case GLACIER -> new Decor(new int[]{id("Rubble_Ice", "Rock_Ice_Rubble_Small")},
                    0, 0, 0, p.surface, p.stone, stoneBrick, cobble, 0, pillar, pillarBase, id("Rubble_Ice"),
                    p.stone, p.stone, 0, new int[0], false);
            case CHARRED_FOREST -> new Decor(new int[]{id("Plant_Bush_Dead", "Plant_Bush_Burnt"), id("Rubble_Basalt")},
                    0, id("Wood_Burnt_Roots", "Wood_Dry_Roots"), id("Rock_Crystal_Red_Small"), or(id("Soil_Sand_Ashen", "Soil_Ash"), p.stone), p.subsurface,
                    or(id("Rock_Basalt_Brick", "Rock_Basalt_Cobble"), p.stone), or(id("Rock_Basalt_Cobble"), p.stone), 0,
                    0, 0, id("Rubble_Basalt"), p.stone, p.stone, 0, new int[0], false);
            case PETRIFIED_FOREST -> new Decor(new int[]{id("Plant_Grass_Gnarled", "Plant_Grass_Dry"), id("Plant_Bush_Dead_Twisted", "Plant_Bush_Dead"), rubbleStone},
                    id("Plant_Vine_Wall_Dead", "Plant_Vine"), or(id("Wood_Dry_Roots"), oakRoots), 0, or(id("Soil_Gravel"), sand), p.subsurface,
                    stoneBrick, cobble, mossyCobble, pillar, pillarBase, rubbleStone, stone, mossyCobble, 0, new int[0], false);
        };
        lookExtras(d, biome, p);
        landExtras(d, biome, p);
        caveExtras(d, biome);
        return d;
    }

    /**
     * Pull #18: ground plants sorted into short grass, shrubs, small accents and flowers, and the blocks for every kind
     * of hanging plant. Every name was already used elsewhere in the mod, or falls back to one that was.
     */
    private static void landExtras(Decor d, CuratedBiome biome, BlockPalette p) {
        int tuft = id("Plant_Grass_Sharp", "Plant_Grass_Lush_Short", "Plant_Grass_Lush", "Plant_Grass_Short", "Plant_Grass");
        int bush = id("Plant_Bush", "Plant_Bush_Green", "Plant_Bush_Lush");
        int fern = id("Plant_Fern", "Plant_Fern_Large", "Plant_Fern_Small");
        int mushroom = id("Plant_Crop_Mushroom_Cap_Red");
        d.flowers = d.meadowFlowers;
        switch (biome) {
            case EMERALD_FOREST -> { d.shortGrass = pick(tuft, tuft, id("Plant_Grass_Lush_Short", "Plant_Grass_Lush")); d.shrubs = pick(bush); d.accents = pick(mushroom); d.fern = fern; }
            case TAIGA_HIGHLANDS -> { d.shortGrass = pick(tuft); d.shrubs = pick(bush); d.accents = pick(mushroom, d.rubble); d.fern = fern; }
            case TROPICAL_JUNGLE -> { d.shortGrass = pick(tuft, id("Plant_Grass_Jungle", "Plant_Grass_Lush")); d.shrubs = pick(bush, bush, fern); d.accents = pick(mushroom); d.fern = fern; }
            case PLAINS -> { d.shortGrass = pick(tuft, id("Plant_Grass_Lush_Short", "Plant_Grass_Lush"), id("Plant_Grass_Sharp_Short", "Plant_Grass_Sharp")); d.shrubs = pick(bush); }
            case CRYSTAL_MYSTIC -> { d.shortGrass = pick(tuft); d.shrubs = pick(bush); d.accents = pick(id("Rock_Crystal_Blue_Small"), id("Rock_Crystal_Purple_Small"), id("Rock_Crystal_Pink_Small")); d.fern = fern; }
            case SAVANNA_MESA -> { d.shortGrass = pick(id("Plant_Grass_Dry", "Plant_Grass_Arid")); d.shrubs = pick(id("Plant_Bush_Dry", "Plant_Bush_Dead")); d.accents = pick(d.rubble); }
            case DESERT_OASIS -> {
                d.shortGrass = pick(id("Plant_Grass_Dry", "Plant_Grass_Desert"));
                d.shrubs = pick(id("Plant_Cactus_1", "Plant_Cactus", "Plant_Cactus_Small"), id("Plant_Bush_Dead", "Plant_Bush_Dry", "Plant_Shrub_Dry"));
                d.accents = pick(d.rubble);
            }
            case FROZEN_TUNDRA -> {
                d.shortGrass = pick(id("Plant_Grass_Winter", "Plant_Grass_Cold", "Plant_Grass_Frozen"));
                d.shrubs = pick(id("Plant_Bush_Winter", "Plant_Bush_Frozen", "Plant_Bush_Dead"));
                d.accents = pick(d.rubble);
            }
            case VOLCANIC_DEVASTATED -> {   // no grass on ash: loose rock and burnt bushes, as before
                d.shrubs = pick(id("Plant_Bush_Dead", "Plant_Bush_Burnt"));
                d.accents = pick(id("Rubble_Volcanic", "Rock_Rubble_Volcanic_Small"), id("Rubble_Basalt"),
                        id("Rock_Volcanic_Cracked_Lava", "Rock_Volcanic_Cracked_Incandescent"));
            }
            // Pull #19
            case SWAMP -> {
                d.shortGrass = pick(id("Plant_Grass_Wet_Overgrown", "Plant_Grass_Lush"), id("Plant_Reeds_Marsh", "Plant_Grass_Wet_Tall"), tuft);
                d.shrubs = pick(bush, id("Plant_Fern_Wet_Giant", "Plant_Fern")); d.accents = pick(mushroom, id("Plant_Crop_Mushroom_Common_Lime")); d.fern = fern;
            }
            case AUTUMN_FOREST -> { d.shortGrass = pick(tuft); d.shrubs = pick(bush); d.accents = pick(id("Plant_Leaves_Autumn_Floor"), id("Plant_Leaves_Autumn_Floor"), mushroom, id("Plant_Crop_Mushroom_Cap_Brown")); d.fern = fern; }
            case BIRCH_FOREST -> { d.shortGrass = pick(tuft, id("Plant_Grass_Lush_Short", "Plant_Grass_Lush")); d.shrubs = pick(bush); d.accents = pick(mushroom); d.fern = fern; }
            case AZURE_FOREST -> { d.shortGrass = pick(tuft); d.shrubs = pick(bush); d.accents = pick(id("Plant_Crop_Mushroom_Common_Blue"), id("Plant_Crop_Mushroom_Glowing_Blue")); d.fern = fern; }
            case REDWOOD_FOREST -> { d.shortGrass = pick(id("Plant_Fern_Forest", "Plant_Fern"), tuft); d.shrubs = pick(bush); d.accents = pick(id("Plant_Crop_Mushroom_Cap_Brown"), d.rubble); d.fern = or(id("Plant_Fern_Forest"), fern); }
            case BAMBOO_GROVE -> { d.shortGrass = pick(id("Plant_Grass_Jungle", "Plant_Grass_Lush"), tuft); d.shrubs = pick(id("Plant_Fern_Jungle", "Plant_Fern"), bush); d.accents = pick(mushroom); d.fern = fern; }
            case MUSHROOM_GROVE -> {
                d.shortGrass = pick(tuft, id("Plant_Crop_Mushroom_Common_Brown"), id("Plant_Crop_Mushroom_Common_Lime"));
                d.shrubs = pick(id("Plant_Crop_Mushroom_Boomshroom_Small"), id("Plant_Crop_Mushroom_Flatcap_Green"), id("Plant_Crop_Mushroom_Flatcap_Blue"));
                d.accents = pick(id("Plant_Crop_Mushroom_Glowing_Green"), id("Plant_Crop_Mushroom_Glowing_Purple"), id("Plant_Crop_Mushroom_Glowing_Orange"), mushroom);
                d.fern = fern;
            }
            case WHITE_BEACH -> { d.shortGrass = pick(id("Plant_Grass_Arid", "Plant_Grass_Dry")); d.shrubs = pick(id("Plant_Bush_Arid_Palm", "Plant_Bush_Dry")); d.accents = pick(d.rubble); }
            case BADLANDS -> {
                d.shortGrass = pick(id("Plant_Grass_Arid", "Plant_Grass_Dry"));
                d.shrubs = pick(id("Plant_Bush_Arid_Red", "Plant_Bush_Dead"), id("Plant_Cactus_1", "Plant_Cactus"), id("Plant_Cactus_Ball_1", "Plant_Cactus_1"));
                d.accents = pick(d.rubble);
            }
            case GLACIER -> { d.shrubs = pick(id("Rubble_Ice", "Rock_Ice_Rubble_Small")); d.accents = pick(d.rubble, d.rubble, d.rubble, d.rubble, d.rubble, d.rubble, d.rubble, id("Rock_Crystal_Blue_Small")); }
            case CHARRED_FOREST -> { d.shrubs = pick(id("Plant_Bush_Dead", "Plant_Bush_Burnt")); d.accents = pick(d.rubble, id("Rock_Volcanic_Cracked_Lava", "Rock_Volcanic_Cracked_Incandescent")); }
            case PETRIFIED_FOREST -> { d.shortGrass = pick(id("Plant_Grass_Gnarled", "Plant_Grass_Dry")); d.shrubs = pick(id("Plant_Bush_Dead_Twisted", "Plant_Bush_Dead")); d.accents = pick(d.rubble); }
        }
        boolean dry = biome == CuratedBiome.DESERT_OASIS || biome == CuratedBiome.SAVANNA_MESA || biome == CuratedBiome.BADLANDS
                || biome == CuratedBiome.PETRIFIED_FOREST;
        int green = id("Plant_Vine_Hanging", "Plant_Vine", "Plant_Vines", "Plant_Vine_Wall");
        d.hangVine = or(dry ? id("Plant_Vine_Dry", "Plant_Vine") : 0, or(green, p.leaves));
        d.hangRoots = or(d.roots, or(id("Wood_Oak_Roots", "Wood_Roots_Oak"), d.hangVine));
        d.hangLeaves = or(p.leaves, d.hangVine);
        d.hangGlow = id("Plant_Crop_Mushroom_Glowing_Blue", "Plant_Crop_Mushroom_Glowing_Green", "Rock_Crystal_Blue_Small");
        d.hangFlower = d.flowers.length > 0 ? d.flowers[0] : id("Plant_Flower_Common_Pink", "Plant_Flower_Common_Red");
        boolean hot = biome == CuratedBiome.VOLCANIC_DEVASTATED || biome == CuratedBiome.CHARRED_FOREST || dry;
        d.crystalBlock = hot ? id("Rock_Crystal_Red_Block", "Rock_Crystal_Purple_Block") : id("Rock_Crystal_Blue_Block", "Rock_Crystal_Purple_Block");
        d.crystalTip = hot ? id("Rock_Crystal_Red_Small", "Rock_Crystal_Purple_Small") : id("Rock_Crystal_Blue_Small", "Rock_Crystal_Purple_Small");
        d.iceBlock = id("Rock_Ice", "Ice");
        d.iceTip = id("Rock_Ice_Icicles", "Rock_Ice_Stalactite_Large");
    }

    /**
     * Cave decor, like the survival world's caves: mushrooms on damp floors, small crystals, stalagmites
     * and loose rocks, plus a glowing piece (glow mushroom or crystal) that lights the cave a little.
     * Names that don't exist on this server are skipped (id returns 0).
     */
    private static void caveExtras(Decor d, CuratedBiome biome) {
        int brown = id("Plant_Crop_Mushroom_Cap_Brown", "Plant_Mushroom_Brown");
        int red = id("Plant_Crop_Mushroom_Cap_Red");
        int glowShroom = id("Plant_Crop_Mushroom_Glowing_Blue", "Plant_Crop_Mushroom_Glowing_Green");
        int stalagmite = id("Rock_Stone_Stalagmite_Small", "Rock_Stone_Stalagmites_Small");
        int blue = id("Rock_Crystal_Blue_Small");
        int purple = id("Rock_Crystal_Purple_Small");
        int redCrystal = id("Rock_Crystal_Red_Small");
        int white = id("Rock_Crystal_White_Small", "Rock_Crystal_Blue_Small");
        switch (biome) {
            case DESERT_OASIS, SAVANNA_MESA, BADLANDS, WHITE_BEACH -> {
                d.caveFloor = pick(stalagmite, d.rubble, d.rubble, redCrystal);
                d.caveGlow = or(redCrystal, blue);
            }
            case VOLCANIC_DEVASTATED, CHARRED_FOREST -> {
                d.caveFloor = pick(d.rubble, d.rubble, redCrystal);
                d.caveGlow = or(redCrystal, glowShroom);
            }
            case FROZEN_TUNDRA, GLACIER -> {
                d.caveFloor = pick(stalagmite, d.rubble, white, blue);
                d.caveGlow = or(blue, white);
            }
            default -> {
                d.caveFloor = pick(brown, brown, red, stalagmite, d.rubble, d.lush ? glowShroom : purple);
                d.caveGlow = d.lush ? or(glowShroom, blue) : or(blue, glowShroom);
            }
        }
    }

    private static int[] pick(int... ids) {
        return java.util.Arrays.stream(ids).filter(i -> i > 0).toArray();
    }

    private static void lookExtras(Decor d, CuratedBiome biome, BlockPalette p) {
        int gravel = id("Soil_Gravel");
        switch (biome) {
            case EMERALD_FOREST -> {
                d.gravel = or(id("Soil_Gravel_Mossy"), gravel);
                d.drip = id("Rock_Stone_Stalactite_Small"); d.dripLarge = id("Rock_Stone_Stalactite_Large");
                d.grassAlt = id("Soil_Grass_Deep"); d.mossRock = id("Rock_Stone_Mossy");
            }
            case TAIGA_HIGHLANDS -> {
                d.gravel = gravel;
                d.drip = id("Rock_Slate_Stalactite_Small", "Rock_Shale_Stalactites_Small"); d.dripLarge = id("Rock_Slate_Stalactite_Large", "Rock_Shale_Stalactites_Large");
                d.grassAlt = id("Soil_Grass_Deep"); d.mossRock = id("Rock_Stone_Mossy");
            }
            case DESERT_OASIS -> {
                d.gravel = or(id("Soil_Gravel_Sand"), gravel);
                d.drip = id("Rock_Sandstone_Stalactite_Small"); d.dripLarge = id("Rock_Sandstone_Stalactite_Large");
            }
            case VOLCANIC_DEVASTATED -> {
                d.gravel = or(id("Soil_Dirt_Burnt"), gravel);
                d.drip = id("Rock_Volcanic_Stalactite_Small", "Rock_Basalt_Stalactite_Small"); d.dripLarge = id("Rock_Volcanic_Stalactite_Large", "Rock_Basalt_Stalactite_Large");
            }
            case FROZEN_TUNDRA -> {
                d.gravel = gravel;
                d.drip = id("Rock_Ice_Icicles", "Rock_Stone_Stalactite_Small"); d.dripLarge = id("Rock_Ice_Stalactite_Large", "Rock_Stone_Stalactite_Large");
            }
            case TROPICAL_JUNGLE -> {
                d.gravel = or(id("Soil_Gravel_Mossy"), gravel);
                d.drip = id("Rock_Stone_Stalactite_Small"); d.dripLarge = id("Rock_Stone_Stalactite_Large");
                d.grassAlt = id("Soil_Grass_Wet", "Soil_Grass_Deep"); d.mossRock = id("Rock_Stone_Mossy");
            }
            case SAVANNA_MESA -> {
                d.gravel = or(id("Soil_Gravel_Sand_Red"), gravel);
                d.drip = id("Rock_Sandstone_Red_Stalactite_Small"); d.dripLarge = id("Rock_Sandstone_Red_Stalactite_Large");
                d.grassAlt = id("Soil_Grass_Sunny");
            }
            case CRYSTAL_MYSTIC -> {
                d.gravel = gravel;
                d.drip = id("Rock_Marble_Stalactite_Small", "Rock_Quartzite_Stalactite_Small"); d.dripLarge = id("Rock_Quartzite_Stalactite_Large", "Rock_Marble_Stalactite_Large");
                d.grassAlt = id("Soil_Grass_Deep"); d.mossRock = id("Rock_Stone_Mossy");
            }
            case PLAINS -> {
                d.gravel = gravel;
                d.drip = id("Rock_Stone_Stalactite_Small"); d.dripLarge = id("Rock_Stone_Stalactite_Large");
                d.grassAlt = id("Soil_Grass", "Soil_Grass_Deep"); d.mossRock = id("Rock_Stone_Mossy");
            }
            // Pull #19: the second ground block is what gives each of these its look
            case SWAMP, AUTUMN_FOREST, BIRCH_FOREST, AZURE_FOREST, REDWOOD_FOREST, BAMBOO_GROVE, MUSHROOM_GROVE, PETRIFIED_FOREST -> {
                d.gravel = or(biome == CuratedBiome.PETRIFIED_FOREST ? 0 : id("Soil_Gravel_Mossy"), gravel);
                d.drip = id("Rock_Stone_Stalactite_Small"); d.dripLarge = id("Rock_Stone_Stalactite_Large");
                if (biome != CuratedBiome.PETRIFIED_FOREST) d.mossRock = id("Rock_Stone_Mossy");
                d.grassAlt = switch (biome) {
                    case SWAMP -> id("Soil_Mud", "Soil_Grass_Deep");
                    case AUTUMN_FOREST -> id("Soil_Leaves", "Soil_Grass_Dry");
                    case AZURE_FOREST -> id("Soil_Grass_Wet", "Soil_Grass");
                    case REDWOOD_FOREST -> id("Soil_Needles", "Soil_Grass_Deep");
                    case MUSHROOM_GROVE -> id("Plant_Crop_Mushroom_Block_Purple_Mycelium", "Soil_Grass_Wet");
                    case PETRIFIED_FOREST -> id("Soil_Grass_Dry", "Soil_Dirt");
                    default -> id("Soil_Grass_Deep");
                };
            }
            case WHITE_BEACH -> {
                d.gravel = or(id("Soil_Gravel_Sand"), gravel);
                d.drip = id("Rock_Sandstone_Stalactite_Small"); d.dripLarge = id("Rock_Sandstone_Stalactite_Large");
                d.grassAlt = id("Soil_Grass_Sunny", "Soil_Grass");
            }
            case BADLANDS -> {
                d.gravel = or(id("Soil_Gravel_Sand_Red"), gravel);
                d.drip = id("Rock_Sandstone_Red_Stalactite_Small"); d.dripLarge = id("Rock_Sandstone_Red_Stalactite_Large");
                d.grassAlt = id("Soil_Dirt_Dry", "Soil_Sand");
            }
            case GLACIER -> {
                d.gravel = or(id("Rock_Ice", "Ice"), gravel);
                d.drip = id("Rock_Ice_Icicles", "Rock_Stone_Stalactite_Small"); d.dripLarge = id("Rock_Ice_Stalactite_Large", "Rock_Stone_Stalactite_Large");
            }
            case CHARRED_FOREST -> {
                d.gravel = or(id("Soil_Dirt_Burnt"), gravel);
                d.drip = id("Rock_Basalt_Stalactite_Small", "Rock_Volcanic_Stalactite_Small"); d.dripLarge = id("Rock_Basalt_Stalactite_Large", "Rock_Volcanic_Stalactite_Large");
                d.grassAlt = id("Soil_Ash", "Soil_Dirt_Burnt");
            }
        }
        if (d.dripLarge <= 0) d.dripLarge = d.drip;
        meadows(d, biome);
    }

    private static void meadows(Decor d, CuratedBiome biome) {
        String[] grass, flowers;
        switch (biome) {
            case EMERALD_FOREST -> {
                grass = new String[]{"Plant_Grass_Lush_Tall", "Plant_Grass_Lush_Tall", "Plant_Grass_Lush", "Plant_Grass_Sharp_Tall"};
                flowers = new String[]{"Plant_Flower_Common_Yellow", "Plant_Flower_Common_White", "Plant_Flower_Common_Red",
                        "Plant_Flower_Common_Blue", "Plant_Flower_Common_Pink", "Plant_Flower_Common_Violet",
                        "Plant_Flower_Bushy_White", "Plant_Flower_Bushy_Yellow", "Plant_Flower_Bushy_Purple", "Plant_Flower_Flax_Blue"};
            }
            case TAIGA_HIGHLANDS -> {
                grass = new String[]{"Plant_Grass_Sharp_Tall", "Plant_Grass_Sharp_Tall", "Plant_Grass_Rocky_Tall"};
                flowers = new String[]{"Plant_Flower_Common_White", "Plant_Flower_Common_Blue", "Plant_Flower_Common_Purple",
                        "Plant_Flower_Flax_White", "Plant_Flower_Bushy_Blue"};
            }
            case TROPICAL_JUNGLE -> {
                grass = new String[]{"Plant_Grass_Jungle_Tall", "Plant_Grass_Jungle_Tall", "Plant_Grass_Jungle", "Plant_Grass_Wet_Tall"};
                flowers = new String[]{"Plant_Flower_Orchid_Pink", "Plant_Flower_Orchid_Purple", "Plant_Flower_Orchid_Red",
                        "Plant_Flower_Orchid_Orange", "Plant_Flower_Orchid_Yellow", "Plant_Flower_Bushy_Orange", "Plant_Flower_Bushy_Red"};
            }
            case SAVANNA_MESA -> {
                grass = new String[]{"Plant_Grass_Dry_Tall", "Plant_Grass_Dry_Tall", "Plant_Grass_Arid_Tall"};
                flowers = new String[]{"Plant_Flower_Common_Orange", "Plant_Flower_Common_Yellow", "Plant_Flower_Flax_Orange",
                        "Plant_Flower_Flax_Yellow"};
            }
            case CRYSTAL_MYSTIC -> {
                grass = new String[]{"Plant_Grass_Lush_Tall", "Plant_Grass_Sharp_Tall"};
                flowers = new String[]{"Plant_Flower_Common_Cyan", "Plant_Flower_Common_Purple", "Plant_Flower_Common_Violet",
                        "Plant_Flower_Common_Pink", "Plant_Flower_Bushy_Cyan", "Plant_Flower_Bushy_Violet", "Plant_Flower_Tall_Cyan"};
            }
            case PLAINS -> {
                grass = new String[]{"Plant_Grass_Lush_Tall", "Plant_Grass_Lush_Tall", "Plant_Grass_Sharp_Tall",
                        "Plant_Grass_Lush", "Plant_Grass_Sharp_Wild"};
                flowers = new String[]{"Plant_Flower_Common_Yellow", "Plant_Flower_Common_White", "Plant_Flower_Common_Red",
                        "Plant_Flower_Common_Blue", "Plant_Flower_Common_Orange", "Plant_Flower_Common_Pink",
                        "Plant_Flower_Flax_Blue", "Plant_Flower_Flax_Yellow", "Plant_Flower_Bushy_White",
                        "Plant_Flower_Tall_Yellow", "Plant_Flower_Tall_Red"};
            }
            // Pull #19
            case SWAMP -> {
                grass = new String[]{"Plant_Grass_Wet_Tall", "Plant_Grass_Wet_Tall", "Plant_Reeds_Marsh", "Plant_Grass_Wet_Overgrown"};
                flowers = new String[]{"Plant_Flower_Orchid_Purple", "Plant_Flower_Common_White", "Plant_Flower_Common_Violet", "Plant_Flower_Bushy_White"};
            }
            case AUTUMN_FOREST -> {
                grass = new String[]{"Plant_Grass_Sharp_Tall", "Plant_Grass_Dry_Tall", "Plant_Grass_Lush_Tall"};
                flowers = new String[]{"Plant_Flower_Common_Orange", "Plant_Flower_Common_Red", "Plant_Flower_Common_Yellow", "Plant_Flower_Bushy_Orange", "Plant_Flower_Bushy_Red"};
            }
            case BIRCH_FOREST -> {
                grass = new String[]{"Plant_Grass_Lush_Tall", "Plant_Grass_Lush_Tall", "Plant_Grass_Lush"};
                flowers = new String[]{"Plant_Flower_Common_White", "Plant_Flower_Common_Pink", "Plant_Flower_Common_Yellow", "Plant_Flower_Bushy_White", "Plant_Flower_Flax_Blue"};
            }
            case AZURE_FOREST -> {
                grass = new String[]{"Plant_Grass_Lush_Tall", "Plant_Grass_Sharp_Tall"};
                flowers = new String[]{"Plant_Flower_Common_Blue", "Plant_Flower_Common_Cyan", "Plant_Flower_Flax_Blue", "Plant_Flower_Bushy_Blue", "Plant_Flower_Bushy_Cyan", "Plant_Flower_Tall_Cyan"};
            }
            case REDWOOD_FOREST -> {
                grass = new String[]{"Plant_Grass_Sharp_Tall", "Plant_Fern_Forest", "Plant_Grass_Rocky_Tall"};
                flowers = new String[]{"Plant_Flower_Common_White", "Plant_Flower_Common_Purple", "Plant_Flower_Bushy_Purple"};
            }
            case BAMBOO_GROVE -> {
                grass = new String[]{"Plant_Grass_Jungle_Tall", "Plant_Grass_Jungle", "Plant_Grass_Wet_Tall"};
                flowers = new String[]{"Plant_Flower_Orchid_Pink", "Plant_Flower_Orchid_Yellow", "Plant_Flower_Common_Pink", "Plant_Flower_Common_White"};
            }
            case MUSHROOM_GROVE -> {
                grass = new String[]{"Plant_Grass_Lush_Tall", "Plant_Grass_Wet_Tall"};
                flowers = new String[]{"Plant_Flower_Common_Violet", "Plant_Flower_Common_Purple", "Plant_Flower_Bushy_Violet", "Plant_Flower_Common_Cyan"};
            }
            case WHITE_BEACH -> {
                grass = new String[]{"Plant_Grass_Arid_Tall"};
                flowers = new String[]{"Plant_Flower_Orchid_Pink", "Plant_Flower_Orchid_Orange", "Plant_Flower_Common_Yellow"};
            }
            case BADLANDS -> { grass = new String[]{"Plant_Grass_Arid_Tall", "Plant_Grass_Dry_Tall"}; flowers = new String[0]; }
            case PETRIFIED_FOREST -> { grass = new String[]{"Plant_Grass_Dry_Tall", "Plant_Grass_Gnarled"}; flowers = new String[0]; }
            // Cold, dry and burnt ground: only fitting grass, no flowers.
            case FROZEN_TUNDRA -> { grass = new String[]{"Plant_Grass_Winter_Tall", "Plant_Grass_Snowy_Tall"}; flowers = new String[0]; }
            case DESERT_OASIS -> { grass = new String[]{"Plant_Grass_Arid_Tall"}; flowers = new String[0]; }
            default -> { grass = new String[0]; flowers = new String[0]; }   // volcanic, charred forest and glacier: none
        }
        d.meadowGrass = java.util.Arrays.stream(grass).mapToInt(BlockPalette::id).filter(i -> i > 0).toArray();
        d.meadowFlowers = java.util.Arrays.stream(flowers).mapToInt(BlockPalette::id).filter(i -> i > 0).toArray();
    }

    /** Fluid id for the first name that exists, or 0. Fluids live in their own layer (FluidSection), not as blocks. */
    public static int fluidId(String... candidates) {
        if (OFFLINE_KNOWN != null) return 1;
        try {
            var map = Fluid.getAssetMap();
            if (map == null) return 0;
            for (String name : candidates) {
                int idx = map.getIndexOrDefault(name, -1);
                if (idx > 0) return idx;
            }
        } catch (Throwable ignored) {
            // asset store not up yet
        }
        String key = "fluid:" + String.join("/", candidates);
        if (WARNED.putIfAbsent(key, Boolean.TRUE) == null) {
            LOG.at(Level.WARNING).log("[SkyIslands] No fluid found for any of: " + key);
        }
        return 0;
    }

    /** The level a still, full source block of this fluid uses (its MaxFluidLevel). */
    public static byte fluidLevel(int fluidId) {
        try {
            var map = Fluid.getAssetMap();
            Fluid f = map == null ? null : map.getAsset(fluidId);
            if (f != null) return (byte) Math.max(1, f.getMaxFluidLevel());
        } catch (Throwable ignored) {
            // fall through
        }
        return 8;
    }

    /** Grass/leaf colour (ARGB) the client uses for this column. The flat world default is #5B9E28. */
    public int tint = DEFAULT_TINT;
    /** Which biome this palette was made for (null for custom palettes). */
    public com.skyislands.grid.CuratedBiome biome;
    public static final int DEFAULT_TINT = 0xFF5B9E28;

    public static int tintFor(@Nonnull CuratedBiome biome) {
        return switch (biome) {
            case EMERALD_FOREST -> 0xFF5B9E28;
            case TAIGA_HIGHLANDS -> 0xFF4E8A3C;
            case DESERT_OASIS -> 0xFF9DB554;
            case VOLCANIC_DEVASTATED -> 0xFF7A7A3E;
            case FROZEN_TUNDRA -> 0xFF7FA88C;
            case TROPICAL_JUNGLE -> 0xFF3DAA2A;
            case SAVANNA_MESA -> 0xFFB3A845;
            case CRYSTAL_MYSTIC -> 0xFF4FB89A;
            case PLAINS -> 0xFF6BAF2E;
            case SWAMP -> 0xFF5C7A3A;
            case AUTUMN_FOREST -> 0xFFA8983A;
            case BIRCH_FOREST -> 0xFF7DB83C;
            case AZURE_FOREST -> 0xFF3F9A7E;
            case REDWOOD_FOREST -> 0xFF557F35;
            case BAMBOO_GROVE -> 0xFF62B336;
            case MUSHROOM_GROVE -> 0xFF5F8F52;
            case WHITE_BEACH -> 0xFF8CBF4A;
            case BADLANDS -> 0xFFB08A45;
            case GLACIER -> 0xFF8FB8AE;
            case CHARRED_FOREST -> 0xFF6E6A44;
            case PETRIFIED_FOREST -> 0xFF93905C;
        };
    }

    private static volatile int invisible;

    /** An invisible solid block (barrier) if the game has one, else glass, else {@code fallback}. */
    public static int invisibleId(int fallback) {
        int v = invisible;
        if (v > 0) return v;
        v = id(INVISIBLE_CANDIDATES);
        if (v <= 0) v = id(GLASS_CANDIDATES);
        if (v > 0 && blockMap() != null) invisible = v;
        return v > 0 ? v : fallback;
    }

    static final String[] INVISIBLE_CANDIDATES = {"Barrier", "Block_Barrier", "Invisible_Barrier", "Barrier_Block", "Invisible"};
    static final String[] GLASS_CANDIDATES = {"Glass", "Glass_Clear", "Rock_Glass", "Deco_Glass", "Glass_Block"};

    private static int or(int value, int fallback) {
        return value > 0 ? value : fallback;
    }

    /** Index of the first block name that exists, or 0 if none do. */
    /** The block asset map, or null when assets aren't loaded (e.g. offline previews). */
    static com.hypixel.hytale.assetstore.map.BlockTypeAssetMap<String, BlockType> blockMap() {
        try {
            return BlockType.getAssetMap();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Offline previews only: block names that exist (from the assets). Null in the game. */
    public static volatile java.util.Set<String> OFFLINE_KNOWN;
    /** Offline previews only: synthetic id -> name (index 0 = air). */
    public static final java.util.List<String> OFFLINE_NAMES = new java.util.ArrayList<>(java.util.List.of("Empty"));

    private static synchronized int offlineId(String... candidates) {
        for (String name : candidates) {
            if (!OFFLINE_KNOWN.contains(name)) continue;
            int i = OFFLINE_NAMES.indexOf(name);
            if (i < 0) { OFFLINE_NAMES.add(name); i = OFFLINE_NAMES.size() - 1; }
            return i;
        }
        return 0;
    }

    public static int id(String... candidates) {
        var map = blockMap();
        if (map == null) {
            return OFFLINE_KNOWN != null ? offlineId(candidates) : 0;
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
        var map = blockMap();
        return map == null ? null : map.getAsset(id);
    }
}
