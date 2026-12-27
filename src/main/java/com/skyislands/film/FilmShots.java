package com.skyislands.film;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pull #39: works out where the camera flies in a film, all by itself. Nobody has to save spots: it looks at the blocks of an
 * island, finds what is worth seeing (the highest point, what players built, where you land) and makes a path around it that
 * never goes through the ground and always sees what it looks at.
 *
 * <p>Plain Java on purpose (no server classes), so FilmTest can fly the paths over a pretend island.
 */
public final class FilmShots {

    /** The land under the camera. */
    public interface Ground {
        int NONE = Integer.MIN_VALUE;

        /** The highest block of this column, a tree or a roof too, or {@link #NONE} for open sky (or land that isn't loaded). */
        int top(int x, int z);

        /** True when that highest block is something a player or a builder put there, not land and not a plant. */
        boolean made(int x, int z);
    }

    /** One moment: where the camera is, what it looks at, and how long it takes to get there from the moment before. */
    public record Key(double x, double y, double z, double lookX, double lookY, double lookZ, double seconds) {
    }

    /** What a shot shows. The texts on the screen go with it. */
    public enum What {WHOLE, HIGHEST, BUILT, EDGE, LANDING, DOWN, SKY}

    public record Shot(@Nonnull What what, @Nonnull List<Key> keys) {
        public double seconds() {
            return keys.stream().mapToDouble(Key::seconds).sum();
        }
    }

    /** Something worth a look: its highest block. */
    public record Sight(@Nonnull What what, double x, double y, double z) {
    }

    /** Seconds between two moments. Small, so the path is a curve whatever the game does between them. */
    static final double STEP = 0.2;
    /** Blocks between the camera and the ground, a tree or a roof. */
    static final double ROOM = 5;
    /** The world ends at 320; the camera stays below. */
    static final double HIGHEST_CAMERA = 312;
    /** The game only loads land around the player, so a film stays within this of the place it was started for. */
    public static final int REACH = 170;

    private FilmShots() {
    }

    // ------------------------------------------------------------------ what is worth seeing

    /**
     * The highest point and up to two built places within {@link #REACH} of x, z. {@code spawnY} is the height where people walk:
     * a hill barely above it is no sight.
     */
    @Nonnull
    public static List<Sight> sights(@Nonnull Ground g, int x, int z, int reach, double spawnY) {
        int step = Math.max(3, reach / 34);
        double[] high = null;
        Map<Long, double[]> built = new HashMap<>();   // a square of 16 by 16 -> how many, sum x, sum z, highest
        for (int dx = -reach; dx <= reach; dx += step) {
            for (int dz = -reach; dz <= reach; dz += step) {
                if (dx * dx + dz * dz > reach * reach) continue;
                int top = g.top(x + dx, z + dz);
                if (top == Ground.NONE) continue;
                if (high == null || top > high[1]) high = new double[]{x + dx, top, z + dz};
                if (!g.made(x + dx, z + dz)) continue;
                long square = ((long) Math.floorDiv(x + dx, 16) << 32) ^ (Math.floorDiv(z + dz, 16) & 0xFFFFFFFFL);
                double[] b = built.computeIfAbsent(square, k -> new double[]{0, 0, 0, top});
                b[0]++;
                b[1] += x + dx;
                b[2] += z + dz;
                b[3] = Math.max(b[3], top);
            }
        }
        List<Sight> out = new ArrayList<>();
        if (high != null && high[1] >= spawnY + 14) out.add(new Sight(What.HIGHEST, high[0] + 0.5, high[1] + 1, high[2] + 0.5));
        List<double[]> most = new ArrayList<>(built.values());
        most.sort(Comparator.comparingDouble((double[] b) -> -b[0]).thenComparingDouble(b -> b[1]));
        int places = 0;
        for (double[] b : most) {
            if (b[0] < 3 || places == 2) break;
            double bx = b[1] / b[0], bz = b[2] / b[0];
            if (out.stream().anyMatch(s -> Math.hypot(s.x() - bx, s.z() - bz) < 40)) continue;
            out.add(new Sight(What.BUILT, bx, b[3], bz));
            places++;
        }
        return out;
    }

    // ------------------------------------------------------------------ shots

    /** Around something, looking at it. Angles in radians. */
    @Nonnull
    public static Shot around(@Nonnull What what, @Nonnull Ground g, double x, double y, double z, double away, double above, double from, double turn, double seconds) {
        int n = moments(seconds);
        double[][] cam = new double[n + 1][], look = new double[n + 1][];
        for (int i = 0; i <= n; i++) {
            double t = i / (double) n, a = from + turn * t;
            cam[i] = new double[]{x + Math.cos(a) * away, y + above, z + Math.sin(a) * away};
            look[i] = new double[]{x, y, z};
        }
        return new Shot(what, keys(cam, look, g, true, seconds));
    }

    /** Pull #40: around something, coming closer or going away, up or down, on one curve. Slows down at the end. */
    @Nonnull
    public static Shot orbit(@Nonnull What what, @Nonnull Ground g, double x, double y, double z, double away0, double away1, double above0, double above1, double from, double turn, double seconds) {
        int n = moments(seconds);
        double[][] cam = new double[n + 1][], look = new double[n + 1][];
        for (int i = 0; i <= n; i++) {
            double t = i / (double) n, s = t + t * (1 - t) * 0.6, a = from + turn * t, r = away0 + (away1 - away0) * s;
            cam[i] = new double[]{x + Math.cos(a) * r, y + above0 + (above1 - above0) * s, z + Math.sin(a) * r};
            look[i] = new double[]{x, y, z};
        }
        return new Shot(what, keys(cam, look, g, true, seconds));
    }

    /** Pull #40: where open sky is nearest: {angle, blocks from x z, 1}; {from, 60, 0} when this island is too wide to have any near. */
    @Nonnull
    static double[] openSky(@Nonnull Ground g, int x, int z, double from) {
        double[] best = {from, 60, 0};
        for (int turn = 0; turn < 16; turn++) {
            double a = from + turn * Math.PI / 8, dx = Math.cos(a), dz = Math.sin(a);
            int far = 0;
            for (int d = 8; d <= REACH; d += 4) if (g.top((int) Math.round(x + dx * d), (int) Math.round(z + dz * d)) != Ground.NONE) far = d;
            double out = far + 14;
            if (far > REACH - 20 || best[2] > 0 && out >= best[1] || !open(g, new double[]{x + dx * out, 0, z + dz * out})) continue;
            best = new double[]{a, out, 1};
        }
        return best;
    }

    /** Pull #40: the rest of a shot, for a camera that starts late: the picture stays on the beat. */
    @Nonnull
    public static Shot after(@Nonnull Shot shot, double seconds) {
        if (seconds <= 0) return shot;
        List<Key> out = new ArrayList<>();
        double at = 0;
        for (Key k : shot.keys()) {
            at += k.seconds();
            if (at < seconds) continue;
            out.add(out.isEmpty() ? new Key(k.x(), k.y(), k.z(), k.lookX(), k.lookY(), k.lookZ(), 0) : k);
        }
        if (out.isEmpty()) {
            Key k = shot.keys().get(shot.keys().size() - 1);
            out.add(new Key(k.x(), k.y(), k.z(), k.lookX(), k.lookY(), k.lookZ(), 0));
        }
        return new Shot(shot.what(), out);
    }

    /** From one place to another, while the eyes go from one thing to another. Slows down at the end. */
    @Nonnull
    public static Shot fly(@Nonnull What what, @Nonnull Ground g, @Nonnull double[] from, @Nonnull double[] to, @Nonnull double[] lookFrom, @Nonnull double[] lookTo, double seconds) {
        int n = moments(seconds);
        double[][] cam = new double[n + 1][], look = new double[n + 1][];
        for (int i = 0; i <= n; i++) {
            double t = i / (double) n, s = t + t * (1 - t) * 0.6;   // brisk at first, calm at the end
            cam[i] = between(from, to, s);
            look[i] = between(lookFrom, lookTo, s);
        }
        return new Shot(what, keys(cam, look, g, what != What.EDGE && what != What.SKY, seconds));
    }

    /**
     * The cliffs under an island, seen from the open sky beside it, rising to the top. Null when there is no edge within reach
     * (a wide island).
     */
    public static Shot edge(@Nonnull Ground g, int x, int z, double y, double from, double seconds) {
        for (int turn = 0; turn < 16; turn++) {
            double a = from + turn * Math.PI / 8, dx = Math.cos(a), dz = Math.sin(a);
            int far = 0;   // the last land on this line
            for (int d = 8; d <= REACH; d += 4) {
                if (g.top((int) Math.round(x + dx * d), (int) Math.round(z + dz * d)) != Ground.NONE) far = d;
            }
            if (far == 0 || far > REACH - 45) continue;
            double out = far + 38;
            double[] low = {x + dx * out, y - 26, z + dz * out}, up = {x + dx * (out - 6) - dz * 16, y + 14, z + dz * (out - 6) + dx * 16};
            double in = far * 0.55;
            double[] cliff = {x + dx * in, y - 6, z + dz * in}, land = {x + dx * in * 0.5, y + 4, z + dz * in * 0.5};
            if (!open(g, low) || !open(g, up)) continue;
            return fly(What.EDGE, g, low, up, cliff, land, seconds);
        }
        return null;
    }

    private static boolean open(Ground g, double[] at) {
        for (int dx = -8; dx <= 8; dx += 4) {
            for (int dz = -8; dz <= 8; dz += 4) if (g.top((int) Math.round(at[0]) + dx, (int) Math.round(at[2]) + dz) != Ground.NONE) return false;
        }
        return true;
    }

    /**
     * The film of one island: all of it, then what is worth seeing, then where you land. 3 to 5 shots that share {@code seconds}.
     * {@code spawn} is where people land; {@code width} the island's own width.
     */
    @Nonnull
    public static List<Shot> tour(@Nonnull Ground g, @Nonnull double[] spawn, double width, double seconds, long luck) {
        int x = (int) Math.floor(spawn[0]), z = (int) Math.floor(spawn[2]);
        double from = Math.floorMod(luck, 360) * Math.PI / 180;
        int reach = (int) Math.clamp(width / 2, 40, REACH - 30);
        List<Sight> sights = sights(g, x, z, reach, spawn[1]);
        int shots = Math.min(5, 2 + sights.size() + (sights.isEmpty() ? 1 : 0));
        double each = seconds / shots;
        List<Shot> out = new ArrayList<>();
        out.add(around(What.WHOLE, g, spawn[0], spawn[1], spawn[2], Math.clamp(width * 0.5, 45, 120), Math.clamp(width * 0.28, 26, 70), from, 0.55, each));
        double a = from + 1.9;
        for (Sight s : sights) {
            if (out.size() >= shots - 1) break;
            out.add(around(s.what(), g, s.x(), s.y(), s.z(), s.what() == What.HIGHEST ? 34 : 24, s.what() == What.HIGHEST ? 9 : 12, a, 0.7, each));
            a += 2.2;
        }
        if (sights.isEmpty()) {
            Shot edge = edge(g, x, z, spawn[1], from, each);
            // a wide island has no edge nearby: low over the land instead
            out.add(edge != null ? edge : around(What.WHOLE, g, spawn[0], spawn[1] + 2, spawn[2], 55, 14, from + 2.6, 0.8, each));
        }
        out.add(landing(g, spawn, a, each));
        return out;
    }

    /** Down to where you land, and closer. */
    @Nonnull
    public static Shot landing(@Nonnull Ground g, @Nonnull double[] spawn, double angle, double seconds) {
        double dx = Math.cos(angle), dz = Math.sin(angle);
        double[] eyes = {spawn[0], spawn[1] + 1.5, spawn[2]};
        return fly(What.LANDING, g, new double[]{spawn[0] + dx * 24, spawn[1] + 15, spawn[2] + dz * 24},
                new double[]{spawn[0] + dx * 9, spawn[1] + 6, spawn[2] + dz * 9}, eyes, eyes, seconds);
    }

    // ------------------------------------------------------------------ the path

    private static int moments(double seconds) {
        return Math.max(2, (int) Math.round(seconds / STEP));
    }

    private static double[] between(double[] a, double[] b, double t) {
        return new double[]{a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t};
    }

    /** Lifts the camera over land, trees and roofs, smoothly, and turns the path into moments. */
    private static List<Key> keys(double[][] cam, double[][] look, Ground g, boolean mustSee, double seconds) {
        int n = cam.length;
        double[] lift = new double[n];
        for (int i = 0; i < n; i++) lift[i] = Math.max(0, lowest(cam[i], look[i], g, mustSee) - cam[i][1]);
        // the most that is needed within a second, then the average of that over a second: never less than what is needed, and never a jump
        int w = 5;
        double[] most = new double[n], calm = new double[n];
        for (int i = 0; i < n; i++) for (int k = Math.max(0, i - w); k <= Math.min(n - 1, i + w); k++) most[i] = Math.max(most[i], lift[k]);
        for (int i = 0; i < n; i++) {
            int count = 0;
            for (int k = Math.max(0, i - w); k <= Math.min(n - 1, i + w); k++, count++) calm[i] += most[k];
            calm[i] /= count;
        }
        List<Key> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            out.add(new Key(cam[i][0], Math.min(HIGHEST_CAMERA, cam[i][1] + calm[i]), cam[i][2], look[i][0], look[i][1], look[i][2], i == 0 ? 0 : seconds / (n - 1)));
        }
        return out;
    }

    /** The lowest height the camera may have here: over what is under it, and with nothing between it and what it looks at. */
    private static double lowest(double[] c, double[] l, Ground g, boolean mustSee) {
        double y = Double.NEGATIVE_INFINITY;
        for (int dx = -4; dx <= 4; dx += 2) {
            for (int dz = -4; dz <= 4; dz += 2) {
                int top = g.top((int) Math.floor(c[0]) + dx, (int) Math.floor(c[2]) + dz);
                if (top != Ground.NONE) y = Math.max(y, top + ROOM);
            }
        }
        if (!mustSee) return y;
        double far = Math.hypot(l[0] - c[0], l[2] - c[2]);
        for (double d = 2; d < far * 0.8; d += 2) {   // near the thing itself its own walls don't count
            double t = d / far;
            int top = g.top((int) Math.floor(c[0] + (l[0] - c[0]) * t), (int) Math.floor(c[2] + (l[2] - c[2]) * t));
            if (top != Ground.NONE) y = Math.max(y, (top + 1.5 - l[1] * t) / (1 - t));
        }
        return Math.min(y, Math.max(c[1], l[1] + 90));
    }

    /**
     * Pull #56: how high above a landing spot the player's body waits so that none of these shots has it in the picture (Sam saw himself hang in the sky).
     * The lowest height that is out of sight; else the one that is furthest out.
     */
    static double unseen(@Nonnull List<Shot> shots, double x, double y, double z) {
        double most = HIGHEST_CAMERA - y, best = most, far = -1;
        for (double up = Math.min(45, most); ; up = Math.min(most, up + 15)) {
            double out = Double.MAX_VALUE;
            for (Shot s : shots) for (Key k : s.keys()) out = Math.min(out, outside(k, x, y + up, z));
            if (out >= 1) return up;
            if (out > far) {
                far = out;
                best = up;
            }
            if (up >= most) return best;
        }
    }

    /** How far a point is from the middle of the picture: 1 or more = outside it, with room to spare. */
    private static double outside(Key k, double x, double y, double z) {
        double fx = k.lookX - k.x, fy = k.lookY - k.y, fz = k.lookZ - k.z, l = Math.max(1e-6, Math.sqrt(fx * fx + fy * fy + fz * fz));
        fx /= l;
        fy /= l;
        fz /= l;
        double flat = Math.max(1e-6, Math.hypot(fx, fz)), rx = -fz / flat, rz = fx / flat;   // to the right, level
        double ux = -fy * fx / flat, uy = flat, uz = -fy * fz / flat;   // up in the picture
        double dx = x - k.x, dy = y - k.y, dz = z - k.z, ahead = dx * fx + dy * fy + dz * fz;
        if (ahead <= 0) return Double.MAX_VALUE;
        return Math.max(Math.abs(dx * rx + dz * rz) / ahead / 1.7, Math.abs(dx * ux + dy * uy + dz * uz) / ahead / 0.95);
    }
}
