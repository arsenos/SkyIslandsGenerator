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

    /** Pull #49: the one shot of the arrival, from four sides, with the market on either side, over a lobby with trees and a village. */
    private static void arrival() {
        FilmShots.Ground g = island(130, 40, true);
        for (int side = 0; side < 8; side++) {
            double dx = Math.cos(side * Math.PI / 4), dz = Math.sin(side * Math.PI / 4), dist = 380, sw = 0.35 * dist, stop = 171;
            double[] s = {dx * dist, stop + 30, dz * dist}, e = {0, stop, 0}, c = {(s[0] + e[0]) / 2 - dz * sw, (s[1] + e[1]) / 2 + 6, (s[2] + e[2]) / 2 + dx * sw};
            BoatShot.Boat boat = new BoatShot.Boat() {
                double u(double t) {
                    double x = Math.clamp(t / 24, 0.0, 1.0);
                    return x * x * (3 - 2 * x);
                }

                public double[] at(double t) {
                    double u = u(t), v = 1 - u;
                    return new double[]{v * v * s[0] + 2 * v * u * c[0] + u * u * e[0], v * v * s[1] + 2 * v * u * c[1] + u * u * e[1], v * v * s[2] + 2 * v * u * c[2] + u * u * e[2]};
                }

                public double[] heading(double t) {
                    double u = u(t), x = 2 * (1 - u) * (c[0] - s[0]) + 2 * u * (e[0] - c[0]), z = 2 * (1 - u) * (c[2] - s[2]) + 2 * u * (e[2] - c[2]), l = Math.hypot(x, z);
                    return new double[]{x / l, z / l};
                }
            };
            var keys = BoatShot.keys(boat, 24, new double[]{0, 151, 0}, stop, new double[]{side % 2 == 0 ? 400 : -400, 200}, g);
            double at = 0, over = 99, fast = 0, turn = 0, mast = 99, sees = 1;
            double[] was = null;
            for (int i = 0; i < keys.size(); i++) {
                FilmShots.Key k = keys.get(i);
                at = i * FilmShots.STEP;
                int top = g.top((int) Math.floor(k.x()), (int) Math.floor(k.z()));
                if (top != FilmShots.Ground.NONE) over = Math.min(over, k.y() - top);
                double lx = k.lookX() - k.x(), ly = k.lookY() - k.y(), lz = k.lookZ() - k.z(), l = Math.sqrt(lx * lx + ly * ly + lz * lz);
                double[] now = {k.x(), k.y(), k.z(), lx / l, ly / l, lz / l};
                double[] b = boat.at(Math.min(at, 24));
                if (at <= 24) mast = Math.min(mast, Math.hypot(k.x() - b[0], k.z() - b[2]));
                double bl = Math.sqrt(Math.pow(b[0] - now[0], 2) + Math.pow(b[1] + 3 - now[1], 2) + Math.pow(b[2] - now[2], 2));
                double cos = (now[3] * (b[0] - now[0]) + now[4] * (b[1] + 3 - now[1]) + now[5] * (b[2] - now[2])) / bl;
                if (at <= BoatShot.VIEWS[0][1] || at >= BoatShot.VIEWS[1][0] && at <= BoatShot.VIEWS[2][1]) sees = Math.min(sees, cos);
                if (was != null) {
                    fast = Math.max(fast, Math.sqrt(Math.pow(now[0] - was[0], 2) + Math.pow(now[1] - was[1], 2) + Math.pow(now[2] - was[2], 2)) / FilmShots.STEP);
                    turn = Math.max(turn, Math.toDegrees(Math.acos(Math.clamp(now[3] * was[3] + now[4] * was[4] + now[5] * was[5], -1.0, 1.0))) / FilmShots.STEP);
                }
                if (side == 0 && was != null && System.getProperty("path") != null) System.out.printf("%.1f eye %.0f %.0f %.0f boat %.0f %.0f %.0f off %.0f turn %.0f%n", at, now[0], now[1], now[2], b[0], b[1], b[2], Math.hypot(k.x() - b[0], k.z() - b[2]),
                        Math.toDegrees(Math.acos(Math.clamp(now[3] * was[3] + now[4] * was[4] + now[5] * was[5], -1.0, 1.0))) / FilmShots.STEP);
                was = now;
            }
            check("arrival " + side + ": over the ground (" + Math.round(over) + "), never in the mast (" + Math.round(mast) + "), the boat is in the picture (" + Math.round(Math.toDegrees(Math.acos(sees))) + " degrees), at most " + Math.round(fast) + " blocks and " + Math.round(turn) + " degrees a second",
                    over >= 4 && mast > 6 && sees > 0.75 && fast < 260 && turn < 200);
        }
    }

    /** Pull #40: the cuts, the islands in them, the subtitles and the cameras. */
    private static void trailer() throws Exception {
        List<TrailerPlan.Cut> cuts = TrailerPlan.CUTS;
        boolean chain = cuts.get(0).at() == 0 && cuts.get(cuts.size() - 1).until() == TrailerPlan.CARD;
        for (int i = 1; i < cuts.size(); i++) chain &= cuts.get(i).at() == cuts.get(i - 1).until();
        check("trailer: the cuts follow each other from 0 to the last screen", chain);
        check("trailer: takes of 3 to 8 seconds", cuts.stream().allMatch(c -> c.seconds() > 2.9 && c.seconds() < 8));
        check("trailer: the lobby and the market come first", cuts.get(1).where() == TrailerPlan.LOBBY && cuts.get(2).where() == TrailerPlan.MARKET && cuts.get(3).where() == 0);
        check("trailer: which cut when", TrailerPlan.cutAt(-0.1) == 0 && TrailerPlan.cutAt(7.49) == 0 && TrailerPlan.cutAt(7.5) == 1 && TrailerPlan.cutAt(59.27) == cuts.size() - 1 && TrailerPlan.cutAt(59.28) == -1);
        for (int n = 0; n <= 8; n++) {
            StringBuilder s = new StringBuilder();
            boolean ok = true;
            for (int slot = 0; slot < 6; slot++) {
                int r = TrailerPlan.rank(slot, n);
                s.append(r).append(TrailerPlan.placed(slot, n) ? "! " : " ");
                ok &= n == 0 ? r == -1 : r >= 0 && r < n && (!TrailerPlan.placed(slot, n) || r == 5 - slot);
            }
            check("trailer: " + n + " islands: " + s.toString().trim(), ok && (n == 0 || TrailerPlan.rank(5, n) == 0));
        }
        for (String file : new String[]{FilmMaker.WORDS_EN, FilmMaker.WORDS_FR}) {
            String srt = new String(FilmTest.class.getResourceAsStream(file).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            List<TrailerPlan.Line> lines = TrailerPlan.subtitles(srt);
            boolean order = true;
            for (int i = 0; i < lines.size(); i++) order &= lines.get(i).from() < lines.get(i).to() && (i == 0 || lines.get(i).from() >= lines.get(i - 1).to());
            check(file + ": " + lines.size() + " lines, in order, over before the last screen", lines.size() == 15 && order && lines.get(14).to() < TrailerPlan.CARD);
            check(file + ": every line fits", lines.stream().allMatch(l -> l.one().length() <= 60 && l.two().length() <= 60));
            check(file + ": its sound is there and is Ogg Vorbis", ogg("/Common/Music/SkyIslands/" + file.substring(6).replace(".srt", ".ogg")));
        }
        check("subtitles: two lines, Windows line ends and a mark at the start", TrailerPlan.subtitles("\uFEFF1\r\n00:00:01,500 --> 00:00:02,000\r\nOne\r\nTwo\r\n\r\n2\r\n00:01:00.000 --> 00:01:01.000\r\nThree\r\n")
                .equals(List.of(new TrailerPlan.Line(1.5, 2, "One", "Two"), new TrailerPlan.Line(60, 61, "Three", ""))));
        for (int radius : new int[]{40, 100, 200, 700}) for (int hill : new int[]{0, 60}) for (boolean village : new boolean[]{false, true}) {
            FilmShots.Ground g = island(radius, hill, village);
            double[] spawn = {0.5, g.top(0, 0) + 1, 0.5};
            for (int i = 0; i < cuts.size(); i++) {
                FilmShots.Shot s = TrailerPlan.shot(cuts.get(i), g, spawn, radius * 2, radius + i * 2.4);
                String name = "trailer " + radius + "/" + hill + (village ? "/village " : " ") + cuts.get(i).move();
                if (s.what() != FilmShots.What.SKY) path(name, g, s);
                else check(name + ": in the open", s.keys().stream().allMatch(k -> g.top((int) Math.floor(k.x()), (int) Math.floor(k.z())) == FilmShots.Ground.NONE
                        || g.top((int) Math.floor(k.x()), (int) Math.floor(k.z())) < k.y() - 3));
                check(name + ": as long as its cut, within reach", Math.abs(s.seconds() - cuts.get(i).seconds()) < 0.01 && s.keys().stream().allMatch(k -> Math.hypot(k.x(), k.z()) <= FilmShots.REACH + 20 && k.y() < 319 && k.y() > 1));
                FilmShots.Shot late = FilmShots.after(s, 1.1);
                check(name + ": a late start ends at the same moment", late.keys().get(0).seconds() == 0 && Math.abs(late.seconds() - (s.seconds() - 1.1)) < 0.25);
            }
        }
    }

    private static boolean ogg(String file) throws Exception {
        try (java.io.InputStream in = FilmTest.class.getResourceAsStream(file)) {
            byte[] b = in == null ? new byte[0] : in.readNBytes(64);
            return b.length == 64 && new String(b, 0, 4).equals("OggS") && new String(b, 28, 7, java.nio.charset.StandardCharsets.ISO_8859_1).endsWith("vorbis");
        }
    }

    public static void main(String[] a) throws Exception {
        arrival();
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
        trailer();
        if (bad > 0) System.exit(1);
    }
}
