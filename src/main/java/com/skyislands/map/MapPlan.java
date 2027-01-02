package com.skyislands.map;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Where everything stands on the world map: plain Java, no game. The page gives the islands, the view and the filter; this says what is
 * drawn where, which names fit, and where the arrows at the edge point. North is up: z gets smaller to the top.
 */
public final class MapPlan {

    /** The box the map is drawn in, as in the approved drawing. */
    public static final int WIDTH = 1080, HEIGHT = 664;
    /** Blocks per point, from close by to far. The last step is the whole world, worked out from where the islands are. */
    static final double[] ZOOMS = {0.75, 1.5, 3, 5, 8, 13, 20};
    public static final int STEPS = ZOOMS.length + 1, START = 2;
    /** An island is never drawn smaller than this, so it can always be clicked. */
    static final int SMALLEST = 16;
    /** From this width on, an island has its name under it. */
    static final int NAMED = 44;
    static final int EDGE = 34, LABEL_H = 22;

    public enum Filter {ALL, FRIENDS, MINE, BEST}

    public enum Kind {ISLAND, LOBBY, MARKET}

    /** One island: its middle, its real width and depth in blocks, and the height of its side picture in blocks. */
    public record Isle(String id, String name, Kind kind, double x, double z, double width, double depth, double tall, boolean mine, boolean friend, int votes) {
    }

    /** A drawn island: the box of its picture on the map, and its name (null: no room for it now). */
    public record Spot(Isle isle, int left, int top, int width, int height, Name name) {
    }

    public record Name(int left, int top, int width) {
    }

    /** An arrow at the edge. {@code way}: 0 is north, then every 45 degrees with the clock, as ClockArrow0 to 7. */
    public record Arrow(String id, String text, int way, int left, int top, int blocks) {
    }

    /** A place that is not an island: you, and your friends who are online. */
    public record Mark(String id, String text, double x, double z) {
    }

    public record View(double x, double z, int step) {
        public View {
            step = Math.max(0, Math.min(STEPS - 1, step));
        }
    }

    private MapPlan() {
    }

    /** Blocks per point at this step. */
    public static double scale(int step, List<Isle> all) {
        double[] b = box(all);
        double whole = Math.max(4, Math.max((b[2] - b[0]) / (WIDTH - 80), (b[3] - b[1]) / (HEIGHT - 80)));
        if (step >= ZOOMS.length) return whole;
        // a small world: the steps lie closer together, so the last one is never an almost empty sky
        return whole > ZOOMS[ZOOMS.length - 1] ? ZOOMS[step] : ZOOMS[0] * Math.pow(whole / ZOOMS[0], step / (double) ZOOMS.length);
    }

    /** minX, minZ, maxX, maxZ of every island. */
    private static double[] box(List<Isle> all) {
        double[] b = {0, 0, 0, 0};
        boolean first = true;
        for (Isle i : all) {
            double w = i.width / 2, d = i.depth / 2;
            b = first ? new double[]{i.x - w, i.z - d, i.x + w, i.z + d}
                    : new double[]{Math.min(b[0], i.x - w), Math.min(b[1], i.z - d), Math.max(b[2], i.x + w), Math.max(b[3], i.z + d)};
            first = false;
        }
        return b;
    }

    /** The view stays near the islands: its middle is never further out than the outermost one. At the last step it is the middle of them all. */
    public static View keep(View v, List<Isle> all) {
        double[] b = box(all);
        if (v.step == STEPS - 1) return new View((b[0] + b[2]) / 2, (b[1] + b[3]) / 2, v.step);
        return new View(Math.max(b[0], Math.min(b[2], v.x)), Math.max(b[1], Math.min(b[3], v.z)), v.step);
    }

    /** A third of the map that way. */
    public static View pan(View v, int dx, int dz, List<Isle> all) {
        double s = scale(v.step, all);
        return keep(new View(v.x + dx * s * WIDTH / 3, v.z + dz * s * HEIGHT / 3, v.step), all);
    }

    public static boolean wanted(Isle i, Filter f, List<Isle> all) {
        if (i.kind != Kind.ISLAND) return true;                // the lobby and the market are always there
        return switch (f) {
            case ALL -> true;
            case FRIENDS -> i.friend;
            case MINE -> i.mine;
            case BEST -> i.votes > 0 && all.stream().filter(o -> o.kind == Kind.ISLAND && o.votes > i.votes).count() < 10;   // the ten best
        };
    }

    /** What is drawn, the biggest first, so a small island in front of a big one can be clicked. */
    public static List<Spot> spots(List<Isle> all, View v, Filter f, boolean side, String picked) {
        double s = scale(v.step, all);
        List<Isle> in = new ArrayList<>();
        for (Isle i : all) if (wanted(i, f, all)) in.add(i);
        in.sort(Comparator.comparingDouble((Isle i) -> -i.width).thenComparing(Isle::id));
        List<Spot> out = new ArrayList<>();
        for (Isle i : in) {
            int w = (int) Math.round(i.width / s), h = Math.max(6, (int) Math.round((side ? i.tall : i.depth) / s));
            if (w < SMALLEST) {
                h = Math.max(6, h * SMALLEST / Math.max(1, w));
                w = SMALLEST;
            }
            int left = (int) Math.round(WIDTH / 2.0 + (i.x - v.x) / s - w / 2.0), top = (int) Math.round(HEIGHT / 2.0 + (i.z - v.z) / s - h / 2.0);
            if (left + w <= 0 || top + h <= 0 || left >= WIDTH || top >= HEIGHT) continue;
            out.add(new Spot(i, left, top, w, h, null));
        }
        return named(out, picked);
    }

    /** The names that fit: the picked one, the lobby and the market first, then yours, your friends', the best voted and the biggest. None over another. */
    private static List<Spot> named(List<Spot> in, String picked) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < in.size(); i++) order.add(i);
        order.sort(Comparator.comparingInt((Integer i) -> rank(in.get(i).isle, picked)).thenComparingInt(i -> -in.get(i).isle.votes).thenComparingInt(i -> -in.get(i).width));
        Name[] names = new Name[in.size()];
        for (int i : order) {
            Spot p = in.get(i);
            int r = rank(p.isle, picked);
            if (r > 2 && p.width < NAMED) continue;
            int w = Math.min(190, 20 + p.isle.name.length() * 9), left = p.left + p.width / 2 - w / 2, top = p.top + p.height + 6;
            if (left < 2 || left + w > WIDTH - 2 || top + LABEL_H > HEIGHT - 2) continue;
            boolean free = true;
            for (Name n : names) if (n != null && left < n.left + n.width + 4 && n.left < left + w + 4 && top < n.top + LABEL_H + 2 && n.top < top + LABEL_H + 2) free = false;
            if (free) names[i] = new Name(left, top, w);
        }
        List<Spot> out = new ArrayList<>();
        for (int i = 0; i < in.size(); i++) {
            Spot p = in.get(i);
            out.add(new Spot(p.isle, p.left, p.top, p.width, p.height, names[i]));
        }
        return out;
    }

    private static int rank(Isle i, String picked) {
        return i.id.equals(picked) ? 0 : i.kind != Kind.ISLAND ? 1 : i.mine ? 2 : i.friend ? 3 : 4;
    }

    /** The point of a place on the map, or null when it is outside. */
    public static int[] point(double x, double z, View v, List<Isle> all) {
        double s = scale(v.step, all);
        int px = (int) Math.round(WIDTH / 2.0 + (x - v.x) / s), py = (int) Math.round(HEIGHT / 2.0 + (z - v.z) / s);
        return px < 0 || py < 0 || px >= WIDTH || py >= HEIGHT ? null : new int[]{px, py};
    }

    /** One arrow for each place that is outside: the lobby, the market, you, your islands, then friends. At most 8, and never one on another. */
    public static List<Arrow> arrows(List<Isle> all, List<Mark> marks, View v) {
        double s = scale(v.step, all);
        List<Mark> far = new ArrayList<>();
        for (Isle i : all) if (i.kind != Kind.ISLAND) far.add(new Mark(i.id, i.name, i.x, i.z));
        for (Mark m : marks) if (m.id.equals("you")) far.add(m);
        for (Isle i : all) if (i.mine && i.kind == Kind.ISLAND) far.add(new Mark(i.id, i.name, i.x, i.z));
        for (Mark m : marks) if (!m.id.equals("you")) far.add(m);
        List<Arrow> out = new ArrayList<>();
        for (Mark m : far) {
            double dx = (m.x - v.x) / s, dy = (m.z - v.z) / s, hx = WIDTH / 2.0, hy = HEIGHT / 2.0;
            if (Math.abs(dx) < hx && Math.abs(dy) < hy || out.size() >= 8) continue;
            double k = Math.min((hx - EDGE) / Math.max(1e-9, Math.abs(dx)), (hy - EDGE) / Math.max(1e-9, Math.abs(dy)));
            int left = (int) Math.round(hx + dx * k), top = (int) Math.round(hy + dy * k);
            if (Math.abs(top - hy) > hy - 60 && left > hx - 230 && left < hx + 60) left = left < hx - 70 ? (int) hx - 230 : (int) hx + 60;   // the keys that move the map stand there
            if (Math.abs(left - hx) > hx - 60 && Math.abs(top - hy) < 50) top = (int) hy + (dy < 0 ? -50 : 50);
            boolean free = true;
            for (Arrow a : out) if (Math.abs(a.left - left) < 190 && Math.abs(a.top - top) < 30) free = false;
            if (!free) continue;
            int way = Math.floorMod((int) Math.round(Math.toDegrees(Math.atan2(dx, -dy)) / 45), 8);
            out.add(new Arrow(m.id, m.text, way, left, top, (int) Math.round(Math.hypot(m.x - v.x, m.z - v.z))));
        }
        return out;
    }

    /** The scale line: a round number of blocks that is 90 to 240 points long. {blocks, points}. */
    public static int[] line(View v, List<Isle> all) {
        double s = scale(v.step, all);
        for (int b : new int[]{100, 200, 500, 1000, 2000, 5000, 10_000, 20_000, 50_000, 100_000}) if (b / s >= 90) return new int[]{b, (int) Math.round(b / s)};
        return new int[]{200_000, (int) Math.round(200_000 / s)};
    }
}
