package com.skyislands.film;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;

/**
 * Pull #49 (Sam's storyboard, version 3): the camera of the arrival, one single shot of 25 seconds without a cut. The whole world, beside the boat with the market
 * behind it, over your shoulder on deck, the lobby from above, low around the plaza, and your jump. The camera swings smoothly from one view to the next.
 * Plain Java, so FilmTest can fly it over a pretend island.
 */
public final class BoatShot {

    /** Where the boat is at a moment of its flight, and which way it points (x, z, length 1). */
    public interface Boat {
        double[] at(double seconds);

        double[] heading(double seconds);
    }

    /** Lengths of the views, for a flight of 24 seconds; another length stretches all of them. */
    static final double FLIGHT = 24;
    /** From when to when a view is fully there, in seconds. Between two views the camera swings. Pull #56: short stops and long swings, else it goes and stops all the time. */
    static final double[][] VIEWS = {{0, 1.5}, {5, 5.5}, {10.4, 12.6}, {15.6, 15.9}, {19.8, 21.6}, {24, 99}};
    static final double HANG = 1.0;
    /** Pull #50: over the shoulder, degrees from the bow: far enough aside to see past the sail and the lanterns at the back of the new boat. */
    private static final double SHOULDER = 148;
    /** After the jump: about how fast they fall (blocks per second, per second), and how long the camera goes on. */
    private static final double FALL = 25, AFTER = 4;

    private BoatShot() {
    }

    private record View(double[] eye, double[] look) {
    }

    /** What the camera needs to know of this flight. */
    record Trip(@Nonnull Boat boat, double flight, @Nonnull double[] land, double stopY, @Nonnull double[] market, @Nonnull FilmShots.Ground ground) {
    }

    /**
     * The path, one moment each {@link FilmShots#STEP}. {@code land}: where they land; {@code stopY}: how high the boat stops above it; {@code market}: x, z of the
     * market island, so it lies behind the boat.
     */
    @Nonnull
    public static List<FilmShots.Key> keys(@Nonnull Boat boat, double flight, @Nonnull double[] land, double stopY, @Nonnull double[] market, @Nonnull FilmShots.Ground ground) {
        Trip t = new Trip(boat, flight, land, stopY, market, ground);
        List<double[]> eyes = new ArrayList<>(), looks = new ArrayList<>();
        double end = flight + HANG + AFTER;
        int n = (int) Math.ceil(end / FilmShots.STEP);
        for (int i = 0; i <= n; i++) {
            View v = view(t, i * FilmShots.STEP);
            eyes.add(v.eye);
            looks.add(v.look);
        }
        lift(eyes, ground);
        List<FilmShots.Key> out = new ArrayList<>();
        for (int i = 0; i <= n; i++) {
            double[] e = eyes.get(i), l = looks.get(i);
            out.add(new FilmShots.Key(e[0], e[1], e[2], l[0], l[1], l[2], i == 0 ? 0.02 : FilmShots.STEP));
        }
        return out;
    }

    /** Never through a tree, a roof or a hill: up over them, and softly so. */
    private static void lift(List<double[]> eyes, FilmShots.Ground g) {
        int n = eyes.size(), wide = 5;
        double[] up = new double[n], most = new double[n], soft = new double[n];
        for (int i = 0; i < n; i++) {
            double[] e = eyes.get(i);
            int top = FilmShots.Ground.NONE;
            for (int dx = -2; dx <= 2; dx += 2) for (int dz = -2; dz <= 2; dz += 2) top = Math.max(top, g.top((int) Math.floor(e[0]) + dx, (int) Math.floor(e[2]) + dz));
            up[i] = top == FilmShots.Ground.NONE ? 0 : Math.max(0, top + FilmShots.ROOM - e[1]);
        }
        for (int i = 0; i < n; i++) for (int k = Math.max(0, i - wide); k <= Math.min(n - 1, i + wide); k++) most[i] = Math.max(most[i], up[k]);
        for (int i = 0; i < n; i++) {
            double sum = 0;
            int many = 0;
            for (int k = Math.max(0, i - wide); k <= Math.min(n - 1, i + wide); k++) {
                sum += most[k];
                many++;
            }
            soft[i] = Math.max(up[i], sum / many);
        }
        for (int i = 0; i < n; i++) eyes.get(i)[1] = Math.min(FilmShots.HIGHEST_CAMERA, eyes.get(i)[1] + soft[i]);
    }

    /** The view at this moment: one of the six, or the swing between two of them. */
    private static View view(Trip t, double at) {
        double s = at <= t.flight ? at * FLIGHT / t.flight : FLIGHT + (at - t.flight);
        int i = 0;
        while (i + 1 < VIEWS.length && s >= VIEWS[i + 1][0]) i++;
        if (s <= VIEWS[i][1]) return one(t, i, s, at);
        double p = (s - VIEWS[i][1]) / (VIEWS[i + 1][0] - VIEWS[i][1]);
        p = p * p * (3 - 2 * p);   // Pull #56: an even swing, slower in the middle than before
        if (i == 1) return round(t, at, p, s);   // around the bow, not through the mast
        return swing(one(t, i, s, at), one(t, i + 1, s, at), p);
    }

    private static View one(Trip t, int view, double s, double at) {
        double[] b = t.boat.at(Math.min(at, t.flight)), h = t.boat.heading(Math.min(at, t.flight));
        double[] from = t.boat.at(0);
        double back = Math.hypot(from[0] - t.land[0], from[2] - t.land[2]);
        double bx = back < 1 ? 1 : (from[0] - t.land[0]) / back, bz = back < 1 ? 0 : (from[2] - t.land[2]) / back;   // from the plaza to where the boat comes from
        return switch (view) {
            case 0 -> new View(   // the whole world: high behind the boat, slowly down
                    new double[]{from[0] + bx * (62 - 3 * s) - bz * 24, from[1] + 46 - 4 * s, from[2] + bz * (62 - 3 * s) + bx * 24},
                    new double[]{from[0] + (t.land[0] - from[0]) * 0.35, from[1] + (t.land[1] - from[1]) * 0.35, from[2] + (t.land[2] - from[2]) * 0.35});
            case 1 -> beside(b, h, side(t, b, h) * 100, 22, 5, 4.5);
            case 2 -> shoulder(b, h, side(t, b, h) * SHOULDER, 1);
            case 3 -> {   // the lobby from above, coming slowly closer (Pull #56: it stood still)
                double d = s - VIEWS[3][0], far = 175 - 5 * d, aside = 6 * d;
                yield new View(new double[]{t.land[0] + bx * far - bz * aside, Math.max(t.stopY + 60, t.land[1] + 125), t.land[2] + bz * far + bx * aside},
                        new double[]{t.land[0] + bx * 25, t.land[1], t.land[2] + bz * 25});
            }
            case 4 -> {   // low around the plaza, the boat comes in behind it
                double a = Math.atan2(bz, bx) + Math.PI + Math.toRadians(70 - 26 * (s - VIEWS[4][0]));
                yield new View(new double[]{t.land[0] + Math.cos(a) * 32, t.land[1] + 14, t.land[2] + Math.sin(a) * 32},
                        new double[]{t.land[0] + (b[0] - t.land[0]) * 0.12, t.land[1] + 8, t.land[2] + (b[2] - t.land[2]) * 0.12});
            }
            default -> {   // the jump: down with them, then a little back
                double a = Math.atan2(bz, bx) + Math.PI + Math.toRadians(-52), f = Math.max(0, at - t.flight - HANG);
                double y = Math.max(t.land[1] + 1.4, t.stopY + 2 + 6 * f - 0.5 * FALL * f * f), far = 17 + 5 * Math.max(0, f - 1.6);
                yield new View(new double[]{t.land[0] + Math.cos(a) * far, t.land[1] + 7, t.land[2] + Math.sin(a) * far}, new double[]{t.land[0], y, t.land[2]});
            }
        };
    }

    /** 1 or -1: the side of the boat away from the market. */
    private static double side(Trip t, double[] b, double[] h) {
        double[] from = t.boat.at(0);
        double mx = t.market[0] - from[0], mz = t.market[1] - from[2];
        double[] h0 = t.boat.heading(0);
        return h0[0] * mz - h0[1] * mx > 0 ? -1 : 1;   // the same for the whole flight
    }

    /** From beside the boat to behind their shoulder: around the bow, close to them. */
    private static View round(Trip t, double at, double p, double s) {
        double[] b = t.boat.at(at), h = t.boat.heading(at);
        double side = side(t, b, h);
        View a = beside(b, h, side * (100 - (460 - SHOULDER) * p), 22 - 4 * Math.sin(Math.PI * p) - 10.5 * p, 5 + 1.5 * p, 4.5);
        double q = Math.max(0, p * 2 - 1);
        return swing(a, new View(a.eye, shoulder(b, h, side * SHOULDER, 1).look), q * q * (3 - 2 * q));
    }

    /** {@code angle}: degrees from where the bow points. */
    private static View beside(double[] b, double[] h, double angle, double far, double up, double lookUp) {
        double a = Math.atan2(h[1], h[0]) + Math.toRadians(angle);
        return new View(new double[]{b[0] + Math.cos(a) * far, b[1] + up, b[2] + Math.sin(a) * far}, new double[]{b[0], b[1] + lookUp, b[2]});
    }

    private static View shoulder(double[] b, double[] h, double angle, double p) {
        View v = beside(b, h, angle, 11.5, 6.5, 3);
        return new View(v.eye, new double[]{b[0] + h[0] * 45 * p, b[1] - 8 * p, b[2] + h[1] * 45 * p});
    }

    /** Between two views: the place moves straight, the look turns evenly. Going from one point looked at to the other would spin around when the camera passes near one. */
    private static View swing(View a, View b, double p) {
        double[] eye = mix(a.eye, b.eye, p), x = toward(a), y = toward(b);
        double cos = Math.clamp(x[0] * y[0] + x[1] * y[1] + x[2] * y[2], -1.0, 1.0), angle = Math.acos(cos), sin = Math.sin(angle);
        double u = sin < 1e-3 ? 1 - p : Math.sin((1 - p) * angle) / sin, v = sin < 1e-3 ? p : Math.sin(p * angle) / sin, far = x[3] + (y[3] - x[3]) * p;
        return new View(eye, new double[]{eye[0] + (x[0] * u + y[0] * v) * far, eye[1] + (x[1] * u + y[1] * v) * far, eye[2] + (x[2] * u + y[2] * v) * far});
    }

    /** Which way this view looks (length 1), and how far the point is. */
    private static double[] toward(View v) {
        double x = v.look[0] - v.eye[0], y = v.look[1] - v.eye[1], z = v.look[2] - v.eye[2], l = Math.max(1e-6, Math.sqrt(x * x + y * y + z * z));
        return new double[]{x / l, y / l, z / l, l};
    }

    private static double[] mix(double[] a, double[] b, double p) {
        return new double[]{a[0] + (b[0] - a[0]) * p, a[1] + (b[1] - a[1]) * p, a[2] + (b[2] - a[2]) * p};
    }
}
