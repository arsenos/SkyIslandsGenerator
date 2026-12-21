package com.skyislands.market;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The stall layout on the market island: a square lattice of size x size stalls with a gap between them,
 * lined up on the plaza centre. Lattice cells inside the plaza clearance or too near the island's edge are
 * skipped; the rest are numbered by distance from the plaza (stall #1 is the closest) up to maxStalls.
 * Immutable; a stall is found from a block column in O(1) (the build rule calls this for every block event).
 */
final class StallGrid {

    final String plotId;
    final int originX, originZ, size, pitch;
    /** index -> lattice cell {i, j} */
    private final List<int[]> cells;
    private final Map<Long, Integer> byCell;

    private StallGrid(String plotId, int originX, int originZ, int size, int pitch, List<int[]> cells) {
        this.plotId = plotId;
        this.originX = originX;
        this.originZ = originZ;
        this.size = size;
        this.pitch = pitch;
        this.cells = List.copyOf(cells);
        Map<Long, Integer> m = new HashMap<>();
        for (int k = 0; k < cells.size(); k++) m.put(key(cells.get(k)[0], cells.get(k)[1]), k);
        this.byCell = m;
    }

    private static long key(int i, int j) {
        return ((long) i << 32) ^ (j & 0xffffffffL);
    }

    /**
     * @param ox       plaza centre X (the island's spawn point)
     * @param oz       plaza centre Z
     * @param islandCx island centre X (edge test)
     * @param islandCz island centre Z
     * @param width    island width
     */
    @Nonnull
    static StallGrid layout(String plotId, int ox, int oz, int islandCx, int islandCz, int width, MarketConfig cfg) {
        int size = cfg.stallSize;
        int pitch = size + cfg.stallGap;
        double usable = width / 2.0 - cfg.edgeMargin;
        int range = (int) Math.ceil((width / 2.0 + Math.hypot(ox - islandCx, oz - islandCz)) / pitch) + 1;
        List<int[]> found = new ArrayList<>();
        for (int i = -range; i <= range; i++) {
            for (int j = -range; j <= range; j++) {
                int minX = ox + i * pitch - size / 2, minZ = oz + j * pitch - size / 2;
                int maxX = minX + size - 1, maxZ = minZ + size - 1;
                // plaza clearance: the stall's square must not touch the square around the plaza centre
                int c = cfg.plazaClearance;
                if (maxX >= ox - c && minX <= ox + c && maxZ >= oz - c && minZ <= oz + c) continue;
                if (!inside(minX, minZ, islandCx, islandCz, usable) || !inside(maxX, minZ, islandCx, islandCz, usable)
                        || !inside(minX, maxZ, islandCx, islandCz, usable) || !inside(maxX, maxZ, islandCx, islandCz, usable)) continue;
                found.add(new int[]{i, j});
            }
        }
        found.sort(Comparator.<int[]>comparingDouble(a -> Math.hypot(a[0], a[1]))
                .thenComparingInt(a -> a[1]).thenComparingInt(a -> a[0]));
        if (found.size() > cfg.maxStalls) found = new ArrayList<>(found.subList(0, cfg.maxStalls));
        return new StallGrid(plotId, ox, oz, size, pitch, found);
    }

    private static boolean inside(int x, int z, int cx, int cz, double r) {
        return Math.hypot(x - cx, z - cz) <= r;
    }

    int count() {
        return cells.size();
    }

    /** Stall index holding block column (x, z), or -1 (path, plaza, outside). */
    int indexAt(int x, int z) {
        int rx = x - originX + size / 2, rz = z - originZ + size / 2;
        int i = Math.floorDiv(rx, pitch), j = Math.floorDiv(rz, pitch);
        if (rx - i * pitch >= size || rz - j * pitch >= size) return -1;
        Integer k = byCell.get(key(i, j));
        return k == null ? -1 : k;
    }

    /** {minX, minZ, maxX, maxZ} inclusive. */
    @Nonnull
    int[] bounds(int index) {
        int[] c = cells.get(index);
        int minX = originX + c[0] * pitch - size / 2, minZ = originZ + c[1] * pitch - size / 2;
        return new int[]{minX, minZ, minX + size - 1, minZ + size - 1};
    }

    /** Centre of the stall in block coordinates (x + 0.5 style double). */
    @Nonnull
    double[] centre(int index) {
        int[] b = bounds(index);
        return new double[]{(b[0] + b[2] + 1) / 2.0, (b[1] + b[3] + 1) / 2.0};
    }

    /** Distance (blocks) from (x, z) to the nearest point of the stall; 0 inside. */
    double distance(int index, double x, double z) {
        int[] b = bounds(index);
        double dx = Math.max(0, Math.max(b[0] - x, x - (b[2] + 1)));
        double dz = Math.max(0, Math.max(b[1] - z, z - (b[3] + 1)));
        return Math.hypot(dx, dz);
    }

    boolean sameAs(StallGrid o) {
        return o != null && o.plotId.equals(plotId) && o.originX == originX && o.originZ == originZ
                && o.size == size && o.pitch == pitch && o.cells.size() == cells.size();
    }
}
