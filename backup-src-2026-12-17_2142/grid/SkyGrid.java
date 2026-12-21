package com.skyislands.grid;

/** Layout constants for the shared sky. Islands snap to a grid of 100-block tiles. */
public final class SkyGrid {
    public static final int TILE_SIZE = 100;
    /** Hard cap for any island. */
    public static final int MAX_ISLAND_WIDTH = 2000;
    /** Cap for islands players create themselves (building is done live, so bigger = slower). */
    public static final int MAX_PLAYER_ISLAND_WIDTH = 800;
    public static final int MIN_ISLAND_WIDTH = 60;
    /** How many islands a normal player may own. Players with the unlimited permission ignore this. */
    public static final int MAX_ISLANDS_PER_PLAYER = 3;
    /** Permission node that lifts the island limit (operators usually have every permission). */
    public static final String UNLIMITED_PERMISSION = "skyislands.unlimited";
    public static final int MIN_COORD = -100_000;
    public static final int MAX_COORD = 100_000;
    /** Empty sky kept between two island edges. */
    public static final int BUFFER_BLOCKS_PER_SIDE = 100;
    public static final int WATERFALL_MAX_DROP = 30;
    public static final int DEFAULT_ISLAND_WIDTH = 300;
    public static final int DEFAULT_STARTER_WIDTH = 400;
    public static final int STARTER_ELEVATION_Y = 210;
    /** Surface height range for new player islands (world height is 320). */
    public static final int MIN_ISLAND_TOP_Y = 195;
    public static final int MAX_ISLAND_TOP_Y = 230;
    /** Island undersides never reach below this, so a fall has a long way to go before the void. */
    public static final int MIN_ISLAND_BOTTOM_Y = 100;

    private SkyGrid() {}

    public static int worldToTile(int worldCoord) {
        return Math.floorDiv(worldCoord, TILE_SIZE);
    }

    public static int footprintTilesForWidth(int islandWidth) {
        int clampedWidth = Math.max(1, Math.min(islandWidth, MAX_ISLAND_WIDTH));
        return Math.max(1, (int) Math.ceil((double) clampedWidth / TILE_SIZE));
    }

    public static int tileMinWorld(int tileIndex) {
        return tileIndex * TILE_SIZE;
    }
}
