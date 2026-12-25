import com.skyislands.util.Clockwork;
import com.skyislands.util.Clockwork.Cell;
import com.skyislands.util.Clockwork.Part;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Pull #27: draws the build plans of {@link Clockwork} with Hytale's own block pictures, seen from above at an angle.
 * Arguments: the folder with Hytale's BlockTextures, the output folder. Models (pipes, crystals, furniture) are drawn as
 * simple shapes, so this shows the build, not the exact models.
 */
public class BuildPreview {
    static File textures;
    static final java.util.Map<String, BufferedImage> SEEN = new java.util.HashMap<>();

    public static void main(String[] a) throws Exception {
        textures = new File(a[0]);
        File out = new File(a[1]);
        out.mkdirs();
        List<Cell> market = new ArrayList<>(Clockwork.marketFloor(11));
        market.addAll(Clockwork.market(11));
        List<Cell> shrines = new ArrayList<>();
        for (int i = 0; i < 4; i++) shrines.addAll(move(Clockwork.shrine(i), i * 5, 0, 0));
        List<Cell> small = new ArrayList<>(Clockwork.trophy());
        small.addAll(move(Clockwork.edgeLight(), 4, 0, 0));
        draw(new File(out, "board.png"), "Lobby board", Clockwork.board(3, 7, false, Part.PURPLE_TIP), 30);
        draw(new File(out, "waypoints.png"), "Waypoint board", Clockwork.board(3, 4, true, Part.TEAL_TIP), 30);
        draw(new File(out, "sign.png"), "Reset sign", Clockwork.board(2, 4, false, Part.TEAL_TIP), 30);
        draw(new File(out, "landing.png"), "Landing circle", Clockwork.landing(5.5), 28);
        draw(new File(out, "gate.png"), "Survival gate", Clockwork.gate(), 30);
        draw(new File(out, "shrines.png"), "Lore shrines", shrines, 26);
        draw(new File(out, "trophy.png"), "Trophy and edge light", small, 36);
        draw(new File(out, "market.png"), "Market", market, 20);
    }

    static List<Cell> move(List<Cell> in, int x, int y, int z) {
        return in.stream().map(c -> new Cell(c.x() + x, c.y() + y, c.z() + z, c.part())).toList();
    }

    static void draw(File f, String title, List<Cell> cells, int s) throws Exception {
        List<Cell> l = new ArrayList<>(cells);
        l.sort(Comparator.comparingInt((Cell c) -> c.x() + c.z() + c.y()).thenComparingInt(Cell::y));
        int x0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y0 = x0, y1 = x1;
        for (Cell c : l) {
            int px = (c.x() - c.z()) * s, py = (c.x() + c.z()) * s / 2 - c.y() * s;
            x0 = Math.min(x0, px - s);
            x1 = Math.max(x1, px + s);
            y0 = Math.min(y0, py - s);
            y1 = Math.max(y1, py + s + s / 2);
        }
        int m = 24, top = 34;
        BufferedImage img = new BufferedImage(x1 - x0 + 2 * m, y1 - y0 + 2 * m + top, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(0x2A3566));
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        g.setColor(new Color(0xFFE39A));
        g.setFont(new Font("SansSerif", Font.BOLD, 20));
        g.drawString(title, 14, 26);
        java.util.Set<Long> full = new java.util.HashSet<>();
        for (Cell c : l) if (shape(c.part()) == 0) full.add(key(c.x(), c.y(), c.z()));
        for (Cell c : l) {
            int px = (c.x() - c.z()) * s - x0 + m, py = (c.x() + c.z()) * s / 2 - c.y() * s - y0 + m + top;
            cell(g, c, px, py, s, full);
        }
        g.dispose();
        ImageIO.write(img, "png", f);
    }

    static long key(int x, int y, int z) {
        return (x + 512L) << 40 | (y + 512L) << 20 | (z + 512L);
    }

    /** 0 = a full block, 1 = half, 2 = crystal, 3 = pipe, 4 = other model. */
    static int shape(Part p) {
        String n = p.names[0];
        if (n.endsWith("_Half")) return 1;
        if (n.startsWith("Rock_Crystal_") && n.endsWith("_Large")) return 2;
        if (n.contains("_Pipe_")) return 3;
        return n.startsWith("Furniture_") || n.startsWith("Deco_") ? 4 : 0;
    }

    static void cell(Graphics2D g, Cell c, int px, int py, int s, java.util.Set<Long> full) throws Exception {
        String n = c.part().names[0];
        switch (shape(c.part())) {
            case 0 -> box(g, px, py, s, 0, 0, 1, 1, picture(n, true), picture(n, false),
                    !full.contains(key(c.x(), c.y() + 1, c.z())), !full.contains(key(c.x(), c.y(), c.z() + 1)), !full.contains(key(c.x() + 1, c.y(), c.z())));
            case 1 -> box(g, px, py, s, 0, 0, 1, 0.5, picture(n.replace("_Half", ""), true), picture(n.replace("_Half", ""), false), true, true, true);
            case 3 -> box(g, px, py, s, 0.15, 0, 0.85, 1, picture("Metal_Copper_Smooth", true), picture("Metal_Copper_Decorative", false), true, true, true);
            case 2 -> {
                Color k = crystal(n);
                gem(g, px, py, s, 0.5, 0.5, 0.95, 0.2, k);
                gem(g, px, py, s, 0.25, 0.65, 0.55, 0.13, k.darker());
                gem(g, px, py, s, 0.72, 0.4, 0.6, 0.13, k.brighter());
            }
            default -> {
                String t = n.contains("Crate") || n.contains("Barrel") ? "Wood_Hardwood_Planks" : n.contains("Trophy") ? "Rock_Gold_Smooth_Top" : "Rock_Stone_Brick_Smooth";
                box(g, px, py, s, 0.15, 0, 0.85, 0.75, picture(t, true), picture(t, false), true, true, true);
            }
        }
    }

    static Color crystal(String n) {
        return new Color(n.contains("Purple") ? 0xB04FE0 : n.contains("Cyan") ? 0x36C8F4 : n.contains("Yellow") ? 0xE8C24A
                : n.contains("Green") ? 0x5FD04F : n.contains("Red") ? 0xE8503C : 0x4F7CF0);
    }

    /** A pointed crystal standing in the block at (u, v), {@code h} high. */
    static void gem(Graphics2D g, int px, int py, int s, double u, double v, double h, double w, Color k) {
        double bx = px + (u - v) * s, by = py + (u + v) * s / 2;
        int[] xs = {(int) (bx - w * s), (int) (bx - w * s), (int) bx, (int) (bx + w * s), (int) (bx + w * s), (int) bx};
        int[] ys = {(int) by, (int) (by - h * s * 0.65), (int) (by - h * s), (int) (by - h * s * 0.65), (int) by, (int) (by + w * s * 0.5)};
        g.setColor(k);
        g.fillPolygon(xs, ys, 6);
        g.setColor(new Color(255, 255, 255, 90));
        g.fillPolygon(new int[]{xs[0], xs[1], xs[2], xs[5]}, new int[]{ys[0], ys[1], ys[2], ys[5]}, 4);
        g.setColor(k.darker().darker());
        g.drawPolygon(xs, ys, 6);
    }

    /** Three faces of a box from (a, a) to (b, b) in its block, from height h0 to h1. The left face looks south, the right one east. */
    static void box(Graphics2D g, int px, int py, int s, double a, double h0, double b, double h1, BufferedImage top, BufferedImage side,
                    boolean up, boolean south, boolean east) {
        if (south) face(g, side, 0.8, px + (a - b) * s, py + (a + b) * s / 2 - h1 * s, (b - a) * s, (b - a) * s / 2, 0, (h1 - h0) * s, h1 - h0);
        if (east) face(g, side, 0.6, px + (b - b) * s, py + (b + b) * s / 2 - h1 * s, (b - a) * s, -(b - a) * s / 2, 0, (h1 - h0) * s, h1 - h0);
        if (up) face(g, top, 1, px, py + a * s - h1 * s, (b - a) * s, (b - a) * s / 2, -(b - a) * s, (b - a) * s / 2, 1);
    }

    /** Draws a picture on the parallelogram that starts at (x, y) with the sides (ux, uy) and (vx, vy). */
    static void face(Graphics2D g, BufferedImage t, double light, double x, double y, double ux, double uy, double vx, double vy, double part) {
        int w = t.getWidth(), h = (int) Math.max(1, Math.round(t.getWidth() * part));
        BufferedImage lit = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int j = 0; j < h; j++) {
            for (int i = 0; i < w; i++) {
                int p = t.getRGB(i, j);
                lit.setRGB(i, j, 0xFF000000 | (int) ((p >> 16 & 255) * light) << 16 | (int) ((p >> 8 & 255) * light) << 8 | (int) ((p & 255) * light));
            }
        }
        AffineTransform m = new AffineTransform(ux / w, uy / w, vx / h, vy / h, x, y);
        g.drawImage(lit, m, null);
    }

    static BufferedImage picture(String block, boolean up) throws Exception {
        for (String n : new String[]{up ? block + "_Top" : block + "_Side", block, block.replace("Brick_", ""), block.replace("Brick_", "") + "_Top", block + "_Side",
                block.replace("_Block", "") + (up ? "_Top" : ""), block.replace("_Block", "")}) {
            BufferedImage i = SEEN.get(n);
            if (i == null) {
                File f = new File(textures, n + ".png");
                if (!f.exists()) continue;
                i = ImageIO.read(f);
                SEEN.put(n, i);
            }
            return i;
        }
        Color c = new Color(block.contains("Wool_Red") ? 0xB8322E : block.contains("Wool_Blue") ? 0x2F55B0 : block.contains("Wool_Green") ? 0x3F8A35
                : block.contains("Wool_Yellow") ? 0xE0B030 : block.contains("White") ? 0xE8E4DA : 0x8A8A80);
        BufferedImage i = new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = i.createGraphics();
        g.setColor(c);
        g.fillRect(0, 0, 32, 32);
        g.dispose();
        SEEN.put(block, i);
        return i;
    }
}
