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
        long terrainMillis
) {
    public enum Archways { NONE, OCCASIONAL, MANY }
    public enum Caves { NONE, SPARSE_CAVERNS, SWISS_CHEESE_HOLLOW }
    public enum BlendPattern { MOUNTAIN_PEAKS, OUTER_RING, PATCHY_POCKETS, SPLIT_HALF }
    public enum HangingFlora { NONE, SPARSE_VINES, LUSH_ROOTS_AND_SPORES }
    public enum Ruins { NONE, WEATHERED_PILLARS, OVERGROWN_RUINS }
    public enum SpawnClearing { NATURAL, FLAT_30_BLOCK_PLAZA }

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

    /** Clamps every value into its legal range and fills nulls with defaults. */
    @Nonnull
    public IslandSettings normalized() {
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
                Math.max(0, terrainMillis));
    }

    /** What islands made before the creator existed look like (round, medium everything). */
    @Nonnull
    public static IslandSettings defaults(int width, @Nonnull CuratedBiome biome, int topY) {
        return new IslandSettings(width, IslandShapePreset.ROUND, 0.5, topY, 0.5, 0,
                0.5, 0.0, Archways.NONE, Caves.NONE, biome, null, BlendPattern.PATCHY_POCKETS,
                0.5, 0.5, HangingFlora.NONE, HydrologyMode.NONE, 0.2, Ruins.NONE, SpawnClearing.NATURAL, 0.0, false, 0L);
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
        HYDROLOGY, BOULDER_DENSITY, RUINS, SPAWN_CLEARING, MOUNTAIN_HEIGHT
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
                b.shape = sp;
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

        @Nonnull
        public IslandSettings build() {
            return new IslandSettings(width, shape, edgeJaggedness, topElevationY, undersideSpireDepth, satelliteCount,
                    roughness, terracing, archways, caves, primaryBiome, secondaryBiome, blendPattern, treeDensity,
                    floraDensity, hangingFlora, hydrology, boulderDensity, ruins, spawnClearing, mountainHeight, undersideHoles, terrainMillis);
        }
    }

    private static <E> E pick(Random r, E[] values) {
        return values[r.nextInt(values.length)];
    }

    private static double c01(double v) {
        return Double.isNaN(v) ? 0.5 : Math.clamp(v, 0.0, 1.0);
    }

    private static double c01z(double v) {
        return Double.isNaN(v) ? 0.0 : Math.clamp(v, 0.0, 1.0);
    }

    private static double round2(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
