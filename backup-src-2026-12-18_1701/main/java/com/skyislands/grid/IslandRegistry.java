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
        return plots.stream().filter(p -> p.ownerUuid().equals(ownerUuid)).findFirst();
    }

    /** All of a player's islands, oldest first (so island #1 is always their first one). */
    @Nonnull
    public synchronized List<IslandPlot> findAllByOwner(@Nonnull String ownerUuid) {
        return plots.stream().filter(p -> p.ownerUuid().equals(ownerUuid) && !DELETING.contains(p.id()))
                .sorted(java.util.Comparator.comparingLong(IslandPlot::createdAtMillis)).toList();
    }

    @Nonnull
    public synchronized Optional<IslandPlot> findByOwnerName(@Nonnull String name) {
        return plots.stream()
                .filter(p -> !p.isStarter() && p.ownerName().equalsIgnoreCase(name))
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
        return createAndRegisterPlot(id, ownerUuid, ownerName, requestedWidth, biome, seed, null);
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
            int width = Math.clamp(requestedWidth, SkyGrid.MIN_ISLAND_WIDTH, SkyGrid.MAX_ISLAND_WIDTH);
            int footprintTiles = SkyGrid.footprintTilesForWidth(width);
            int spanBlocks = footprintTiles * SkyGrid.TILE_SIZE;
            int maxRing = SkyGrid.MAX_COORD / SkyGrid.PLACEMENT_STEP;

            int[] origin = null;
            for (int ring = 0; ring <= maxRing && origin == null; ring++) {
                origin = searchRing(ring, spanBlocks, width);
            }
            if (origin == null) {
                throw new IllegalStateException("The sky is full: no room for a " + width + " block island");
            }

            // Vary the height a little so the skyline isn't perfectly flat.
            int topY = settings != null ? settings.topElevationY() : SkyGrid.MIN_ISLAND_TOP_Y
                    + new Random(seed).nextInt(SkyGrid.MAX_ISLAND_TOP_Y - SkyGrid.MIN_ISLAND_TOP_Y + 1);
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
                    System.currentTimeMillis(), stored);
            plots.add(plot);
        }
        changed();
        return plot;
    }

    /** True if a {@code width}-wide island may be placed centred on map cell (cellX, cellZ) (cell = PLACEMENT_STEP). */
    public synchronized boolean isCellFree(int cellX, int cellZ, int width) {
        width = Math.clamp(width, SkyGrid.MIN_ISLAND_WIDTH, SkyGrid.MAX_ISLAND_WIDTH);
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
            int width = Math.clamp(settings.width(), SkyGrid.MIN_ISLAND_WIDTH, SkyGrid.MAX_ISLAND_WIDTH);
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
                    stored.hydrology(), null, false, System.currentTimeMillis(), stored);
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
            int r = p.islandWidth() / 2 + 16; // + room for leaves / edge noise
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
        int centerX = cellX * SkyGrid.PLACEMENT_STEP;
        int centerZ = cellZ * SkyGrid.PLACEMENT_STEP;
        int originX = Math.floorDiv(centerX - spanBlocks / 2, SkyGrid.TILE_SIZE);
        int originZ = Math.floorDiv(centerZ - spanBlocks / 2, SkyGrid.TILE_SIZE);
        int alignedX = SkyGrid.tileMinWorld(originX) + spanBlocks / 2;
        int alignedZ = SkyGrid.tileMinWorld(originZ) + spanBlocks / 2;
        if (Math.abs(alignedX) + spanBlocks / 2 > SkyGrid.MAX_COORD
                || Math.abs(alignedZ) + spanBlocks / 2 > SkyGrid.MAX_COORD) {
            return null;
        }
        return overlapsExistingWithBuffer(alignedX, alignedZ, width) ? null : new int[]{originX, originZ};
    }

    private boolean overlapsExistingWithBuffer(int centerX, int centerZ, int width) {
        double radius = width / 2.0;
        int bufferBlocks = buffer();
        for (IslandPlot existing : plots) {
            double required = radius + existing.islandWidth() / 2.0 + bufferBlocks;
            double distance = Math.hypot(centerX - existing.centerWorldX(), centerZ - existing.centerWorldZ());
            if (distance < required) {
                return true;
            }
        }
        return false;
    }
}
