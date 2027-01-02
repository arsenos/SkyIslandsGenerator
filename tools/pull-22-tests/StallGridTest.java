package com.skyislands.market;

/** Pull #60: more stalls in the settings must not move the ones that are there, else their chests are taken away. */
public class StallGridTest {
    public static void main(String[] args) {
        MarketConfig c = new MarketConfig();
        c.maxStalls = 16;
        StallGrid few = StallGrid.layout("m", 100, -40, 100, -40, 300, c);
        c.maxStalls = 32;
        StallGrid many = StallGrid.layout("m", 100, -40, 100, -40, 300, c);
        int bad = 0, same = 0;
        for (int i = 0; i < few.count(); i++) {
            double[] at = few.centre(i);
            if (many.indexAt((int) Math.floor(at[0]), (int) Math.floor(at[1])) == i) same++;
        }
        bad += check("16 to 32 stalls: all " + same + " of " + few.count() + " stay, their chests too", few.count() == 16 && many.count() == 32 && same == 16);
        StallGrid moved = StallGrid.layout("m", 400, -40, 400, -40, 300, c);
        int kept = 0;
        for (int i = 0; i < many.count(); i++) {
            double[] at = many.centre(i);
            if (moved.indexAt((int) Math.floor(at[0]), (int) Math.floor(at[1])) == i) kept++;
        }
        bad += check("another market, 300 blocks away: no old chest counts (" + kept + ")", kept == 0);
        if (bad > 0) System.exit(1);
    }

    private static int check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        return ok ? 0 : 1;
    }
}
