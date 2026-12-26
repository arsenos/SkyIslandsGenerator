package com.skyislands.film;

import java.util.List;

/** Pull #39: the camera of the films, flown over pretend islands. */
public final class FilmTest {
    private static int bad;

    private static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) bad++;
    }

    /** A round island with a mountain, trees and a village. */
    private static FilmShots.Ground island(int radius, int hill, boolean village) {
        return new FilmShots.Ground() {
            public int top(int x, int z) {
                double d = Math.hypot(x, z);
                if (d > radius) return NONE;
                int y = 150 + (int) (hill * Math.exp(-(Math.pow(x - radius * 0.5, 2) + z * z) / (radius * radius * 0.03)));
                if (made(x, z)) return y + 9;
                return Math.floorMod(x * 31 + z * 17, 23) == 0 ? y + 11 : y;   // a tree
            }

            public boolean made(int x, int z) {
                return village && Math.abs(x + radius / 2) < 10 && Math.abs(z - radius / 4) < 10;
            }
        };
    }

    private static void path(String name, FilmShots.Ground g, FilmShots.Shot s) {
        double worst = 99, jump = 0, sight = 99;
        FilmShots.Key was = null;
        for (FilmShots.Key k : s.keys()) {
            int top = g.top((int) Math.floor(k.x()), (int) Math.floor(k.z()));
            if (top != FilmShots.Ground.NONE) worst = Math.min(worst, k.y() - top);
            if (was != null) jump = Math.max(jump, Math.abs(k.y() - was.y()));
            was = k;
            if (s.what() == FilmShots.What.EDGE) continue;
            double far = Math.hypot(k.lookX() - k.x(), k.lookZ() - k.z());
            for (double d = 2; d < far * 0.75; d += 1) {
                double t = d / far;
                int at = g.top((int) Math.floor(k.x() + (k.lookX() - k.x()) * t), (int) Math.floor(k.z() + (k.lookZ() - k.z()) * t));
                if (at != FilmShots.Ground.NONE) sight = Math.min(sight, k.y() + (k.lookY() - k.y()) * t - at);
            }
        }
        check(name + " " + s.what() + ": over the ground (" + Math.round(worst) + "), sees it (" + Math.round(sight) + "), smooth (" + Math.round(jump * 10) / 10.0 + ")",
                worst >= 4 && sight > (s.what() == FilmShots.What.WHOLE ? -20 : -4) && jump < 6);
    }

    public static void main(String[] a) {
        for (int radius : new int[]{40, 100, 200, 700}) {
            for (int hill : new int[]{0, 60}) {
                for (boolean village : new boolean[]{false, true}) {
                    FilmShots.Ground g = island(radius, hill, village);
                    double[] spawn = {0.5, g.top(0, 0) + 1, 0.5};
                    String name = "island " + radius + "/" + hill + (village ? "/village" : "");
                    List<FilmShots.Shot> film = FilmShots.tour(g, spawn, radius * 2, 10, radius * 7L + hill);
                    double all = film.stream().mapToDouble(FilmShots.Shot::seconds).sum();
                    check(name + ": " + film.size() + " shots, " + all + " s", film.size() >= 3 && film.size() <= 5 && all > 6 && all < 10.01);
                    check(name + ": ends where you land", film.get(film.size() - 1).what() == FilmShots.What.LANDING);
                    if (village && radius <= 200) check(name + ": shows what is built", film.stream().anyMatch(s -> s.what() == FilmShots.What.BUILT));
                    if (hill > 0 && radius <= 200) check(name + ": shows the mountain", film.stream().anyMatch(s -> s.what() == FilmShots.What.HIGHEST));
                    for (FilmShots.Shot s : film) path(name, g, s);
                    for (FilmShots.Shot s : film) for (FilmShots.Key k : s.keys()) {
                        if (Math.hypot(k.x(), k.z()) > FilmShots.REACH + 45 || k.y() > 319 || k.y() < 1) check(name + ": the camera is out of reach at " + k, false);
                    }
                }
            }
        }
        FilmShots.Ground nothing = new FilmShots.Ground() {
            public int top(int x, int z) { return NONE; }

            public boolean made(int x, int z) { return false; }
        };
        check("land that isn't loaded gives a film too", FilmShots.tour(nothing, new double[]{0, 150, 0}, 300, 10, 5).size() >= 3);
        if (bad > 0) System.exit(1);
    }
}
