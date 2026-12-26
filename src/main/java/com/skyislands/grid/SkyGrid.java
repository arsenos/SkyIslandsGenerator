package com.skyislands.grid;

/** Layout constants for the shared sky. The volatile ones are overridden from config.json (see SkyConfig). Islands snap to a grid of 100-block tiles. */
public final class SkyGrid {
    public static final int TILE_SIZE = 100;
    /** Hard cap for any island. */
    public static final int MAX_ISLAND_WIDTH = 3000;
    /** Biggest width for NEW islands of players, whatever their rank (Pull #37: 1400, before 1000). Old, bigger islands keep their size via MAX_ISLAND_WIDTH. */
    public static final int MAX_NEW_ISLAND_WIDTH = 1400;
    /** Admins (ops / skyislands.unlimited) may create up to this; config adminMaxWidth. */
    public static volatile int ADMIN_MAX_ISLAND_WIDTH = 3000;
    /** Cap for islands players create themselves (building is done live, so bigger = slower). */
    public static volatile int MAX_PLAYER_ISLAND_WIDTH = 500;
    public static final int MIN_ISLAND_WIDTH = 60;
    /** How many islands a normal player may own. Players with the unlimited permission ignore this. */
    public static volatile int MAX_ISLANDS_PER_PLAYER = 3;
    /** Permission node that lifts the island limit (operators usually have every permission). */
    public static final String UNLIMITED_PERMISSION = "skyislands.unlimited";
    public static final int MIN_COORD = -100_000;
    public static final int MAX_COORD = 100_000;
    /**
     * Minimum open sky between the EDGES of two islands (config bufferBlocksPerSide, default 200). Each
     * island's real extent (see {@link #reach}) is padded by this once, not twice: two neighbours are
     * always at least this many blocks apart, edge to edge.
     */
    public static volatile int BUFFER_BLOCKS_PER_SIDE = 200;
    /**
     * How far past width/2 an island's blocks can reach (edge noise, leaves). The world generator never
     * places blocks beyond this: IslandRegistry.plotsTouching only offers chunks within width/2 + this,
     * and CreatorTerrain's bounds are width/2 + 15.
     */
    public static final int EDGE_MARGIN = 16;
    /** Spiral step for placing new islands (spec: 500-block grid). */
    public static final int PLACEMENT_STEP = 500;
    public static final int WATERFALL_MAX_DROP = 30;
    public static final int DEFAULT_ISLAND_WIDTH = 300;
    /** When no width is given, a random width in this range is picked (rounded to 10 blocks). */
    public static volatile int RANDOM_WIDTH_MIN = 300;
    public static volatile int RANDOM_WIDTH_MAX = 500;
    public static final int DEFAULT_STARTER_WIDTH = 400;
    public static final int STARTER_ELEVATION_Y = 110;
    /** Surface height range for new player islands (world height is 320). */
    public static final int MIN_ISLAND_TOP_Y = 105;
    public static final int MAX_ISLAND_TOP_Y = 111;
    /** Island undersides never reach below this, so a fall has a long way to go before the void. */
    public static final int MIN_ISLAND_BOTTOM_Y = 60;
    /** World height is fixed at 320 by the server; grass tops out near Y 119 (base 111 + hills), leaving 200+ blocks to build up. */
    public static final int WORLD_MAX_Y = 319;
    /**
     * Islands created from this time on get the V7 terrain (slopes beside water, no sheer walls). Set by
     * SkyConfig from config.json "terrainV7SinceMillis", which is filled in the first time the server
     * runs this version. Long.MAX_VALUE (no island gets it) until then, e.g. in the preview tools.
     */
    public static volatile long TERRAIN_V7_SINCE_MILLIS = Long.MAX_VALUE;
    /**
     * Islands created from this time on get the V9 caves (meandering tunnels of changing width, flatter
     * chambers, Swiss cheese = a second tunnel network instead of round bubbles). Set by SkyConfig from
     * config.json "cavesV9SinceMillis", filled in the first time the server runs batch 9.
     */
    public static volatile long CAVES_V9_SINCE_MILLIS = Long.MAX_VALUE;
    /** Batch 11: islands created from this time on get small water/lava pools in their caves. */
    public static volatile long CAVE_POOLS_SINCE_MILLIS = Long.MAX_VALUE;
    /**
     * Pull #17: islands created from this time on get the V17 shapes (cluster of many small islands, wide cone
     * underneath, second biome patterns that always show, up to 50 mini-islands). Set by SkyConfig from config.json
     * "terrainV17SinceMillis", filled in the first time the server runs Pull #17. Older islands keep their shape.
     */
    public static volatile long TERRAIN_V17_SINCE_MILLIS = Long.MAX_VALUE;
    /**
     * Pull #18: islands created from this time on use the new land options (mountains, ravines, cave entrances,
     * boulders, grass and flower patches, hanging plants, spawn areas). Set by SkyConfig from config.json
     * "terrainV18SinceMillis", filled in the first time the server runs Pull #18. Older islands keep their shape.
     */
    public static volatile long TERRAIN_V18_SINCE_MILLIS = Long.MAX_VALUE;
    /**
     * Pull #19: islands created from this time on use the new water (rivers, lakes, ponds and sea together), the biome mix
     * amount and the new structures. Set by SkyConfig from config.json "terrainV19SinceMillis", filled in the first time
     * the server runs Pull #19. Older islands keep their shape.
     */
    public static volatile long TERRAIN_V19_SINCE_MILLIS = Long.MAX_VALUE;
    /**
     * Pull #21: islands created from this time on get rivers, lakes and ponds that differ from each other, and the cave,
     * ruin and hanging plant fixes. Set by SkyConfig from config.json "terrainV21SinceMillis", filled in the first time the
     * server runs Pull #21. Older islands keep their shape.
     */
    public static volatile long TERRAIN_V21_SINCE_MILLIS = Long.MAX_VALUE;
    /**
     * Pull #27: islands created from this time on can have Clockwork towers and giant gears, and have copper-colored veins
     * with crystals in their cliffs. Set by SkyConfig from config.json "terrainV27SinceMillis", filled in the first time the
     * server runs Pull #27. Older islands keep their shape.
     */
    public static volatile long TERRAIN_V27_SINCE_MILLIS = Long.MAX_VALUE;
    /** Islands created before this time (2026-12-18 02:25 UTC) keep their original deep-underside shape. */
    public static final long LEGACY_SHAPE_CUTOFF_MILLIS = 1797560700_000L;

    private SkyGrid() {}

    public static int worldToTile(int worldCoord) {
        return Math.floorDiv(worldCoord, TILE_SIZE);
    }

    public static int footprintTilesForWidth(int islandWidth) {
        int clampedWidth = Math.max(1, Math.min(islandWidth, MAX_ISLAND_WIDTH));
        return Math.max(1, (int) Math.ceil((double) clampedWidth / TILE_SIZE));
    }

    /** Half-size of the square an island of this width can really occupy around its centre (blocks). */
    public static int reach(int islandWidth) {
        return islandWidth / 2 + EDGE_MARGIN;
    }

    public static int tileMinWorld(int tileIndex) {
        return tileIndex * TILE_SIZE;
    }
}
