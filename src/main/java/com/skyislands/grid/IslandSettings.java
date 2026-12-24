package com.skyislands.grid;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Random;

/**
 * Everything a player can choose in the island creator (the 20 controls of the spec).
 * Immutable. Doubles are 0..1 unless noted. Stored with the island in islands.json.
 *
 * SHARED CONTRACT: the creator menu fills this in, IslandShaper reads it. Field order/names are
 * saved to disk, so only ADD fields (with a default in {@link #normalized()}), never rename.
 */
public record IslandSettings(
        // Tab 1: Shape & Scale
        int width,                         // MIN_ISLAND_WIDTH .. max allowed for the player
        @Nonnull IslandShapePreset shape,
        double edgeJaggedness,
        int topElevationY,                 // new islands: ELEVATION_MIN .. ELEVATION_MAX (config); sky above = WORLD_MAX_Y - top
        double undersideSpireDepth,
        int satelliteCount,                // 0..MAX_SATELLITES
        // Tab 2: Terrain & Underground
        double roughness,                  // 0.20 .. 1.0
        double terracing,
        @Nonnull Archways archways,
        @Nonnull Caves caves,
        // Tab 3: Biomes & Nature
        @Nonnull CuratedBiome primaryBiome,
        @Nullable CuratedBiome secondaryBiome,   // null = none
        @Nonnull BlendPattern blendPattern,
        double treeDensity,
        double floraDensity,
        @Nonnull HangingFlora hangingFlora,
        // Tab 4: Surface Features & Convenience
        @Nonnull HydrologyMode hydrology,
        double boulderDensity,
        @Nonnull Ruins ruins,
        @Nonnull SpawnClearing spawnClearing,
        // Added 2026-12-18: big mountains (0 = none). Old islands load as 0.
        double mountainHeight,
        // Added 2026-12-20: caves may open through the underside (visible holes from below). Old islands load as false.
        boolean undersideHoles,
        // Pull #17: which terrain version to build with, as a creation time (epoch ms). 0 = the island's own creation
        // time. Set only when an island is copied by its code, so a copy of an older island gets the older terrain.
        long terrainMillis,
        // Pull #18. Boxed, because a missing value (an island saved before) must be told apart from 0: normalized()
        // fills it in. Only islands made since Pull #18 use these; older ones keep their terrain.
        Integer mountainCount,             // 1..MAX_MOUNTAINS
        Double mountainSize,
        MountainShape mountainShape,
        Double mountainRuggedness,
        MountainLayout mountainLayout,
        Integer ravineCount,               // 0..MAX_RAVINES
        Integer ravineWidth,               // blocks
        Double ravineDepth,
        RavineStyle ravineStyle,
        Double boulderSize,
        BoulderStyle boulderStyle,
        BoulderPlacement boulderPlacement,
        Integer caveEntrances,             // 0..MAX_CAVE_ENTRANCES
        Double flowerDensity,              // floraDensity is only grass from Pull #18 on
        Double hangingAmount,
        Integer hangingLength,             // blocks, the longest ones
        HangingPlacement hangingPlacement,
        SpawnPlace spawnPlace,
        Integer spawnSize                  // blocks across
) {
    public enum Archways { NONE, OCCASIONAL, MANY }
    public enum Caves { NONE, SPARSE_CAVERNS, SWISS_CHEESE_HOLLOW }
    public enum BlendPattern { MOUNTAIN_PEAKS, OUTER_RING, PATCHY_POCKETS, SPLIT_HALF }
    /** The first three are from the first creator; the rest came with Pull #18. */
    public enum HangingFlora { NONE, SPARSE_VINES, LUSH_ROOTS_AND_SPORES, LEAFY_GARLANDS, FLOWERING_VINES, GLOWING_VINES,
        CRYSTALS, ICICLES, STONE_SPIKES, MIXED }
    public enum HangingPlacement { RIM, EVERYWHERE, CURTAINS, MIDDLE }
    public enum Ruins { NONE, WEATHERED_PILLARS, OVERGROWN_RUINS }
    /** FLAT_30_BLOCK_PLAZA is the paved plaza; since Pull #18 its size comes from spawnSize. */
    public enum SpawnClearing { NATURAL, FLAT_30_BLOCK_PLAZA, GRASSY_CLEARING, FLOWER_GARDEN, STONE_CIRCLE, RUINED_COURT, TREE_RING }
    public enum SpawnPlace { MIDDLE, HIGHEST_POINT, CLIFF_EDGE, WATERSIDE, RANDOM }
    public enum MountainShape { NATURAL, SHARP, ROUNDED, FLAT_TOP, CRATER, STEPPED }
    public enum MountainLayout { SCATTERED, ONE_CENTER, CLUSTER_CENTER, CLUSTER_SIDE, RING, RANGE_CENTER, RANGE_SIDE, TWO_SIDES }
    /** NETWORK is the look the "Shattered canyon" shape always had: many canyons that run into each other. */
    public enum RavineStyle { WINDING, STRAIGHT, FORKED, FROM_MIDDLE, NETWORK }
    public enum BoulderStyle { ROUNDED, MOSSY, POINTED, STACKED, SLABS, SPLIT, MIXED }
    public enum BoulderPlacement { SCATTERED, GROUPS, NEAR_MOUNTAINS, COAST }

    /** Grass height range players may pick. World top is 319, so 120 + hills still leaves ~190 blocks of sky. */
    /** Range for NEW islands (creator slider, randomize, auto placement); set from config.json (elevationMin/Max). */
    public static volatile int ELEVATION_MIN = 95;
    public static volatile int ELEVATION_MAX = 120;
    /** Hard limits used to keep stored values sane; old islands (95-120) stay where they are. */
    public static final int ELEVATION_HARD_MIN = 60;
    public static final int ELEVATION_HARD_MAX = SkyGrid.WORLD_MAX_Y - 40;
    public static final double MIN_ROUGHNESS = 0.20;
    /** Pull #17: up to 50 (16 before). */
    public static final int MAX_SATELLITES = 50;
    /** "Randomize" stays at 16 or fewer: 50 is something a player picks on purpose. */
    public static final int RANDOM_MAX_SATELLITES = 16;
    /** Pull #18 ranges. */
    public static final int MAX_MOUNTAINS = 12;
    public static final int MAX_RAVINES = 8;
    public static final int MIN_RAVINE_WIDTH = 4, MAX_RAVINE_WIDTH = 40;
    public static final int MAX_CAVE_ENTRANCES = 12;
    public static final int MIN_HANGING_LENGTH = 1, MAX_HANGING_LENGTH = 40;
    public static final int MIN_SPAWN_SIZE = 10, MAX_SPAWN_SIZE = 60;

    /** Clamps every value into its legal range and fills nulls with defaults. */
    @Nonnull
    public IslandSettings normalized() {
        boolean canyon = shape == IslandShapePreset.SHATTERED_CANYON;
        MountainLayout layout = mountainLayout == null ? MountainLayout.SCATTERED : mountainLayout;
        return new IslandSettings(
                Math.clamp(width, SkyGrid.MIN_ISLAND_WIDTH, SkyGrid.MAX_ISLAND_WIDTH),
                shape == null ? IslandShapePreset.ROUND : shape,
                c01(edgeJaggedness),
                Math.clamp(topElevationY == 0 ? (ELEVATION_MIN + ELEVATION_MAX) / 2 : topElevationY, ELEVATION_HARD_MIN, ELEVATION_HARD_MAX),
                c01(undersideSpireDepth),
                Math.clamp(satelliteCount, 0, MAX_SATELLITES),
                Math.clamp(roughness, MIN_ROUGHNESS, 1.0),
                c01(terracing),
                archways == null ? Archways.NONE : archways,
                caves == null ? Caves.NONE : caves,
                primaryBiome == null ? CuratedBiome.EMERALD_FOREST : primaryBiome,
                secondaryBiome == primaryBiome ? null : secondaryBiome,
                blendPattern == null ? BlendPattern.PATCHY_POCKETS : blendPattern,
                c01(treeDensity),
                c01(floraDensity),
                hangingFlora == null ? HangingFlora.NONE : hangingFlora,
                hydrology == null ? HydrologyMode.NONE : hydrology,
                c01(boulderDensity),
                ruins == null ? Ruins.NONE : ruins,
                spawnClearing == null ? SpawnClearing.NATURAL : spawnClearing,
                c01z(mountainHeight),
                undersideHoles,
                Math.max(0, terrainMillis),
                layout == MountainLayout.ONE_CENTER ? 1 : clampOr(mountainCount, 1, MAX_MOUNTAINS, 2),
                c01Or(mountainSize, 0.5),
                mountainShape == null ? MountainShape.NATURAL : mountainShape,
                c01Or(mountainRuggedness, 0.5),
                layout,
                clampOr(ravineCount, canyon ? 1 : 0, MAX_RAVINES, canyon ? 5 : 0),
                clampOr(ravineWidth, MIN_RAVINE_WIDTH, MAX_RAVINE_WIDTH, 12),
                c01Or(ravineDepth, 0.7),
                ravineStyle != null ? ravineStyle : canyon ? RavineStyle.NETWORK : RavineStyle.WINDING,
                c01Or(boulderSize, 0.3),
                boulderStyle == null ? BoulderStyle.ROUNDED : boulderStyle,
                boulderPlacement == null ? BoulderPlacement.SCATTERED : boulderPlacement,
                clampOr(caveEntrances, 0, MAX_CAVE_ENTRANCES, caves == null || caves == Caves.NONE ? 0 : 3),
                c01Or(flowerDensity, c01(floraDensity)),
                c01Or(hangingAmount, 0.3),
                clampOr(hangingLength, MIN_HANGING_LENGTH, MAX_HANGING_LENGTH, 6),
                hangingPlacement == null ? HangingPlacement.RIM : hangingPlacement,
                spawnPlace == null ? SpawnPlace.MIDDLE : spawnPlace,
                clampOr(spawnSize, MIN_SPAWN_SIZE, MAX_SPAWN_SIZE, 30));
    }

    /**
     * Picks a mountain layout, and a count that fits it: one for "one big one in the middle", at least 3 for a
     * cluster, ring or range, at least 2 for two sides.
     */
    public static void setLayout(@Nonnull Builder b, @Nonnull MountainLayout layout) {
        b.mountainLayout = layout;
        int n = b.mountainCount == null ? 2 : b.mountainCount;
        b.mountainCount = switch (layout) {
            case ONE_CENTER -> 1;
            case SCATTERED -> n;
            case TWO_SIDES -> Math.max(2, n);
            default -> Math.max(3, n);
        };
    }

    /** Sets the number of mountains. More than one is no longer "one big one in the middle": it becomes a cluster there. */
    public static void setMountainCount(@Nonnull Builder b, int count) {
        b.mountainCount = count;
        if (count > 1 && b.mountainLayout == MountainLayout.ONE_CENTER) b.mountainLayout = MountainLayout.CLUSTER_CENTER;
    }

    /** Picks the shape. "Shattered canyon" brings its network of canyons, and leaving it takes that network away. */
    public static void setShape(@Nonnull Builder b, @Nonnull IslandShapePreset shape) {
        boolean was = b.shape == IslandShapePreset.SHATTERED_CANYON, is = shape == IslandShapePreset.SHATTERED_CANYON;
        b.shape = shape;
        if (is && !was) {
            b.ravineStyle = RavineStyle.NETWORK;
            b.ravineCount = Math.max(5, b.ravineCount == null ? 0 : b.ravineCount);
        } else if (was && !is && b.ravineStyle == RavineStyle.NETWORK) {
            b.ravineStyle = RavineStyle.WINDING;
            b.ravineCount = 0;
        }
    }

    /** What islands made before the creator existed look like (round, medium everything). */
    @Nonnull
    public static IslandSettings defaults(int width, @Nonnull CuratedBiome biome, int topY) {
        return new IslandSettings(width, IslandShapePreset.ROUND, 0.5, topY, 0.5, 0,
                0.5, 0.0, Archways.NONE, Caves.NONE, biome, null, BlendPattern.PATCHY_POCKETS,
                0.5, 0.5, HangingFlora.NONE, HydrologyMode.NONE, 0.2, Ruins.NONE, SpawnClearing.NATURAL, 0.0, false, 0L,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null).normalized();
    }

    /** A fully random island ("Randomize island" button). */
    @Nonnull
    public static IslandSettings random(@Nonnull Random r, int minWidth, int maxWidth) {
        IslandSettings s = defaults(minWidth, CuratedBiome.EMERALD_FOREST, 108);
        for (Field f : Field.values()) {
            s = s.rollOnce(f, r, minWidth, maxWidth);   // plain roll: no "differ from the defaults" bias
        }
        return s;
    }

    /** Every control, for per-control "Randomize" buttons and the menu. */
    public enum Field {
        WIDTH, SHAPE, EDGE_JAGGEDNESS, TOP_ELEVATION, UNDERSIDE_SPIRE_DEPTH, SATELLITES,
        ROUGHNESS, TERRACING, ARCHWAYS, CAVES, UNDERSIDE_HOLES,
        PRIMARY_BIOME, SECONDARY_BIOME, BLEND_PATTERN, TREE_DENSITY, FLORA_DENSITY, HANGING_FLORA,
        HYDROLOGY, BOULDER_DENSITY, RUINS, SPAWN_CLEARING, MOUNTAIN_HEIGHT,
        // Pull #18
        MOUNTAIN_COUNT, MOUNTAIN_LAYOUT, MOUNTAIN_SIZE, MOUNTAIN_SHAPE, MOUNTAIN_RUGGEDNESS,
        RAVINE_COUNT, RAVINE_STYLE, RAVINE_WIDTH, RAVINE_DEPTH, CAVE_ENTRANCES,
        BOULDER_SIZE, BOULDER_STYLE, BOULDER_PLACEMENT, FLOWER_DENSITY,
        HANGING_AMOUNT, HANGING_LENGTH, HANGING_PLACEMENT, SPAWN_PLACE, SPAWN_SIZE
    }

    /**
     * Every control re-rolled, each to a value different from this one's ("Randomize island" button).
     * Fields are rolled in order, so the secondary biome is compared after the new primary is chosen.
     */
    @Nonnull
    public IslandSettings rerollAll(@Nonnull Random r, int minWidth, int maxWidth) {
        IslandSettings s = this;
        for (Field f : Field.values()) {
            s = s.randomize(f, r, minWidth, maxWidth);
        }
        return s;
    }

    /**
     * Returns a copy with one control re-rolled to a value that is clearly different from the current
     * one: another option for dropdowns, at least ~10% of the slider's range away for sliders. If the
     * control has only one possible value (e.g. min width == max width) the result may be unchanged.
     */
    @Nonnull
    public IslandSettings randomize(@Nonnull Field f, @Nonnull Random r, int minWidth, int maxWidth) {
        IslandSettings cand = this;
        for (int attempt = 0; attempt < 64; attempt++) {
            cand = rollOnce(f, r, minWidth, maxWidth);
            if (differs(f, cand, minWidth, maxWidth)) return cand;
        }
        return cand;
    }

    /** True if {@code o}'s value for {@code f} is meaningfully different from this one's. */
    private boolean differs(@Nonnull Field f, @Nonnull IslandSettings o, int minWidth, int maxWidth) {
        return switch (f) {
            case WIDTH -> Math.abs(o.width - width) >= Math.max(10, (maxWidth - minWidth) / 10);
            case SHAPE -> o.shape != shape;
            case EDGE_JAGGEDNESS -> far(o.edgeJaggedness, edgeJaggedness, 1.0);
            case TOP_ELEVATION -> Math.abs(o.topElevationY - topElevationY) >= Math.max(1, (ELEVATION_MAX - ELEVATION_MIN) / 10);
            case UNDERSIDE_SPIRE_DEPTH -> far(o.undersideSpireDepth, undersideSpireDepth, 0.5);
            case SATELLITES -> Math.abs(o.satelliteCount - satelliteCount) >= 2;
            case ROUGHNESS -> far(o.roughness, roughness, 1 - MIN_ROUGHNESS);
            case TERRACING -> far(o.terracing, terracing, 1.0);
            case ARCHWAYS -> o.archways != archways;
            case CAVES -> o.caves != caves;
            case UNDERSIDE_HOLES -> o.undersideHoles != undersideHoles;
            case PRIMARY_BIOME -> o.primaryBiome != primaryBiome;
            case SECONDARY_BIOME -> o.secondaryBiome != secondaryBiome;
            case BLEND_PATTERN -> o.blendPattern != blendPattern;
            case TREE_DENSITY -> far(o.treeDensity, treeDensity, 1.0);
            case FLORA_DENSITY -> far(o.floraDensity, floraDensity, 1.0);
            case HANGING_FLORA -> o.hangingFlora != hangingFlora;
            case HYDROLOGY -> o.hydrology != hydrology;
            case BOULDER_DENSITY -> far(o.boulderDensity, boulderDensity, 1.0);
            case RUINS -> o.ruins != ruins;
            case SPAWN_CLEARING -> o.spawnClearing != spawnClearing;
            case MOUNTAIN_HEIGHT -> far(o.mountainHeight, mountainHeight, 0.55);
            case MOUNTAIN_COUNT -> !o.mountainCount.equals(mountainCount);
            case MOUNTAIN_LAYOUT -> o.mountainLayout != mountainLayout;
            case MOUNTAIN_SIZE -> far(o.mountainSize, mountainSize, 1.0);
            case MOUNTAIN_SHAPE -> o.mountainShape != mountainShape;
            case MOUNTAIN_RUGGEDNESS -> far(o.mountainRuggedness, mountainRuggedness, 1.0);
            case RAVINE_COUNT -> !o.ravineCount.equals(ravineCount);
            case RAVINE_STYLE -> o.ravineStyle != ravineStyle;
            case RAVINE_WIDTH -> Math.abs(o.ravineWidth - ravineWidth) >= 3;
            case RAVINE_DEPTH -> far(o.ravineDepth, ravineDepth, 0.7);
            case CAVE_ENTRANCES -> !o.caveEntrances.equals(caveEntrances);
            case BOULDER_SIZE -> far(o.boulderSize, boulderSize, 1.0);
            case BOULDER_STYLE -> o.boulderStyle != boulderStyle;
            case BOULDER_PLACEMENT -> o.boulderPlacement != boulderPlacement;
            case FLOWER_DENSITY -> far(o.flowerDensity, flowerDensity, 1.0);
            case HANGING_AMOUNT -> far(o.hangingAmount, hangingAmount, 0.8);
            case HANGING_LENGTH -> Math.abs(o.hangingLength - hangingLength) >= 2;
            case HANGING_PLACEMENT -> o.hangingPlacement != hangingPlacement;
            case SPAWN_PLACE -> o.spawnPlace != spawnPlace;
            case SPAWN_SIZE -> Math.abs(o.spawnSize - spawnSize) >= 5;
        };
    }

    /** At least 10% of the random range apart (with a little slack for the 0.01 rounding). */
    private static boolean far(double a, double b, double range) {
        return Math.abs(a - b) >= range * 0.1 - 1e-9;
    }

    @Nonnull
    private IslandSettings rollOnce(@Nonnull Field f, @Nonnull Random r, int minWidth, int maxWidth) {
        Builder b = toBuilder();
        switch (f) {
            case WIDTH -> b.width = minWidth + 10 * r.nextInt(Math.max(0, (maxWidth - minWidth) / 10) + 1);
            case SHAPE -> {   // random never picks the cluster: many small islands is something a player picks on purpose
                IslandShapePreset sp;
                do { sp = pick(r, IslandShapePreset.values()); } while (sp == IslandShapePreset.ARCHIPELAGO_CLUSTER);
                setShape(b, sp);
            }
            case EDGE_JAGGEDNESS -> b.edgeJaggedness = round2(r.nextDouble());
            case TOP_ELEVATION -> b.topElevationY = ELEVATION_MIN + r.nextInt(ELEVATION_MAX - ELEVATION_MIN + 1);
            case UNDERSIDE_SPIRE_DEPTH -> b.undersideSpireDepth = round2(0.5 + 0.5 * r.nextDouble());
            case SATELLITES -> b.satelliteCount = r.nextInt(RANDOM_MAX_SATELLITES + 1);
            case ROUGHNESS -> b.roughness = round2(MIN_ROUGHNESS + r.nextDouble() * (1 - MIN_ROUGHNESS));
            case TERRACING -> b.terracing = round2(r.nextDouble());
            case ARCHWAYS -> b.archways = pick(r, Archways.values());
            case CAVES -> b.caves = pick(r, Caves.values());
            case UNDERSIDE_HOLES -> b.undersideHoles = r.nextBoolean();
            case PRIMARY_BIOME -> b.primaryBiome = pick(r, CuratedBiome.values());
            case SECONDARY_BIOME -> b.secondaryBiome = r.nextInt(3) == 0 ? null : pick(r, CuratedBiome.values());
            case BLEND_PATTERN -> b.blendPattern = pick(r, BlendPattern.values());
            case TREE_DENSITY -> b.treeDensity = round2(r.nextDouble());
            case FLORA_DENSITY -> b.floraDensity = round2(r.nextDouble());
            case HANGING_FLORA -> b.hangingFlora = pick(r, HangingFlora.values());
            case HYDROLOGY -> b.hydrology = pick(r, HydrologyMode.values());
            case BOULDER_DENSITY -> b.boulderDensity = round2(r.nextDouble());
            case RUINS -> b.ruins = pick(r, Ruins.values());
            case SPAWN_CLEARING -> b.spawnClearing = pick(r, SpawnClearing.values());
            case MOUNTAIN_HEIGHT -> b.mountainHeight = round2(0.45 + 0.55 * r.nextDouble());
            case MOUNTAIN_COUNT -> setMountainCount(b, 1 + r.nextInt(6));
            case MOUNTAIN_LAYOUT -> setLayout(b, pick(r, MountainLayout.values()));
            case MOUNTAIN_SIZE -> b.mountainSize = round2(r.nextDouble());
            case MOUNTAIN_SHAPE -> b.mountainShape = pick(r, MountainShape.values());
            case MOUNTAIN_RUGGEDNESS -> b.mountainRuggedness = round2(r.nextDouble());
            // The canyon shape always keeps some canyons; the others get none about half the time.
            case RAVINE_COUNT -> b.ravineCount = shape == IslandShapePreset.SHATTERED_CANYON ? 3 + r.nextInt(6)
                    : r.nextBoolean() ? 0 : 1 + r.nextInt(5);
            case RAVINE_STYLE -> b.ravineStyle = shape == IslandShapePreset.SHATTERED_CANYON && r.nextInt(4) > 0
                    ? RavineStyle.NETWORK : pick(r, RavineStyle.values());
            case RAVINE_WIDTH -> b.ravineWidth = MIN_RAVINE_WIDTH + r.nextInt(23);
            case RAVINE_DEPTH -> b.ravineDepth = round2(0.3 + 0.7 * r.nextDouble());
            case CAVE_ENTRANCES -> b.caveEntrances = r.nextInt(7);
            case BOULDER_SIZE -> b.boulderSize = round2(r.nextDouble());
            case BOULDER_STYLE -> b.boulderStyle = pick(r, BoulderStyle.values());
            case BOULDER_PLACEMENT -> b.boulderPlacement = pick(r, BoulderPlacement.values());
            case FLOWER_DENSITY -> b.flowerDensity = round2(r.nextDouble());
            case HANGING_AMOUNT -> b.hangingAmount = round2(0.1 + 0.8 * r.nextDouble());
            case HANGING_LENGTH -> b.hangingLength = 2 + r.nextInt(17);
            case HANGING_PLACEMENT -> b.hangingPlacement = pick(r, HangingPlacement.values());
            case SPAWN_PLACE -> b.spawnPlace = pick(r, SpawnPlace.values());
            case SPAWN_SIZE -> b.spawnSize = MIN_SPAWN_SIZE + 2 * r.nextInt(16);
        }
        return b.build().normalized();
    }

    @Nonnull
    public Builder toBuilder() {
        Builder b = new Builder();
        b.width = width; b.shape = shape; b.edgeJaggedness = edgeJaggedness; b.topElevationY = topElevationY;
        b.undersideSpireDepth = undersideSpireDepth; b.satelliteCount = satelliteCount; b.roughness = roughness;
        b.terracing = terracing; b.archways = archways; b.caves = caves; b.primaryBiome = primaryBiome;
        b.secondaryBiome = secondaryBiome; b.blendPattern = blendPattern; b.treeDensity = treeDensity;
        b.floraDensity = floraDensity; b.hangingFlora = hangingFlora; b.hydrology = hydrology;
        b.boulderDensity = boulderDensity; b.ruins = ruins; b.spawnClearing = spawnClearing;
        b.mountainHeight = mountainHeight;
        b.undersideHoles = undersideHoles;
        b.terrainMillis = terrainMillis;
        b.mountainCount = mountainCount; b.mountainSize = mountainSize; b.mountainShape = mountainShape;
        b.mountainRuggedness = mountainRuggedness; b.mountainLayout = mountainLayout; b.ravineCount = ravineCount;
        b.ravineWidth = ravineWidth; b.ravineDepth = ravineDepth; b.ravineStyle = ravineStyle;
        b.boulderSize = boulderSize; b.boulderStyle = boulderStyle; b.boulderPlacement = boulderPlacement;
        b.caveEntrances = caveEntrances; b.flowerDensity = flowerDensity; b.hangingAmount = hangingAmount;
        b.hangingLength = hangingLength; b.hangingPlacement = hangingPlacement; b.spawnPlace = spawnPlace;
        b.spawnSize = spawnSize;
        return b;
    }

    /** Mutable helper for building a modified copy. */
    public static final class Builder {
        public int width, topElevationY, satelliteCount;
        public IslandShapePreset shape;
        public double edgeJaggedness, undersideSpireDepth, roughness, terracing, treeDensity, floraDensity, boulderDensity, mountainHeight;
        public Archways archways;
        public Caves caves;
        public CuratedBiome primaryBiome, secondaryBiome;
        public BlendPattern blendPattern;
        public HangingFlora hangingFlora;
        public HydrologyMode hydrology;
        public Ruins ruins;
        public SpawnClearing spawnClearing;
        public boolean undersideHoles;
        public long terrainMillis;
        // Pull #18: null = not set, normalized() picks the default
        public Integer mountainCount, ravineCount, ravineWidth, caveEntrances, hangingLength, spawnSize;
        public Double mountainSize, mountainRuggedness, ravineDepth, boulderSize, flowerDensity, hangingAmount;
        public MountainShape mountainShape;
        public MountainLayout mountainLayout;
        public RavineStyle ravineStyle;
        public BoulderStyle boulderStyle;
        public BoulderPlacement boulderPlacement;
        public HangingPlacement hangingPlacement;
        public SpawnPlace spawnPlace;

        @Nonnull
        public IslandSettings build() {
            return new IslandSettings(width, shape, edgeJaggedness, topElevationY, undersideSpireDepth, satelliteCount,
                    roughness, terracing, archways, caves, primaryBiome, secondaryBiome, blendPattern, treeDensity,
                    floraDensity, hangingFlora, hydrology, boulderDensity, ruins, spawnClearing, mountainHeight, undersideHoles, terrainMillis,
                    mountainCount, mountainSize, mountainShape, mountainRuggedness, mountainLayout, ravineCount,
                    ravineWidth, ravineDepth, ravineStyle, boulderSize, boulderStyle, boulderPlacement, caveEntrances,
                    flowerDensity, hangingAmount, hangingLength, hangingPlacement, spawnPlace, spawnSize);
        }
    }

    private static <E> E pick(Random r, E[] values) {
        return values[r.nextInt(values.length)];
    }

    private static double c01(double v) {
        return Double.isNaN(v) ? 0.5 : Math.clamp(v, 0.0, 1.0);
    }

    private static int clampOr(@Nullable Integer v, int min, int max, int fallback) {
        return Math.clamp(v == null ? fallback : v, min, max);
    }

    private static double c01Or(@Nullable Double v, double fallback) {
        return v == null || v.isNaN() ? fallback : Math.clamp(v, 0.0, 1.0);
    }

    private static double c01z(double v) {
        return Double.isNaN(v) ? 0.0 : Math.clamp(v, 0.0, 1.0);
    }

    private static double round2(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
