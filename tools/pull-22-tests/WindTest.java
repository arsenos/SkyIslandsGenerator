package com.skyislands.wind;

/** Pull #60: flies through the wind corridors without the game. */
public class WindTest {
    private static final WindField.Force F = new WindField.Force(100, 25, 8, 14);
    private static final double DT = 0.125;
    private static int bad;

    public static void main(String[] args) {
        check("heights: 210 nothing, 225 and 265 east or west, 275 and 315 north or south, 320 nothing",
                WindField.at(50, 210, 50) == null && !WindField.at(50, 225, 50).top() && !WindField.at(50, 265, 50).top()
                        && WindField.at(50, 275, 50).top() && WindField.at(50, 315, 50).top() && WindField.at(50, 320, 50) == null);
        boolean turns = true, wide = true, full = true;
        for (boolean top : new boolean[]{true, false}) for (long k = -60; k < 60; k++) {   // across the zero line too
            double y = top ? 295 : 245;
            WindField.Wind a = in(top, k * 100 + 1, y), b = in(top, k * 100 + 99, y), next = in(top, k * 100 + 101, y);
            wide &= a.x() == b.x() && a.z() == b.z();
            turns &= next.x() == -b.x() && next.z() == -b.z();
            full &= in(top, k * 100 + 50, y).share() == 1;
        }
        check("every corridor is 100 wide, 6000 blocks each way", wide);
        check("the next one blows the other way", turns);
        check("full wind in the middle", full);
        check("first ones: south to north on top, west to east below", WindField.at(50, 295, 7).z() == -1 && WindField.at(7, 245, 50).x() == 1);
        check("the names fit: north and east", WindField.way(WindField.at(50, 295, 7)).equals("north") && WindField.way(WindField.at(7, 245, 50)).equals("east"));
        check("no push on a border line", in(true, 100, 295).share() == 0 && WindField.at(50, 270, 50).share() == 0 && in(false, 0, 245).share() == 0);

        double[] p = {5050, 295, 9000}, v = {0, -3, -9};
        double fullAt = -1, most = 0, jump = 0, gap = 0;
        for (double t = 0; p[2] > 7000 - 1; t += DT) {
            WindField.Wind w = WindField.at(p[0], p[1], p[2]);
            if (w == null || w.share() < 1) gap++;
            double[] add = WindField.push(w, F, v, DT);
            jump = Math.max(jump, Math.abs(add[2]));
            v[2] += add[2];
            p[2] += v[2] * DT;
            most = Math.max(most, -v[2]);
            if (fullAt < 0 && -v[2] >= 90) fullAt = t;
            if (t > 120) break;
        }
        check("2000 blocks without a gap", gap == 0 && p[2] <= 7000);
        check("fast within 5 seconds (" + fullAt + "), never over 100 (" + Math.round(most) + "), at most " + jump + " a push", fullAt > 0 && fullAt <= 5 && most <= 100.01 && jump <= 3.2);

        double[] against = WindField.push(WindField.at(50, 295, 0), F, new double[]{0, 0, 30}, DT);
        check("against the wind: it blows its own way", against[2] < 0);
        check("faster than the wind: no brake", WindField.push(WindField.at(50, 295, 0), F, new double[]{0, 0, -140}, DT)[2] == 0);
        double[] dive = {0, -40, 0}, level = {0, -1, 0};
        check("a dive goes on, a level glide is held", WindField.push(WindField.at(50, 295, 0), F, dive, DT)[1] <= 1 && WindField.push(WindField.at(50, 295, 0), F, level, DT)[1] > 0);

        double x = 0, side = 0;
        int flips = 0;
        for (double t = 0; t < 30; t += DT) {   // along the border of two corridors, weaving half a block
            x = 100 + 0.5 * Math.sin(t * 3);
            double[] add = WindField.push(WindField.at(x, 295, 0), F, new double[]{0, 0, 0}, DT);
            if (Math.abs(add[2]) > 0.4) flips++;
            side = Math.max(side, Math.abs(add[2]));
        }
        check("30 seconds along a border: no shaking (at most " + side + " a push)", flips == 0);

        WindField.Rising r = new WindField.Rising(10, 125, 10, 7);
        double y = 126, vy = -2, seconds = 0;
        while (y < 225 && seconds < 60) {
            vy += WindField.lift(r, F, 10, y, 10, vy, DT) - 3 * DT;   // a glider sinks a little
            y += vy * DT;
            seconds += DT;
        }
        check("the rising wind brings a glider to 225 in " + seconds + " s", y >= 225 && seconds < 15);
        check("beside it, and far below, nothing", WindField.lift(r, F, 18, 150, 10, 0, DT) == 0 && WindField.lift(r, F, 10, 110, 10, 0, DT) == 0 && WindField.lift(r, F, 10, 260, 10, 0, DT) == 0);
        if (bad > 0) System.exit(1);
    }

    /** {@code across}: x in the top layer, z in the lower one. */
    private static WindField.Wind in(boolean top, double across, double y) {
        return top ? WindField.at(across, y, 33) : WindField.at(33, y, across);
    }

    private static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) bad++;
    }
}
