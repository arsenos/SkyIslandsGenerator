package com.skyislands.worldgen;

import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.SkyGrid;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure function from (x, y, z) to block id for one island. Used both by the world generator
 * (starter island) and by the live builder (player islands), so both look the same.
 *
 * Shape: wobbly round outline, gently hilly grass top, and a rocky underside that tapers to
 * a point, like an upside-down mountain. Trees are scattered on a jittered grid.
 */
public final class IslandShaper {

    private static final int TREE_CELL = 9;
    private static final int MAX_TREE_HEIGHT = 12;
    private static final int MAX_LEAF_RADIUS = 3;

    private final int centerX;
    private final int centerZ;
    private final double radius;
    private final int baseTopY;
    private final double hillAmplitude;
    private final double maxDepth;
    private final long seed;
    private final Noise edgeNoise;
    private final Noise hillNoise;
    private final Noise depthNoise;
    private final BlockPalette palette;
    private final ConcurrentHashMap<Long, Tree> treeCache = new ConcurrentHashMap<>();
    /** Non-null for islands made with the island creator; null = the classic shape (unchanged). */
    @Nullable
    private final CreatorTerrain creator;

    /** Info about one vertical column of the island. */
    public static final class Column {
        final boolean terrain;
        final int top;
        final int bottom;
        final int deepFrom;
        final List<Tree> trees;
        public final int minY;
        public final int maxY;
        @Nullable
        final CreatorTerrain.Col ext;

        Column(CreatorTerrain.Col ext) {
            this.terrain = false;
            this.top = 0;
            this.bottom = 0;
            this.deepFrom = 0;
            this.trees = List.of();
            this.ext = ext;
            this.minY = ext.minY;
            this.maxY = ext.maxY;
        }

        Column(boolean terrain, int top, int bottom, List<Tree> trees) {
            this.ext = null;
            this.terrain = terrain;
            this.top = top;
            this.bottom = bottom;
            this.deepFrom = bottom + Math.max(1, (top - bottom) / 3);
            this.trees = trees;
            int lo = terrain ? bottom : Integer.MAX_VALUE;
            int hi = terrain ? top : Integer.MIN_VALUE;
            for (Tree t : trees) {
                lo = Math.min(lo, t.baseY + 1);
                hi = Math.max(hi, t.baseY + t.height + t.leafRadius);
            }
            this.minY = lo;
            this.maxY = hi;
        }
    }

    record Tree(int x, int z, int baseY, int height, int leafRadius) {
        static final Tree NONE = new Tree(0, 0, 0, 0, 0);
    }

    public IslandShaper(@Nonnull IslandPlot plot) {
        this.centerX = plot.centerWorldX();
        this.centerZ = plot.centerWorldZ();
        this.radius = Math.max(8.0, plot.islandWidth() / 2.0);
        this.baseTopY = plot.topElevationY();
        this.seed = plot.seed();
        this.hillAmplitude = Math.min(14.0, radius / 12.0);
        // Islands made before the height change keep their old shape so already generated chunks
        // still line up; newer ones never dip below MIN_ISLAND_BOTTOM_Y.
        boolean legacy = plot.createdAtMillis() < SkyGrid.LEGACY_SHAPE_CUTOFF_MILLIS;
        int floorY = legacy ? 8 : SkyGrid.MIN_ISLAND_BOTTOM_Y;
        this.maxDepth = Math.max(10.0, Math.min(Math.clamp(radius * 0.55, 18.0, 110.0), baseTopY - floorY - 3.0));
        this.edgeNoise = new Noise(seed ^ 0x51ED);
        this.hillNoise = new Noise(seed ^ 0x4111);
        this.depthNoise = new Noise(seed ^ 0xDEE9);
        this.palette = BlockPalette.forBiome(plot.primaryBiome());
        this.creator = plot.settings() != null ? new CreatorTerrain(plot, plot.settings().normalized()) : null;
    }

    /** False if block assets weren't loaded yet when this was created (all ids would be 0). */
    /** Grass colour for this column (ARGB). */
    public int tintAt(@Nonnull Column c) {
        return c.ext != null && creator != null ? creator.tintOf(c.ext) : palette.tint;
    }

    public boolean isReady() { return creator != null ? creator.isReady() : palette.surface > 0; }

    public int minX() { return creator != null ? creator.minX() : (int) Math.floor(centerX - radius) - MAX_LEAF_RADIUS - 1; }
    public int maxX() { return creator != null ? creator.maxX() : (int) Math.ceil(centerX + radius) + MAX_LEAF_RADIUS + 1; }
    public int minZ() { return creator != null ? creator.minZ() : (int) Math.floor(centerZ - radius) - MAX_LEAF_RADIUS - 1; }
    public int maxZ() { return creator != null ? creator.maxZ() : (int) Math.ceil(centerZ + radius) + MAX_LEAF_RADIUS + 1; }

    /**
     * Fluid (water / lava source) at (x, y, z), or 0. Fluids are a separate layer in Hytale (FluidSection),
     * so callers place them in addition to blocks; only ever non-zero where {@link #blockAt} is 0.
     * Classic islands have no fluids.
     */
    public int fluidAt(int x, int y, int z, @Nonnull Column c) {
        return c.ext == null || creator == null ? 0 : creator.fluidAt(x, y, z, c.ext);
    }

    /** True if this column may contain fluid somewhere in minY..maxY (cheap pre-check). */
    public boolean hasFluid(@Nonnull Column c) {
        return c.ext != null && c.ext.fluidHi >= c.ext.fluidLo && creator != null && creator.fluidId() > 0;
    }

    /** The level to store with a full, still source block of the given fluid (Fluid.getMaxFluidLevel). */
    public byte fluidLevel(int fluidId) {
        return BlockPalette.fluidLevel(fluidId);
    }

    /** Distance from the centre as a fraction of the (wobbly) edge. Above 1 means outside. */
    private double edgeFraction(int x, int z) {
        double dx = x - centerX;
        double dz = z - centerZ;
        double dist = Math.sqrt(dx * dx + dz * dz);
        if (dist < 1) {
            return 0;
        }
        double ring = Math.max(3.0, radius / 35.0);
        double n = edgeNoise.fbm(dx / dist * ring + 50, dz / dist * ring + 50, 3);
        return dist / (radius * (0.80 + 0.20 * n));
    }

    /** Surface height of the terrain at (x, z), or Integer.MIN_VALUE when outside the island. */
    private int surfaceAt(int x, int z, double d) {
        if (d > 1.0) {
            return Integer.MIN_VALUE;
        }
        double t = 1.0 - d;
        double hills = (hillNoise.fbm(x / 55.0, z / 55.0, 4) - 0.35) * hillAmplitude;
        double inland = Math.min(1.0, t * 4.0);
        double rim = d > 0.9 ? (d - 0.9) * 25.0 : 0.0;
        return (int) Math.round(baseTopY + hills * inland - rim);
    }

    /** Returns null when nothing at all is placed in this column. */
    @Nullable
    public Column column(int x, int z) {
        if (creator != null) {
            CreatorTerrain.Col col = creator.column(x, z);
            return col == null ? null : new Column(col);
        }
        double d = edgeFraction(x, z);
        boolean terrain = d <= 1.0;
        int top = 0;
        int bottom = 0;
        if (terrain) {
            top = surfaceAt(x, z, d);
            double t = 1.0 - d;
            double wobble = 0.7 + 0.6 * depthNoise.fbm(x / 22.0, z / 22.0, 3);
            double depth = 3.0 + maxDepth * Math.pow(t, 1.4) * wobble;
            bottom = Math.max(2, (int) Math.round(top - depth));
        }
        List<Tree> trees = treesNear(x, z);
        if (!terrain && trees.isEmpty()) {
            return null;
        }
        return new Column(terrain, top, bottom, trees);
    }

    /** Block id at (x, y, z) for a column from {@link #column}; 0 means leave as air. */
    public int blockAt(int x, int y, int z, @Nonnull Column c) {
        if (c.ext != null) {
            return creator == null ? 0 : creator.blockAt(x, y, z, c.ext);
        }
        if (c.terrain && y <= c.top && y >= c.bottom) {
            if (y == c.top) return palette.surface;
            if (y >= c.top - 3) return palette.subsurface;
            return y < c.deepFrom ? palette.deepStone : palette.stone;
        }
        for (Tree t : c.trees) {
            int rel = y - t.baseY;
            if (x == t.x && z == t.z && rel >= 1 && rel <= t.height) {
                return palette.trunk;
            }
            if (palette.leaves != 0 && inLeaves(t, x, y, z)) {
                return palette.leaves;
            }
        }
        return 0;
    }

    private boolean inLeaves(Tree t, int x, int y, int z) {
        int dx = x - t.x;
        int dz = z - t.z;
        int topY = t.baseY + t.height;
        switch (palette.treeStyle) {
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
            default -> {
                int dy = y - topY;
                double r = t.leafRadius + 0.5;
                if (dx * dx + dy * dy * 1.6 + dz * dz > r * r) return false;
                return !(dx == 0 && dz == 0 && y <= topY);
            }
        }
    }

    private List<Tree> treesNear(int x, int z) {
        if (palette.treeChance <= 0) {
            return List.of();
        }
        int cellX = Math.floorDiv(x, TREE_CELL);
        int cellZ = Math.floorDiv(z, TREE_CELL);
        List<Tree> out = null;
        for (int cx = cellX - 1; cx <= cellX + 1; cx++) {
            for (int cz = cellZ - 1; cz <= cellZ + 1; cz++) {
                Tree t = treeInCell(cx, cz);
                if (t != Tree.NONE && Math.abs(t.x - x) <= t.leafRadius && Math.abs(t.z - z) <= t.leafRadius) {
                    if (out == null) out = new ArrayList<>(2);
                    out.add(t);
                }
            }
        }
        return out == null ? List.of() : out;
    }

    private Tree treeInCell(int cellX, int cellZ) {
        long key = ((long) cellX << 32) ^ (cellZ & 0xFFFFFFFFL);
        return treeCache.computeIfAbsent(key, k -> computeTree(cellX, cellZ));
    }

    private Tree computeTree(int cellX, int cellZ) {
        if (Noise.random01(seed ^ 0x7EE, cellX, cellZ) >= palette.treeChance) {
            return Tree.NONE;
        }
        long h = Noise.hash(seed ^ 0x7EF, cellX, cellZ);
        int tx = cellX * TREE_CELL + 2 + (int) ((h & 0xFF) % (TREE_CELL - 4));
        int tz = cellZ * TREE_CELL + 2 + (int) (((h >>> 8) & 0xFF) % (TREE_CELL - 4));
        double d = edgeFraction(tx, tz);
        // No trees right on the edge, or in the middle of the island where players spawn.
        if (d > 0.85 || Math.hypot(tx - centerX, tz - centerZ) < 6) {
            return Tree.NONE;
        }
        int base = surfaceAt(tx, tz, d);
        int height;
        int leafRadius;
        switch (palette.treeStyle) {
            case CONE -> { height = 7 + (int) ((h >>> 16) % 5); leafRadius = 3; }
            case PALM -> { height = 6 + (int) ((h >>> 16) % 3); leafRadius = 3; }
            case TALL -> { height = 8 + (int) ((h >>> 16) % 5); leafRadius = 3; }
            default -> { height = 5 + (int) ((h >>> 16) % 3); leafRadius = 2 + (int) ((h >>> 24) % 2); }
        }
        return new Tree(tx, tz, base, Math.min(height, MAX_TREE_HEIGHT), Math.min(leafRadius, MAX_LEAF_RADIUS));
    }

    /** A safe standing spot: the middle of the island, two blocks above the grass. */
    public double[] spawnPoint() {
        if (creator != null) {
            return creator.spawnPoint();
        }
        Column c = column(centerX, centerZ);
        int top = c != null && c.terrain ? c.top : baseTopY;
        return new double[]{centerX + 0.5, top + 2.0, centerZ + 0.5};
    }
}
