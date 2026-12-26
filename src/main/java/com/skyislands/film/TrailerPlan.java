package com.skyislands.film;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pull #40: the trailer by the clock. Every cut stands on a beat of the sound (seconds measured in the TRAILER thread, the same for both
 * languages), so the picture never waits: a cut whose land comes late only stays black longer.
 *
 * <p>Plain Java on purpose (no server classes), so FilmTest can check it.
 */
final class TrailerPlan {

    /** How many top islands it shows. */
    static final int ISLANDS = 6;
    /** From here on the last screen covers everything: black, logo, name, slogan. */
    static final double CARD = 59.28;
    /** The sound is over. */
    static final double END = 63.6;

    /** What the camera does. */
    enum Move {SKY, ARRIVE, OVER, WIDE, CLOSE, SIGHT, EVENING, RISE, QUIET, OUT}

    /** Where: the lobby, the market, or the island of one of the six slots (0 = the first one shown, 5 = first place). */
    static final int LOBBY = -1, MARKET = -2;

    /** {@code hour}: the time of day in the player's sky. {@code sign}: the island's name stands on the screen. {@code weather}: or null. */
    record Cut(double at, double until, int where, @Nonnull Move move, double hour, boolean sign, String weather) {
        double seconds() {
            return until - at;
        }
    }

    /** The sun is up from 4.8 to 19.2 in this game. The day goes by in the film: night, dawn, day, evening, night. */
    static final List<Cut> CUTS = List.of(
            new Cut(0, 7.5, LOBBY, Move.SKY, 23.5, false, null),
            new Cut(7.5, 13.2, LOBBY, Move.ARRIVE, 6.2, false, "Zone1_Foggy_Light"),
            new Cut(13.2, 18.4, MARKET, Move.OVER, 9, false, null),
            new Cut(18.4, 21.5, 0, Move.WIDE, 11, true, null),
            new Cut(21.5, 24.5, 1, Move.CLOSE, 13, true, null),
            new Cut(24.5, 29.6, 2, Move.SIGHT, 15.5, true, null),
            // "And when the evening lanterns glow on every island, row by row": two islands in the last light
            new Cut(29.6, 32.6, 2, Move.EVENING, 19.6, false, null),
            new Cut(32.6, 35.6, 3, Move.EVENING, 19.8, false, null),
            new Cut(35.6, 41.04, 3, Move.SIGHT, 18.4, true, null),
            new Cut(41.04, 44.1, 4, Move.CLOSE, 18.7, true, null),
            new Cut(44.1, 47.9, 5, Move.RISE, 18.9, true, null),
            new Cut(47.9, 52.44, LOBBY, Move.QUIET, 21.5, false, null),
            new Cut(52.44, CARD, LOBBY, Move.OUT, 23.5, false, null));

    private TrailerPlan() {
    }

    /** The cut of this second, or -1 when the last screen is up. */
    static int cutAt(double second) {
        for (int i = CUTS.size() - 1; i >= 0; i--) if (second >= CARD) return -1;
        else if (second >= CUTS.get(i).at()) return i;
        return 0;
    }

    /** Which island (0 = the best) stands in this slot when there are {@code n}: the best ones come back when there are fewer than six. -1 without any. */
    static int rank(int slot, int n) {
        return n <= 0 ? -1 : (ISLANDS - 1 - slot) % n;
    }

    /** True when this is the time an island is shown with its place: its last time. */
    static boolean placed(int slot, int n) {
        return ISLANDS - 1 - slot < n;
    }

    /** The camera of a cut. {@code spawn}: where people land; {@code side}: another angle for each cut, so no island is shown twice the same way. */
    @Nonnull
    static FilmShots.Shot shot(@Nonnull Cut cut, @Nonnull FilmShots.Ground g, @Nonnull double[] spawn, double width, double side) {
        double x = spawn[0], y = spawn[1], z = spawn[2], s = cut.seconds();
        double wide = Math.clamp(width * 0.5, 48, 125);
        FilmShots.What whole = FilmShots.What.WHOLE;
        return switch (cut.move()) {
            case SKY -> {
                // in the open sky beside the island, looking away from it: over the clouds, then up into the stars
                double[] open = FilmShots.openSky(g, (int) Math.floor(x), (int) Math.floor(z), side);
                double dx = Math.cos(open[0]), dz = Math.sin(open[0]), d = open[1], low = open[2] > 0 ? y - 8 : y + 55;
                yield FilmShots.fly(FilmShots.What.SKY, g, new double[]{x + dx * d, low, z + dz * d}, new double[]{x + dx * d, low + 14, z + dz * d},
                        new double[]{x + dx * (d + 200), low - 40, z + dz * (d + 200)}, new double[]{x + dx * (d + 170), low + 130, z + dz * (d + 170)}, s);
            }
            case ARRIVE -> FilmShots.orbit(whole, g, x, y + 4, z, Math.min(150, wide * 1.35), Math.min(95, wide), 22, 34, side, 0.7, s);
            case OVER -> FilmShots.orbit(whole, g, x, y + 2, z, 74, 42, 42, 17, side, 0.75, s);
            case WIDE -> FilmShots.orbit(whole, g, x, y + 2, z, wide * 1.15, wide * 0.8, 52, 34, side, 0.45, s);
            case EVENING -> FilmShots.orbit(whole, g, x, y + 2, z, wide, wide * 1.1, 24, 30, side, 0.3, s);
            case CLOSE, SIGHT -> {
                FilmShots.Sight best = best(g, spawn, width);
                boolean close = cut.move() == Move.CLOSE;
                if (best == null) yield FilmShots.orbit(whole, g, x, y + 2, z, close ? 46 : 62, close ? 58 : 40, close ? 14 : 30, close ? 28 : 15, side, 0.6, s);
                yield FilmShots.orbit(best.what(), g, best.x(), best.y(), best.z(), close ? 28 : 44, close ? 40 : 27, close ? 9 : 22, close ? 18 : 10, side, 0.65, s);
            }
            case RISE -> FilmShots.orbit(whole, g, x, y + 3, z, 40, Math.min(130, wide * 1.1), 13, 58, side, 0.95, s);
            case QUIET -> {
                double dx = Math.cos(side), dz = Math.sin(side);
                double[] a = {x + dx * 27, y + 7, z + dz * 27}, b = {x + dx * 19 - dz * 5, y + 6, z + dz * 19 + dx * 5}, eyes = {x, y + 3, z};
                yield FilmShots.fly(FilmShots.What.LANDING, g, a, b, eyes, new double[]{x, y + 5, z}, s);
            }
            case OUT -> FilmShots.orbit(whole, g, x, y + 3, z, 30, 160, 12, 98, side, 0.75, s);
        };
    }

    /** What players built, else the highest point, else null. */
    private static FilmShots.Sight best(FilmShots.Ground g, double[] spawn, double width) {
        FilmShots.Sight out = null;
        for (FilmShots.Sight s : FilmShots.sights(g, (int) Math.floor(spawn[0]), (int) Math.floor(spawn[2]), (int) Math.clamp(width / 2, 40, 110), spawn[1])) {
            if (s.what() == FilmShots.What.BUILT) return s;
            if (out == null) out = s;
        }
        return out;
    }

    // ------------------------------------------------------------------ the words

    /** One subtitle: when, and one or two lines. */
    record Line(double from, double to, @Nonnull String one, @Nonnull String two) {
    }

    private static final Pattern TIMES = Pattern.compile("(\\d+):(\\d+):(\\d+)[,.](\\d+)\\s*-->\\s*(\\d+):(\\d+):(\\d+)[,.](\\d+)");

    /** Reads an .srt file as it comes from the TRAILER thread. A block that can't be read is left out. */
    @Nonnull
    static List<Line> subtitles(@Nonnull String srt) {
        List<Line> out = new ArrayList<>();
        for (String block : srt.replace("\uFEFF", "").replace("\r", "").split("\n\\s*\n")) {
            Matcher m = TIMES.matcher(block);
            if (!m.find()) continue;
            List<String> text = block.substring(m.end()).lines().map(String::strip).filter(l -> !l.isEmpty()).toList();
            if (text.isEmpty()) continue;
            out.add(new Line(seconds(m, 1), seconds(m, 5), text.get(0), text.size() > 1 ? String.join(" ", text.subList(1, text.size())) : ""));
        }
        return out;
    }

    private static double seconds(Matcher m, int g) {
        return Integer.parseInt(m.group(g)) * 3600 + Integer.parseInt(m.group(g + 1)) * 60 + Integer.parseInt(m.group(g + 2)) + Integer.parseInt(m.group(g + 3)) / 1000.0;
    }

    /** The line of this second, or null between two. */
    static Line lineAt(@Nonnull List<Line> lines, double second) {
        for (Line l : lines) if (second >= l.from() && second < l.to()) return l;
        return null;
    }
}
