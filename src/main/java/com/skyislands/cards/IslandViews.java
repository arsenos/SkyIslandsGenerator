package com.skyislands.cards;

import java.awt.image.BufferedImage;
import java.util.Locale;

/**
 * Pull #22: draws an island from its blocks for the Island Card: from the top, and from the north, east, south and west
 * side. First {@link #step} samples the island into a small grid, a little at a time (a big island has millions of
 * blocks), then {@link #draw} makes the five pictures from that grid.
 *
 * <p>Plain Java on purpose (no server classes), so it can be tested outside the game.
 */
public final class IslandViews {

    public static final int WIDTH = 320, HEIGHT = 240;
    /** The grid's longest side. */
    static final int CELLS = 128;
    private static final int SKY_TOP = 0x5B8FC9, SKY_LOW = 0xCBE4F5;

    /** The island's blocks: a colour (0xRRGGBB) with any non-zero top byte, or 0 for air. */
    public interface Blocks {
        int color(int x, int y, int z);
    }

    private final Blocks blocks;
    private final int x0, y0, z0, y1, stride, nx, ny, nz;
    /** Colour per cell, 0 = air. Index (y * nz + z) * nx + x. */
    private final int[] cells;
    private int next;
    /** Pull #60: the columns, one piece of land of 32 x 32 blocks after the other, so each piece is loaded once. */
    private final int[] order;

    /** The box to look at, ends included. */
    public IslandViews(Blocks blocks, int x0, int y0, int z0, int x1, int y1, int z1) {
        this.blocks = blocks;
        this.x0 = x0;
        this.y0 = y0;
        this.z0 = z0;
        this.y1 = y1;
        this.stride = Math.max(1, (int) Math.ceil(Math.max(x1 - x0 + 1, z1 - z0 + 1) / (double) CELLS));
        this.nx = (x1 - x0) / stride + 1;
        this.ny = (y1 - y0) / stride + 1;
        this.nz = (z1 - z0) / stride + 1;
        this.cells = new int[nx * ny * nz];
        this.order = java.util.stream.IntStream.range(0, nx * nz).boxed()
                .sorted(java.util.Comparator.comparingInt((Integer c) -> blockZ(c) >> 5).thenComparingInt(c -> blockX(c) >> 5).thenComparingInt(c -> c))
                .mapToInt(Integer::intValue).toArray();
    }

    private int blockX(int column) {
        return x0 + column % nx * stride;
    }

    private int blockZ(int column) {
        return z0 + column / nx * stride;
    }

    /** The pieces of land (x >> 5, z >> 5) in the order they are looked at. */
    public java.util.List<int[]> land() {
        java.util.List<int[]> out = new java.util.ArrayList<>();
        for (int c : order) {
            int x = blockX(c) >> 5, z = blockZ(c) >> 5;
            if (out.isEmpty() || out.getLast()[0] != x || out.getLast()[1] != z) out.add(new int[]{x, z});
        }
        return out;
    }

    /** Looks at the land for about this long, to the end of this piece at most; true when the piece is done. */
    public boolean step(long nanos) {
        long end = System.nanoTime() + nanos;
        if (next >= order.length) return true;
        int px = blockX(order[next]) >> 5, pz = blockZ(order[next]) >> 5;
        while (next < order.length) {
            int cx = order[next] % nx, cz = order[next] / nx;
            int x = x0 + cx * stride, z = z0 + cz * stride;
            for (int y = y1; y >= y0; y--) {   // from the top: a cell gets its highest block, so grass wins over the dirt below
                int cell = ((y - y0) / stride * nz + cz) * nx + cx;
                if (cells[cell] != 0) {
                    y = y0 + (y - y0) / stride * stride;   // this cell has its block: on to the one below
                    continue;
                }
                cells[cell] = blocks.color(x, y, z);
            }
            next++;
            if (next >= order.length || blockX(order[next]) >> 5 != px || blockZ(order[next]) >> 5 != pz) return true;
            if ((next & 7) == 0 && System.nanoTime() >= end) return false;
        }
        return true;
    }

    /** True if nothing was found (the island isn't there). */
    public boolean empty() {
        for (int c : cells) if (c != 0) return false;
        return true;
    }

    /** 0 = from the top (north is up), 1 to 4 = from the north, east, south and west side. */
    public BufferedImage draw(int view) {
        return view == 0 ? top() : side(view);
    }

    private int at(int x, int y, int z) {
        return x < 0 || y < 0 || z < 0 || x >= nx || y >= ny || z >= nz ? 0 : cells[(y * nz + z) * nx + x];
    }

    private int highest(int x, int z) {
        for (int y = ny - 1; y >= 0; y--) if (at(x, y, z) != 0) return y;
        return -1;
    }

    private BufferedImage top() {
        int[] high = new int[nx * nz];
        for (int z = 0; z < nz; z++) for (int x = 0; x < nx; x++) high[z * nx + x] = highest(x, z);
        int[] px = new int[nx * nz];
        for (int z = 0; z < nz; z++) {
            for (int x = 0; x < nx; x++) {
                int h = high[z * nx + x];
                if (h < 0) continue;
                // light from the north west: a slope facing it is brighter
                int w = x > 0 && high[z * nx + x - 1] >= 0 ? high[z * nx + x - 1] : h;
                int n = z > 0 && high[(z - 1) * nx + x] >= 0 ? high[(z - 1) * nx + x] : h;
                px[z * nx + x] = shade(at(x, h, z), Math.clamp(1.0 + 0.09 * ((h - w) + (h - n)), 0.6, 1.3));
            }
        }
        return place(px, nx, nz);
    }

    private BufferedImage side(int view) {
        boolean alongX = view == 1 || view == 3;   // north and south: x runs across the picture
        int across = alongX ? nx : nz, deep = alongX ? nz : nx;
        int lo = ny, hi = -1;
        int[] px = new int[across * ny];
        int[] depth = new int[across * ny];
        for (int y = 0; y < ny; y++) {
            for (int a = 0; a < across; a++) {
                int i = (ny - 1 - y) * across + a;
                depth[i] = deep;
                for (int d = 0; d < deep; d++) {
                    int c = switch (view) {
                        case 1 -> at(nx - 1 - a, y, d);        // from the north, looking south: west is on the right
                        case 2 -> at(nx - 1 - d, y, nz - 1 - a);
                        case 3 -> at(a, y, nz - 1 - d);
                        default -> at(d, y, a);
                    };
                    if (c == 0) continue;
                    px[i] = c;
                    depth[i] = d;
                    lo = Math.min(lo, y);
                    hi = Math.max(hi, y);
                    break;
                }
            }
        }
        if (hi < 0) return place(new int[1], 1, 1);
        int rows = hi - lo + 1, skip = (ny - 1 - hi) * across;
        int[] out = new int[across * rows];
        for (int i = 0; i < out.length; i++) {
            int c = px[skip + i], d = depth[skip + i];
            if (c == 0) continue;
            int up = i >= across ? depth[skip + i - across] : deep;
            // ground seen edge on is lighter where the block above it is further away; far things fade into the sky
            double light = up > d + 1 ? 1.12 : up < d - 1 ? 0.72 : 0.92;
            out[i] = 0xFF000000 | mix(shade(c, light), SKY_LOW, 0.45 * d / deep);
        }
        return place(out, across, rows);
    }

    /** World map: an island without its sky, cut to its edges. The middle and the size are in blocks. */
    public record Cut(BufferedImage image, double middleX, double middleZ, int width, int height) {
    }

    private boolean raw;

    /** World map: {@link #draw}, but see-through around the island. Null when there is nothing. At most {@link #CELLS} points across. */
    public Cut cut(int view) {
        raw = true;
        try {
            BufferedImage all = draw(view);
            int l = all.getWidth(), t = all.getHeight(), r = -1, b = -1;
            for (int y = 0; y < all.getHeight(); y++) {
                for (int x = 0; x < all.getWidth(); x++) {
                    if (all.getRGB(x, y) == 0) continue;
                    l = Math.min(l, x);
                    r = Math.max(r, x);
                    t = Math.min(t, y);
                    b = Math.max(b, y);
                }
            }
            if (r < 0) return null;
            int w = r - l + 1, h = b - t + 1;
            return new Cut(all.getSubimage(l, t, w, h), x0 + (l + w / 2.0) * stride, view == 0 ? z0 + (t + h / 2.0) * stride : z0 + nz / 2.0 * stride, w * stride, h * stride);
        } finally {
            raw = false;
        }
    }

    private BufferedImage place(int[] px, int w, int h) {
        if (!raw) return onSky(px, w, h);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < w * h; i++) if (px[i] != 0) img.setRGB(i % w, i / w, px[i] | 0xFF000000);
        return img;
    }

    /** The drawing in the middle of a sky, as big as fits, pixels kept square. Empty pixels stay sky. */
    private static BufferedImage onSky(int[] px, int w, int h) {
        BufferedImage img = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        double scale = Math.min((WIDTH - 24.0) / w, (HEIGHT - 24.0) / h);
        double left = (WIDTH - w * scale) / 2, top = (HEIGHT - h * scale) / 2;
        for (int y = 0; y < HEIGHT; y++) {
            int sky = mix(SKY_TOP, SKY_LOW, y / (double) HEIGHT);
            for (int x = 0; x < WIDTH; x++) {
                int u = (int) Math.floor((x + 0.5 - left) / scale), v = (int) Math.floor((y + 0.5 - top) / scale);
                int c = u < 0 || v < 0 || u >= w || v >= h ? 0 : px[v * w + u];
                img.setRGB(x, y, c == 0 ? sky : c);
            }
        }
        return img;
    }

    /** Any picture, cut to the card's shape from the middle and made smaller or bigger to its size. */
    static BufferedImage fit(BufferedImage in, int w, int h) {
        double scale = Math.min(in.getWidth() / (double) w, in.getHeight() / (double) h);   // source pixels per pixel
        double left = (in.getWidth() - w * scale) / 2, top = (in.getHeight() - h * scale) / 2;
        int sky = SKY_LOW;
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int ax = Math.clamp((int) (left + x * scale), 0, in.getWidth() - 1), bx = Math.clamp((int) Math.ceil(left + (x + 1) * scale), ax + 1, in.getWidth());
                int ay = Math.clamp((int) (top + y * scale), 0, in.getHeight() - 1), by = Math.clamp((int) Math.ceil(top + (y + 1) * scale), ay + 1, in.getHeight());
                long r = 0, g = 0, b = 0, n = 0;
                for (int sy = ay; sy < by; sy++) {
                    for (int sx = ax; sx < bx; sx++) {
                        int c = in.getRGB(sx, sy), a = c >>> 24;   // see-through parts show the sky colour
                        r += (c >> 16 & 255) * a + (sky >> 16 & 255) * (255 - a);
                        g += (c >> 8 & 255) * a + (sky >> 8 & 255) * (255 - a);
                        b += (c & 255) * a + (sky & 255) * (255 - a);
                        n += 255;
                    }
                }
                out.setRGB(x, y, (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n));
            }
        }
        return out;
    }

    static int shade(int c, double f) {
        int r = Math.clamp((int) ((c >> 16 & 255) * f), 0, 255), g = Math.clamp((int) ((c >> 8 & 255) * f), 0, 255), b = Math.clamp((int) ((c & 255) * f), 0, 255);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    private static int mix(int a, int b, double t) {
        int r = (int) ((a >> 16 & 255) * (1 - t) + (b >> 16 & 255) * t), g = (int) ((a >> 8 & 255) * (1 - t) + (b >> 8 & 255) * t),
                l = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return r << 16 | g << 8 | l;
    }

    // ------------------------------------------------------------------ block colours

    public static final int WATER = 0xFF3A78D0, LAVA = 0xFFE8641E;
    private static final Object[][] DYES = {{"White", 0xE8E8E8}, {"Black", 0x26262A}, {"Gray", 0x7A7A80}, {"Grey", 0x7A7A80}, {"Red", 0xB8403A},
            {"Orange", 0xD8792E}, {"Yellow", 0xE0C040}, {"Lime", 0x7FC042}, {"Green", 0x4C8A3C}, {"Cyan", 0x3AA0A8}, {"Blue", 0x3F62B8},
            {"Purple", 0x7E48B0}, {"Violet", 0x7E48B0}, {"Pink", 0xDC84AC}, {"Brown", 0x7A5232}};
    private static final Object[][] WOODS = {{"Birch", 0xD8C89A}, {"Palm", 0xC09A62}, {"Fir", 0x6A4A30}, {"Redwood", 0x8A4630}, {"Burnt", 0x2E2A28},
            {"Dark", 0x4A3424}, {"Black", 0x35302E}, {"White", 0xDCD4C4}, {"Ice", 0x9CC8E4}, {"Crystal", 0x7CC0D8}, {"Azure", 0x5E88B8},
            {"Bamboo", 0xB0A850}, {"Red", 0x8E3E30}, {"Green", 0x5E7A48}, {"Blue", 0x46648E}};

    /**
     * A block's colour from its name, or 0 for what shouldn't show (air, grass tufts and flowers, invisible blocks).
     * {@code tint} is the island's grass colour.
     */
    public static int colorOf(String name, int tint) {
        if (name == null || name.isEmpty() || name.equals("Empty") || name.contains("Barrier")) return 0;
        int c = plain(name, tint & 0xFFFFFF);
        return c < 0 ? 0 : 0xFF000000 | c;
    }

    private static int plain(String n, int t) {
        if (n.contains("Leaves")) {
            if (n.contains("Snow")) return 0xD8E8E0;
            if (n.contains("Crystal")) return 0x60C8D8;
            if (n.contains("Autumn") || n.contains("Maple")) return 0xC8702C;
            if (n.contains("Azure")) return 0x4A86B8;
            if (n.contains("Burnt") || n.contains("Dead")) return 0x3A3A30;
            return shade(t, 0.62) & 0xFFFFFF;
        }
        if (n.contains("Mushroom_Block")) return n.contains("Trunk") ? 0xE0D4BC : dye(n, 0xB8403A);
        if (n.startsWith("Plant_") || n.startsWith("Rubble")) return -1;
        if (n.startsWith("Soil_Grass")) return n.contains("Dry") ? 0xB0A050 : n.contains("Burnt") ? 0x5A4E40 : t;
        if (n.contains("Snow")) return 0xF2F6FA;
        if (n.startsWith("Wood_") || n.contains("Trunk") || n.contains("Roots") || n.contains("Planks")) {
            for (Object[] w : WOODS) if (n.contains((String) w[0])) return (Integer) w[1];
            return 0x8A6238;
        }
        if (n.contains("Cloth") || n.contains("Wool") || n.contains("Clay") || n.contains("Glass") || n.contains("Carpet")) return dye(n, 0xC8D4DC);
        if (n.contains("Crystal")) return dye(n, 0xB070E0);
        if (n.contains("Ice")) return 0xA6D4F0;
        if (n.contains("Gold")) return 0xE0B848;
        if (n.contains("Lava") || n.contains("Incandescent")) return LAVA & 0xFFFFFF;
        if (n.startsWith("Ore_")) return 0xC08A50;
        if (n.contains("Sandstone_Red") || n.contains("Sand_Red")) return 0xB45A38;
        if (n.contains("Sandstone")) return 0xD2B47C;
        if (n.contains("Sand_White")) return 0xF0ECDC;
        if (n.contains("Ash")) return 0x5A5652;
        if (n.contains("Sand")) return 0xE6D49A;
        if (n.contains("Gravel")) return 0x8C8680;
        if (n.contains("Mud")) return 0x4E3E2E;
        if (n.contains("Dirt")) return 0x7A5636;
        if (n.contains("Basalt") || n.contains("Volcanic")) return 0x3C3A3C;
        if (n.contains("Shale") || n.contains("Slate")) return 0x5A5E64;
        if (n.contains("Marble") || n.contains("Quartz") || n.contains("Calcite") || n.contains("Chalk")) return 0xE4E2DC;
        if (n.contains("Moss")) return 0x5E7A46;
        if (n.startsWith("Rock_") || n.contains("Stone")) return 0x86878A;
        if (n.toLowerCase(Locale.ROOT).contains("torch") || n.contains("Lantern") || n.contains("Lamp")) return 0xFFD070;
        return dye(n, 0x9A8A78);
    }

    private static int dye(String n, int other) {
        for (Object[] d : DYES) if (n.contains((String) d[0])) return (Integer) d[1];
        return other;
    }
}
