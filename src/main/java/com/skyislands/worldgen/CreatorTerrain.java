package com.skyislands.worldgen;

import com.skyislands.grid.CuratedBiome;
import com.skyislands.grid.HydrologyMode;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandSettings;
import com.skyislands.grid.IslandShapePreset;
import com.skyislands.grid.SkyGrid;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Terrain for islands made with the island creator (plot.settings() != null). A pure, deterministic
 * function of the plot seed and coordinates, like the classic shaper; everything that needs a global
 * view (water bodies, waterfall basins, satellites, arches, ruins, the spawn plaza) is planned once in
 * the constructor and is read-only afterwards, so concurrent calls are safe.
 *
 * Layers per column: outline (shape preset + jaggedness) -> hills (roughness, terracing) -> water
 * (ponds, rivers, lagoon, half ocean, all with banks so fluid never leaks except at planned exits) ->
 * ravines (shattered canyon) -> spawn plaza -> underside (spire depth) -> precomputed extras.
 */
final class CreatorTerrain {

    /** Creator islands may hang much lower than classic ones (Sam: deeper undersides). */
    static final int FLOOR_Y = 8;
    static final int SOFT_CAP_Y = 225;
    static final int HARD_CAP_Y = 262;
    static final int ARCH_CAP_Y = 152;
    /** Waterfalls drop this far (at most) before a 1x1 invisible cup under each fall column stops them. */
    static final int MAX_FALL = 110;
    static final int TREE_CELL = 9;
    static final int MAX_TREE_HEIGHT = 12;
    static final int MAX_LEAF_RADIUS = 3;
    static final int NO_CAVES_NEAR_SPAWN = 24;

    // ------------------------------------------------------------------ settings & globals
    private final IslandSettings s;
    private final long seed;
    double mountainAmp, mountainScale;
    /** Big mountains: x, z, radius, height (0..1 of mountainAmp). Island-local coordinates. */
    private double[][] peaks = new double[0][];
    /** Hanging sub-cones under the island: x, z, radius, extra depth. */
    private double[][] drips = new double[0][];
    /**
     * Islands created from this moment on get the "big hanging mass" underside (one dominant
     * inverted-mountain cone plus at most 1-3 big lobes). Older islands keep the old formula: their
     * chunks are generated lazily, so changing it would leave seams between old and new chunks.
     * Set this to (just before) the time the server first runs the new code.
     */
    static final long UNDERSIDE_V2_CUTOFF_MILLIS = 1797640034588L;
    /** Islands from here on: the 'Underside spire depth' slider scales the depth (100% = down to the floor). */
    static final long UNDERSIDE_V3_CUTOFF_MILLIS = 1797642313604L;   // epoch ms: when the new underside went live; older islands keep the old shape
    private final boolean undersideV2;
    private final boolean undersideV3;
    /** Islands from here on: rock on steep slopes and thin soil at the rim, gravel and grass patches,
     *  forests with clearings, shorter roots near the rim and rock drips further under. */
    static final long LOOKS_V4_CUTOFF_MILLIS = 1797659800000L;   // 2026-12-19 05:56 UTC, when V4 went live
    private final boolean v4;
    /** Islands from here on: meadows (tall grass + single-colour wildflower clusters) and, when the
     *  island has no water setting, 1-3 small ponds well inside the outline. */
    static final long LOOKS_V5_CUTOFF_MILLIS = 1797686774763L;   // 2026-12-19 13:21 UTC
    private final boolean v5;
    /**
     * Islands from here on: V6 caves. Long winding tunnels (crossing of two noise surfaces) plus a few
     * big caverns, occasional cave mouths on the surface, and - with 'Underside holes' on - tunnels
     * that break out through the underside (Swiss cheese adds round pores up into the rock). Older
     * islands keep the old closed bubbles: their chunks are generated lazily (no seams).
     */
    static final long CAVES_V6_CUTOFF_MILLIS = 1797789800000L;   // 2026-12-20 17:58 UTC
    private final boolean cavesV6;
    /**
     * Islands from here on: V7 shores. Ground beside lakes, ponds, the lagoon, rivers, the half ocean
     * and around the spawn plaza rises in a slope from the water's edge instead of standing as a sheer
     * cut wall (Sam, batch 6). The start time is written to config.json the first time the server runs
     * this code (SkyGrid.TERRAIN_V7_SINCE_MILLIS), so islands made before keep their old shape (their
     * chunks are generated lazily, so a change would leave seams).
     */
    private final boolean shoresV7;
    /**
     * Islands from here on: Pull #17 shapes. The cluster is many small islands close together, the underside is a
     * wide cone, "On the peaks" follows the island's own highest ground, the outer ring is wider, and up to 50
     * mini-islands fit. The start time is config.json "terrainV17SinceMillis" (SkyGrid.TERRAIN_V17_SINCE_MILLIS);
     * older islands keep their shape (chunks are generated lazily, so a change would leave seams).
     */
    private final boolean v17;
    /** Pull #21: water that differs, and the cave, ruin and hanging plant fixes. */
    final boolean v21;
    /** Pull #27: Clockwork structures and veins in the cliffs. */
    final boolean v27;
    /** Pull #27: the blocks of the veins; 0 = none on this island. */
    private final int veinRock, veinCrystal;
    /** Pull #18: the new land options. Null on islands made before (config.json "terrainV18SinceMillis"). */
    @Nullable private final LandV18 land;
    /** Pull #19: the new water, structures and biome mixes. Null on islands made before (config.json "terrainV19SinceMillis"). */
    @Nullable private final WaterV19 water;
    @Nullable private final MixV19 mix;
    /** Pull #19: the fluid of the ponds if it's another one than the rest of the water, and the ice on frozen water. */
    private final int altFluid;
    private final boolean altLava;
    private final int iceId;
    /** V17, "On the peaks": the second biome starts at this ground height (found once from the finished heights). */
    private double peakLine = Double.MAX_VALUE;
    /** V7: how far from the water's edge (blocks) the shore slope limits the ground. */
    private static final double SHORE_REACH = 64.0;
    private final boolean holes;
    private final Noise tunA, tunB, cavernN, mouthN;
    /** V9 caves: second tunnel network (Swiss cheese), meander warp and tunnel width. */
    private final Noise tunC, tunD, caveWarpN, widthN;
    private final boolean cavesV9;
    /** Batch 11: small water pools on cave floors (lava in volcanic islands). No ores, ever. */
    private final boolean cavePools;
    final Noise forestN;
    /** V2 secondary lobes: x, z, radius, depth fraction of the main depth. */
    private double[][] lobes = new double[0][];
    private double v2SpikeCell, v2SpikeRad, v2SpikeChance;
    Noise lobeN, fluteN, strataN;
    private int snowId = -1;
    Noise mountainN;
    private final int ox, oz;
    private final int cx;
    private final int cz;
    final int extent;          // half size of the bounds square (everything lives inside)
    final double mainR;        // radius of the main island outline
    final int baseTop;
    private final double jag;
    private final double spire;
    final IslandShapePreset shape;
    private final BlockPalette primary;
    @Nullable private final BlockPalette secondary;
    private final int fluid;
    private final boolean lava;

    // ------------------------------------------------------------------ noise
    private final Noise edgeN;
    private final Noise edgeN2;
    private final Noise hillN;
    private final Noise ridgeN;
    final Noise depthN;
    final Noise blendN;
    final Noise patchN;
    final Noise canyonN;
    final Noise warpN;
    private final Noise caveN;
    final Noise hollowN;
    final Noise floraN;
    final Noise shoreN;

    // ------------------------------------------------------------------ outline
    private final double edgeAmp;
    private final double ring;
    private final double raggedAmp;
    private final double raggedScale;
    private double biteX, biteZ, biteR;
    Blob[] blobs = new Blob[0];
    double bodyX, bodyZ;

    // ------------------------------------------------------------------ heights
    private final double hillAmp;
    private final double hillScale;
    private final int hillOctaves;
    private final double ridgeAmp;
    private final double terrStep;
    private final double terr;
    private final double spireCell, spireRad, spireLen, spireChance;
    private final double canyonScale;
    private final double ravineW;
    private boolean ravinesActive;
    private double splitX = 1, splitZ = 0;

    // ------------------------------------------------------------------ water
    private Pond[] ponds = new Pond[0];
    @Nullable private River river;
    @Nullable private Ocean ocean;
    private Basin[] basins = new Basin[0];

    // ------------------------------------------------------------------ spawn
    int spawnX, spawnZ, spawnTop;
    double plazaR;
    int plazaY;
    boolean plazaActive;
    double clearR;

    // ------------------------------------------------------------------ features
    private Sat[] sats = new Sat[0];
    final List<double[]> ruinSites = new ArrayList<>();     // {x, z, r}
    Map<Long, Extra> extras = new HashMap<>();
    private final ConcurrentHashMap<Long, Feat> featCache = new ConcurrentHashMap<>();
    final double treeDensity;
    private int archCount;
    private final double boulderChance;

    // ================================================================== small types
    record Blob(double x, double z, double r, double off, double topOff) {}

    private record Pond(double x, double z, double r, int level, int depth, boolean noisy) {}

    private static final class River {
        double ox, oz, ux, uz, vx, vz, off, amp, k, phase, halfW, slopeW, sNeg, sPos;
        int level, depth;
    }

    private static final class Ocean {
        double ux, uz, vx, vz, off;
        int level;
        double notchHW;
        double[][] notches = new double[0][];   // {x, z}
    }

    private record Basin(double x, double z, double r, int floor) {}

    private record Sat(double x, double z, double r, int top, double off) {}

    record Tree(int x, int z, int baseY, int height, int leafRadius, BlockPalette pal) {}

    record Boulder(double x, double z, int y, double r, int id, int mossId) {}

    private record Feat(@Nullable Tree tree, @Nullable Boulder boulder) {
        static final Feat NONE = new Feat(null, null);
    }

    /** Solid spans, single blocks and fluid that were planned in the constructor for one column. */
    static final class Extra {
        int forceBottom = Integer.MAX_VALUE;
        boolean noCaves;
        boolean noDecor;
        int[] spans = new int[0];     // lo, hi, topId, subId, bodyId
        int[] points = new int[0];    // y, id
        int fluidLo = 1, fluidHi = 0;

        void span(int lo, int hi, int top, int sub, int body) {
            if (hi < lo) return;
            int n = spans.length;
            spans = java.util.Arrays.copyOf(spans, n + 5);
            spans[n] = lo; spans[n + 1] = hi; spans[n + 2] = top; spans[n + 3] = sub; spans[n + 4] = body;
        }

        void point(int y, int id) {
            if (id <= 0) return;
            for (int i = 0; i < points.length; i += 2) if (points[i] == y) return;
            int n = points.length;
            points = java.util.Arrays.copyOf(points, n + 2);
            points[n] = y; points[n + 1] = id;
        }
    }

    /** Per-call scratch result of the main terrain evaluation. */
    static final class Ground {
        boolean land;
        double t;
        double toEdge;
        double depthScale = 1;
        double blobOff;
        double hillOff;
        double lift;
        int natural;
        int top;
        int bottom;
        int fluidLo = 1, fluidHi = 0;
        boolean wet;
        boolean plaza;
        boolean ravine;
        boolean sand;
        /** Pull #19: this water is the ponds' own fluid. */
        boolean altFluid;
        /** V7: lowered into a shore slope (keeps grass, flowers and trees like natural ground). */
        boolean shore;
        int surfaceOverride;
        int caveCeil = Integer.MAX_VALUE;
        int wetFloor = Integer.MAX_VALUE;   // wet columns must be solid at least down to here
        BlockPalette pal;

        void fluid(int lo, int hi) {
            if (hi < lo) return;
            if (fluidHi < fluidLo) { fluidLo = lo; fluidHi = hi; }
            else { fluidLo = Math.min(fluidLo, lo); fluidHi = Math.max(fluidHi, hi); }
        }
    }

    /** Column info handed to the world generator (wrapped in IslandShaper.Column). */
    static final class Col {
        boolean terrain;
        int top, bottom, deepFrom;
        int dirtDepth = 3;
        int strataOff;
        boolean rocky;
        int surfaceId;
        BlockPalette pal;
        boolean caves;
        int caveLo, caveHi;
        /** V6: tunnels may climb up to here (exclusive); top + 1 where a cave mouth may open. */
        int tunnelHi;
        /** V6: the surface block itself is a cave mouth. */
        boolean entrance;
        /** V6 Swiss cheese + holes: a round pore is open from the bottom up to here. */
        int poreHi = Integer.MIN_VALUE;
        /** V6: the lowest block is open (no hanging plants under it). */
        boolean openBelow;
        int fluidLo = 1, fluidHi = 0;
        /** Pull #19: which fluid lies on top of this column (0 = the island's own), and the height of its ice (0 = none). */
        int fluidId, iceY;
        Extra extra;
        List<Tree> trees = List.of();
        List<Boulder> boulders = List.of();
        /** Pull #18: boulders, and what the cave entrances cut out of this column ({lo, hi} pairs, or null). */
        List<LandV18.Rock> rocks = List.of();
        int[] cuts;
        /** Pull #27: near the edge, so its rock may hold a vein. */
        boolean veins;
        int floraId;
        int hangLo = 1, hangHi = 0, hangId, hangTip;
        int minY, maxY;
        /** Batch 11: this column may hold a cave pool; cavePoolOnly = it had no other fluid before. */
        boolean cavePool, cavePoolOnly;
        /** Cave air per block from maskLo up (built on first use, so every cave test is done once per block). */
        volatile boolean[] caveMask;
        volatile int maskLo;
    }

    // ================================================================== construction
    CreatorTerrain(@Nonnull IslandPlot plot, @Nonnull IslandSettings settings) {
        this.s = settings;
        this.seed = plot.seed();
        // Everything inside works in island-local coordinates (centre = 0,0), so the same seed and
        // settings give the exact same island anywhere in the sky (island codes).
        this.ox = plot.centerWorldX();
        this.oz = plot.centerWorldZ();
        this.cx = 0;
        this.cz = 0;
        int width = Math.clamp(plot.islandWidth(), SkyGrid.MIN_ISLAND_WIDTH, SkyGrid.MAX_ISLAND_WIDTH);
        // IslandRegistry.plotsTouching only offers chunks within width/2 + 16 of the centre.
        this.extent = width / 2 + 15;
        this.mainR = Math.max(10.0, width / 2.0 - 1.0);
        this.baseTop = Math.clamp(settings.topElevationY(), IslandSettings.ELEVATION_HARD_MIN, IslandSettings.ELEVATION_HARD_MAX);
        this.jag = settings.edgeJaggedness();
        this.spire = settings.undersideSpireDepth();
        this.shape = settings.shape();
        this.primary = BlockPalette.forBiome(settings.primaryBiome());
        this.secondary = settings.secondaryBiome() == null ? null : BlockPalette.forBiome(settings.secondaryBiome());
        long era = plot.terrainMillis();   // a copy made from a code builds with the original's terrain version
        boolean v19 = era >= SkyGrid.TERRAIN_V19_SINCE_MILLIS && era >= SkyGrid.TERRAIN_V18_SINCE_MILLIS && era >= SkyGrid.TERRAIN_V17_SINCE_MILLIS;
        v21 = v19 && era >= SkyGrid.TERRAIN_V21_SINCE_MILLIS;
        v27 = v21 && era >= SkyGrid.TERRAIN_V27_SINCE_MILLIS;
        veinRock = v27 ? BlockPalette.id("Rock_Sandstone_Red") : 0;
        veinCrystal = !v27 ? 0 : (seed & 1) == 0 ? BlockPalette.id("Rock_Crystal_Purple_Block") : BlockPalette.id("Rock_Crystal_Cyan_Block");
        IslandSettings.WaterKind wk = v19 ? settings.waterKind() : IslandSettings.WaterKind.BIOME;
        this.lava = switch (wk) {
            case BIOME -> settings.primaryBiome() == CuratedBiome.VOLCANIC_DEVASTATED;
            case LAVA, LAVA_WATER_PONDS -> true;
            default -> false;
        };
        v17 = era >= SkyGrid.TERRAIN_V17_SINCE_MILLIS;
        land = v17 && era >= SkyGrid.TERRAIN_V18_SINCE_MILLIS ? new LandV18(this, settings, seed) : null;
        this.fluid = lava ? BlockPalette.fluidId("Lava_Source", "Lava", "Fluid_Lava")
                : wk == IslandSettings.WaterKind.TAR ? BlockPalette.fluidId("Tar_Source", "Tar", "Water_Source", "Water")
                : wk == IslandSettings.WaterKind.SLIME ? BlockPalette.fluidId("Slime_Source", "Slime", "Water_Source", "Water")
                : BlockPalette.fluidId("Water_Source", "Water", "Fluid_Water");
        this.altLava = wk == IslandSettings.WaterKind.WATER_LAVA_PONDS;
        this.altFluid = altLava ? BlockPalette.fluidId("Lava_Source", "Lava", "Fluid_Lava")
                : wk == IslandSettings.WaterKind.LAVA_WATER_PONDS ? BlockPalette.fluidId("Water_Source", "Water", "Fluid_Water") : 0;
        this.iceId = wk == IslandSettings.WaterKind.FROZEN ? BlockPalette.id("Rock_Ice", "Ice") : 0;
        this.treeDensity = settings.treeDensity();
        this.boulderChance = land != null ? 0 : settings.boulderDensity() * 0.30;   // Pull #18 has its own boulders

        edgeN = new Noise(seed ^ 0x51ED);
        edgeN2 = new Noise(seed ^ 0x51EE);
        hillN = new Noise(seed ^ 0x4111);
        ridgeN = new Noise(seed ^ 0x41D6);
        depthN = new Noise(seed ^ 0xDEE9);
        blendN = new Noise(seed ^ 0xB1E0);
        patchN = new Noise(seed ^ 0xBA7C);
        canyonN = new Noise(seed ^ 0xCA77);
        warpN = new Noise(seed ^ 0x3A49);
        caveN = new Noise(seed ^ 0xCA7E);
        hollowN = new Noise(seed ^ 0x4011);
        floraN = new Noise(seed ^ 0xF10A);
        shoreN = new Noise(seed ^ 0x5407);

        // Outline.
        edgeAmp = 0.08 + 0.30 * jag;
        ring = Math.max(3.0, mainR / 35.0) * (0.7 + 0.8 * jag);
        raggedAmp = jag * jag * Math.clamp(2 + mainR * 0.025, 2.0, 14.0);
        raggedScale = 7 + 10 * (1 - jag);

        // Hills. Plains: gentle rolling ground, no ridges, half-height mountains.
        boolean plains = settings.primaryBiome() == CuratedBiome.PLAINS;
        double rough = settings.roughness();
        double base = Math.clamp(mainR / 7.0, 12.0, 36.0);
        hillAmp = base * (0.75 + 0.95 * rough) * (plains ? 0.3 : 1.0);
        hillScale = Math.clamp(mainR / 3.0, 24.0, 110.0) * (plains ? 1.4 : 1.0);
        hillOctaves = plains ? 2 : 3 + (int) Math.round(rough * 2);
        ridgeAmp = plains ? 0 : base * 1.4 * Math.max(0, (rough - 0.35) / 0.65);
        terr = settings.terracing();
        terrStep = Math.max(3, Math.round(hillAmp / 5.0));
        double mh = settings.mountainHeight();
        mountainAmp = mh <= 0.01 ? 0 : mh * Math.clamp(mainR * 0.9, 50.0, 170.0) * (plains ? 0.5 : 1.0);
        mountainScale = Math.clamp(mainR * 0.45, 35.0, 260.0);
        mountainN = new Noise(seed ^ 0x3047A1L);
        lobeN = new Noise(seed ^ 0x10BEL);
        fluteN = new Noise(seed ^ 0xF1C7EL);
        strataN = new Noise(seed ^ 0x57A7AL);

        // Underside spires.
        double scale = Math.clamp(mainR / 120.0, 0.7, 2.5);
        spireCell = Math.round((8 + 6 * (1 - spire)) * scale);
        spireRad = (2.5 + 3 * spire) * scale;
        spireLen = (30 + 70 * spire) * Math.min(1.6, scale);
        spireChance = 0.3 + 0.4 * spire;
        // V2: few, fat spikes; fewer and fatter the wider the island.
        undersideV2 = era >= UNDERSIDE_V2_CUTOFF_MILLIS;
        undersideV3 = era >= UNDERSIDE_V3_CUTOFF_MILLIS;
        v4 = era >= LOOKS_V4_CUTOFF_MILLIS;
        v5 = era >= LOOKS_V5_CUTOFF_MILLIS;
        forestN = new Noise(seed ^ 0xF0E57L);
        cavesV6 = era >= CAVES_V6_CUTOFF_MILLIS;
        shoresV7 = era >= SkyGrid.TERRAIN_V7_SINCE_MILLIS;
        holes = settings.undersideHoles();
        tunA = new Noise(seed ^ 0x70A1L);
        tunB = new Noise(seed ^ 0x70B2L);
        cavernN = new Noise(seed ^ 0xCA5EL);
        mouthN = new Noise(seed ^ 0x307EL);
        tunC = new Noise(seed ^ 0x70C3L);
        tunD = new Noise(seed ^ 0x70D4L);
        caveWarpN = new Noise(seed ^ 0x3A9EL);
        widthN = new Noise(seed ^ 0x3D7EL);
        cavesV9 = cavesV6 && era >= SkyGrid.CAVES_V9_SINCE_MILLIS;
        cavePools = cavesV9 && era >= SkyGrid.CAVE_POOLS_SINCE_MILLIS;
        v2SpikeCell = Math.clamp(mainR * 0.16, 18.0, 90.0);
        v2SpikeRad = v2SpikeCell * (0.28 + 0.12 * spire);
        v2SpikeChance = 0.12 + 0.18 * spire;
        planLobes(new SplittableRandom(seed ^ 0x10BE5L));

        // Ravines.
        canyonScale = Math.clamp(mainR * 0.6, 40.0, 500.0);
        ravineW = Math.clamp(Math.clamp(mainR * 0.035, 3.0, 26.0) * 0.55 / canyonScale, 0.02, 0.09);

        SplittableRandom rnd = new SplittableRandom(seed ^ 0x15A4D5L);
        planOutline(rnd);
        if (land != null) mountainAmp = land.planMountains(mountainAmp);
        else planPeaksAndDrips(new SplittableRandom(seed ^ 0x9EA75L));
        if (!v19 && v17 && secondary != null && s.blendPattern() == IslandSettings.BlendPattern.MOUNTAIN_PEAKS) findPeakLine();
        double splitAngle = rnd.nextDouble() * Math.PI * 2;
        splitX = Math.cos(splitAngle);
        splitZ = Math.sin(splitAngle);

        // Water that needs a global plan, then the spawn spot (away from it), then the rest.
        water = v19 && fluid > 0 ? new WaterV19(this, settings, seed) : null;
        mix = v19 && secondary != null ? new MixV19(this, settings, seed, splitAngle) : null;
        if (water != null) water.planMain();
        else if (!v19) planWater(rnd, settings.hydrology());
        boolean pondsFirst = land != null && land.pondsFirst();
        if (pondsFirst) spawnX = spawnZ = 1 << 20;   // not chosen yet: nothing to keep clear of
        else planSpawn();
        if (water != null) water.planPonds();
        else if (v19) { }   // no fluids on this server
        else if (settings.hydrology() == HydrologyMode.SMALL_PONDS) planPonds(rnd);
        else if (v5 && settings.hydrology() == HydrologyMode.NONE && !lava && fluid > 0)
            planFewPonds(new SplittableRandom(seed ^ 0x50D5L));   // own random: the rest of the plan is unchanged
        if (pondsFirst) planSpawn();
        if (mix != null) mix.ready();   // needs the finished water
        planBasins();
        if (land != null) land.planRavines();
        ravinesActive = land != null ? land.hasRavines() : shape == IslandShapePreset.SHATTERED_CANYON;
        plazaActive = plazaR > 0;
        if (land != null) land.buildSpawn();
        planSatellites(rnd, settings.satelliteCount());
        planArches(rnd, settings.archways());
        if (v19) new StructuresV19(this, settings, seed).plan();
        else planRuins(rnd, settings.ruins());
        if (land != null) land.planEntrances();
        planFallCatches();   // last: needs the finished terrain; adds only invisible blocks far below

        Ground g = eval(spawnX, spawnZ);
        spawnTop = g.land ? g.top : baseTop;
    }

    boolean isReady() { return primary.surface > 0; }

    int minX() { return ox - extent; }
    int maxX() { return ox + extent; }
    int minZ() { return oz - extent; }
    int maxZ() { return oz + extent; }

    int fluidId() { return fluid; }

    int tintOf(Col c) { return c.pal != null ? c.pal.tint : primary.tint; }

    double[] spawnPoint() {
        return new double[]{ox + spawnX + 0.5, spawnTop + 2.0, oz + spawnZ + 0.5};
    }

    // ================================================================== planning
    /**
     * One dominant off-centre mountain (plus a smaller one or two on big islands), and 2-5 hanging
     * "drips" under the island so the underside is an irregular, pointed teardrop and not one cone.
     */
    private void planPeaksAndDrips(SplittableRandom rnd) {
        if (mountainAmp > 0) {
            int n = 1 + (mainR > 220 ? 1 : 0) + (rnd.nextDouble() < 0.5 ? 1 : 0);
            peaks = new double[n][];
            double a0 = rnd.nextDouble() * Math.PI * 2;
            for (int i = 0; i < n; i++) {
                double a = a0 + i * (2.1 + rnd.nextDouble() * 0.8);
                double d = mainR * (i == 0 ? 0.08 + 0.3 * rnd.nextDouble() : 0.3 + 0.25 * rnd.nextDouble());
                double r = mainR * (i == 0 ? 0.5 + 0.2 * rnd.nextDouble() : 0.3 + 0.15 * rnd.nextDouble());
                double h = i == 0 ? 0.85 + 0.15 * rnd.nextDouble() : 0.4 + 0.3 * rnd.nextDouble();
                peaks[i] = new double[]{Math.cos(a) * d, Math.sin(a) * d, r, h};
            }
        }
        int nd = 2 + rnd.nextInt(4);
        drips = new double[nd][];
        for (int i = 0; i < nd; i++) {
            double a = rnd.nextDouble() * Math.PI * 2;
            double d = mainR * (0.15 + 0.45 * rnd.nextDouble());
            double r = mainR * (0.18 + 0.17 * rnd.nextDouble());
            double extra = 0.25 + 0.35 * rnd.nextDouble();
            drips[i] = new double[]{Math.cos(a) * d, Math.sin(a) * d, r, extra};
        }
    }

    /** V2 underside: 0 lobes on small islands, 1 on medium, 2-3 on wide ones. Big and well apart. */
    private void planLobes(SplittableRandom rnd) {
        if (shape == IslandShapePreset.ARCHIPELAGO_CLUSTER) return;   // every blob is its own teardrop
        int n = mainR < 140 ? 0 : mainR < 260 ? 1 : 2 + (rnd.nextDouble() < 0.45 ? 1 : 0);
        lobes = new double[n][];
        double a0 = rnd.nextDouble() * Math.PI * 2;
        for (int i = 0; i < n; i++) {
            double a = a0 + i * (2 * Math.PI / n) + (rnd.nextDouble() - 0.5) * 0.9;
            double d = mainR * (0.38 + 0.17 * rnd.nextDouble());
            double r = mainR * (0.30 + 0.10 * rnd.nextDouble());
            double f = 0.74 + 0.14 * rnd.nextDouble();
            lobes[i] = new double[]{Math.cos(a) * d, Math.sin(a) * d, r, f};
        }
    }

    /** Height the big mountains add here (blocks), before the edge fade. */
    private double peakLift(int x, int z) {
        if (peaks.length == 0) return 0;
        double best = 0;
        for (double[] p : peaks) {
            // warp the distance so the mountain isn't a perfect cone
            double wx = (warpN.fbm(x / (p[2] * 0.7), z / (p[2] * 0.7), 2) - 0.5) * p[2] * 0.5;
            double wz = (warpN.fbm(x / (p[2] * 0.7) + 17.3, z / (p[2] * 0.7) - 9.1, 2) - 0.5) * p[2] * 0.5;
            double u = Math.hypot(x + wx - p[0], z + wz - p[1]) / p[2];
            if (u >= 1) continue;
            double prof = Math.pow(1 - u, 1.7);                       // concave slopes, sharp summit
            double ridge = 1 - Math.abs(2 * mountainN.fbm(x / (p[2] * 0.3) + 11, z / (p[2] * 0.3) - 5, 3) - 1);
            double v = prof * (0.6 + 0.4 * ridge) + 0.18 * ridge * ridge * (1 - u) * (1 - u);
            best = Math.max(best, v * p[3]);
        }
        return best * mountainAmp;
    }

    private void planOutline(SplittableRandom rnd) {
        bodyX = cx;
        bodyZ = cz;
        if (shape == IslandShapePreset.CRESCENT_MOON) {
            double a = rnd.nextDouble() * Math.PI * 2;
            biteX = cx + Math.cos(a) * mainR * 0.78;
            biteZ = cz + Math.sin(a) * mainR * 0.78;
            biteR = mainR * 0.62;
            bodyX = cx - Math.cos(a) * mainR * 0.28;
            bodyZ = cz - Math.sin(a) * mainR * 0.28;
        } else if (shape == IslandShapePreset.ARCHIPELAGO_CLUSTER && v17) {
            planClusterV17(rnd);
        } else if (shape == IslandShapePreset.ARCHIPELAGO_CLUSTER) {
            List<Blob> list = new ArrayList<>();
            double r0 = mainR * 0.42;
            double a0 = rnd.nextDouble() * Math.PI * 2;
            double ox = cx + Math.cos(a0) * mainR * 0.05, oz = cz + Math.sin(a0) * mainR * 0.05;
            list.add(new Blob(ox, oz, r0, 0, 0));
            bodyX = ox;
            bodyZ = oz;
            int k = Math.clamp(2 + (int) (mainR * 2 / 120), 3, 7);
            double gap = Math.max(4, mainR * 0.06);
            for (int i = 1; i < k; i++) {
                for (int tries = 0; tries < 40; tries++) {
                    double br = mainR * (0.14 + 0.14 * rnd.nextDouble());
                    double a = rnd.nextDouble() * Math.PI * 2;
                    double minD = r0 + br + gap, maxD = mainR - br;
                    if (maxD < minD) continue;
                    double d = minD + rnd.nextDouble() * (maxD - minD);
                    double bx = cx + Math.cos(a) * d, bz = cz + Math.sin(a) * d;
                    boolean ok = true;
                    for (Blob b : list) {
                        if (Math.hypot(b.x - bx, b.z - bz) < b.r + br + gap) { ok = false; break; }
                    }
                    if (ok) {
                        list.add(new Blob(bx, bz, br, 37.0 * i, (rnd.nextDouble() - 0.5) * 12));
                        break;
                    }
                }
            }
            blobs = list.toArray(new Blob[0]);
        }
    }

    /**
     * V17 cluster: one island in the middle to arrive on, and as many small islands around it as fit, each only a
     * few blocks from its neighbours. Every new island goes to the free spot closest to the ones already there.
     */
    private void planClusterV17(SplittableRandom rnd) {
        List<Blob> list = new ArrayList<>();
        double a0 = rnd.nextDouble() * Math.PI * 2;
        double r0 = Math.min(mainR * 0.5, Math.max(mainR * 0.24, 20));
        double x0 = cx + Math.cos(a0) * mainR * 0.06, z0 = cz + Math.sin(a0) * mainR * 0.06;
        list.add(new Blob(x0, z0, r0, 0, 0));
        bodyX = x0;
        bodyZ = z0;
        double rMin = Math.max(6, mainR * 0.07), rMax = Math.max(rMin + 2, mainR * 0.19);
        int want = Math.clamp((int) Math.round(9 + mainR / 14), 10, 34);
        // The outline noise pulls every coast in by about this share of its radius, so the circles themselves may
        // nearly touch: the open sky between two coasts ends up a few blocks wide.
        double pull = edgeAmp * 1.15 * 0.5;
        double gap = Math.clamp(mainR * 0.02, 2.0, 6.0);
        for (int i = 1; i < want; i++) {
            double big = rnd.nextDouble();
            double wish = rMin + (rMax - rMin) * big * big;   // mostly small ones, a few bigger
            double bestX = 0, bestZ = 0, bestR = 0, bestScore = Double.MAX_VALUE;
            for (int tries = 0; tries < 160; tries++) {
                double a = rnd.nextDouble() * Math.PI * 2, d = Math.sqrt(rnd.nextDouble()) * (mainR - rMin);
                double bx = cx + Math.cos(a) * d, bz = cz + Math.sin(a) * d;
                double room = Math.min(wish, mainR - d), near = Double.MAX_VALUE;
                for (Blob b : list) {
                    double free = Math.hypot(b.x - bx, b.z - bz) - b.r * (1 - pull) - gap;
                    room = Math.min(room, free / (1 - pull));
                    near = Math.min(near, free);
                }
                if (room < rMin) continue;
                double score = near - room * (1 - pull) + (wish - room) * 1.5 + d * 0.12;   // near a neighbour, near its size, near the middle
                if (score < bestScore) {
                    bestScore = score;
                    bestX = bx;
                    bestZ = bz;
                    bestR = room;
                }
            }
            if (bestR > 0) list.add(new Blob(bestX, bestZ, bestR, 37.0 * i, (rnd.nextDouble() - 0.5) * 10));
        }
        blobs = list.toArray(new Blob[0]);
    }

    /** V17, "On the peaks": the height that leaves the highest third or so of this island to the second biome. */
    private void findPeakLine() {
        List<Integer> tops = new ArrayList<>();
        Ground g = new Ground();
        double step = Math.max(2.0, mainR / 30.0);
        for (double x = -mainR; x <= mainR; x += step) {
            for (double z = -mainR; z <= mainR; z += step) {
                int ix = (int) Math.round(x), iz = (int) Math.round(z);
                shape(ix, iz, g);
                if (g.land) tops.add(naturalTop(ix, iz, g));
            }
        }
        if (tops.isEmpty()) return;
        java.util.Collections.sort(tops);
        peakLine = tops.get((int) (tops.size() * 0.66));
    }

    private void planWater(SplittableRandom rnd, HydrologyMode mode) {
        switch (mode) {
            case CENTRAL_CROSSING_RIVER, SIDE_CROSSING_RIVER -> planRiver(rnd, mode == HydrologyMode.SIDE_CROSSING_RIVER);
            case CENTRAL_LAGOON_LAKE -> planLagoon();
            case HALF_OCEAN_EDGE -> planOcean(rnd);
            default -> { }
        }
    }

    private void planRiver(SplittableRandom rnd, boolean side) {
        River r = new River();
        double a = rnd.nextDouble() * Math.PI * 2;
        if (shape == IslandShapePreset.CRESCENT_MOON) {
            double bx = biteX - cx, bz = biteZ - cz, bl = Math.hypot(bx, bz);
            r.vx = bx / bl;
            r.vz = bz / bl;
            r.ux = -r.vz;
            r.uz = r.vx;
        } else {
            r.ux = Math.cos(a);
            r.uz = Math.sin(a);
            r.vx = -r.uz;
            r.vz = r.ux;
        }
        r.ox = bodyX;
        r.oz = bodyZ;
        double reach = shape == IslandShapePreset.ARCHIPELAGO_CLUSTER ? blobs[0].r : mainR;
        r.off = 0;
        if (side) {
            r.off = -0.38 * reach * (shape == IslandShapePreset.CRESCENT_MOON || rnd.nextBoolean() ? 1 : -1);
        }
        r.halfW = Math.clamp(mainR / 28.0, 2.5, 10.0);
        r.depth = (int) Math.clamp(Math.round(r.halfW * 0.6), 2, 5);
        r.slopeW = Math.clamp(r.halfW * 1.2, 3.0, 12.0);
        r.amp = Math.min(reach * 0.08, 40.0);
        double lambda = Math.clamp(reach * 0.8, 60.0, 600.0);
        r.k = Math.PI * 2 / lambda;
        r.phase = rnd.nextDouble() * Math.PI * 2;
        // Make sure the river starts on land.
        for (int i = 0; i < 6 && !landAt(riverX(r, 0), riverZ(r, 0)); i++) r.off *= 0.6;
        if (!landAt(riverX(r, 0), riverZ(r, 0))) return;
        r.sPos = march(r, 1);
        r.sNeg = -march(r, -1);
        // Water level: just under the lowest natural ground along the bed (not counting the rim drop).
        int minTop = Integer.MAX_VALUE;
        Ground g = new Ground();
        for (double sv = r.sNeg; sv <= r.sPos; sv += 3) {
            int x = (int) Math.round(riverX(r, sv)), z = (int) Math.round(riverZ(r, sv));
            shape(x, z, g);
            if (g.land && g.t > 0.08) minTop = Math.min(minTop, naturalTop(x, z, g));
        }
        r.level = Math.clamp(minTop == Integer.MAX_VALUE ? baseTop - 3 : minTop - 1, FLOOR_Y + 25, baseTop - 1);
        river = r;
    }

    private double riverX(River r, double sv) {
        return r.ox + r.ux * sv + r.vx * (r.off + r.amp * Math.sin(sv * r.k + r.phase));
    }

    private double riverZ(River r, double sv) {
        return r.oz + r.uz * sv + r.vz * (r.off + r.amp * Math.sin(sv * r.k + r.phase));
    }

    /** Distance along the river (in one direction) to the last land block. */
    private double march(River r, int dir) {
        double last = 0;
        for (double sv = 0; sv < extent * 1.5; sv += 1) {
            if (landAt(riverX(r, sv * dir), riverZ(r, sv * dir))) last = sv;
            else break;
        }
        return last;
    }

    private void planLagoon() {
        double r = shape == IslandShapePreset.ARCHIPELAGO_CLUSTER ? blobs[0].r * 0.5 : mainR * 0.26;
        Ground g = new Ground();
        for (int tries = 0; tries < 12 && r >= 3; tries++, r *= 0.88) {
            boolean ok = true;
            int minTop = Integer.MAX_VALUE;
            double rr = r * 1.15 + 4;
            for (int i = 0; i < 32; i++) {
                double a = i * Math.PI * 2 / 32;
                int x = (int) Math.round(bodyX + Math.cos(a) * rr), z = (int) Math.round(bodyZ + Math.sin(a) * rr);
                shape(x, z, g);
                if (!g.land || g.t < 0.04) { ok = false; break; }
                minTop = Math.min(minTop, naturalTop(x, z, g));
            }
            if (ok) {
                int level = Math.clamp(minTop - 1, FLOOR_Y + 20, baseTop - 1);
                int depth = (int) Math.clamp(Math.round(r * 0.15), 2, 8);
                ponds = new Pond[]{new Pond(bodyX, bodyZ, r, level, depth, true)};
                return;
            }
        }
    }

    private void planOcean(SplittableRandom rnd) {
        Ocean o = new Ocean();
        double a = rnd.nextDouble() * Math.PI * 2;
        o.ux = Math.cos(a);
        o.uz = Math.sin(a);
        o.vx = -o.uz;
        o.vz = o.ux;
        o.off = mainR * 0.12;
        o.level = baseTop - 3;
        o.notchHW = Math.clamp(mainR / 40.0, 2.0, 6.0);
        int n = Math.clamp((int) Math.round(mainR / 50.0), 1, 7);
        List<double[]> notches = new ArrayList<>();
        for (int i = 0; i <= n; i++) {
            if (i == n && !notches.isEmpty()) break;   // last try: one spillway straight out the sea side
            double phi = i == n ? a : a + (n == 1 ? 0 : (i / (double) (n - 1) - 0.5) * Math.toRadians(120))
                    + (rnd.nextDouble() - 0.5) * Math.toRadians(8);
            double dx = Math.cos(phi), dz = Math.sin(phi);
            double last = -1;
            for (double d = 0; d < extent; d += 1) {
                if (landAt(bodyX + dx * d, bodyZ + dz * d)) last = d;
                else if (last >= 0) break;
            }
            if (last < 0) continue;
            double px = bodyX + dx * last, pz = bodyZ + dz * last;
            if ((px - cx) * o.ux + (pz - cz) * o.uz < o.off + mainR * 0.1 + 4) continue;
            notches.add(new double[]{px, pz, dx, dz});
        }
        o.notches = notches.toArray(new double[0][]);
        ocean = o;
    }

    /** One catch basin under every place where fluid leaves the island. */
    private void planBasins() {
        List<double[]> exits = new ArrayList<>();   // x, z, outX, outZ, level, halfW
        if (water != null) exits.addAll(water.exits);
        if (river != null) {
            River r = river;
            for (int dir = -1; dir <= 1; dir += 2) {
                double sv = dir > 0 ? r.sPos : r.sNeg;
                double x = riverX(r, sv), z = riverZ(r, sv);
                double x2 = riverX(r, sv + dir), z2 = riverZ(r, sv + dir);
                double l = Math.max(1e-6, Math.hypot(x2 - x, z2 - z));
                exits.add(new double[]{x, z, (x2 - x) / l, (z2 - z) / l, r.level, r.halfW * 1.15 + 1});
            }
        }
        if (ocean != null) {
            for (double[] n : ocean.notches) {
                exits.add(new double[]{n[0], n[1], n[2], n[3], ocean.level, ocean.notchHW + 1});
            }
        }
        List<Basin> list = new ArrayList<>();
        for (double[] e : exits) {
            double r = Math.min(e[5] * 1.4 + 7, 20);
            double bx = e[0] + e[2] * 1.5, bz = e[1] + e[3] * 1.5;
            // keep the bowl inside the bounds (move it back under the island if needed)
            double lim = extent - 1 - r;
            double dx = bx - cx, dz = bz - cz;
            if (Math.abs(dx) > lim) bx = cx + Math.signum(dx) * lim;
            if (Math.abs(dz) > lim) bz = cz + Math.signum(dz) * lim;
            int level = (int) e[4];
            int floor = Math.max(FLOOR_Y + 4, level - MAX_FALL);
            list.add(new Basin(bx, bz, Math.min(r, 12), floor));
        }
        basins = list.toArray(new Basin[0]);
        // The basins are only kept as "keep clear" zones for satellites, arches and ruins. The actual
        // catch is a set of 1x1 invisible cups under the exact fall columns (planFallCatches), placed
        // once the whole island is planned.
        fallExits = exits;
    }

    private List<double[]> fallExits = List.of();

    /**
     * Ends every waterfall / lavafall far below the island without a pool and without spreading.
     * <p>
     * Verified against DefaultFluidTicker.spread: a falling column hands full-level flowing fluid to
     * the block below and sleeps (it never spreads sideways while it can fall). Where it lands on a
     * solid block it spreads out up to 7 blocks; the old wide invisible bowl caught that as a visible
     * floating pool (and missed falls that came down off-centre, which then sheeted out on the lip).
     * Here each column the fluid can actually fall down gets a 1x1 cup: an invisible floor one block
     * below the end height and invisible walls around it at the end height. The landed block has no
     * open side (blocksFluidFrom: Barrier is Material Solid with a full hitbox), so it stays one
     * block and the fall simply stops deep in the abyss fog. No fluid is pre-placed in the cups, so
     * a cup that never gets water is just invisible.
     * <p>
     * The fall columns are found by a small flood from every fluid cell near each planned exit over
     * the finished terrain: open cells reachable within the flowing fluid's 7 steps, and where one of
     * them has nothing below it the column is followed down (landing on a lower ledge continues the
     * flood from there).
     */
    private void planFallCatches() {
        if (fluid <= 0 || fallExits.isEmpty()) return;
        java.util.Set<Long> cups = new java.util.HashSet<>();
        java.util.Map<Long, Integer> cupY = new HashMap<>();
        Map<Long, Col> cache = new HashMap<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();   // packed x, y, z of visited open cells
        java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();   // x, y, z, steps, endY
        int budget = 200_000;
        for (double[] ex : fallExits) {
            int level = (int) ex[4];
            int endY = Math.max(FLOOR_Y + 4, level - MAX_FALL);
            int r = (int) Math.ceil(ex[5]) + 9;
            int ex0 = (int) Math.round(ex[0]), ez0 = (int) Math.round(ex[1]);
            for (int x = ex0 - r; x <= ex0 + r; x++) {
                for (int z = ez0 - r; z <= ez0 + r; z++) {
                    Col c = col(cache, x, z);
                    if (c == null || c.fluidHi < c.fluidLo || c.cavePoolOnly) continue;   // cave pools don't feed falls
                    for (int y = c.fluidLo; y <= c.fluidHi; y++) {
                        if (fluidAt(x + ox, y, z + oz, c) == 0) continue;
                        for (int[] d : ORTHO) {
                            int nx = x + d[0], nz = z + d[1];
                            if (open(cache, nx, y, nz)) queue.add(new int[]{nx, y, nz, 1, endY});
                        }
                    }
                }
            }
            while (!queue.isEmpty() && budget-- > 0) {
                int[] q = queue.poll();
                int x = q[0], y = q[1], z = q[2], steps = q[3], end = q[4];
                if (!seen.add(pack(x, y, z))) continue;
                if (open(cache, x, y - 1, z)) {
                    // drop: follow it down
                    int land = Integer.MIN_VALUE;
                    for (int yy = y - 1; yy >= end; yy--) {
                        if (!open(cache, x, yy, z)) { land = yy; break; }
                    }
                    if (land == Integer.MIN_VALUE) {
                        long k = key(x, z);
                        // the cup and all four walls must be buildable (inside the island's chunks)
                        if (inBounds(x - 1, z) && inBounds(x + 1, z) && inBounds(x, z - 1) && inBounds(x, z + 1)
                                && cups.add(k)) cupY.put(k, end);
                    } else {
                        Col lc = col(cache, x, z);
                        boolean intoFluid = lc != null && fluidAt(x + ox, land, z + oz, lc) != 0;
                        // landing on a source just stops; on solid ground it flows on at full level
                        if (!intoFluid) queue.add(new int[]{x, land + 1, z, 0, end});
                    }
                    continue;
                }
                if (steps >= 7) continue;
                for (int[] d : ORTHO) {
                    int nx = x + d[0], nz = z + d[1];
                    if (open(cache, nx, y, nz)) queue.add(new int[]{nx, y, nz, steps + 1, end});
                }
            }
            queue.clear();
        }
        if (cups.isEmpty()) return;
        int inv = BlockPalette.invisibleId(primary.stone);
        for (long k : cups) {
            int x = (int) (k >> 32), z = (int) k;
            int end = cupY.get(k);
            extra(x, z).span(end - 1, end - 1, inv, inv, inv);
            for (int[] d : ORTHO) {
                int nx = x + d[0], nz = z + d[1];
                long nk = key(nx, nz);
                Integer ny = cupY.get(nk);
                if (ny != null && ny == end) continue;   // a neighbouring cup: open between them
                extra(nx, nz).span(end, end, inv, inv, inv);   // no flags: may sit under a land column
            }
        }
    }

    private static final int[][] ORTHO = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private static long pack(int x, int y, int z) {
        return ((long) (x & 0x1FFFFF) << 42) | ((long) (z & 0x1FFFFF) << 21) | (y & 0x1FFFFF);
    }

    @Nullable
    private Col col(Map<Long, Col> cache, int x, int z) {
        long k = key(x, z);
        if (cache.containsKey(k)) return cache.get(k);
        Col c = column(x + ox, z + oz);
        cache.put(k, c);
        return c;
    }

    /** True if fluid can enter (x, y, z): no fluid there and nothing solid (hanging vines and flora let it through). */
    private boolean open(Map<Long, Col> cache, int x, int y, int z) {
        if (y < FLOOR_Y) return false;
        Col c = col(cache, x, z);
        if (c == null) return true;
        if (fluidAt(x + ox, y, z + oz, c) != 0) return false;
        int id = blockAt(x + ox, y, z + oz, c);
        if (id == 0) return true;
        if (c.floraId > 0 && y == c.top + 1 && id == c.floraId) return true;
        return c.hangId > 0 && y >= c.hangLo && y <= c.hangHi && (id == c.hangId || id == c.hangTip);
    }

    private void planSpawn() {
        if (land != null) {
            land.planSpawn();
            return;
        }
        boolean flat = s.spawnClearing() == IslandSettings.SpawnClearing.FLAT_30_BLOCK_PLAZA;
        plazaR = flat ? Math.min(15.0, 0.42 * mainR) : 0;
        double[] reqs = {plazaR + 7, plazaR + 3, Math.max(4, plazaR * 0.6 + 2), 3};
        for (double req : reqs) {
            int[] p = searchSpawn(req);
            if (p != null) {
                spawnX = p[0];
                spawnZ = p[1];
                if (flat) plazaR = Math.max(3, Math.min(plazaR, req - 4));
                break;
            }
            spawnX = (int) Math.round(bodyX);
            spawnZ = (int) Math.round(bodyZ);
        }
        Ground g = eval(spawnX, spawnZ);
        plazaY = g.land ? g.natural : baseTop;
        if (g.land && g.top < plazaY) plazaY = g.top;
        clearR = Math.max(7, plazaR + 4);
    }

    @Nullable
    private int[] searchSpawn(double req) {
        double maxRad = Math.min(0.7 * mainR, 300);
        for (double rad = 0; rad <= maxRad; rad += 3) {
            int steps = rad == 0 ? 1 : Math.max(6, (int) (rad * 2 * Math.PI / 3));
            for (int i = 0; i < steps; i++) {
                double a = i * Math.PI * 2 / steps;
                int x = (int) Math.round(bodyX + Math.cos(a) * rad), z = (int) Math.round(bodyZ + Math.sin(a) * rad);
                if (spawnOk(x, z, req)) return new int[]{x, z};
            }
        }
        return null;
    }

    private boolean spawnOk(int x, int z, double req) {
        Ground g = eval(x, z);
        if (!g.land || g.wet || g.toEdge < Math.min(req, 6)) return false;
        for (int i = 0; i < 12; i++) {
            double a = i * Math.PI / 6;
            for (double rr = req * 0.5; rr <= req; rr += req * 0.5) {
                Ground h = eval((int) Math.round(x + Math.cos(a) * rr), (int) Math.round(z + Math.sin(a) * rr));
                if (h.wet) return false;
                if (rr <= req - 3 && !h.land) return false;
            }
        }
        return true;
    }

    private void planPonds(SplittableRandom rnd) {
        int n = Math.clamp((int) Math.round(Math.PI * mainR * mainR / 6000.0), 2, 24);
        List<Pond> list = new ArrayList<>();
        Ground g = new Ground();
        for (int tries = 0; tries < n * 25 && list.size() < n; tries++) {
            double a = rnd.nextDouble() * Math.PI * 2, d = Math.sqrt(rnd.nextDouble()) * mainR;
            double px = cx + Math.cos(a) * d, pz = cz + Math.sin(a) * d;
            double r = 2.5 + rnd.nextDouble() * Math.min(10, mainR * 0.05);
            if (Math.hypot(px - spawnX, pz - spawnZ) < plazaR + r + 10) continue;
            boolean ok = true;
            for (Pond p : list) if (Math.hypot(p.x - px, p.z - pz) < p.r + r + 8) { ok = false; break; }
            if (!ok) continue;
            int minTop = Integer.MAX_VALUE;
            for (int i = 0; i < 16 && ok; i++) {
                double aa = i * Math.PI / 8;
                int x = (int) Math.round(px + Math.cos(aa) * (r + 4)), z = (int) Math.round(pz + Math.sin(aa) * (r + 4));
                shape(x, z, g);
                if (!g.land || g.t < 0.05) { ok = false; break; }
                minTop = Math.min(minTop, naturalTop(x, z, g));
            }
            if (!ok) continue;
            Ground c = eval((int) Math.round(px), (int) Math.round(pz));
            if (!c.land || c.wet || c.t < 0.2) continue;
            int level = Math.min(minTop - 1, c.natural - 1);
            int depth = (int) Math.clamp(Math.round(r * 0.5), 1, 4) + 1;
            list.add(new Pond(px, pz, r, level, depth, false));
        }
        ponds = list.toArray(new Pond[0]);
    }

    /**
     * V5, hydrology NONE: 1-3 small ponds, only well inside the outline (t > 0.35 at the centre and
     * t >= 0.2 all round the bank) on fairly flat ground, so water can never reach an edge.
     */
    private void planFewPonds(SplittableRandom rnd) {
        int n = 1 + rnd.nextInt(mainR > 90 ? 3 : 2);
        List<Pond> list = new ArrayList<>();
        Ground g = new Ground();
        for (int tries = 0; tries < n * 30 && list.size() < n; tries++) {
            double a = rnd.nextDouble() * Math.PI * 2, d = Math.sqrt(rnd.nextDouble()) * mainR * 0.6;
            double px = bodyX + Math.cos(a) * d, pz = bodyZ + Math.sin(a) * d;
            double r = 2.5 + rnd.nextDouble() * Math.min(4.5, mainR * 0.04);
            if (Math.hypot(px - spawnX, pz - spawnZ) < plazaR + r + 12) continue;
            boolean ok = true;
            for (Pond p : list) if (Math.hypot(p.x - px, p.z - pz) < p.r + r + 10) { ok = false; break; }
            if (!ok) continue;
            int minTop = Integer.MAX_VALUE, maxTop = Integer.MIN_VALUE;
            for (int i = 0; i < 16 && ok; i++) {
                double aa = i * Math.PI / 8;
                int x = (int) Math.round(px + Math.cos(aa) * (r + 4)), z = (int) Math.round(pz + Math.sin(aa) * (r + 4));
                shape(x, z, g);
                if (!g.land || g.t < 0.2) { ok = false; break; }
                int top = naturalTop(x, z, g);
                minTop = Math.min(minTop, top);
                maxTop = Math.max(maxTop, top);
            }
            if (!ok || maxTop - minTop > 4) continue;
            Ground c = eval((int) Math.round(px), (int) Math.round(pz));
            if (!c.land || c.wet || c.plaza || c.t <= 0.35 || c.lift > 6) continue;
            int level = Math.min(minTop - 1, c.natural - 1);
            int depth = (int) Math.clamp(Math.round(r * 0.5), 1, 3) + 1;
            list.add(new Pond(px, pz, r, level, depth, true));
        }
        ponds = list.toArray(new Pond[0]);
    }

    /** V17: rough lowest block of a mini-island this wide (a bit more than buildSatellite makes), as a depth. */
    private double satDepth(double r) {
        return 4 + r * (1.7 + 2.3 * spire) * 1.25;
    }

    /**
     * V17: as many mini-islands as asked, up to 50. They use all the open sky the island owns (the corners of its
     * square too), get smaller when there are many, and when the ring is full they float above or below one another.
     */
    private void planSatellitesV17(SplittableRandom rnd, int count) {
        List<Sat> list = new ArrayList<>();
        double lim = extent - 2;
        double[] coast = new double[180];   // the last land in each direction, so it is measured only once
        for (int i = 0; i < coast.length; i++) coast[i] = lastLandAlong(i * Math.PI * 2 / coast.length);
        double most = Math.min(14, 5 + mainR * 0.03) * Math.min(1, Math.sqrt(14.0 / Math.max(1, count)));
        most = Math.max(3.5, most);
        double base = rnd.nextDouble() * Math.PI * 2;
        for (int i = 0; i < count; i++) {
            for (int tries = 0; tries < 400; tries++) {
                boolean stack = tries >= 120;   // no free place beside the others: look above and below them
                double a = tries < 30 ? base + Math.PI * 2 * (i + rnd.nextDouble() * 0.8) / count : rnd.nextDouble() * Math.PI * 2;
                double sr = 2.6 + rnd.nextDouble() * (most - 2.6) * (tries < 60 ? 1 : 0.35);
                double pad = sr * 1.15;
                double cos = Math.cos(a), sin = Math.sin(a);
                int deg = Math.floorMod((int) Math.round(a / (Math.PI * 2) * coast.length), coast.length);
                double shore = Math.max(coast[deg], Math.max(coast[(deg + 1) % coast.length], coast[(deg + coast.length - 1) % coast.length]));
                double rIn = shore + 2.5 + pad;
                double rOut = (lim - pad) / Math.max(Math.abs(cos), Math.abs(sin));   // to the side of the square
                if (rIn > rOut) continue;
                double d = rIn + Math.pow(rnd.nextDouble(), 1.4) * (rOut - rIn);
                double x = cx + cos * d, z = cz + sin * d;
                double lift = stack ? (rnd.nextDouble() - 0.55) * 110 : (rnd.nextDouble() - 0.6) * 30;
                int top = Math.clamp(baseTop + (int) Math.round(lift), FLOOR_Y + 30, SOFT_CAP_Y);
                boolean ok = true;
                for (Sat o : list) {
                    if (Math.hypot(o.x - x, o.z - z) >= o.r * 1.15 + pad + 2) continue;
                    // over or under each other: 4 blocks of air from the upper one's tip to the lower one's grass
                    if (stack && (top - satDepth(sr) > o.top + 4 || o.top - satDepth(o.r) > top + 4)) continue;
                    ok = false;
                    break;
                }
                for (Basin b : basins) if (Math.hypot(b.x - x, b.z - z) < b.r + pad + 3) { ok = false; break; }
                if (!ok) continue;
                list.add(new Sat(x, z, sr, top, rnd.nextDouble() * 100));
                break;
            }
        }
        sats = list.toArray(new Sat[0]);
        for (Sat st : sats) buildSatellite(st);
    }

    private void planSatellites(SplittableRandom rnd, int count) {
        if (v17) {
            planSatellitesV17(rnd, count);
            return;
        }
        List<Sat> list = new ArrayList<>();
        double base = rnd.nextDouble() * Math.PI * 2;
        for (int i = 0; i < count; i++) {
            for (int tries = 0; tries < 12; tries++) {
                double a = base + Math.PI * 2 * (i + rnd.nextDouble() * 0.8) / Math.max(1, count);
                double edge = lastLandAlong(a);
                double sr = 3 + rnd.nextDouble() * Math.min(11, 2 + mainR * 0.03);
                double rIn = edge + 3 + sr, rOut = extent - 2 - sr * 1.15;
                while (rIn > rOut && sr > 2.5) {
                    sr -= 0.5;
                    rIn = edge + 3 + sr;
                    rOut = extent - 2 - sr * 1.15;
                }
                if (rIn > rOut) continue;
                double d = rIn + rnd.nextDouble() * (rOut - rIn) * 0.6;
                double x = cx + Math.cos(a) * d, z = cz + Math.sin(a) * d;
                // the square bounds are tighter on the diagonals of a round search
                if (Math.abs(x - cx) > extent - 2 - sr * 1.15 || Math.abs(z - cz) > extent - 2 - sr * 1.15) continue;
                boolean ok = true;
                for (Sat o : list) if (Math.hypot(o.x - x, o.z - z) < o.r * 1.15 + sr * 1.15 + 3) { ok = false; break; }
                for (Basin b : basins) if (Math.hypot(b.x - x, b.z - z) < b.r + sr * 1.15 + 3) { ok = false; break; }
                if (!ok) continue;
                int top = Math.clamp(baseTop + (int) Math.round((rnd.nextDouble() - 0.6) * 24), FLOOR_Y + 20, v4 ? SOFT_CAP_Y : 135);
                list.add(new Sat(x, z, sr, top, rnd.nextDouble() * 100));
                break;
            }
        }
        sats = list.toArray(new Sat[0]);
        for (Sat st : sats) buildSatellite(st);
    }

    private double lastLandAlong(double a) {
        double dx = Math.cos(a), dz = Math.sin(a), last = 0;
        for (double d = 0; d < extent; d += 1) if (landAt(cx + dx * d, cz + dz * d)) last = d;
        return last;
    }

    private void buildSatellite(Sat st) {
        int r = (int) Math.ceil(st.r * 1.2);
        BlockPalette p = primary;
        for (int x = (int) Math.floor(st.x) - r; x <= (int) Math.ceil(st.x) + r; x++) {
            for (int z = (int) Math.floor(st.z) - r; z <= (int) Math.ceil(st.z) + r; z++) {
                if (!inBounds(x, z)) continue;
                double dx = x - st.x, dz = z - st.z, d = Math.sqrt(dx * dx + dz * dz);
                double f = d < 1 ? 1 : 0.85 + 0.3 * edgeN.fbm(dx / d * 3 + st.off, dz / d * 3 - st.off, 2);
                double tl = 1 - d / (st.r * f);
                if (tl <= 0) continue;
                int top = st.top + (int) Math.round((hillN.fbm(x / 9.0, z / 9.0, 2) - 0.5) * 3)
                        - (tl < 0.25 ? (int) Math.round((0.25 - tl) * 8) : 0);
                double depth = v4
                        // V4: a small inverted mountain, not a mushroom cap
                        ? 2 + st.r * (1.7 + 2.3 * spire) * Math.pow(tl, 1.1) * (0.75 + 0.5 * depthN.fbm(x / 6.0, z / 6.0, 2))
                        : 2 + st.r * (1.0 + 1.8 * spire) * Math.pow(tl, 0.7 + spire)
                        * (0.8 + 0.4 * depthN.fbm(x / 7.0, z / 7.0, 2));
                int bottom = Math.max(FLOOR_Y, (int) Math.round(top - depth));
                Extra e = extra(x, z);
                e.span(bottom, top, p.surface, p.subsurface, p.stone);
                if (land != null) {
                    int[] hv = bottom - 1 > FLOOR_Y ? land.hang(x, z, Math.min(1, tl), p.decor) : null;
                    if (hv != null) {
                        int lowest = Math.max(FLOOR_Y, bottom - Math.min(hv[1], (int) Math.ceil(st.r * 1.5)));
                        e.span(lowest, bottom - 1, hv[0], hv[0], hv[0]);
                        if (hv[2] > 0 && lowest < bottom - 1) e.point(lowest, hv[2]);
                    }
                    continue;
                }
                int hang = v4 && tl > 0.3 ? 0 : hangingLength(x, z);
                if (v4 && hang > 3) hang = 3;
                if (hang > 0 && bottom - 1 > FLOOR_Y) {
                    int id = s.hangingFlora() == IslandSettings.HangingFlora.LUSH_ROOTS_AND_SPORES
                            ? p.decor.roots : p.decor.vine;
                    if (id > 0) e.span(Math.max(FLOOR_Y, bottom - hang), bottom - 1, id, id, id);
                }
            }
        }
    }

    private void planArches(SplittableRandom rnd, IslandSettings.Archways mode) {
        if (mode == IslandSettings.Archways.NONE) return;
        boolean many = mode == IslandSettings.Archways.MANY;
        int surface = many ? Math.min(14, 3 + (int) (mainR / 70)) : Math.min(4, 1 + (int) (mainR / 200));
        int bridges = sats.length == 0 ? 0 : many ? Math.min(4, sats.length) : 1;
        BlockPalette p = primary;
        int rock = p.stone;
        int topId = p.decor.lush ? p.surface : p.stone;
        double sizeScale = Math.clamp(mainR / 120.0, 0.6, 1.6);
        int placed = 0;
        for (int tries = 0; tries < surface * 30 && placed < surface; tries++) {
            double a = rnd.nextDouble() * Math.PI * 2, d = Math.sqrt(rnd.nextDouble()) * mainR * 0.85;
            double mx = cx + Math.cos(a) * d, mz = cz + Math.sin(a) * d;
            double len = (16 + rnd.nextDouble() * 24) * sizeScale;
            if (len > mainR * 0.6) len = mainR * 0.6;
            if (len < 8) continue;
            double th = rnd.nextDouble() * Math.PI;
            double ux = Math.cos(th), uz = Math.sin(th);
            double ax = mx - ux * len / 2, az = mz - uz * len / 2, bx = mx + ux * len / 2, bz = mz + uz * len / 2;
            if (Math.hypot(mx - spawnX, mz - spawnZ) < clearR + len / 2 + 4) continue;
            Ground ga = eval((int) ax, (int) az), gb = eval((int) bx, (int) bz), gm = eval((int) mx, (int) mz);
            if (!ga.land || !gb.land || ga.wet || gb.wet || ga.t < 0.1 || gb.t < 0.1 || nearBasin(mx, mz, len)) continue;
            if (!gm.land && shape != IslandShapePreset.ARCHIPELAGO_CLUSTER && shape != IslandShapePreset.CRESCENT_MOON) continue;
            double h = 5 + rnd.nextDouble() * len * 0.3;
            h = Math.min(h, ARCH_CAP_Y - 4 - Math.max(ga.top, gb.top));
            if (h < 4) continue;
            buildArch(ax, az, ga.top, bx, bz, gb.top, h, 1.5 + rnd.nextDouble(), false, rock, topId);
            placed++;
            archCount++;
        }
        for (int i = 0; i < bridges; i++) {
            Sat st = sats[i];
            double dx = bodyX - st.x, dz = bodyZ - st.z, l = Math.hypot(dx, dz);
            dx /= l;
            dz /= l;
            double ax = Double.NaN, az = 0;
            for (double t = st.r; t < l; t += 1) {
                double x = st.x + dx * t, z = st.z + dz * t;
                if (landAt(x, z)) { ax = x + dx * 2; az = z + dz * 2; break; }
            }
            if (Double.isNaN(ax)) continue;
            double bx = st.x + dx * st.r * 0.4, bz = st.z + dz * st.r * 0.4;
            if (nearBasin((ax + bx) / 2, (az + bz) / 2, Math.hypot(ax - bx, az - bz))) continue;
            Ground ga = eval((int) Math.round(ax), (int) Math.round(az));
            if (!ga.land || ga.wet) continue;
            double span = Math.hypot(ax - bx, az - bz);
            buildArch(ax, az, ga.top - 1, bx, bz, st.top - 1, Math.min(2 + span * 0.08, 8), 1.6, true, rock, topId);
            archCount++;
        }
    }

    boolean nearBasin(double x, double z, double len) {
        for (Basin b : basins) if (Math.hypot(b.x - x, b.z - z) < b.r + len / 2 + 4) return true;
        return false;
    }

    private void buildArch(double ax, double az, int ya, double bx, double bz, int yb, double height, double halfW,
                           boolean bridge, int rock, int topId) {
        double len = Math.hypot(bx - ax, bz - az);
        if (len < 2) return;
        double ux = (bx - ax) / len, uz = (bz - az) / len, vx = -uz, vz = ux;
        double pad = halfW * 1.7 + 2;
        int x0 = (int) Math.floor(Math.min(ax, bx) - pad), x1 = (int) Math.ceil(Math.max(ax, bx) + pad);
        int z0 = (int) Math.floor(Math.min(az, bz) - pad), z1 = (int) Math.ceil(Math.max(az, bz) + pad);
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                if (!inBounds(x, z)) continue;
                double sv = ((x - ax) * ux + (z - az) * uz) / len;
                if (sv < -0.04 || sv > 1.04) continue;
                double sc = Math.clamp(sv, 0, 1);
                double sin = Math.sin(Math.PI * sc);
                double e = (x - ax) * vx + (z - az) * vz;
                double w = halfW * (bridge ? 1 : 1 + 0.7 * (1 - sin)) + (depthN.value(x / 3.0, z / 3.0) - 0.5) * 0.8;
                if (Math.abs(e) > w) continue;
                double round = Math.sqrt(Math.max(0, 1 - (e / w) * (e / w)));
                double yc = ya + (yb - ya) * sc + height * sin;
                double thick = bridge ? 2.5 + 2.5 * sin : 2.5 + 3.5 * (1 - sin);
                int lo = (int) Math.round(yc - thick * (0.5 + 0.5 * round));
                int hi = (int) Math.round(yc + 0.6 * round - 0.3);
                if (!bridge && (sc < 0.18 || sc > 0.82)) {
                    Ground g = eval(x, z);
                    if (g.land) lo = Math.min(lo, g.top - 1);
                }
                lo = Math.max(FLOOR_Y, lo);
                hi = Math.min(ARCH_CAP_Y, hi);
                Extra ex = extra(x, z);
                ex.span(lo, hi, hi - lo >= 2 ? topId : rock, rock, rock);
                ex.noDecor = true;
            }
        }
    }

    private void planRuins(SplittableRandom rnd, IslandSettings.Ruins mode) {
        if (mode == IslandSettings.Ruins.NONE) return;
        boolean overgrown = mode == IslandSettings.Ruins.OVERGROWN_RUINS;
        double area = Math.PI * mainR * mainR;
        int n = Math.clamp((int) Math.round(area / (overgrown ? 9000.0 : 14000.0)), 1, overgrown ? 16 : 10);
        int placed = 0;
        for (int tries = 0; tries < n * 30 && placed < n; tries++) {
            double a = rnd.nextDouble() * Math.PI * 2, d = Math.sqrt(rnd.nextDouble()) * mainR * 0.85;
            int x = (int) Math.round(cx + Math.cos(a) * d), z = (int) Math.round(cz + Math.sin(a) * d);
            double size = overgrown ? 4 + rnd.nextDouble() * 3 : 3 + rnd.nextDouble() * 3;
            if (Math.hypot(x - spawnX, z - spawnZ) < clearR + size + 6 || nearBasin(x, z, size * 2)) continue;
            boolean ok = true;
            for (double[] o : ruinSites) if (Math.hypot(o[0] - x, o[1] - z) < o[2] + size + 6) { ok = false; break; }
            if (!ok || !flatDry(x, z, size + 1)) continue;
            BlockPalette p = paletteAt(x, z);
            if (overgrown && rnd.nextInt(3) > 0) buildWalls(rnd, x, z, (int) Math.round(size), p);
            else buildPillars(rnd, x, z, size, p, overgrown);
            ruinSites.add(new double[]{x, z, size + 1});
            placed++;
        }
    }

    private boolean flatDry(int x, int z, double r) {
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (int i = -1; i < 8; i++) {
            double a = i * Math.PI / 4;
            double rr = i < 0 ? 0 : r;
            int px = (int) Math.round(x + Math.cos(a) * rr), pz = (int) Math.round(z + Math.sin(a) * rr);
            Ground g = eval(px, pz);
            if (!g.land || g.wet || g.ravine || g.t < 0.12 || extras.containsKey(key(px, pz))) return false;
            lo = Math.min(lo, g.top);
            hi = Math.max(hi, g.top);
        }
        return hi - lo <= 3;
    }

    void buildPillars(SplittableRandom rnd, int x, int z, double r, BlockPalette p, boolean mossy) {
        BlockPalette.Decor dc = p.decor;
        int count = 3 + rnd.nextInt(4);
        double a0 = rnd.nextDouble() * Math.PI * 2;
        for (int i = 0; i < count; i++) {
            double a = a0 + i * Math.PI * 2 / count;
            int px = (int) Math.round(x + Math.cos(a) * r), pz = (int) Math.round(z + Math.sin(a) * r);
            Ground g = eval(px, pz);
            if (!g.land || g.wet) continue;
            int h = 2 + rnd.nextInt(7);
            Extra e = extra(px, pz);
            e.noDecor = true;
            e.point(g.top + 1, dc.pillarBase);
            for (int y = g.top + 2; y <= g.top + h; y++) {
                e.point(y, mossy && rnd.nextInt(3) == 0 ? dc.mossy : dc.pillar);
            }
            if (h >= 4 && rnd.nextBoolean()) e.point(g.top + h + 1, dc.brick);
            if (h <= 3 && rnd.nextBoolean()) {   // the rest of a fallen pillar lies next to it
                double fa = rnd.nextDouble() * Math.PI * 2;
                for (int k = 2; k <= 4; k++) {
                    int fx = (int) Math.round(px + Math.cos(fa) * k), fz = (int) Math.round(pz + Math.sin(fa) * k);
                    Ground fg = eval(fx, fz);
                    if (!fg.land || fg.wet) break;
                    Extra fe = extra(fx, fz);
                    fe.noDecor = true;
                    fe.point(fg.top + 1, dc.pillar);
                }
            }
        }
        // a few loose stones
        for (int i = 0; i < 6 && dc.rubble > 0; i++) {
            int rx = x + rnd.nextInt(-(int) r - 1, (int) r + 2), rz = z + rnd.nextInt(-(int) r - 1, (int) r + 2);
            Ground g = eval(rx, rz);
            if (!g.land || g.wet || extras.containsKey(key(rx, rz))) continue;
            Extra e = extra(rx, rz);
            e.noDecor = true;
            e.point(g.top + 1, dc.rubble);
        }
    }

    void buildWalls(SplittableRandom rnd, int x, int z, int half, BlockPalette p) {
        BlockPalette.Decor dc = p.decor;
        int hx = half, hz = Math.max(3, half - rnd.nextInt(3));
        for (int dx = -hx; dx <= hx; dx++) {
            for (int dz = -hz; dz <= hz; dz++) {
                int px = x + dx, pz = z + dz;
                Ground g = eval(px, pz);
                if (!g.land || g.wet) continue;
                boolean wall = Math.abs(dx) == hx || Math.abs(dz) == hz;
                Extra e = extra(px, pz);
                e.noDecor = true;
                long hsh = Noise.hash(seed ^ 0x2017, px, pz);
                if (!wall) {
                    // cracked floor: cobble and moss with grass showing through
                    int r = (int) ((hsh >>> 8) % 10);
                    if (r < 4) e.point(g.top, dc.cobble);
                    else if (r < 7) e.point(g.top, dc.mossy);
                    continue;
                }
                double n = depthN.value(px / 3.3, pz / 3.3);
                int h = (int) Math.round(1 + 4 * n - ((hsh & 7) == 0 ? 3 : 0));
                boolean corner = Math.abs(dx) == hx && Math.abs(dz) == hz;
                if (corner) h = 3 + (int) ((hsh >>> 4) % 4);
                for (int y = 1; y <= h; y++) {
                    int id = corner ? dc.pillar : (((hsh >>> (y + 10)) & 3) == 0 ? dc.mossy : dc.brick);
                    e.point(g.top + y, id);
                }
                if (h > 0 && dc.ruinLeaves > 0 && ((hsh >>> 20) % 3) == 0) e.point(g.top + h + 1, dc.ruinLeaves);
                if (h <= 0) e.point(g.top, dc.cobble);
            }
        }
    }

    // ================================================================== core evaluation
    private boolean inBounds(int x, int z) {
        return Math.abs(x - cx) <= extent && Math.abs(z - cz) <= extent;
    }

    static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
    }

    Extra extra(int x, int z) {
        return extras.computeIfAbsent(key(x, z), k -> new Extra());
    }

    boolean landAt(double x, double z) {
        Ground g = new Ground();
        shape((int) Math.round(x), (int) Math.round(z), g);
        return g.land;
    }

    private double edgeFactor(double ux, double uz, double off) {
        if (v4) {
            // fewer, bigger bays and headlands instead of a star of radial spikes
            double rg = Math.clamp(mainR / 80.0, 2.2, 6.0) * (0.8 + 0.5 * jag);
            double n = edgeN.fbm(ux * rg + 50 + off, uz * rg + 50 - off, 4);
            return 1 - edgeAmp * 1.15 + edgeAmp * 1.15 * n;
        }
        double n = edgeN.fbm(ux * ring + 50 + off, uz * ring + 50 - off, 3);
        return 1 - edgeAmp + edgeAmp * n;
    }

    /** Fills land / t / toEdge / depthScale / blobOff. */
    void shape(int x, int z, Ground g) {
        double ragged;
        if (v4) {
            // domain-warped small-scale coastline: coves and points, not saw teeth
            double ws = raggedScale * 2.2;
            double wx = (warpN.fbm(x / ws + 13.1, z / ws - 4.7, 2) - 0.5) * ws * 1.4;
            double wz = (warpN.fbm(x / ws - 21.9, z / ws + 8.3, 2) - 0.5) * ws * 1.4;
            ragged = raggedAmp > 0 ? raggedAmp * 0.8 * (edgeN2.fbm((x + wx) / (raggedScale * 1.6), (z + wz) / (raggedScale * 1.6), 3) - 0.35) : 0;
        } else {
            ragged = raggedAmp > 0 ? raggedAmp * (edgeN2.fbm(x / raggedScale, z / raggedScale, 2) - 0.35) : 0;
        }
        g.blobOff = 0;
        g.depthScale = 1;
        if (shape == IslandShapePreset.ARCHIPELAGO_CLUSTER) {
            double best = -1e9, bestEdge = -1e9;
            for (Blob b : blobs) {
                double dx = x - b.x, dz = z - b.z, d = Math.sqrt(dx * dx + dz * dz);
                if (d > b.r + raggedAmp + 2) continue;
                double er = b.r * (d < 1 ? 1 : edgeFactor(dx / d, dz / d, b.off));
                double toEdge = er - d - ragged;
                double t = toEdge / er;
                if (t > best) {
                    best = t;
                    bestEdge = toEdge;
                    g.depthScale = b.r / mainR;
                    g.blobOff = b.topOff;
                }
            }
            g.t = Math.min(1, best);
            g.toEdge = bestEdge;
        } else {
            double dx = x - cx, dz = z - cz, d = Math.sqrt(dx * dx + dz * dz);
            double er = mainR * (d < 1 ? 1 : edgeFactor(dx / d, dz / d, 0));
            double toEdge = er - d - ragged;
            double t = toEdge / er;
            if (shape == IslandShapePreset.CRESCENT_MOON) {
                double bx = x - biteX, bz = z - biteZ, bd = Math.sqrt(bx * bx + bz * bz);
                double bf = bd < 1 ? 1 : 1 + 0.14 * (edgeN.fbm(bx / bd * 4 + 200, bz / bd * 4 + 200, 2) - 0.5);
                double toBite = bd - biteR * bf - ragged;
                if (toBite < toEdge) {
                    toEdge = toBite;
                    t = Math.min(t, toBite / (mainR * 0.9));
                }
            }
            g.t = Math.min(1, t);
            g.toEdge = toEdge;
        }
        g.land = g.t > 0 && g.toEdge > 0;
    }

    private double hillOffset(int x, int z) {
        double h = (hillN.fbm(x / hillScale, z / hillScale, hillOctaves) - 0.45) * hillAmp;
        if (ridgeAmp > 0) {
            double r = 1 - Math.abs(2 * ridgeN.fbm(x / (hillScale * 1.7), z / (hillScale * 1.7), 3) - 1);
            h += r * r * r * ridgeAmp - ridgeAmp * 0.12;
        }
        if (terr > 0) {
            double q = Math.floor(h / terrStep);
            double f = h / terrStep - q;
            double tq = (q + smooth((f - 0.75) / 0.25)) * terrStep;
            h += (tq - h) * terr;
        }
        return h;
    }

    int naturalTop(int x, int z, Ground g) {
        double t = Math.clamp(g.t, 0, 1);
        double h = hillOffset(x, z);
        // V17 cluster: hills sized to each small island, or they'd all be bare rock
        if (v17 && shape == IslandShapePreset.ARCHIPELAGO_CLUSTER) h *= Math.clamp(0.25 + 1.6 * g.depthScale, 0.3, 0.8);
        g.hillOff = h;
        double inland = Math.min(1, t * 4);
        double rim = t < 0.1 ? (0.1 - t) * 25 : 0;
        double top = baseTop + g.blobOff + h * inland - rim;
        g.lift = 0;
        if (land != null) {
            // Pull #18: exactly the mountains that were asked for
            if (mountainAmp > 0) {
                g.lift = land.lift(x, z) * smooth((t - 0.05) / 0.3);
                top += g.lift;
            }
        } else if (mountainAmp > 0) {
            // A dominant massif plus smaller ridged peaks from noise elsewhere.
            double n = mountainN.fbm(x / mountainScale, z / mountainScale, 4);
            double ridge = 1 - Math.abs(2 * mountainN.fbm(x / (mountainScale * 0.6) + 91, z / (mountainScale * 0.6) - 37, 3) - 1);
            double m = Math.max(0, (n - 0.45) / 0.55);
            m = Math.pow(m, 1.35) * (0.75 + 0.25 * ridge) * 0.45 * mountainAmp;
            double edgeFade = smooth(Math.clamp((t - 0.05) / 0.3, 0, 1));
            g.lift = Math.max(m, peakLift(x, z)) * edgeFade;
            top += g.lift;
        }
        if (top > SOFT_CAP_Y) top = SOFT_CAP_Y + (top - SOFT_CAP_Y) * 0.45;
        return (int) Math.round(Math.min(top, HARD_CAP_Y));
    }

    private int underside(int x, int z, int top, Ground g) {
        return undersideV2 ? undersideV2(x, z, top, g) : undersideV1(x, z, top, g);
    }

    /**
     * One big hanging mass: a dominant inverted mountain that uses nearly all the depth down to the
     * world floor, plus at most 1-3 large secondary lobes, smooth from rim to tip. Texture (fluting,
     * a few fat spikes) is large-scale and kept small relative to the mass.
     */
    private int undersideV2(int x, int z, int top, Ground g) {
        double t = Math.clamp(g.t, 0, 1);
        int ref = Math.min(top, baseTop + 14);
        double avail = Math.max(1, ref - FLOOR_Y);
        // Full depth on every island but the smallest (a 100-wide island still hangs ~2/3 of its width).
        double D = undersideV3
                // slider: 100% hangs down to the floor margin, 50% about half way, 0% a shallow bowl
                ? Math.min(avail * 0.95, Math.max(24.0, mainR * 1.6)) * (v4 ? 0.5 + 0.5 * spire : 0.15 + 0.85 * spire) * Math.pow(g.depthScale, v4 ? 0.3 : 0.6)
                : Math.min(avail * 0.93, Math.max(24.0, mainR * 1.3)) * Math.pow(g.depthScale, 0.6);
        if (v17) return undersideV17(x, z, top, g, t, ref, avail);
        double r = 1 - t;
        // Inverted mountain: a convex shoulder under the rim blended into concave slopes to the tip.
        double bowl = 0.42 - 0.17 * spire;
        double p = 1.25 + 0.55 * spire;
        double prof = bowl * (1 - r * r) + (1 - bowl) * Math.pow(1 - r, p);
        // Very low-frequency swell so the mass is not a lathe-turned cone.
        double swell = 0.88 + 0.24 * lobeN.fbm(x / (mainR * 0.9) + 3.1, z / (mainR * 0.9) - 7.7, 2);
        double depth = D * prof * swell;
        // Big secondary lobes (soft max, so each reads as its own hanging point).
        for (double[] l : v4 ? new double[0][] : lobes) {
            double u = Math.hypot(x - l[0], z - l[1]) / l[2];
            if (u >= 1) continue;
            double lobe = D * l[3] * (0.25 * (1 - u * u) + 0.75 * Math.pow(1 - u, 1.5)) * Math.min(1, t * 3);
            depth = smoothMax(depth, lobe, D * 0.12);
        }
        // Mass under the mountains.
        depth += g.lift * (v4 ? 0.08 : 0.25);
        // A rocky cliff band at the rim instead of a knife edge.
        double cliff = Math.clamp(mainR * 0.04, 5.0, 14.0) * (0.75 + 0.5 * depthN.fbm(x / 28.0, z / 28.0, 2));
        depth = Math.max(depth, cliff * smooth(Math.min(1, t * 14)));
        // Large-scale fluting: broad ridges and gullies running down the face, fading towards the tip.
        double fl = 1 - Math.abs(2 * fluteN.fbm(x / 16.0, z / 16.0, 2) - 1);
        double face = Math.min(1, t * 5) * (1 - 0.6 * smooth(t));
        // V4: one smooth dominant mass (Sam: one big spike, not many), only gentle roughness
        depth += fl * fl * (v4 ? 1.5 : 4 + 6 * spire) * face;
        depth *= v4 ? 0.97 + 0.06 * depthN.fbm(x / 45.0, z / 45.0, 2) : 0.94 + 0.12 * depthN.fbm(x / 45.0, z / 45.0, 2);
        // A few fat stalactites on the outer slopes only.
        if (!v4 && spire > 0.02) {
            double outer = Math.min(1, t * 4) * (1 - smooth((t - 0.35) / 0.4));
            if (outer > 0) depth += spikeV2(x, z, D) * spire * outer;
        }
        // soft knee: the tip tapers towards the floor instead of being cut flat there
        double knee = (undersideV3 ? 0.92 : 0.88) * avail;
        if (depth > knee) depth = knee + (avail - knee) * (1 - Math.exp(-(depth - knee) / (avail - knee)));
        return Math.max(FLOOR_Y, Math.min(top - 1, (int) Math.round(ref - depth)));
    }

    /**
     * V17: a real cone from the rim to the tip. It starts under the whole island (a rock face at the rim, then
     * straight down and in), instead of a flat plate with a thin spike in the middle. Wide islands can't hang as
     * deep as they are wide (the world ends at the bottom), so their cone bulges out near the rim to stay full.
     */
    private int undersideV17(int x, int z, int top, Ground g, double t, int ref, double avail) {
        double size = mainR * g.depthScale;   // radius of this piece (the whole island, or one of the cluster)
        double D = Math.min(avail * 0.95, Math.max(18.0, size * 1.9)) * (0.4 + 0.6 * spire);
        double q = Math.clamp(1.05 * D / Math.max(1.0, size), 0.62, 0.95);
        double swell = 0.9 + 0.2 * lobeN.fbm(x / (mainR * 0.9) + 3.1, z / (mainR * 0.9) - 7.7, 2);
        double depth = D * Math.pow(t, q) * swell;
        depth += g.lift * 0.08;
        double cliff = Math.clamp(size * 0.06, 4.0, 16.0) * (0.75 + 0.5 * depthN.fbm(x / 28.0, z / 28.0, 2));
        depth = Math.max(depth, cliff * smooth(Math.min(1, t * 14)));
        // ridges and gullies down the face, small next to the cone itself
        double fl = 1 - Math.abs(2 * fluteN.fbm(x / 16.0, z / 16.0, 2) - 1);
        depth += fl * fl * (2 + 3 * spire) * Math.min(1, t * 5) * (1 - 0.6 * smooth(t));
        depth *= 0.96 + 0.08 * depthN.fbm(x / 45.0, z / 45.0, 2);
        double knee = 0.92 * avail;
        if (depth > knee) depth = knee + (avail - knee) * (1 - Math.exp(-(depth - knee) / (avail - knee)));
        return Math.max(FLOOR_Y, Math.min(top - 1, (int) Math.round(ref - depth)));
    }

    private static double smoothMax(double a, double b, double k) {
        double h = Math.clamp(0.5 + 0.5 * (b - a) / k, 0, 1);
        return a + (b - a) * h + k * h * (1 - h);
    }

    private double spikeV2(int x, int z, double D) {
        double cs = v2SpikeCell;
        int gx = (int) Math.floor(x / cs), gz = (int) Math.floor(z / cs);
        double best = 0;
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                long h = Noise.hash(seed ^ 0x5B17FL, gx + i, gz + j);
                if (((h >>> 40) & 0xFFFF) / 65536.0 >= v2SpikeChance) continue;
                double px = (gx + i + ((h & 0xFF) / 256.0)) * cs;
                double pz = (gz + j + (((h >>> 8) & 0xFF) / 256.0)) * cs;
                double rad = v2SpikeRad * (0.7 + 0.6 * ((h >>> 16) & 0xFF) / 256.0);
                double len = D * 0.22 * (0.5 + 0.5 * ((h >>> 24) & 0xFF) / 256.0);
                double d = Math.hypot(x - px, z - pz);
                if (d >= rad) continue;
                best = Math.max(best, len * Math.pow(1 - d / rad, 1.6));
            }
        }
        return best;
    }

    private int undersideV1(int x, int z, int top, Ground g) {
        double t = Math.clamp(g.t, 0, 1);
        // Measure depth from the island's base level, so mountains don't lift the underside.
        int ref = Math.min(top, baseTop + 14);
        double avail = ref - FLOOR_Y;
        double maxD = Math.min(Math.clamp(mainR * 0.9 * g.depthScale, 16.0, 210.0), avail * 0.88);
        // Inverted teardrop: d = D * (1 - r^p), r = distance from the centre (0..1), irregular lobes.
        double r = 1 - t;
        // Part bowl, part cone: a fuller body that still narrows to a point (more cone with spires up).
        double cone = 0.55 + 0.25 * spire;
        double lobe = 0.72 + 0.56 * lobeN.fbm(x / (mainR * 0.45), z / (mainR * 0.45), 2);
        double depth = maxD * ((1 - cone) * (1 - r * r) + cone * Math.pow(1 - r, 1.25)) * lobe;
        // Secondary hanging cones ("drips") so the bottom has several points.
        for (double[] d : drips) {
            double u = Math.hypot(x - d[0], z - d[1]) / (d[2] * g.depthScale + 1);
            if (u < 1) depth += maxD * d[3] * Math.pow(1 - u, 1.4);
        }
        // Mass under the mountains.
        depth += g.lift * 0.5;
        // A rocky cliff band at the rim instead of a knife edge.
        double cliff = Math.clamp(mainR * 0.05, 5.0, 18.0) * (0.7 + 0.6 * depthN.fbm(x / 15.0, z / 15.0, 2));
        depth = Math.max(depth, cliff * smooth(Math.min(1, t * 14)));
        // Vertical fluting: narrow ridges and gullies running down the rock face.
        double fl = 1 - Math.abs(2 * fluteN.fbm(x / 5.5, z / 5.5, 2) - 1);
        depth += fl * fl * fl * (6 + 10 * spire) * Math.min(1, t * 5);
        depth *= 0.85 + 0.3 * depthN.fbm(x / 22.0, z / 22.0, 3);
        if (spire > 0.02) depth += spikeAt(x, z) * spire * Math.min(1, t * 3) * Math.sqrt(g.depthScale);
        // soft knee: tips taper towards the floor instead of being cut flat there
        double knee = 0.8 * avail;
        if (depth > knee && avail > 1) depth = knee + (avail - knee) * (1 - Math.exp(-(depth - knee) / (avail - knee)));
        return Math.max(FLOOR_Y, Math.min(top - 1, (int) Math.round(ref - depth)));
    }

    private double spikeAt(int x, int z) {
        int cs = (int) spireCell;
        int gx = Math.floorDiv(x, cs), gz = Math.floorDiv(z, cs);
        double best = 0;
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                long h = Noise.hash(seed ^ 0x5B17EL, gx + i, gz + j);
                if (((h >>> 40) & 0xFFFF) / 65536.0 >= spireChance) continue;
                double px = (gx + i) * cs + ((h & 0xFF) / 256.0) * cs;
                double pz = (gz + j) * cs + (((h >>> 8) & 0xFF) / 256.0) * cs;
                double rad = spireRad * (0.6 + 0.8 * ((h >>> 16) & 0xFF) / 256.0);
                double len = spireLen * (0.4 + 0.6 * ((h >>> 24) & 0xFF) / 256.0);
                double d = Math.hypot(x - px, z - pz);
                if (d >= rad) continue;
                best = Math.max(best, len * Math.pow(1 - d / rad, 1.5));
            }
        }
        return best;
    }

    private double ravine(int x, int z) {
        return land != null ? land.ravineAt(x, z) : ravineAt(x, z);
    }

    private double ravineAt(int x, int z) {
        double ws = canyonScale * 0.5;
        double wx = (warpN.fbm(x / ws, z / ws, 2) - 0.5) * canyonScale * 0.6;
        double wz = (warpN.fbm(x / ws + 31.7, z / ws - 12.3, 2) - 0.5) * canyonScale * 0.6;
        double n1 = canyonN.fbm((x + wx) / canyonScale, (z + wz) / canyonScale, 2);
        double n2 = canyonN.fbm((z - wz) / (canyonScale * 1.3) + 77, (x + wx) / (canyonScale * 1.3) - 33, 2);
        double c = Math.max(1 - Math.abs(n1 - 0.5) / ravineW, 1 - Math.abs(n2 - 0.5) / (ravineW * 0.8));
        return c <= 0 ? 0 : smooth(Math.min(1, c * 1.6));
    }

    BlockPalette paletteAt(int x, int z) {
        Ground g = new Ground();
        shape(x, z, g);
        int top = naturalTop(x, z, g);
        return paletteFor(x, z, g, top);
    }

    private BlockPalette paletteFor(int x, int z, Ground g, int top) {
        if (secondary == null) return primary;
        if (mix != null) return mix.second(x, z, g, top) ? secondary : primary;
        double n = blendN.fbm(x / 30.0, z / 30.0, 2) - 0.5;
        boolean sec = switch (s.blendPattern()) {
            // V17: the island's own highest ground, so it shows on flat plains as well as on big mountains
            case MOUNTAIN_PEAKS -> v17 ? top + n * 4 > peakLine : (top - baseTop) + n * hillAmp * 0.35 > hillAmp * 0.12 + 2;
            case OUTER_RING -> v17 ? g.t + n * 0.24 < 0.32 : g.t + n * 0.14 < 0.22;
            case PATCHY_POCKETS -> patchN.fbm(x / 45.0, z / 45.0, 3) + n * 0.12 > 0.56;
            case SPLIT_HALF -> (x - cx) * splitX + (z - cz) * splitZ
                    + (blendN.fbm(x / 80.0, z / 80.0, 2) - 0.5) * mainR * 0.35 + n * 10 > 0;
            default -> false;   // the Pull #19 patterns only exist on islands with a mix
        };
        return sec ? secondary : primary;
    }

    /** Main terrain of one column (no extras / features). */
    Ground eval(int x, int z) {
        Ground g = new Ground();
        shape(x, z, g);
        if (!g.land) return g;
        int natural = naturalTop(x, z, g);
        g.natural = natural;
        g.top = natural;
        g.pal = paletteFor(x, z, g, natural);

        // Water bodies (each also raises banks so nothing leaks sideways).
        for (Pond p : ponds) applyPond(x, z, g, p);
        if (river != null) applyRiver(x, z, g, river);
        if (ocean != null) applyOcean(x, z, g, ocean);
        // V7: dry ground near water slopes up from the shore (no sheer walls around carved lakes).
        // Wet columns (water, beds and banks) are never lowered, so nothing can leak.
        if (water != null) water.apply(x, z, g);
        else if (shoresV7 && !g.wet) {
            int cap = shoreCap(x, z);
            if (cap < g.top) {
                g.top = Math.max(cap, FLOOR_Y + 3);
                g.shore = true;
            }
        }

        double spawnD = Math.hypot(x - spawnX, z - spawnZ);
        if (ravinesActive && !g.wet) {
            double fade = Math.clamp((spawnD - clearR - 4) / 12.0, 0, 1);
            double amt = fade > 0 ? ravine(x, z) * fade : 0;
            if (amt > 0.02) {
                int bottom0 = underside(x, z, natural, g);
                double left = land != null ? 1 - land.ravineCut() : 0.2;
                double floor = bottom0 + Math.max(2, (natural - bottom0) * left);
                g.top = (int) Math.round(g.top - (g.top - floor) * amt);
                g.ravine = amt > 0.3;
            }
        }
        if (plazaActive && !g.wet && spawnD < plazaR + 6) {
            if (spawnD <= plazaR) {
                g.top = plazaY;
                g.plaza = true;
                BlockPalette.Decor dc = g.pal.decor;
                double ring = plazaR - spawnD;
                if (land != null) {
                    g.surfaceOverride = land.plazaFloor(x, z, spawnD, dc);
                } else if (ring >= 2.5) {
                    boolean trim = (ring >= 3 && ring < 4) || spawnD < 2.2
                            || (Math.abs(x - spawnX) == 0 || Math.abs(z - spawnZ) == 0) && spawnD < plazaR - 3;
                    g.surfaceOverride = trim ? dc.brick : dc.cobble;
                }
            } else {
                double k = smooth((spawnD - plazaR) / 6.0);
                g.top = (int) Math.round(plazaY + (g.top - plazaY) * k);
            }
        }
        // V7: the ground around the plaza blends into it over a wider slope (no wall at the plaza edge).
        if (shoresV7 && plazaActive && !g.wet && !g.plaza && spawnD > plazaR && spawnD < plazaR + SHORE_REACH) {
            int rise = (int) shoreRise(spawnD - plazaR);
            int blended = Math.clamp(g.top, plazaY - rise, plazaY + rise);
            if (blended < g.top) g.shore = true;
            g.top = blended;
        }
        int bottom = underside(x, z, natural, g);
        if (g.plaza) bottom = Math.min(bottom, plazaY - 6);
        if (g.wet) bottom = Math.min(bottom, g.wetFloor);
        g.bottom = Math.max(FLOOR_Y, Math.min(bottom, g.top - 2));
        return g;
    }

    /**
     * V7: how high dry ground may stand above the water at e blocks from the water's edge: gentle near
     * the shore (about 1 up per block), steeper further out, so tall hills still rise behind a lake.
     */
    static double shoreRise(double e) {
        e = Math.max(0.0, e);
        return 0.75 * e + 0.02 * e * e;
    }

    /** V7: the highest the ground may be at (x, z) given every nearby water body (Integer.MAX_VALUE: no limit). */
    private int shoreCap(int x, int z) {
        double cap = Double.MAX_VALUE;
        for (Pond p : ponds) {
            double dx = x - p.x, dz = z - p.z;
            double box = p.r * 1.2 + 4 + SHORE_REACH;
            if (Math.abs(dx) > box || Math.abs(dz) > box) continue;
            double d = Math.sqrt(dx * dx + dz * dz);
            double rr = p.r;
            if (p.noisy && d > 0.5) rr *= 0.85 + 0.3 * shoreN.fbm(dx / d * 3 + 11, dz / d * 3 - 7, 2);
            double e = d - rr;
            if (e >= 0 && e < SHORE_REACH) cap = Math.min(cap, p.level + 1 + shoreRise(e));
        }
        River r = river;
        if (r != null) {
            double dx = x - r.ox, dz = z - r.oz;
            double sv = dx * r.ux + dz * r.uz;
            if (sv >= r.sNeg && sv <= r.sPos) {
                double ph = sv * r.k + r.phase;
                double lat = dx * r.vx + dz * r.vz - r.off - r.amp * Math.sin(ph);
                double slope = r.amp * r.k * Math.cos(ph);
                double dist = Math.abs(lat) / Math.sqrt(1 + slope * slope);
                double hw = r.halfW * (0.85 + 0.3 * shoreN.value(sv / 23.0, 5.5));
                double e = dist - hw;
                if (e >= 0 && e < SHORE_REACH) cap = Math.min(cap, r.level + 1 + shoreRise(e));
            }
        }
        Ocean o = ocean;
        if (o != null) {
            double dx = x - cx, dz = z - cz;
            double a = dx * o.ux + dz * o.uz;
            double b = dx * o.vx + dz * o.vz;
            double shore = o.off + (shoreN.fbm(b / 40.0, 3.3, 3) - 0.5) * mainR * 0.16;
            double e = shore - a;
            if (e >= 0 && e < SHORE_REACH) cap = Math.min(cap, o.level + 1 + shoreRise(e));
        }
        return cap == Double.MAX_VALUE ? Integer.MAX_VALUE : (int) Math.floor(cap);
    }

    private void applyPond(int x, int z, Ground g, Pond p) {
        double dx = x - p.x, dz = z - p.z;
        if (Math.abs(dx) > p.r * 1.2 + 4 || Math.abs(dz) > p.r * 1.2 + 4) return;
        double d = Math.sqrt(dx * dx + dz * dz);
        double rr = p.r;
        if (p.noisy && d > 0.5) rr *= 0.85 + 0.3 * shoreN.fbm(dx / d * 3 + 11, dz / d * 3 - 7, 2);
        if (d < rr) {
            double q = d / rr;
            int floor = p.level - (int) Math.round(1 + (p.depth - 1) * (1 - q * q));
            g.top = Math.min(g.top, floor);
            g.fluid(g.top + 1, p.level);
            g.wet = true;
        } else if (d < rr + 3) {
            g.top = Math.max(g.top, p.level + 1);
            // V7: the bank itself follows the shore slope too (still at least level + 1, so it holds the water)
            if (shoresV7) g.top = Math.max(p.level + 1, Math.min(g.top, p.level + 1 + (int) shoreRise(d - rr)));
            g.wet = true;
        } else {
            return;
        }
        g.caveCeil = Math.min(g.caveCeil, p.level - p.depth - 5);
        g.wetFloor = Math.min(g.wetFloor, p.level - p.depth - 2);
    }

    private void applyRiver(int x, int z, Ground g, River r) {
        double dx = x - r.ox, dz = z - r.oz;
        double sv = dx * r.ux + dz * r.uz;
        if (sv < r.sNeg || sv > r.sPos) return;
        double ph = sv * r.k + r.phase;
        double lat = dx * r.vx + dz * r.vz - r.off - r.amp * Math.sin(ph);
        double slope = r.amp * r.k * Math.cos(ph);
        double dist = Math.abs(lat) / Math.sqrt(1 + slope * slope);
        double hw = r.halfW * (0.85 + 0.3 * shoreN.value(sv / 23.0, 5.5));
        if (dist < hw) {
            double q = dist / hw;
            int floor = r.level - (int) Math.round(1 + (r.depth - 1) * (1 - q * q));
            g.top = Math.min(g.top, floor);
            g.fluid(g.top + 1, r.level);
            g.wet = true;
        } else if (dist < hw + r.slopeW) {
            int bank = r.level + 1 + (int) ((dist - hw) * 0.9);
            g.top = Math.max(r.level + 1, Math.min(g.top, bank));
            g.wet = true;
        } else {
            return;
        }
        g.caveCeil = Math.min(g.caveCeil, r.level - r.depth - 5);
        g.wetFloor = Math.min(g.wetFloor, r.level - r.depth - 2);
    }

    private void applyOcean(int x, int z, Ground g, Ocean o) {
        double dx = x - cx, dz = z - cz;
        double a = dx * o.ux + dz * o.uz;
        double b = dx * o.vx + dz * o.vz;
        double shore = o.off + (shoreN.fbm(b / 40.0, 3.3, 3) - 0.5) * mainR * 0.16;
        boolean notch = false;
        for (double[] n : o.notches) {
            if (Math.hypot(x - n[0], z - n[1]) < o.notchHW + 1) { notch = true; break; }
        }
        if (a > shore || notch) {
            boolean lip = !notch && (g.toEdge < 1.5 || (g.toEdge < 3 + raggedAmp && touchesVoid(x, z)));
            g.wet = true;
            g.sand = true;
            if (lip) {
                g.top = o.level + 1;
            } else {
                double q = Math.clamp((a - shore) / (mainR * 0.25), 0, 1);
                int floor = o.level - (1 + (int) Math.round(3 * q));
                g.top = Math.min(g.top, floor);
                g.fluid(g.top + 1, o.level);
            }
            g.caveCeil = Math.min(g.caveCeil, o.level - 9);
            g.wetFloor = Math.min(g.wetFloor, o.level - 6);
        } else if (a > shore - 4) {
            g.top = Math.max(g.top, o.level + 1);
            // V7: the shore band follows the slope too (still at least level + 1, so it holds the water)
            if (shoresV7) g.top = Math.max(o.level + 1, Math.min(g.top, o.level + 1 + (int) shoreRise(shore - a)));
            g.wet = true;
            if (g.top <= o.level + 2) g.sand = true;
            g.caveCeil = Math.min(g.caveCeil, o.level - 9);
            g.wetFloor = Math.min(g.wetFloor, o.level - 6);
        }
    }

    double raggedAmp() { return raggedAmp; }

    /** True only where there is land on any seed: closer to the middle than the deepest bay (a cheap first test). */
    boolean surelyLand(double x, double z) {
        if (blobs.length > 0 || shape == IslandShapePreset.CRESCENT_MOON) return false;
        double d = mainR * (1 - 1.2 * edgeAmp) - raggedAmp - 5;
        return d > 0 && x * x + z * z < d * d;
    }

    boolean touchesVoid(int x, int z) {
        return !landAt(x + 1, z) || !landAt(x - 1, z) || !landAt(x, z + 1) || !landAt(x, z - 1);
    }

    // ================================================================== features
    private double treeChance(BlockPalette p) {
        if (p.treeChance <= 0 || treeDensity <= 0) return 0;
        return Math.min(0.92, p.treeChance * 2 * treeDensity + 0.3 * Math.max(0, treeDensity - 0.5));
    }

    private Feat feat(int cellX, int cellZ) {
        long k = ((long) cellX << 32) ^ (cellZ & 0xFFFFFFFFL);
        Feat f = featCache.get(k);
        if (f == null) {
            f = computeFeat(cellX, cellZ);
            Feat prev = featCache.putIfAbsent(k, f);
            if (prev != null) f = prev;
        }
        return f;
    }

    private Feat computeFeat(int cellX, int cellZ) {
        boolean anyTrees = treeDensity > 0;
        if (!anyTrees && boulderChance <= 0) return Feat.NONE;
        long h = Noise.hash(seed ^ 0x7EF, cellX, cellZ);
        int tx = cellX * TREE_CELL + 2 + (int) ((h & 0xFF) % (TREE_CELL - 4));
        int tz = cellZ * TREE_CELL + 2 + (int) (((h >>> 8) & 0xFF) % (TREE_CELL - 4));
        if (Math.hypot(tx - spawnX, tz - spawnZ) < clearR) return Feat.NONE;
        if (extras.containsKey(key(tx, tz))) return Feat.NONE;
        if (nearRuin(tx, tz, 3)) return Feat.NONE;
        Ground g = eval(tx, tz);
        if (!g.land || g.wet || g.plaza || g.ravine || g.t < (v17 ? 0.06 : 0.12) || (g.top < g.natural - 2 && !g.shore)) return Feat.NONE;
        double roll = Noise.random01(seed ^ 0x7EE, cellX, cellZ);
        if (land != null && (land.mouthNear(tx, tz, 4) || land.rockNear(tx, tz, 1.5))) return Feat.NONE;
        double tc = treeChance(g.pal);
        if (v4) tc = Math.min(0.95, tc * forestMask(tx, tz));
        if (roll < tc && g.pal.trunk > 0) {
            int height, leafRadius;
            switch (g.pal.treeStyle) {
                case CONE -> { height = 7 + (int) ((h >>> 16) % 5); leafRadius = 3; }
                case PALM -> { height = 6 + (int) ((h >>> 16) % 3); leafRadius = 3; }
                case TALL -> { height = 8 + (int) ((h >>> 16) % 5); leafRadius = 3; }
                case GIANT -> { height = 16 + (int) ((h >>> 16) % 8); leafRadius = 3; }
                case BAMBOO -> { height = 9 + (int) ((h >>> 16) % 6); leafRadius = 1; }
                case CAP -> { height = 5 + (int) ((h >>> 16) % 6); leafRadius = 2 + (int) ((h >>> 24) % 2); }
                default -> { height = 5 + (int) ((h >>> 16) % 3); leafRadius = 2 + (int) ((h >>> 24) % 2); }
            }
            boolean own = g.pal.treeStyle.ordinal() >= BlockPalette.TreeStyle.GIANT.ordinal();   // these come in their own sizes
            if (v4 && !own) {
                int sz = (int) ((h >>> 32) % 10);
                if (sz < 2) { height += 3; leafRadius = Math.max(leafRadius, 3); }
                else if (sz > 7) height = Math.max(4, height - 2);
            }
            return new Feat(new Tree(tx, tz, g.top, Math.min(height, own ? 24 : MAX_TREE_HEIGHT),
                    Math.min(leafRadius, MAX_LEAF_RADIUS), g.pal), null);
        }
        if (Noise.random01(seed ^ 0xB0D, cellX, cellZ) < boulderChance && g.pal.decor.boulder > 0) {
            double r = 1.3 + 2.2 * Noise.random01(seed ^ 0xB0E, cellX, cellZ);
            int moss = g.pal.decor.lush ? g.pal.decor.boulderMossy : g.pal.decor.boulder;
            return new Feat(null, new Boulder(tx + 0.5, tz + 0.5, g.top, r, g.pal.decor.boulder, moss));
        }
        return Feat.NONE;
    }

    boolean nearRuin(double x, double z, double pad) {
        for (double[] r : ruinSites) if (Math.hypot(r[0] - x, r[1] - z) < r[2] + pad) return true;
        return false;
    }

    /** 0.15 in clearings .. 1.65 in forests. */
    private double forestMask(int x, int z) {
        double n = forestN.fbm(x / 70.0, z / 70.0, 3);
        return 0.15 + 1.5 * smooth(Math.clamp((n - 0.36) / 0.3, 0, 1));
    }

    private int naturalAt(int x, int z) {
        Ground n = new Ground();
        shape(x, z, n);
        return n.land ? naturalTop(x, z, n) : Integer.MIN_VALUE;
    }

    /** V4 surface: bare rock on steep ground, loose gravel on medium slopes, patches, thin soil at the rim. */
    private void looksV4(int x, int z, Ground g, Col c, boolean underFluid) {
        BlockPalette.Decor dc = g.pal.decor;
        if (g.toEdge < 7) c.dirtDepth = Math.min(c.dirtDepth, 1 + (int) (g.toEdge / 2.5));
        c.veins = v27 && g.toEdge < 6;
        if (land != null && ravinesActive && !g.wet && !g.plaza && !underFluid && c.top < g.natural - 1) {
            double cut = land.ravineAt(x, z);
            if (cut > 0.02) {   // Pull #18: bare rock on the walls, loose gravel in patches on the floor
                boolean floor = cut > 0.97;
                if (!floor) {
                    c.surfaceId = g.pal.stone;
                    c.dirtDepth = 0;
                    c.rocky = true;
                } else if (dc.gravel > 0 && patchN.fbm(x / 9.0, z / 9.0, 2) > 0.5) {
                    c.surfaceId = dc.gravel;
                    c.rocky = true;
                }
                return;
            }
        }
        if (g.surfaceOverride > 0 || g.sand || underFluid || g.plaza || (c.top < g.natural - 1 && !g.shore)) return;
        double slope = 0;
        int[][] nb = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] d : nb) {
            int h = naturalAt(x + d[0], z + d[1]);
            if (h != Integer.MIN_VALUE) slope = Math.max(slope, Math.abs(h - g.natural));
        }
        if (ravinesActive) {
            double here = ravine(x, z);
            for (int[] d : nb) slope = Math.max(slope, Math.abs(ravine(x + d[0], z + d[1]) - here) * 40);
        }
        double jit = Noise.random01(seed ^ 0x5C0, x, z);
        double rockAt = g.lift > 6 ? 1.9 : 2.6;
        if (slope + jit * 0.9 > rockAt + 0.45) {
            c.surfaceId = dc.lush && dc.mossRock > 0 && jit < 0.3 && g.lift < 20 ? dc.mossRock : g.pal.stone;
            c.dirtDepth = 0;
            c.rocky = true;
        } else if (slope + jit > rockAt && dc.gravel > 0) {
            c.surfaceId = dc.gravel;
            c.dirtDepth = Math.min(c.dirtDepth, 2);
            c.rocky = true;
        } else {
            double pn = patchN.fbm(x / 23.0 + 410, z / 23.0 - 170, 2);
            if (dc.grassAlt > 0 && c.surfaceId == g.pal.surface && pn > 0.62) c.surfaceId = dc.grassAlt;
            else if (dc.gravel > 0 && pn < 0.15 && jit < 0.6) {
                c.surfaceId = dc.gravel;
                c.rocky = true;
            }
        }
        double snowLine = baseTop + mountainAmp * 0.62 + 10 * (depthN.fbm(x / 25.0, z / 25.0, 2) - 0.5);
        if (mountainAmp >= 60 && g.natural > snowLine && snowOk(g.pal)) {
            c.surfaceId = snow();
            c.rocky = true;
        }
    }

    /**
     * V5 meadows: a low-frequency mask picks meadow areas; inside them tall grass is scattered and
     * wildflowers grow in small clusters, one colour per cluster. Only on the biome's own surface
     * (grass, or snow / sand for the few fitting grasses). Returns 0 for "nothing here".
     */
    private int meadowV5(int x, int z, Ground g, Col c, BlockPalette.Decor dc) {
        if (dc.meadowGrass.length == 0 && dc.meadowFlowers.length == 0) return 0;
        if (c.surfaceId != g.pal.surface && (dc.grassAlt <= 0 || c.surfaceId != dc.grassAlt)) return 0;
        double mask = floraN.fbm(x / 60.0 + 913, z / 60.0 - 377, 2);
        if (mask < 0.5) return 0;
        double w = Math.min(1, (mask - 0.5) / 0.3);                 // 0 at the meadow rim, 1 in its heart
        double dens = 0.4 + 0.6 * s.floraDensity();
        double r = Noise.random01(seed ^ 0x3EAD0L, x, z);
        if (dc.meadowFlowers.length > 0) {
            double cluster = floraN.fbm(x / 7.0 - 211, z / 7.0 + 157, 2);
            if (cluster > 0.6 && r < (0.12 + 0.3 * w) * dens) {
                long cell = Noise.hash(seed ^ 0xF70C0L, Math.floorDiv(x, 9), Math.floorDiv(z, 9));
                return dc.meadowFlowers[(int) ((cell >>> 1) % dc.meadowFlowers.length)];
            }
        }
        if (dc.meadowGrass.length > 0 && r < (0.06 + 0.18 * w) * dens) {
            return dc.meadowGrass[(int) ((Noise.hash(seed ^ 0x6A55L, x, z) >>> 1) % dc.meadowGrass.length)];
        }
        return 0;
    }

    /** V4 hanging things: short roots and vines under the rim, single rock drips further in. {id, length, tip}. */
    @Nullable
    private int[] hangV4(int x, int z, Ground g, BlockPalette.Decor dc) {
        double r = Noise.random01(seed ^ 0x4A9, x, z);
        long h = Noise.hash(seed ^ 0x4AA, x, z);
        IslandSettings.HangingFlora m = s.hangingFlora();
        if (g.t < 0.22) {
            if (m == IslandSettings.HangingFlora.NONE) return null;
            boolean lush = m == IslandSettings.HangingFlora.LUSH_ROOTS_AND_SPORES;
            if (r >= (lush ? 0.09 : 0.04) * (1 - g.t * 3)) return null;
            int id = lush && (h & 1) == 0 ? dc.roots : dc.vine;
            if (id <= 0) id = dc.roots;
            if (id <= 0) return null;
            int len = 1 + (int) ((h >>> 4) % (lush ? 5 : 4));
            int tip = lush && dc.hangTip > 0 && ((h >>> 9) & 3) == 0 ? dc.hangTip : 0;
            return new int[]{id, len, tip};
        }
        if (dc.drip <= 0 || r >= 0.003) return null;
        return new int[]{((h >>> 5) & 3) == 0 ? dc.dripLarge : dc.drip, 1, 0};
    }

    private int hangingLength(int x, int z) {
        IslandSettings.HangingFlora m = s.hangingFlora();
        if (m == IslandSettings.HangingFlora.NONE) return 0;
        boolean lush = m == IslandSettings.HangingFlora.LUSH_ROOTS_AND_SPORES;
        double r = Noise.random01(seed ^ 0x4A9, x, z);
        if (r >= (lush ? 0.13 : 0.035)) return 0;
        long h = Noise.hash(seed ^ 0x4AA, x, z);
        return lush ? 2 + (int) (h % 8) : 1 + (int) (h % 4);
    }

    // ================================================================== public column API
    @Nullable
    Col column(int wx, int wz) {
        int x = wx - ox, z = wz - oz;
        if (!inBounds(x, z)) return null;
        Extra e = extras.get(key(x, z));
        Ground g = eval(x, z);
        List<Tree> trees = List.of();
        List<Boulder> boulders = List.of();
        int cellX = Math.floorDiv(x, TREE_CELL), cellZ = Math.floorDiv(z, TREE_CELL);
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                Feat f = feat(cellX + i, cellZ + j);
                if (f.tree != null) {
                    Tree t = f.tree;
                    if (Math.abs(t.x - x) <= t.leafRadius && Math.abs(t.z - z) <= t.leafRadius) {
                        if (trees.isEmpty()) trees = new ArrayList<>(2);
                        trees.add(t);
                    }
                } else if (f.boulder != null) {
                    Boulder b = f.boulder;
                    if (Math.abs(b.x - 0.5 - x) <= b.r + 0.5 && Math.abs(b.z - 0.5 - z) <= b.r + 0.5) {
                        if (boulders.isEmpty()) boulders = new ArrayList<>(2);
                        boulders.add(b);
                    }
                }
            }
        }
        List<LandV18.Rock> rocks = List.of();
        if (land != null) {
            for (Tree t : land.ringTrees) {
                if (Math.abs(t.x - x) <= t.leafRadius && Math.abs(t.z - z) <= t.leafRadius) {
                    if (trees.isEmpty()) trees = new ArrayList<>(2);
                    trees.add(t);
                }
            }
            rocks = land.rocksAt(x, z);
        }
        if (!g.land && e == null && trees.isEmpty() && boulders.isEmpty() && rocks.isEmpty()) return null;

        Col c = new Col();
        c.rocks = rocks;
        c.extra = e;
        c.trees = trees;
        c.boulders = boulders;
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        if (g.land) {
            c.terrain = true;
            c.pal = g.pal;
            c.top = g.top;
            c.dirtDepth = 4 + (int) Math.round(4 * depthN.fbm(x / 17.0 + 300, z / 17.0 - 300, 2));
            c.bottom = g.bottom;
            if (e != null && e.forceBottom < c.bottom) c.bottom = Math.max(FLOOR_Y, e.forceBottom);
            c.deepFrom = c.bottom + Math.max(1, (c.top - c.bottom) / 3);
            boolean underFluid = g.fluidHi >= g.fluidLo;
            BlockPalette.Decor dc = g.pal.decor;
            if (g.surfaceOverride > 0) c.surfaceId = g.surfaceOverride;
            else if (g.sand) c.surfaceId = dc.sand;
            else if (underFluid) c.surfaceId = (g.altFluid ? altLava : lava) ? g.pal.stone : dc.waterFloor;
            else c.surfaceId = g.pal.surface;
            if (c.surfaceId <= 0) c.surfaceId = g.pal.surface;
            c.strataOff = (int) Math.round(10 * strataN.fbm(x / 45.0, z / 45.0, 2));
            if (v4) {
                looksV4(x, z, g, c, underFluid);
            } else if (g.lift > 6 && g.surfaceOverride <= 0 && !g.sand && !underFluid && c.top >= g.natural - 1) {
                // Bare rock on steep mountain slopes, snow on the tallest peaks.
                Ground gx = new Ground(), gz = new Ground();
                shape(x + 1, z, gx);
                shape(x, z + 1, gz);
                double slope = Math.max(Math.abs(naturalTop(x + 1, z, gx) - g.natural),
                        Math.abs(naturalTop(x, z + 1, gz) - g.natural));
                double jitter = Noise.random01(seed ^ 0x5C0, x, z);
                if (slope + jitter * 0.8 > 1.9) {
                    c.surfaceId = g.pal.stone;
                    c.dirtDepth = 0;
                    c.rocky = true;
                }
                double snowLine = baseTop + mountainAmp * 0.62 + 10 * (depthN.fbm(x / 25.0, z / 25.0, 2) - 0.5);
                if (mountainAmp >= 60 && g.natural > snowLine && snowOk(g.pal)) {
                    c.surfaceId = snow();
                    c.rocky = true;
                }
            }
            c.fluidLo = g.fluidLo;
            c.fluidHi = g.fluidHi;
            if (g.altFluid) c.fluidId = altFluid;
            if (iceId > 0 && underFluid) c.iceY = g.fluidHi;
            double spawnD = Math.hypot(x - spawnX, z - spawnZ);
            if (s.caves() != IslandSettings.Caves.NONE && (e == null || !e.noCaves)
                    && spawnD > (land != null ? Math.max(NO_CAVES_NEAR_SPAWN, plazaR + 9) : NO_CAVES_NEAR_SPAWN) && g.t > 0.05) {
                if (cavesV6) {
                    cavesV6(x, z, g, c, e, trees, boulders, spawnD);
                } else {
                    int crust = s.caves() == IslandSettings.Caves.SPARSE_CAVERNS ? 6 : 4;
                    c.caveHi = Math.min(g.caveCeil, c.top - crust);
                    c.caveLo = c.bottom + 3;
                    c.caves = c.caveHi > c.caveLo;
                }
                // batch 11: cave pools in patches; the fluid range covers the cave so fluidAt is asked there
                if (cavePools && c.caves && fluid > 0 && poolPatch(x, z)) {
                    if (c.fluidHi < c.fluidLo) { c.fluidLo = c.caveLo + 1; c.fluidHi = c.caveHi; c.cavePoolOnly = true; }
                    else { c.fluidLo = Math.min(c.fluidLo, c.caveLo + 1); c.fluidHi = Math.max(c.fluidHi, c.caveHi); }
                    c.cavePool = true;
                }
            }
            if (land != null) {
                c.cuts = land.cuts(x, z, c.top, c.bottom);
                if (c.cuts != null) {
                    for (int i = 1; i < c.cuts.length; i += 2) if (c.cuts[i] >= c.top) c.entrance = true;
                }
                if (!c.entrance && !g.plaza && !g.wet && land.mouthNear(x, z, 1.6 + 1.2 * Noise.random01(seed ^ 0x18D1L, x, z))) {
                    c.surfaceId = g.pal.decor.mossRock > 0 && Noise.random01(seed ^ 0x18D2L, x, z) < 0.3 ? g.pal.decor.mossRock : g.pal.stone;
                    c.dirtDepth = 0;   // a rim of bare rock, so the mouth is easy to spot
                    c.rocky = true;
                }
            }
            boolean decorOk = (e == null || !e.noDecor) && !g.plaza && !g.wet && !underFluid;
            if (land != null) {
                if (g.plaza && (e == null || !e.noDecor)) c.floraId = land.plazaPlant(x, z, dc);
                else if (decorOk && !c.rocky && spawnD > 2.5 && (c.top >= g.natural - 2 || g.shore || g.ravine)
                        && (c.surfaceId == g.pal.surface || dc.grassAlt > 0 && c.surfaceId == dc.grassAlt)) {
                    c.floraId = land.plantAt(x, z, g, dc);
                }
            }
            if (land == null && v5 && decorOk && !c.rocky && s.floraDensity() > 0 && spawnD > 2.5 && (c.top >= g.natural - 2 || g.shore)) {
                c.floraId = meadowV5(x, z, g, c, dc);
            }
            if (land == null && c.floraId <= 0 && decorOk && !c.rocky && s.floraDensity() > 0 && dc.flora.length > 0 && spawnD > 2.5 && (c.top >= g.natural - 2 || g.shore)) {
                double patch = floraN.fbm(x / 18.0, z / 18.0, 2);
                double p = s.floraDensity() * 0.5 * (0.4 + patch);
                if (Noise.random01(seed ^ 0xF10, x, z) < p) {
                    c.floraId = dc.flora[(int) ((Noise.hash(seed ^ 0xF11, x, z) >>> 1) % dc.flora.length)];
                }
            }
            if (c.entrance) c.floraId = 0;   // nothing floating over a cave mouth
            int[] hv = v4 && !c.openBelow && !(v21 && thinBelow(x, z, c)) && (e == null || !e.noDecor) && c.bottom - 1 > FLOOR_Y && g.t > 0.02
                    ? land != null ? land.hang(x, z, g.t, dc) : hangV4(x, z, g, dc) : null;
            if (hv != null) {
                c.hangId = hv[0];
                c.hangHi = c.bottom - 1;
                c.hangLo = Math.max(FLOOR_Y, c.bottom - hv[1]);
                c.hangTip = c.hangHi > c.hangLo ? hv[2] : 0;
                lo = Math.min(lo, c.hangLo);
            }
            int hang = !v4 && !c.openBelow && (e == null || !e.noDecor) ? hangingLength(x, z) : 0;
            if (hang > 0 && c.bottom - 1 > FLOOR_Y && g.t > 0.02) {
                boolean lushHang = s.hangingFlora() == IslandSettings.HangingFlora.LUSH_ROOTS_AND_SPORES;
                long h = Noise.hash(seed ^ 0x4AB, x, z);
                int id = lushHang && (h & 3) != 0 ? dc.roots : dc.vine;
                if (id <= 0) id = dc.roots;
                if (id > 0) {
                    c.hangId = id;
                    c.hangHi = c.bottom - 1;
                    c.hangLo = Math.max(FLOOR_Y, c.bottom - hang);
                    if (lushHang && dc.hangTip > 0 && ((h >>> 3) & 1) == 0 && c.hangHi > c.hangLo) c.hangTip = dc.hangTip;
                    lo = Math.min(lo, c.hangLo);
                }
            }
            lo = Math.min(lo, c.bottom);
            hi = Math.max(hi, c.top + (c.floraId > 0 ? 1 : 0));
            if (c.fluidHi >= c.fluidLo) hi = Math.max(hi, c.fluidHi);
        }
        if (e != null) {
            for (int i = 0; i < e.spans.length; i += 5) {
                lo = Math.min(lo, e.spans[i]);
                hi = Math.max(hi, e.spans[i + 1]);
            }
            for (int i = 0; i < e.points.length; i += 2) {
                lo = Math.min(lo, e.points[i]);
                hi = Math.max(hi, e.points[i]);
            }
            if (e.fluidHi >= e.fluidLo) {
                if (c.fluidHi < c.fluidLo) { c.fluidLo = e.fluidLo; c.fluidHi = e.fluidHi; }
                else { c.fluidLo = Math.min(c.fluidLo, e.fluidLo); c.fluidHi = Math.max(c.fluidHi, e.fluidHi); }
                lo = Math.min(lo, e.fluidLo);
                hi = Math.max(hi, e.fluidHi);
            }
        }
        for (Tree t : trees) {
            lo = Math.min(lo, t.baseY + 1);
            hi = Math.max(hi, t.baseY + t.height + t.leafRadius);
        }
        for (Boulder b : boulders) {
            lo = Math.min(lo, b.y - 1);
            hi = Math.max(hi, b.y + (int) Math.ceil(b.r * 0.75));
        }
        for (LandV18.Rock b : rocks) {
            lo = Math.min(lo, g.land ? Math.max(b.low(), c.bottom) : b.low());
            hi = Math.max(hi, b.top());
        }
        if (lo > hi) return null;
        c.minY = Math.max(FLOOR_Y, lo);
        c.maxY = hi;
        return c;
    }

    /**
     * Pull #27: thin copper-colored veins with glowing crystals that wind through the rock near the edge, in patches along the
     * cliffs. Red sandstone, not copper ore: sky islands never give ore. 0 = no vein here.
     */
    private int vein(int x, int y, int z) {
        if (depthN.fbm(x / 34.0 + 71, z / 34.0 - 35, 2) < 0.52) return 0;
        double a = Math.abs(depthN.value3(x / 12.0 + 9, y / 8.0, z / 12.0 - 4) - 0.5);
        if (a > 0.05) return 0;
        return a < 0.028 && Noise.random01(seed ^ 0x27C1L, x >> 1, y >> 1, z >> 1) < 0.14 ? veinCrystal : veinRock;
    }

    int blockAt(int wx, int y, int wz, Col c) {
        int x = wx - ox, z = wz - oz;
        Extra e = c.extra;
        if (e != null) {
            int[] pts = e.points;
            for (int i = 0; i < pts.length; i += 2) if (pts[i] == y) return pts[i + 1];
        }
        if (c.terrain && y >= c.bottom && y <= c.top) {
            if (y == c.top) return c.entrance ? 0 : c.surfaceId;
            if (y <= c.poreHi) return 0;
            if (cutAt(y, c)) return y > c.top - 9 ? 0 : caveDecor(x, y, z, c);   // Pull #18: nothing in the way near the mouth
            if (caveAt(x, y, z, c)) return caveDecor(x, y, z, c);
            if (y >= c.top - c.dirtDepth) return c.pal.subsurface;
            if (caveAt(x, y + 1, z, c)) {
                int floor = caveFloorBlock(x, y, z, c);
                if (floor > 0) return floor;
            }
            // No ores on sky islands: ore resources are mined in the portal world.
            if (c.veins) {
                int vein = vein(x, y, z);
                if (vein > 0) return vein;
            }
            // Wavy strata bands: mostly stone up high, mostly deep stone towards the tip.
            int band = Math.floorDiv(y + c.strataOff, 5);
            int k = Math.floorMod(band * 7 + (band >> 2), 5);
            if (y < c.deepFrom) return k == 0 ? c.pal.stone : c.pal.deepStone;
            return k == 0 || k == 3 && y < c.top - 12 ? c.pal.deepStone : c.pal.stone;
        }
        if (c.iceY > 0 && y == c.iceY) return iceId;   // Pull #19: frozen water
        if (e != null) {
            int[] sp = e.spans;
            for (int i = 0; i < sp.length; i += 5) {
                if (y >= sp[i] && y <= sp[i + 1]) {
                    int hiY = sp[i + 1];
                    return y == hiY ? sp[i + 2] : y >= hiY - 2 ? sp[i + 3] : sp[i + 4];
                }
            }
        }
        for (Tree t : c.trees) {
            int rel = y - t.baseY;
            if (x == t.x && z == t.z && rel >= 1 && rel <= t.height) return t.pal.trunk;
            if (t.pal.leaves != 0 && inLeaves(t, x, y, z)) return t.pal.leaves;
        }
        for (Boulder b : c.boulders) {
            double dx = x + 0.5 - b.x, dz = z + 0.5 - b.z, dy = y + 0.5 - (b.y + 0.3);
            double ry = b.r * 0.75;
            double v = (dx * dx + dz * dz) / (b.r * b.r) + dy * dy / (ry * ry);
            if (v <= 1 - 0.25 * Noise.random01(seed ^ 0xB0F, x, y, z)) {
                return Noise.random01(seed ^ 0xB10, x, y, z) < 0.35 ? b.mossId : b.id;
            }
        }
        for (LandV18.Rock b : c.rocks) {
            if (y < b.low() || y > b.top() || c.terrain && y < c.bottom) continue;
            int id = land.rockBlock(b, x, y, z);
            if (id > 0) return id;
        }
        if (c.floraId > 0 && y == c.top + 1) return c.floraId;
        if (y >= c.hangLo && y <= c.hangHi) return y == c.hangLo && c.hangTip > 0 ? c.hangTip : c.hangId;
        return 0;
    }

    // ------------------------------------------------------------------ cave decor (batch 9)

    /** Pull #18: true if a cave entrance cuts through this block. */
    private static boolean cutAt(int y, Col c) {
        int[] k = c.cuts;
        if (k == null) return false;
        for (int i = 0; i < k.length; i += 2) if (y >= k[i] && y <= k[i + 1]) return true;
        return false;
    }

    /** True if (island-local) y is cave air inside the rock body (not a pore, not the surface). */
    private boolean caveAt(int x, int y, int z, Col c) {
        if (cutAt(y, c)) return y < c.top;
        if (!c.caves || y <= c.caveLo || y < c.bottom || y >= c.top) return false;
        boolean[] m = c.caveMask;
        if (m == null) {
            int lo = Math.max(c.caveLo + 1, c.bottom);
            int n = Math.max(0, c.top - lo);
            boolean[] built = new boolean[n];
            for (int i = 0; i < n; i++) {
                int yy = lo + i;
                built[i] = cavesV6 ? caveV6(x, yy, z, c) : yy < c.caveHi && cave(x, yy, z);
            }
            // Pull #21: with holes underneath, a cave can leave a chip of rock one or two blocks thin under it, cut off
            // from the island. Such a chip goes, so nothing floats there.
            if (v21 && holes && lo == c.bottom && n > CHIP) {
                for (int i = CHIP; i > 0; i--) {
                    if (!built[i]) continue;
                    Arrays.fill(built, 0, i, true);
                    break;
                }
            }
            c.maskLo = lo;
            c.caveMask = built;
            m = built;
        }
        int i = y - c.maskLo;
        return i >= 0 && i < m.length && m[i];
    }

    /** Pull #21: rock this thin under a cave is taken away where the underside may have holes. */
    private static final int CHIP = 2;

    /** Pull #21: true if a cave runs right above the underside here, so a hanging plant would hang on a chip of rock. */
    private boolean thinBelow(int x, int z, Col c) {
        for (int y = c.bottom; y <= c.bottom + 4 && y < c.top; y++) if (caveAt(x, y, z, c)) return true;
        return false;
    }

    /** True if y is solid ground of this column (rock, soil or the surface, not a cave, pore or mouth). */
    private boolean solidAt(int x, int y, int z, Col c) {
        if (!c.terrain || y < c.bottom || y > c.top) return false;
        if (y == c.top) return !c.entrance;
        return y > c.poreHi && !caveAt(x, y, z, c);
    }

    /**
     * What fills a cave-air block: mostly air, with survival-style decor in patches. On the floor:
     * mushrooms, small crystals, stalagmites, loose rocks and now and then a glowing piece that lights
     * the cave a little. On the ceiling: stalactites.
     */
    private int caveDecor(int x, int y, int z, Col c) {
        BlockPalette.Decor dc = c.pal.decor;
        if (dc == null) return 0;
        // clusters: decor gathers in some parts of a cave and leaves others bare
        double patch = caveN.fbm3(x / 11.0 + 31.7, y / 9.0, z / 11.0 - 17.3, 2);
        double r = Noise.random01(seed ^ 0xCA7E, x, y, z);
        if (solidAt(x, y - 1, z, c) && y - 1 >= c.bottom) {
            if (dc.caveGlow > 0 && r < 0.012 + 0.02 * Math.max(0, patch - 0.45)) return dc.caveGlow;
            if (dc.caveFloor.length > 0 && r < 0.03 + 0.18 * Math.max(0, patch - 0.5)) {
                int k = (int) (Noise.random01(seed ^ 0xCA7F, x, y, z) * dc.caveFloor.length);
                return dc.caveFloor[Math.min(k, dc.caveFloor.length - 1)];
            }
            return 0;
        }
        if (solidAt(x, y + 1, z, c) && !solidAt(x, y - 1, z, c)) {
            if (r < 0.04 + 0.16 * Math.max(0, patch - 0.5)) {
                boolean big = dc.dripLarge > 0 && !solidAt(x, y - 2, z, c) && Noise.random01(seed ^ 0xCA80, x, y, z) < 0.25;
                int id = big ? dc.dripLarge : dc.drip;
                if (id > 0) return id;
            }
        }
        return 0;
    }

    /** Rock under cave air: gravel and (in green biomes) mossy stone in patches, or 0 to keep the rock. */
    private int caveFloorBlock(int x, int y, int z, Col c) {
        BlockPalette.Decor dc = c.pal.decor;
        if (dc == null) return 0;
        double patch = caveN.fbm3(x / 9.0 - 5.1, y / 6.0, z / 9.0 + 12.9, 2);
        if (patch > 0.62 && dc.gravel > 0) return dc.gravel;
        if (patch < 0.36 && dc.lush && dc.mossRock > 0) return dc.mossRock;
        return 0;
    }

    int fluidAt(int x, int y, int z, Col c) {
        if (fluid <= 0 || y < c.fluidLo || y > c.fluidHi) return 0;
        // Pull #17: x and z are world positions here, but the cave shapes work in island positions. Without this a
        // copy of an island could get slightly different caves, depending on where in the sky it was built.
        // Pull #21: only since Pull #17. Older islands keep the caves they were made with, down to the last pool.
        int ix = v17 ? x - ox : x, iz = v17 ? z - oz : z;
        if (cutAt(y, c)) return 0;   // Pull #18: entrances slope, so a pool there would run down them
        if (c.cavePool && caveAt(ix, y, iz, c)) {
            // one block deep, only where the cave floor is right below (rock under, air here)
            return !caveAt(ix, y - 1, iz, c) && y - 1 >= c.bottom && blockAt(x, y, z, c) == 0 ? fluid : 0;
        }
        return blockAt(x, y, z, c) == 0 && !c.cavePoolOnly ? c.fluidId > 0 ? c.fluidId : fluid : 0;
    }

    /** Batch 11: about 1 in 6 cave columns, in clusters, hold a pool. */
    private boolean poolPatch(int x, int z) {
        return caveN.fbm(x / 14.0 + 71.3, z / 14.0 - 23.9, 2) > 0.64;
    }

    private boolean cave(int x, int y, int z) {
        if (s.caves() == IslandSettings.Caves.SPARSE_CAVERNS) {
            return caveN.fbm3(x / 26.0, y / 14.0, z / 26.0, 2) > 0.70;
        }
        return caveN.fbm3(x / 10.0, y / 8.0, z / 10.0, 2) > 0.62
                || hollowN.fbm3(x / 34.0, y / 18.0, z / 34.0, 2) > 0.66;
    }

    // ------------------------------------------------------------------ V6 caves
    /** Where the closed-underside check samples the neighbours' undersides (4 straight, 4 diagonal). */
    private static final int[][] SEAL = {{4, 0}, {-4, 0}, {0, 4}, {0, -4}, {3, 3}, {3, -3}, {-3, 3}, {-3, -3}};

    /** Sets the V6 cave bounds of one land column (island-local x, z). */
    private void cavesV6(int x, int z, Ground g, Col c, @Nullable Extra e, List<Tree> trees, List<Boulder> boulders,
                         double spawnD) {
        boolean swiss = s.caves() == IslandSettings.Caves.SWISS_CHEESE_HOLLOW;
        c.caveHi = Math.min(g.caveCeil, c.top - (swiss ? 4 : 5));   // caverns stay under this
        c.tunnelHi = c.caveHi;
        if (holes) {
            c.caveLo = c.bottom - 1;   // tunnels and caverns may cut right through the underside
        } else {
            // Closed shell: stay a few blocks above this column's underside and its neighbours' (the
            // underside is a slope, so a cave just above our own bottom could open sideways).
            int lo = c.bottom;
            for (int[] d : SEAL) {
                Ground n = eval(x + d[0], z + d[1]);
                if (!n.land) return;   // too close to the rim
                lo = Math.max(lo, n.bottom);
            }
            c.caveLo = lo + 3;
        }
        // A few cave mouths: in some areas tunnels may reach the surface (dry, open ground only).
        // Pull #18: entrances are planned one by one instead (cave entrances slider).
        if (land == null && !g.wet && !g.plaza && g.caveCeil == Integer.MAX_VALUE && e == null && boulders.isEmpty()
                && spawnD > NO_CAVES_NEAR_SPAWN + 8 && g.toEdge > 6
                && mouthN.fbm(x / 64.0, z / 64.0, 2) > (swiss ? 0.60 : 0.64)) {
            boolean trunk = false;
            for (Tree t : trees) if (t.x == x && t.z == z) { trunk = true; break; }
            if (!trunk) {
                c.tunnelHi = c.top + 1;
                c.entrance = cavesV9 ? tunnelV9(x, c.top, z) : tunnel(x, c.top, z);
            }
        }
        c.caves = Math.max(c.caveHi, c.tunnelHi) > c.caveLo + 1;
        if (holes && swiss && g.t > 0.12 && g.t < 0.85) c.poreHi = pore(x, z, c);
        c.openBelow = holes && (c.poreHi >= c.bottom || (c.caves && caveV6(x, c.bottom, z, c)));
    }

    private boolean caveV6(int x, int y, int z, Col c) {
        if (cavesV9) return caveV9(x, y, z, c);
        if (y < c.tunnelHi && tunnel(x, y, z)) return true;
        if (y >= c.caveHi) return false;
        if (cavern(x, y, z)) return true;
        // Swiss cheese: plus lots of small bubbles
        return s.caves() == IslandSettings.Caves.SWISS_CHEESE_HOLLOW && caveN.fbm3(x / 9.0, y / 7.0, z / 9.0, 2) > 0.64;
    }

    /**
     * Long winding tunnels: where two independent noise fields are both close to 0.5 (the crossing
     * line of two surfaces). Squashed vertically so they run mostly level, ~4-7 wide, ~3-5 tall.
     */
    private boolean tunnel(int x, int y, int z) {
        boolean swiss = s.caves() == IslandSettings.Caves.SWISS_CHEESE_HOLLOW;
        double ts = swiss ? 32 : 40, ys = ts * 0.75, w = swiss ? 0.063 : 0.045;
        double a = tunA.fbm3(x / ts, y / ys, z / ts, 2) - 0.5;
        if (Math.abs(a) >= w) return false;
        double b = tunB.fbm3(x / ts, y / ys, z / ts, 2) - 0.5;
        return a * a + b * b < w * w;
    }

    // ------------------------------------------------------------------ V9 caves (batch 9)
    // Closer to the survival world's caves: tunnels meander (domain warp), squeeze down and open up
    // along their length, chambers are flatter and lumpier, and Swiss cheese is a second, tighter
    // tunnel network instead of round bubbles, so it reads as a maze of passages, not scattered holes.

    private boolean caveV9(int x, int y, int z, Col c) {
        if (y >= c.tunnelHi && y >= c.caveHi) return false;
        double[] w = warp(x, y, z);
        if (y < c.tunnelHi && tunnelV9(w, y)) return true;
        if (y >= c.caveHi) return false;
        boolean swiss = s.caves() == IslandSettings.Caves.SWISS_CHEESE_HOLLOW;
        double cs = swiss ? 30 : 36;
        // chambers: squashed (flatter floors and ceilings), three octaves for lumpy walls
        return cavernN.fbm3(w[0] / cs, y / (cs * 0.42), w[1] / cs, 3) > (swiss ? 0.69 : 0.72);
    }

    /** Meandering tunnels of changing width (one network, two with Swiss cheese). */
    boolean tunnelV9(int x, int y, int z) {
        return tunnelV9(warp(x, y, z), y);
    }

    private boolean tunnelV9(double[] w, int y) {
        boolean swiss = s.caves() == IslandSettings.Caves.SWISS_CHEESE_HOLLOW;
        // 0.55x (squeezes) to 1.65x (wide halls) of the base width, changing slowly along the tunnel
        double wf = 0.55 + 1.1 * widthN.fbm3(w[0] / 36.0, y / 24.0, w[1] / 36.0, 2);
        if (crossing(tunA, tunB, w[0], y, w[1], swiss ? 36 : 42, (swiss ? 0.056 : 0.050) * wf)) return true;
        return swiss && crossing(tunC, tunD, w[0] + 101.0, y, w[1] - 57.0, 27, 0.054 * wf);
    }

    /** Horizontal meander offsets (x, z) for a block, up to about 8 blocks. */
    private double[] warp(int x, int y, int z) {
        double wx = x + 16 * (caveWarpN.fbm3(x / 52.0, y / 40.0, z / 52.0, 2) - 0.5);
        double wz = z + 16 * (caveWarpN.fbm3(x / 52.0 + 71.3, y / 40.0, z / 52.0 - 33.1, 2) - 0.5);
        return new double[]{wx, wz};
    }

    /** Where two noise fields both sit near 0.5: a winding line (tunnel), squashed to run mostly level. */
    private static boolean crossing(Noise na, Noise nb, double x, double y, double z, double ts, double w) {
        double ys = ts * 0.7;
        double a = na.fbm3(x / ts, y / ys, z / ts, 2) - 0.5;
        if (Math.abs(a) >= w) return false;
        double b = nb.fbm3(x / ts, y / ys, z / ts, 2) - 0.5;
        return a * a + b * b < w * w;
    }

    /** Big rooms the tunnels run into (rarer on 'A few caverns'). */
    private boolean cavern(int x, int y, int z) {
        boolean swiss = s.caves() == IslandSettings.Caves.SWISS_CHEESE_HOLLOW;
        double cs = swiss ? 30 : 38;
        return cavernN.fbm3(x / cs, y / (cs * 0.5), z / cs, 2) > (swiss ? 0.70 : 0.74);
    }

    /** Swiss cheese pores: round shafts from the underside up into the rock (top y, or MIN_VALUE). */
    private int pore(int x, int z, Col c) {
        final double cs = 12;
        int gx = Math.floorDiv(x, (int) cs), gz = Math.floorDiv(z, (int) cs);
        double best = 0;
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                long h = Noise.hash(seed ^ 0x9043L, gx + i, gz + j);
                if (((h >>> 40) & 0xFFFF) / 65536.0 >= 0.55) continue;
                double px = (gx + i + (h & 0xFF) / 256.0) * cs;
                double pz = (gz + j + ((h >>> 8) & 0xFF) / 256.0) * cs;
                double rad = 1.6 + 1.8 * ((h >>> 16) & 0xFF) / 256.0;
                double len = 10 + 24 * ((h >>> 24) & 0xFF) / 256.0;
                double q = Math.hypot(x - px, z - pz) / rad;
                if (q >= 1) continue;
                best = Math.max(best, len * Math.sqrt(1 - q * q));   // domed top
            }
        }
        if (best < 1) return Integer.MIN_VALUE;
        int hi = Math.min(c.top - 6, c.bottom + (int) Math.round(best));
        return hi >= c.bottom ? hi : Integer.MIN_VALUE;
    }

    private static boolean inLeaves(Tree t, int x, int y, int z) {
        int dx = x - t.x;
        int dz = z - t.z;
        int topY = t.baseY + t.height;
        switch (t.pal.treeStyle) {
            case CONE -> {
                int fromTop = topY + 1 - y;
                int coneHeight = t.height - 1;
                if (fromTop < 0 || fromTop > coneHeight) return false;
                double r = 0.5 + (t.leafRadius + 0.5) * fromTop / (double) coneHeight;
                return dx * dx + dz * dz <= r * r && !(dx == 0 && dz == 0 && y <= topY);
            }
            case PALM -> {
                if (y != topY && y != topY + 1) return false;
                int r = y == topY ? t.leafRadius : 1;
                return (dx == 0 || dz == 0 || Math.abs(dx) == Math.abs(dz)) && Math.max(Math.abs(dx), Math.abs(dz)) <= r
                        && !(dx == 0 && dz == 0 && y == topY);
            }
            case GIANT -> {   // a bare lower trunk, then a narrow cone in tiers
                int fromTop = topY + 1 - y, crown = t.height * 3 / 5;
                if (fromTop < 0 || fromTop > crown) return false;
                double r = Math.min(t.leafRadius + 0.5, 0.6 + 3.2 * fromTop / crown) - (fromTop % 3 == 0 ? 1 : 0);
                return dx * dx + dz * dz <= r * r && !(dx == 0 && dz == 0 && y <= topY);
            }
            case BAMBOO -> {   // tufts up the cane, and one on top
                if (dx == 0 && dz == 0) return y == topY + 1;
                if (Math.abs(dx) + Math.abs(dz) != 1) return false;
                int fromTop = topY - y;
                return fromTop >= 0 && fromTop < t.height - 3 && (fromTop < 2 || Math.floorMod(fromTop * 5 + dx * 3 + dz * 7 + t.x, 4) == 0);
            }
            case CAP -> {   // a mushroom: a round cap with a rim that hangs down one block
                int dy = y - topY;
                double d2 = dx * dx + dz * dz, r = t.leafRadius + 0.4;
                if (dy == 1) return d2 <= (r - 1) * (r - 1);
                if (dy == 0) return d2 <= r * r && !(dx == 0 && dz == 0);
                return dy == -1 && d2 <= r * r && d2 > (r - 1) * (r - 1);
            }
            default -> {
                int dy = y - topY;
                double r = t.leafRadius + 0.5;
                if (dx * dx + dy * dy * 1.6 + dz * dz > r * r) return false;
                return !(dx == 0 && dz == 0 && y <= topY);
            }
        }
    }

    private boolean snowOk(BlockPalette p) {
        CuratedBiome b = p.biome;
        return b != CuratedBiome.DESERT_OASIS && b != CuratedBiome.VOLCANIC_DEVASTATED && b != CuratedBiome.WHITE_BEACH
                && b != CuratedBiome.BADLANDS && b != CuratedBiome.CHARRED_FOREST && b != CuratedBiome.PETRIFIED_FOREST;
    }

    private int snow() {
        if (snowId < 0) {
            int id = BlockPalette.id("Soil_Snow", "Snow");
            snowId = id > 0 ? id : primary.stone;
        }
        return snowId;
    }

    private static double smooth(double v) {
        double t = Math.clamp(v, 0.0, 1.0);
        return t * t * (3 - 2 * t);
    }

    // ================================================================== debug (tests only)
    /** Debug: main terrain top or Integer.MIN_VALUE, plus flags; used by offline tests. */
    int[] debugGround(int wx, int wz) {
        int x = wx - ox, z = wz - oz;
        Ground g = eval(x, z);
        return new int[]{g.land ? 1 : 0, g.top, g.bottom, g.fluidLo, g.fluidHi, g.wet ? 1 : 0, g.ravine ? 1 : 0, g.plaza ? 1 : 0};
    }

    @Nullable WaterV19 water() { return water; }
    double debugEdge(int wx, int wz) { return eval(wx - ox, wz - oz).toEdge; }
    int satelliteCount() { return sats.length; }
    int basinCount() { return basins.length; }
    int pondCount() { return ponds.length; }
    int extraColumns() { return extras.size(); }
    int ruinCount() { return ruinSites.size(); }
    @Nullable LandV18 land() { return land; }
    int[] spawnLocal() { return new int[]{spawnX, spawnZ, plazaY, (int) plazaR}; }
    int archCount() { return archCount; }
}
