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
        Integer spawnSize,                 // blocks across
        // Pull #19, boxed for the same reason. Islands made since then use these instead of {@link #hydrology}, which
        // only gives the defaults here (an older island with a river shows one river in the menu).
        WaterKind waterKind,
        Integer riverCount,                // 0..MAX_RIVERS
        RiverShape riverShape,
        Integer riverWidth,                // blocks
        Double riverPlace,                 // 0 = through the middle, 1 = along the coast
        Double riverMouth,                 // how much wider a river gets where it leaves the island
        Integer lakeCount,                 // 0..MAX_LAKES
        Double lakeSize,
        LakeShape lakeShape,
        LakePlace lakePlace,
        Integer pondCount,                 // 0..MAX_PONDS
        Double pondSize,
        Double seaAmount,                  // share of the coast the sea takes, 0 = no sea
        Double seaReach,                   // how far inland it comes
        SeaStyle seaStyle,
        Double blendAmount,                // share of the ground the second biome gets
        Ruins ruins2,                      // a second kind of structure
        Double ruinAmount,
        Double ruinDecay,                  // 0 = almost whole, 1 = mostly rubble
        // Pull #21, boxed for the same reason
        RiverSpots riverSpots,
        PondPlace pondPlace
) {
    public enum Archways { NONE, OCCASIONAL, MANY }
    public enum Caves { NONE, SPARSE_CAVERNS, SWISS_CHEESE_HOLLOW }
    /** The first four are from the first creator; the rest came with Pull #19. */
    public enum BlendPattern { MOUNTAIN_PEAKS, OUTER_RING, PATCHY_POCKETS, SPLIT_HALF, LOW_GROUND, MIDDLE, STRIPES, RINGS,
        SPIRAL, WEDGES, FADE, ROUND_SPOTS, VEINS, BESIDE_WATER }
    /** The first three are from the first creator; the rest came with Pull #18. */
    public enum HangingFlora { NONE, SPARSE_VINES, LUSH_ROOTS_AND_SPORES, LEAFY_GARLANDS, FLOWERING_VINES, GLOWING_VINES,
        CRYSTALS, ICICLES, STONE_SPIKES, MIXED }
    public enum HangingPlacement { RIM, EVERYWHERE, CURTAINS, MIDDLE }
    /** The first three are from the first creator; the rest came with Pull #19. */
    public enum Ruins { NONE, WEATHERED_PILLARS, OVERGROWN_RUINS, WATCHTOWERS, TEMPLES, PYRAMIDS, VILLAGE, GRAVEYARDS,
        OLD_BRIDGES, ARENAS, STONE_GATES, GIANT_HEADS, OBELISKS, SKY_SHIPS, SKELETONS, MIXED,
        /** Pull #27, only on islands made since then. */
        CLOCKWORK_TOWERS, GIANT_GEARS }
    /** What fills rivers, lakes, ponds and the sea. BIOME: water, or lava on volcanic islands. */
    public enum WaterKind { BIOME, WATER, FROZEN, LAVA, WATER_LAVA_PONDS, LAVA_WATER_PONDS, TAR, SLIME }
    public enum RiverShape { GENTLE, STRAIGHT, WINDING, FORKED, BRAIDED, FROM_SPRING, LOOP, RANDOM }
    public enum LakeShape { NATURAL, ROUND, LONG, CURVED, FINGERS, WITH_ISLET, RANDOM }
    /** The first five came with Pull #19, the rest with Pull #21. */
    public enum LakePlace { MIDDLE, SCATTERED, ONE_SIDE, NEAR_EDGE, HIGH_GROUND, NORTH_SIDE, EAST_SIDE, SOUTH_SIDE, WEST_SIDE,
        CRATERS, MOUNTAIN_FOOT, ALONG_RIVERS, RING }
    /** Pull #21: which way the rivers run. */
    public enum RiverSpots { ANY, NORTH_SOUTH, EAST_WEST, SIDE_BY_SIDE, CROSSING, FROM_MOUNTAINS }
    /** Pull #21: where the ponds go. */
    public enum PondPlace { ALL_OVER, AROUND_SPAWN, GROUPS, NEAR_EDGE, NEAR_WATER, MOUNTAIN_FOOT }
    public enum SeaStyle { ONE_SIDE, TWO_SIDES, BAYS }
    /** FLAT_30_BLOCK_PLAZA is the paved plaza; since Pull #18 its size comes from spawnSize. */
    public enum SpawnClearing { NATURAL, FLAT_30_BLOCK_PLAZA, GRASSY_CLEARING, FLOWER_GARDEN, STONE_CIRCLE, RUINED_COURT, TREE_RING }
    public enum SpawnPlace { MIDDLE, HIGHEST_POINT, CLIFF_EDGE, WATERSIDE, RANDOM }
    public enum MountainShape { NATURAL, SHARP, ROUNDED, FLAT_TOP, CRATER, STEPPED }
    /** The first eight came with Pull #18, the rest with Pull #21. */
    public enum MountainLayout { SCATTERED, ONE_CENTER, CLUSTER_CENTER, CLUSTER_SIDE, RING, RANGE_CENTER, RANGE_SIDE, TWO_SIDES,
        NORTH_SIDE, EAST_SIDE, SOUTH_SIDE, WEST_SIDE, HALF_RING, BIG_AND_SMALL, TALL_TO_LOW }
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
    /** Pull #19 ranges. */
    public static final int MAX_RIVERS = 5, MAX_LAKES = 6, MAX_PONDS = 30;
    /** The second biome never takes less, or more than all but this share. */
    public static final double MIN_BLEND = 0.05;
    public static final int MIN_RIVER_WIDTH = 3, MAX_RIVER_WIDTH = 40;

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
                clampOr(spawnSize, MIN_SPAWN_SIZE, MAX_SPAWN_SIZE, 30),
                waterKind == null ? WaterKind.BIOME : waterKind,
                clampOr(riverCount, 0, MAX_RIVERS, hydrology == HydrologyMode.CENTRAL_CROSSING_RIVER
                        || hydrology == HydrologyMode.SIDE_CROSSING_RIVER ? 1 : 0),
                riverShape == null ? RiverShape.GENTLE : riverShape,
                clampOr(riverWidth, MIN_RIVER_WIDTH, MAX_RIVER_WIDTH, 11),
                c01Or(riverPlace, hydrology == HydrologyMode.SIDE_CROSSING_RIVER ? 0.5 : hydrology == HydrologyMode.CENTRAL_CROSSING_RIVER ? 0.0 : 0.3),
                c01Or(riverMouth, 0.2),
                clampOr(lakeCount, 0, MAX_LAKES, hydrology == HydrologyMode.CENTRAL_LAGOON_LAKE ? 1 : 0),
                c01Or(lakeSize, 0.6),
                lakeShape == null ? LakeShape.NATURAL : lakeShape,
                lakePlace == null ? LakePlace.MIDDLE : lakePlace,
                clampOr(pondCount, 0, MAX_PONDS, hydrology == HydrologyMode.SMALL_PONDS ? 8 : 0),
                c01Or(pondSize, 0.4),
                c01Or(seaAmount, hydrology == HydrologyMode.HALF_OCEAN_EDGE ? 0.5 : 0.0),
                c01Or(seaReach, 0.5),
                seaStyle == null ? SeaStyle.ONE_SIDE : seaStyle,
                Math.clamp(c01Or(blendAmount, 0.4), MIN_BLEND, 1 - MIN_BLEND),
                ruins2 == null ? Ruins.NONE : ruins2,
                c01Or(ruinAmount, 0.4),
                c01Or(ruinDecay, 0.5),
                riverSpots == null ? RiverSpots.ANY : riverSpots,
                pondPlace == null ? PondPlace.ALL_OVER : pondPlace);
    }

    // ------------------------------------------------------------------ Pull #21: places that need something else
    /** True if there is a mountain to stand beside. */
    public boolean hasMountains() { return mountainHeight > 0.01; }

    /** Lakes in craters need mountains with a crater on top. */
    public boolean hasCraters() { return hasMountains() && mountainShape == MountainShape.CRATER; }

    /** True if a river runs through the land (a ring river and an island of islets count too). */
    public boolean hasRivers() { return riverCount != null && riverCount > 0; }

    /** True if this lake place can do what it says with the other settings. */
    public boolean works(@Nonnull LakePlace p) {
        return switch (p) {
            case CRATERS -> hasCraters();
            case MOUNTAIN_FOOT -> hasMountains();
            case ALONG_RIVERS -> hasRivers();
            default -> true;
        };
    }

    public boolean works(@Nonnull RiverSpots p) {
        return switch (p) {
            case CROSSING -> riverCount != null && riverCount > 1;
            case FROM_MOUNTAINS -> hasMountains();
            default -> true;
        };
    }

    public boolean works(@Nonnull PondPlace p) {
        return switch (p) {
            case AROUND_SPAWN -> spawnPlace != SpawnPlace.WATERSIDE;   // there the water comes first
            case NEAR_WATER -> hasRivers() || lakeCount != null && lakeCount > 0;
            case MOUNTAIN_FOOT -> hasMountains();
            default -> true;
        };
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
            case SCATTERED, NORTH_SIDE, EAST_SIDE, SOUTH_SIDE, WEST_SIDE -> n;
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
                null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null).normalized();
    }

    /**
     * Pull #21: what the island creator opens with, the same every time. A green round island with two low mountains, one
     * lake, a few caverns and nothing in the way of building. Not {@link #defaults}: that one is what islands from before
     * the creator look like, so it may never change.
     */
    @Nonnull
    public static IslandSettings creatorDefaults(int minWidth, int maxWidth) {
        Builder b = defaults(Math.clamp(300, Math.min(minWidth, maxWidth), Math.max(minWidth, maxWidth)), CuratedBiome.EMERALD_FOREST,
                Math.clamp(108, ELEVATION_MIN, ELEVATION_MAX)).toBuilder();
        b.spawnClearing = SpawnClearing.NATURAL; b.spawnPlace = SpawnPlace.MIDDLE; b.spawnSize = 30;
        b.shape = IslandShapePreset.ROUND; b.edgeJaggedness = 0.4; b.undersideSpireDepth = 0.6; b.satelliteCount = 4;
        b.mountainHeight = 0.35; b.mountainCount = 2; b.mountainLayout = MountainLayout.SCATTERED; b.mountainSize = 0.5;
        b.mountainShape = MountainShape.NATURAL; b.mountainRuggedness = 0.5;
        b.roughness = 0.35; b.terracing = 0; b.ravineCount = 0; b.ravineStyle = RavineStyle.WINDING; b.ravineWidth = 12;
        b.ravineDepth = 0.7; b.archways = Archways.NONE; b.caves = Caves.SPARSE_CAVERNS; b.caveEntrances = 2; b.undersideHoles = false;
        b.secondaryBiome = null; b.blendPattern = BlendPattern.PATCHY_POCKETS; b.blendAmount = 0.4;
        b.treeDensity = 0.4; b.floraDensity = 0.5; b.flowerDensity = 0.35;
        b.hangingFlora = HangingFlora.SPARSE_VINES; b.hangingAmount = 0.3; b.hangingLength = 6; b.hangingPlacement = HangingPlacement.RIM;
        b.waterKind = WaterKind.BIOME; b.riverCount = 0; b.riverShape = RiverShape.RANDOM; b.riverSpots = RiverSpots.ANY;
        b.riverWidth = 11; b.riverPlace = 0.3; b.riverMouth = 0.2;
        b.lakeCount = 1; b.lakeSize = 0.4; b.lakeShape = LakeShape.RANDOM; b.lakePlace = LakePlace.SCATTERED;
        b.pondCount = 0; b.pondSize = 0.4; b.pondPlace = PondPlace.ALL_OVER;
        b.seaAmount = 0.0; b.seaReach = 0.5; b.seaStyle = SeaStyle.ONE_SIDE;
        b.boulderDensity = 0.15; b.boulderSize = 0.3; b.boulderStyle = BoulderStyle.ROUNDED; b.boulderPlacement = BoulderPlacement.SCATTERED;
        b.ruins = Ruins.NONE; b.ruins2 = Ruins.NONE; b.ruinAmount = 0.4; b.ruinDecay = 0.5;
        return b.build().normalized();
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
        BOULDER_DENSITY, RUINS, SPAWN_CLEARING, MOUNTAIN_HEIGHT,
        // Pull #18
        MOUNTAIN_COUNT, MOUNTAIN_LAYOUT, MOUNTAIN_SIZE, MOUNTAIN_SHAPE, MOUNTAIN_RUGGEDNESS,
        RAVINE_COUNT, RAVINE_STYLE, RAVINE_WIDTH, RAVINE_DEPTH, CAVE_ENTRANCES,
        BOULDER_SIZE, BOULDER_STYLE, BOULDER_PLACEMENT, FLOWER_DENSITY,
        HANGING_AMOUNT, HANGING_LENGTH, HANGING_PLACEMENT, SPAWN_PLACE, SPAWN_SIZE,
        // Pull #19 (these replaced the one "Water / lava" list)
        WATER_KIND, RIVER_COUNT, RIVER_SHAPE, RIVER_WIDTH, RIVER_PLACE, RIVER_MOUTH, LAKE_COUNT, LAKE_SIZE, LAKE_SHAPE, LAKE_PLACE,
        POND_COUNT, POND_SIZE, SEA_AMOUNT, SEA_REACH, SEA_STYLE, BLEND_AMOUNT, RUINS_2, RUIN_AMOUNT, RUIN_DECAY,
        // Pull #21
        RIVER_SPOTS, POND_PLACE
    }

    /**
     * Every control re-rolled, each to a value different from this one's ("Randomize island" button).
     * Fields are rolled in order, so the secondary biome is compared after the new primary is chosen.
     */
    @Nonnull
    public IslandSettings rerollAll(@Nonnull Random r, int minWidth, int maxWidth) {
        return reroll(java.util.List.of(Field.values()), r, minWidth, maxWidth);
    }

    /**
     * Pull #22: only these controls re-rolled (one section of the creator), each to a value different from this one's.
     * Every other control keeps its value. The canyon shape is the only one that touches another section (it brings its
     * ravines along), so without the ravines in the list they are put back, and the canyon isn't picked with none.
     */
    @Nonnull
    public IslandSettings reroll(@Nonnull java.util.List<Field> fields, @Nonnull Random r, int minWidth, int maxWidth) {
        boolean keepRavines = !fields.contains(Field.RAVINE_COUNT);
        IslandSettings s = this;
        for (Field f : fields) {
            IslandSettings next = s.randomize(f, r, minWidth, maxWidth);
            if (f == Field.SHAPE && keepRavines) {
                for (int i = 0; i < 64 && next.shape == IslandShapePreset.SHATTERED_CANYON && ravineCount == 0; i++) {
                    next = s.randomize(f, r, minWidth, maxWidth);
                }
                Builder b = next.toBuilder();
                b.ravineCount = ravineCount;
                b.ravineStyle = ravineStyle;
                next = b.build().normalized();
            }
            s = next;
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
            case WATER_KIND -> o.waterKind != waterKind;
            case RIVER_COUNT -> !o.riverCount.equals(riverCount);
            case RIVER_SHAPE -> o.riverShape != riverShape;
            case RIVER_WIDTH -> Math.abs(o.riverWidth - riverWidth) >= 3;
            case RIVER_PLACE -> far(o.riverPlace, riverPlace, 1.0);
            case RIVER_MOUTH -> far(o.riverMouth, riverMouth, 1.0);
            case LAKE_COUNT -> !o.lakeCount.equals(lakeCount);
            case LAKE_SIZE -> far(o.lakeSize, lakeSize, 1.0);
            case LAKE_SHAPE -> o.lakeShape != lakeShape;
            case LAKE_PLACE -> o.lakePlace != lakePlace;
            case POND_COUNT -> !o.pondCount.equals(pondCount);
            case POND_SIZE -> far(o.pondSize, pondSize, 1.0);
            case SEA_AMOUNT -> far(o.seaAmount, seaAmount, 0.6);
            case SEA_REACH -> far(o.seaReach, seaReach, 1.0);
            case SEA_STYLE -> o.seaStyle != seaStyle;
            case BLEND_AMOUNT -> far(o.blendAmount, blendAmount, 0.5);
            case RUINS_2 -> o.ruins2 != ruins2;
            case RUIN_AMOUNT -> far(o.ruinAmount, ruinAmount, 1.0);
            case RUIN_DECAY -> far(o.ruinDecay, ruinDecay, 1.0);
            case RIVER_SPOTS -> o.riverSpots != riverSpots;
            case POND_PLACE -> o.pondPlace != pondPlace;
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
            // Mostly the biome's own water: tar or slime everywhere is something a player picks on purpose.
            case WATER_KIND -> b.waterKind = r.nextInt(3) > 0 ? WaterKind.BIOME : WaterKind.values()[r.nextInt(WaterKind.LAVA_WATER_PONDS.ordinal() + 1)];
            case RIVER_COUNT -> b.riverCount = r.nextInt(5) < 2 ? 0 : 1 + r.nextInt(3);
            case RIVER_SHAPE -> b.riverShape = pick(r, RiverShape.values());
            case RIVER_WIDTH -> b.riverWidth = 5 + r.nextInt(16);
            case RIVER_PLACE -> b.riverPlace = round2(r.nextDouble());
            case RIVER_MOUTH -> b.riverMouth = round2(r.nextDouble());
            case LAKE_COUNT -> b.lakeCount = r.nextBoolean() ? 0 : 1 + r.nextInt(3);
            case LAKE_SIZE -> b.lakeSize = round2(r.nextDouble());
            case LAKE_SHAPE -> b.lakeShape = pick(r, LakeShape.values());
            // Pull #21: random only picks places that work with the rest of the island
            case LAKE_PLACE -> {
                do { b.lakePlace = pick(r, LakePlace.values()); } while (!works(b.lakePlace));
            }
            case POND_COUNT -> b.pondCount = r.nextInt(3) == 0 ? 0 : 1 + r.nextInt(8);
            case POND_SIZE -> b.pondSize = round2(r.nextDouble());
            case SEA_AMOUNT -> b.seaAmount = r.nextInt(3) > 0 ? 0 : round2(0.1 + 0.5 * r.nextDouble());
            case SEA_REACH -> b.seaReach = round2(r.nextDouble());
            case SEA_STYLE -> b.seaStyle = pick(r, SeaStyle.values());
            case BLEND_AMOUNT -> b.blendAmount = round2(0.2 + 0.5 * r.nextDouble());
            case RUINS_2 -> b.ruins2 = r.nextBoolean() ? Ruins.NONE : pick(r, Ruins.values());
            case RUIN_AMOUNT -> b.ruinAmount = round2(r.nextDouble());
            case RUIN_DECAY -> b.ruinDecay = round2(r.nextDouble());
            case RIVER_SPOTS -> {
                do { b.riverSpots = pick(r, RiverSpots.values()); } while (!works(b.riverSpots));
            }
            case POND_PLACE -> {
                do { b.pondPlace = pick(r, PondPlace.values()); } while (!works(b.pondPlace));
            }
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
        b.waterKind = waterKind; b.riverCount = riverCount; b.riverShape = riverShape; b.riverWidth = riverWidth;
        b.riverPlace = riverPlace; b.riverMouth = riverMouth; b.lakeCount = lakeCount; b.lakeSize = lakeSize;
        b.lakeShape = lakeShape; b.lakePlace = lakePlace; b.pondCount = pondCount; b.pondSize = pondSize;
        b.seaAmount = seaAmount; b.seaReach = seaReach; b.seaStyle = seaStyle; b.blendAmount = blendAmount;
        b.ruins2 = ruins2; b.ruinAmount = ruinAmount; b.ruinDecay = ruinDecay;
        b.riverSpots = riverSpots; b.pondPlace = pondPlace;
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
        // Pull #19: the same
        public Integer riverCount, riverWidth, lakeCount, pondCount;
        public Double riverPlace, riverMouth, lakeSize, pondSize, seaAmount, seaReach, blendAmount, ruinAmount, ruinDecay;
        public WaterKind waterKind;
        public RiverShape riverShape;
        public LakeShape lakeShape;
        public LakePlace lakePlace;
        public SeaStyle seaStyle;
        public Ruins ruins2;
        // Pull #21: the same
        public RiverSpots riverSpots;
        public PondPlace pondPlace;

        @Nonnull
        public IslandSettings build() {
            return new IslandSettings(width, shape, edgeJaggedness, topElevationY, undersideSpireDepth, satelliteCount,
                    roughness, terracing, archways, caves, primaryBiome, secondaryBiome, blendPattern, treeDensity,
                    floraDensity, hangingFlora, hydrology, boulderDensity, ruins, spawnClearing, mountainHeight, undersideHoles, terrainMillis,
                    mountainCount, mountainSize, mountainShape, mountainRuggedness, mountainLayout, ravineCount,
                    ravineWidth, ravineDepth, ravineStyle, boulderSize, boulderStyle, boulderPlacement, caveEntrances,
                    flowerDensity, hangingAmount, hangingLength, hangingPlacement, spawnPlace, spawnSize,
                    waterKind, riverCount, riverShape, riverWidth, riverPlace, riverMouth, lakeCount, lakeSize, lakeShape,
                    lakePlace, pondCount, pondSize, seaAmount, seaReach, seaStyle, blendAmount, ruins2, ruinAmount, ruinDecay,
                    riverSpots, pondPlace);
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
