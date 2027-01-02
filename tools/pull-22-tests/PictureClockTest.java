package com.skyislands.cards;

import java.awt.image.BufferedImage;
import java.util.List;

/** Pull #60: which island gets new pictures, and that looking at it piece by piece gives the whole island. */
public class PictureClockTest {
    private static int bad;

    public static void main(String[] args) {
        long h = 3_600_000L, now = 1_000 * h;
        PictureClock c = new PictureClock();
        PictureClock.Island a = new PictureClock.Island("a", true, true), b = new PictureClock.Island("b", true, false), building = new PictureClock.Island("new", false, false);
        check("an island that is still being built waits", c.next(List.of(building), now) == null);
        check("one without pictures goes before one with old ones", "b".equals(c.next(List.of(a, b, building), now)));
        c.drawn("b", now);
        b = new PictureClock.Island("b", true, true);
        check("pictures from before are made again once", "a".equals(c.next(List.of(a, b), now)));
        c.drawn("a", now);
        check("nothing built: nothing to do, not even after a month", c.next(List.of(a, b), now + 720 * h) == null);
        c.changed("a", now + h);
        check("built there: not the same day", c.next(List.of(a, b), now + 23 * h) == null);
        check("built there: a day later it is", "a".equals(c.next(List.of(a, b), now + 24 * h)));
        PictureClock again = new PictureClock();
        again.load(c.save());
        check("remembered after a restart", "a".equals(again.next(List.of(a, b), now + 24 * h)) && again.next(List.of(a, b), now + 23 * h) == null && again.save() == null);
        c.changed("a", now + 25 * h);
        c.drawn("a", now + 24 * h);
        check("built while the picture was made: once more, a day later", c.next(List.of(a, b), now + 47 * h) == null && "a".equals(c.next(List.of(a, b), now + 48 * h)));
        c.failed("a", now + 48 * h);
        check("it failed: not again for an hour", c.next(List.of(a, b), now + 48 * h + 1) == null && "a".equals(c.next(List.of(a, b), now + 49 * h)));
        c.failed("a", now + 49 * h + PictureClock.DAY - PictureClock.RETRY);
        check("an island that is all air: not again before tomorrow", c.next(List.of(a, b), now + 72 * h) == null && "a".equals(c.next(List.of(a, b), now + 73 * h)));
        c.forget("b");
        check("the files are gone: made again", "b".equals(c.next(List.of(new PictureClock.Island("b", true, false)), now)));
        java.util.Properties broken = new java.util.Properties();
        broken.setProperty("a", "what");
        again.load(broken);
        check("a line that can't be read: made again", "a".equals(again.next(List.of(a), now)));

        // three sizes, not on a whole piece of land, also below zero: every column is seen once, and only in its own piece
        for (int wide : new int[]{70, 300, 1000}) {
            int x0 = -45, z0 = 13;
            int[] at = new int[2], wrong = {0}, seen = {0};
            java.util.Set<Long> columns = new java.util.HashSet<>();
            IslandViews v = new IslandViews((x, y, z) -> {
                if (x >> 5 != at[0] || z >> 5 != at[1]) wrong[0]++;
                if (columns.add((long) x << 32 ^ z & 0xffffffffL)) seen[0]++;
                return y <= 100 ? 0xFF40A040 : 0;
            }, x0, 12, z0, x0 + wide, 140, z0 + wide);
            int slices = 0;
            for (int[] land : v.land()) {
                at[0] = land[0];
                at[1] = land[1];
                do slices++; while (!v.step(20_000));
            }
            int stride = Math.max(1, (int) Math.ceil((wide + 1) / 128.0)), side = wide / stride + 1;
            check(wide + " wide: " + v.land().size() + " pieces, " + slices + " slices, all " + seen[0] + " columns", wrong[0] == 0 && seen[0] == side * side);
            BufferedImage top = v.draw(0);
            int green = 0;
            for (int x = 0; x < 320; x++) for (int y = 0; y < 240; y++) if ((top.getRGB(x, y) >> 8 & 255) > (top.getRGB(x, y) & 255) + 60) green++;
            check(wide + " wide: the picture is filled, no holes", Math.abs(green - 216 * 216) < 900);
        }
        if (bad > 0) System.exit(1);
    }

    private static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) bad++;
    }
}
