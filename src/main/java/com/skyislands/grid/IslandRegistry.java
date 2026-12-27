package com.skyislands.grid;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;

/**
 * Every island in the sky, plus the spiral placement that decides where a new one goes.
 * Thread-safe. Calls the change listener (used to save to disk) after every change.
 */
public class IslandRegistry {

    public static final String STARTER_ID = "starter-0-0";

    private final List<IslandPlot> plots = new ArrayList<>();
    /** Fixed buffer for tests; -1 = use SkyGrid.BUFFER_BLOCKS_PER_SIDE (from config). */
    private final int fixedBuffer;
    @Nullable
    private volatile Runnable changeListener;

    public IslandRegistry() {
        this.fixedBuffer = -1;
    }

    public IslandRegistry(int bufferBlocks) {
        this.fixedBuffer = Math.max(0, bufferBlocks);
    }

    /** Pull #58: new islands go as close to this one as they can: the lobby, wherever it is now. */
    private volatile String centreId = STARTER_ID;

    public void centreOn(@Nonnull String plotId) {
        centreId = plotId;
    }

    private int buffer() {
        return fixedBuffer >= 0 ? fixedBuffer : SkyGrid.BUFFER_BLOCKS_PER_SIDE;
    }

    public void setChangeListener(@Nullable Runnable listener) {
        this.changeListener = listener;
    }

    private void changed() {
        Runnable listener = changeListener;
        if (listener != null) {
            listener.run();
        }
    }

    /** Replaces the whole content (used when loading from disk). Does not fire the listener. */
    public synchronized void loadAll(@Nonnull Collection<IslandPlot> loaded) {
        plots.clear();
        plots.addAll(loaded);
    }

    public void register(@Nonnull IslandPlot plot) {
        Objects.requireNonNull(plot, "plot");
        synchronized (this) {
            plots.add(plot);
        }
        changed();
    }

    /** Islands being cleared after /island delete. They still reserve their spot until removed. */
    public static final java.util.Set<String> DELETING = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Removes a plot for good (after its blocks were cleared). */
    public void remove(@Nonnull String plotId) {
        synchronized (this) {
            plots.removeIf(p -> p.id().equals(plotId));
        }
        DELETING.remove(plotId);
        changed();
    }

    public void replace(@Nonnull IslandPlot plot) {
        synchronized (this) {
            for (int i = 0; i < plots.size(); i++) {
                if (plots.get(i).id().equals(plot.id())) {
                    plots.set(i, plot);
                    break;
                }
            }
        }
        changed();
    }

    @Nonnull
    public synchronized List<IslandPlot> allPlots() {
        return List.copyOf(plots);
    }

    @Nullable
    public synchronized IslandPlot findPlotAtTile(int tileX, int tileZ) {
        for (IslandPlot plot : plots) {
            if (plot.containsTile(tileX, tileZ)) {
                return plot;
            }
        }
        return null;
    }

    @Nonnull
    public synchronized Optional<IslandPlot> findById(@Nonnull String id) {
        return plots.stream().filter(p -> p.id().equals(id)).findFirst();
    }

    @Nonnull
    public synchronized Optional<IslandPlot> findByOwner(@Nonnull String ownerUuid) {
        return plots.stream().filter(p -> p.ownerUuid().equals(ownerUuid) && Realms.current(p)).findFirst();
    }

    /** All of a player's islands, oldest first (so island #1 is always their first one). */
    @Nonnull
    public synchronized List<IslandPlot> findAllByOwner(@Nonnull String ownerUuid) {
        // only the current sky world's islands (old worlds' islands stay there and don't count)
        return plots.stream().filter(p -> p.ownerUuid().equals(ownerUuid) && !DELETING.contains(p.id()) && Realms.current(p))
                .sorted(java.util.Comparator.comparingLong(IslandPlot::createdAtMillis)).toList();
    }

    @Nonnull
    public synchronized Optional<IslandPlot> findByOwnerName(@Nonnull String name) {
        return plots.stream()
                .filter(p -> !p.isStarter() && p.ownerName().equalsIgnoreCase(name) && Realms.current(p))
                .findFirst();
    }

    @Nonnull
    public synchronized IslandPlot starter() {
        ensureStarterPlot();
        return findById(STARTER_ID).orElseThrow();
    }

    public void ensureStarterPlot() {
        synchronized (this) {
            for (IslandPlot p : plots) {
                if (p.id().equals(STARTER_ID)) {
                    return;
                }
            }
            int width = SkyGrid.DEFAULT_STARTER_WIDTH;
            int footprintTiles = SkyGrid.footprintTilesForWidth(width);
            int origin = -footprintTiles / 2;
            plots.add(0, new IslandPlot(STARTER_ID, IslandPlot.SYSTEM_OWNER, "Starter Lobby",
                    origin, origin, footprintTiles, width, SkyGrid.STARTER_ELEVATION_Y,
                    20251218L, IslandShapePreset.ROUND, CuratedBiome.EMERALD_FOREST, null,
                    HydrologyMode.NONE, null, true, System.currentTimeMillis(), null));
        }
        changed();
    }

    /**
     * Finds the closest free spot to the lobby (spiralling outward one tile at a time) and claims it.
     */
    @Nonnull
    public IslandPlot createAndRegisterPlot(
            @Nonnull String id,
            @Nonnull String ownerUuid,
            @Nonnull String ownerName,
            int requestedWidth,
            @Nonnull CuratedBiome biome,
            long seed
    ) {
        // Quick create (/island create): random natural settings with this width and biome, never the
        // flat legacy defaults (rows of trees on a flat lawn).
        IslandSettings.Builder b = IslandSettings.random(new java.util.Random(seed), requestedWidth, requestedWidth).toBuilder();
        b.width = requestedWidth;
        b.primaryBiome = biome;
        return createAndRegisterPlot(id, ownerUuid, ownerName, requestedWidth, biome, seed, b.build().normalized());
    }

    /** Same, with full creator settings (width/biome/elevation are taken from the settings when given). */
    @Nonnull
    public IslandPlot createAndRegisterPlot(
            @Nonnull String id,
            @Nonnull String ownerUuid,
            @Nonnull String ownerName,
            int requestedWidth,
            @Nonnull CuratedBiome biome,
            long seed,
            @Nullable IslandSettings settings
    ) {
        if (settings != null) {
            settings = settings.normalized();
            requestedWidth = settings.width();
            biome = settings.primaryBiome();
        }
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(ownerUuid, "ownerUuid");
        ensureStarterPlot();

        IslandPlot plot;
        synchronized (this) {
            int width = Math.clamp(requestedWidth, SkyGrid.MIN_ISLAND_WIDTH, SkyGrid.ADMIN_MAX_ISLAND_WIDTH);
            int footprintTiles = SkyGrid.footprintTilesForWidth(width);
            int spanBlocks = footprintTiles * SkyGrid.TILE_SIZE;
            int maxRing = SkyGrid.MAX_COORD / SkyGrid.PLACEMENT_STEP;

            // Pull #14 (item 13): a tight clockwise spiral from the lobby on the 100-block tile grid (the old rings on
            // the 500-block grid left big gaps between islands)
            int[] origin = null;
            int[] spot = closestFreeSpotLocked(width, List.of());
            if (spot != null) origin = tryCandidateAtBlock(spot[0], spot[1], spanBlocks, width, plots);
            for (int ring = 0; ring <= maxRing && origin == null; ring++) {   // fallback: the old search
                origin = searchRing(ring, spanBlocks, width);
            }
            if (origin == null) {
                throw new IllegalStateException("The sky is full: no room for a " + width + " block island");
            }

            // Vary the height a little so the skyline isn't perfectly flat.
            int topY = settings != null ? settings.topElevationY() : IslandSettings.ELEVATION_MIN
                    + new Random(seed).nextInt(Math.max(1, IslandSettings.ELEVATION_MAX - IslandSettings.ELEVATION_MIN + 1));
            IslandSettings stored = settings != null
                    ? settings.toBuilder().build() : null;
            if (stored != null) {
                IslandSettings.Builder b = stored.toBuilder();
                b.width = width;
                stored = b.build();
            }
            plot = new IslandPlot(id, ownerUuid, ownerName, origin[0], origin[1], footprintTiles, width, topY,
                    seed, stored != null ? stored.shape() : IslandShapePreset.ROUND, biome,
                    stored != null ? stored.secondaryBiome() : null,
                    stored != null ? stored.hydrology() : HydrologyMode.NONE, null, false,
                    System.currentTimeMillis(), stored, origin[2], origin[3]);
            plots.add(plot);
        }
        changed();
        return plot;
    }

    /**
     * Pull #14 (item 13): the free spot for a {@code width}-wide island found first on a clockwise square spiral
     * (east, south, west, north, legs 1, 1, 2, 2, 3, 3...) from the Starter Lobby's centre, in 100-block steps, so
     * islands pack close around spawn with only the normal gap between them. Returns the island's centre in
     * blocks, or null when nothing fits within the search.
     */
    @Nullable
    public synchronized int[] closestFreeSpot(int width) {
        return closestFreeSpotLocked(width, List.of());
    }

    /**
     * Pull #21: the same, leaving out the spots already shown ({x, z} each) and the ones that would mostly overlap
     * them, so the map's "Closest free spot" button moves on to a really different place on every press.
     */
    @Nullable
    public synchronized int[] closestFreeSpot(int width, @Nonnull List<int[]> shown) {
        return closestFreeSpotLocked(width, shown);
    }

    private static final int SPIRAL_MAX_STEPS = 400 * 400;

    @Nullable
    private int[] closestFreeSpotLocked(int width, List<int[]> shown) {
        width = Math.clamp(width, SkyGrid.MIN_ISLAND_WIDTH, SkyGrid.ADMIN_MAX_ISLAND_WIDTH);
        int spanBlocks = SkyGrid.footprintTilesForWidth(width) * SkyGrid.TILE_SIZE;
        int cx = 0, cz = 0;
        for (IslandPlot p : plots) {
            if (centreId.equals(p.id())) {
                cx = p.centerWorldX();
                cz = p.centerWorldZ();
                break;
            }
        }
        int step = SkyGrid.TILE_SIZE;
        int[][] dirs = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};   // east, south, west, north = clockwise seen from above
        int x = 0, z = 0, d = 0, leg = 1;
        // Pull #15 (item 4): the spiral alone could take a far corner of one ring before a closer spot on the next
        // ring ("sometimes it's in the wrong spot"). Now the spiral keeps going until no spot left on it can be
        // closer, and the closest free spot wins (a tie goes to the one the clockwise spiral reached first).
        int[] best = null;
        double bestD = Double.MAX_VALUE;
        for (int steps = 0; steps < SPIRAL_MAX_STEPS; ) {
            for (int twice = 0; twice < 2; twice++) {
                for (int k = 0; k < leg; k++) {
                    int ring = Math.max(Math.abs(x), Math.abs(z));
                    if (best != null && (double) (ring - 1) * step > bestD) return best;
                    int bx = cx + x * step, bz = cz + z * step;
                    if (Math.abs(bx) > SkyGrid.MAX_COORD && Math.abs(bz) > SkyGrid.MAX_COORD) return best;
                    if (!nearShown(bx, bz, width, shown) && tryCandidateAtBlock(bx, bz, spanBlocks, width, plots) != null) {
                        double dist = Math.hypot(bx - cx, bz - cz);
                        if (dist < bestD - 0.5) {
                            best = new int[]{bx, bz};
                            bestD = dist;
                        }
                    }
                    x += dirs[d][0];
                    z += dirs[d][1];
                    steps++;
                }
                d = (d + 1) % 4;
            }
            leg++;
        }
        return best;
    }

    private static boolean nearShown(int x, int z, int width, List<int[]> shown) {
        int apart = Math.max(SkyGrid.TILE_SIZE, SkyGrid.reach(width));
        for (int[] s : shown) {
            if (Math.max(Math.abs(x - s[0]), Math.abs(z - s[1])) < apart) return true;
        }
        return false;
    }

    /** True if a {@code width}-wide island may be placed centred on map cell (cellX, cellZ) (cell = PLACEMENT_STEP). */
    public synchronized boolean isCellFree(int cellX, int cellZ, int width) {
        width = Math.clamp(width, SkyGrid.MIN_ISLAND_WIDTH, SkyGrid.ADMIN_MAX_ISLAND_WIDTH);
        int spanBlocks = SkyGrid.footprintTilesForWidth(width) * SkyGrid.TILE_SIZE;
        return tryCandidate(cellX, cellZ, spanBlocks, width) != null;
    }

    /**
     * Claims the spot the player picked on the map. Re-checks under the lock (two players may click the
     * same spot); returns null if it is no longer free. Settings are required (width comes from them).
     */
    @Nullable
    public IslandPlot createAndRegisterPlotAt(
            @Nonnull String id,
            @Nonnull String ownerUuid,
            @Nonnull String ownerName,
            long seed,
            @Nonnull IslandSettings settings,
            int cellX,
            int cellZ
    ) {
        settings = settings.normalized();
        ensureStarterPlot();
        IslandPlot plot;
        synchronized (this) {
            int width = Math.clamp(settings.width(), SkyGrid.MIN_ISLAND_WIDTH, SkyGrid.ADMIN_MAX_ISLAND_WIDTH);
            int footprintTiles = SkyGrid.footprintTilesForWidth(width);
            int[] origin = tryCandidate(cellX, cellZ, footprintTiles * SkyGrid.TILE_SIZE, width);
            if (origin == null) {
                return null;
            }
            IslandSettings.Builder b = settings.toBuilder();
            b.width = width;
            IslandSettings stored = b.build();
            plot = new IslandPlot(id, ownerUuid, ownerName, origin[0], origin[1], footprintTiles, width,
                    stored.topElevationY(), seed, stored.shape(), stored.primaryBiome(), stored.secondaryBiome(),
                    stored.hydrology(), null, false, System.currentTimeMillis(), stored, origin[2], origin[3]);
            plots.add(plot);
        }
        changed();
        return plot;
    }

    /** Plots whose (rough, square) bounds touch the given block rectangle. */
    @Nonnull
    public synchronized List<IslandPlot> plotsTouching(int minX, int minZ, int maxX, int maxZ) {
        List<IslandPlot> out = new ArrayList<>(2);
        for (IslandPlot p : plots) {
            if (DELETING.contains(p.id())) continue; // being cleared: new chunks stay empty
            int r = SkyGrid.reach(p.islandWidth()); // + room for leaves / edge noise
            int cx = p.centerWorldX(), cz = p.centerWorldZ();
            if (cx + r >= minX && cx - r <= maxX && cz + r >= minZ && cz - r <= maxZ) {
                out.add(p);
            }
        }
        return out;
    }

    /** Checks every tile on one ring of the spiral. Returns {originTileX, originTileZ} or null. */
    @Nullable
    private int[] searchRing(int ring, int spanBlocks, int width) {
        if (ring == 0) {
            return tryCandidate(0, 0, spanBlocks, width);
        }
        for (int i = -ring; i < ring; i++) {
            int[] r;
            if ((r = tryCandidate(ring, i, spanBlocks, width)) != null) return r;      // east side
            if ((r = tryCandidate(-i, ring, spanBlocks, width)) != null) return r;     // south side
            if ((r = tryCandidate(-ring, -i, spanBlocks, width)) != null) return r;    // west side
            if ((r = tryCandidate(i, -ring, spanBlocks, width)) != null) return r;     // north side
        }
        return null;
    }

    @Nullable
    private int[] tryCandidate(int cellX, int cellZ, int spanBlocks, int width) {
        return tryCandidateAtBlock(cellX * SkyGrid.PLACEMENT_STEP, cellZ * SkyGrid.PLACEMENT_STEP, spanBlocks, width,
                plots);
    }

    // ------------------------------------------------------------------ block-based spots (island map)

    /** Like {@link #isCellFree} but for any block position (the map picks any block). */
    public synchronized boolean isSpotFree(int centerX, int centerZ, int width) {
        width = Math.clamp(width, SkyGrid.MIN_ISLAND_WIDTH, SkyGrid.ADMIN_MAX_ISLAND_WIDTH);
        int spanBlocks = SkyGrid.footprintTilesForWidth(width) * SkyGrid.TILE_SIZE;
        return tryCandidateAtBlock(centerX, centerZ, spanBlocks, width, plots) != null;
    }

    /**
     * {@link #isSpotFree} for a whole grid at once (one lock, only the islands near the grid are checked).
     * Result is [row][col] for the spot (colX[col], rowZ[row]).
     */
    @Nonnull
    public synchronized boolean[][] freeSpots(@Nonnull int[] colX, @Nonnull int[] rowZ, int width) {
        width = Math.clamp(width, SkyGrid.MIN_ISLAND_WIDTH, SkyGrid.ADMIN_MAX_ISLAND_WIDTH);
        int spanBlocks = SkyGrid.footprintTilesForWidth(width) * SkyGrid.TILE_SIZE;
        boolean[][] out = new boolean[rowZ.length][colX.length];
        if (colX.length == 0 || rowZ.length == 0) {
            return out;
        }
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (int x : colX) { minX = Math.min(minX, x); maxX = Math.max(maxX, x); }
        for (int z : rowZ) { minZ = Math.min(minZ, z); maxZ = Math.max(maxZ, z); }
        // Only islands that could block some spot of the grid (+ a tile to spare).
        List<IslandPlot> near = new ArrayList<>();
        for (IslandPlot p : plots) {
            if (!countsForPlacement(p)) continue;
            double reach = SkyGrid.reach(width) + SkyGrid.reach(p.islandWidth()) + buffer() + SkyGrid.TILE_SIZE;
            int cx = p.centerWorldX(), cz = p.centerWorldZ();
            if (cx + reach >= minX && cx - reach <= maxX && cz + reach >= minZ && cz - reach <= maxZ) {
                near.add(p);
            }
        }
        for (int r = 0; r < rowZ.length; r++) {
            for (int c = 0; c < colX.length; c++) {
                out[r][c] = tryCandidateAtBlock(colX[c], rowZ[r], spanBlocks, width, near) != null;
            }
        }
        return out;
    }

    /**
     * Claims an island centred exactly on the block position the player picked on the map (Pull #17: it used to
     * snap to the 100-block tiles, which put the X on another square). Re-checks under the lock; returns null if the spot is no longer free.
     */
    @Nullable
    public IslandPlot createAndRegisterPlotAtBlock(
            @Nonnull String id,
            @Nonnull String ownerUuid,
            @Nonnull String ownerName,
            long seed,
            @Nonnull IslandSettings settings,
            int centerX,
            int centerZ
    ) {
        settings = settings.normalized();
        ensureStarterPlot();
        IslandPlot plot;
        synchronized (this) {
            int width = Math.clamp(settings.width(), SkyGrid.MIN_ISLAND_WIDTH, SkyGrid.ADMIN_MAX_ISLAND_WIDTH);
            int footprintTiles = SkyGrid.footprintTilesForWidth(width);
            int[] origin = tryCandidateAtBlock(centerX, centerZ, footprintTiles * SkyGrid.TILE_SIZE, width, plots);
            if (origin == null) {
                return null;
            }
            IslandSettings.Builder b = settings.toBuilder();
            b.width = width;
            IslandSettings stored = b.build();
            plot = new IslandPlot(id, ownerUuid, ownerName, origin[0], origin[1], footprintTiles, width,
                    stored.topElevationY(), seed, stored.shape(), stored.primaryBiome(), stored.secondaryBiome(),
                    stored.hydrology(), null, false, System.currentTimeMillis(), stored, origin[2], origin[3]);
            plots.add(plot);
        }
        changed();
        return plot;
    }

    /** {originTileX, originTileZ, offsetX, offsetZ} for an island centred exactly here, or null if it can't go there. */
    @Nullable
    private int[] tryCandidateAtBlock(int centerX, int centerZ, int spanBlocks, int width,
                                      List<IslandPlot> against) {
        int originX = Math.floorDiv(centerX - spanBlocks / 2, SkyGrid.TILE_SIZE);
        int originZ = Math.floorDiv(centerZ - spanBlocks / 2, SkyGrid.TILE_SIZE);
        int alignedX = SkyGrid.tileMinWorld(originX) + spanBlocks / 2;
        int alignedZ = SkyGrid.tileMinWorld(originZ) + spanBlocks / 2;
        if (Math.abs(centerX) + spanBlocks / 2 > SkyGrid.MAX_COORD
                || Math.abs(centerZ) + spanBlocks / 2 > SkyGrid.MAX_COORD) {
            return null;
        }
        return overlapsExistingWithBuffer(centerX, centerZ, width, against) ? null
                : new int[]{originX, originZ, centerX - alignedX, centerZ - alignedZ};
    }

    /**
     * Islands that take up room in the sky world players build in now: everything in the current realm
     * (player islands, lobby, trading island, portal islands) except islands being deleted. The map draws
     * exactly these, so every red square has a visible cause.
     */
    public static boolean countsForPlacement(@Nonnull IslandPlot p) {
        return !DELETING.contains(p.id()) && Realms.current(p);
    }

    /**
     * THE placement rule (map colours, "Build here", "Closest free spot", the spiral and the server-side
     * claim all end up here): see {@link #footprintsClash}.
     */
    private boolean overlapsExistingWithBuffer(int centerX, int centerZ, int width, List<IslandPlot> against) {
        return blockerIn(centerX, centerZ, width, against) != null;
    }

    @Nullable
    private IslandPlot blockerIn(int centerX, int centerZ, int width, List<IslandPlot> against) {
        int gap = buffer();
        IslandPlot best = null;
        double bestD = Double.MAX_VALUE;
        for (IslandPlot existing : against) {
            if (!countsForPlacement(existing)) continue;
            if (footprintsClash(centerX, centerZ, width, existing.centerWorldX(), existing.centerWorldZ(),
                    existing.islandWidth(), gap)) {
                double d = Math.hypot(centerX - existing.centerWorldX(), centerZ - existing.centerWorldZ());
                if (d < bestD) {
                    best = existing;
                    bestD = d;
                }
            }
        }
        return best;
    }

    /**
     * The closest island that stops a {@code width}-wide island centred here, or
     * null if none does (the spot may still be past the edge of the sky).
     */
    @Nullable
    public synchronized IslandPlot blockerAt(int centerX, int centerZ, int width) {
        width = Math.clamp(width, SkyGrid.MIN_ISLAND_WIDTH, SkyGrid.ADMIN_MAX_ISLAND_WIDTH);
        return blockerIn(centerX, centerZ, width, plots);
    }

    /**
     * True if two islands are closer than {@code gap} blocks edge to edge. Each island occupies the square
     * centre +- {@link SkyGrid#reach} (width/2 plus the edge noise the generator can add, the real
     * maximum extent of its blocks); the squares, grown by the gap ONCE, must not overlap. Axis-aligned box
     * test, so side and corner contact count, not just the centres.
     */
    public static boolean footprintsClash(int ax, int az, int aWidth, int bx, int bz, int bWidth, int gap) {
        double need = SkyGrid.reach(aWidth) + SkyGrid.reach(bWidth) + gap;
        return Math.abs(ax - bx) < need && Math.abs(az - bz) < need;
    }
}
