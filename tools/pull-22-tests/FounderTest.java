package com.skyislands.progress;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/** Draft 18: minutes that count, and the 50 free Founder places. */
public class FounderTest {

    static int failures;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    interface Way {
        /** x, z and yaw after this many seconds. */
        double[] at(int second);
    }

    /** How many of these minutes count, looked at every 2 seconds. {@code act}: something done every so many seconds, 0 = never. */
    static int minutes(int minutes, Way way, int act) {
        ActiveTime t = new ActiveTime();
        UUID id = new UUID(1, 2);
        int n = 0;
        for (int s = 0; s <= minutes * 60; s += 2) {
            double[] a = way.at(s);
            if (act > 0 && s % act == 0) t.acted(id);
            if (t.look(id, s * 1000L, a[0], 100, a[1], a[2])) n++;
        }
        return n;
    }

    public static void main(String[] args) throws Exception {
        check("20 hours standing still: nothing", minutes(1200, s -> new double[]{5, 5, 90}, 0) == 0);
        check("20 hours on a mount, straight ahead: nothing", minutes(1200, s -> new double[]{s * 12, 0, 90}, 0) == 0);
        check("looking around without a step: nothing", minutes(60, s -> new double[]{5, 5, s * 20}, 0) == 0);
        check("flying with turns: every minute", minutes(60, s -> new double[]{s * 12, Math.sin(s / 9.0) * 50, Math.cos(s / 9.0) * 40}, 0) == 60);
        check("walking about: every minute", minutes(60, s -> new double[]{Math.sin(s / 20.0) * 20, Math.cos(s / 20.0) * 20, s * 3}, 0) == 60);
        check("one message or block a minute: every minute", minutes(60, s -> new double[]{5, 5, 0}, 60) == 60);
        check("one every 10 minutes: one in ten", minutes(60, s -> new double[]{5, 5, 0}, 600) == 6);
        check("a teleport is not a step", minutes(60, s -> new double[]{s % 120 == 0 ? 5000 : 0, 0, s * 9}, 0) == 0);
        check("turning past north is a small turn", minutes(60, s -> new double[]{s * 5, 0, s % 4 == 0 ? 179.9 : -179.9}, 0) == 0);
        ActiveTime t = new ActiveTime();
        UUID id = new UUID(3, 4);
        t.acted(id);
        check("before the first look: nothing breaks", !t.look(id, 0, 0, 0, 0, 0));
        t.acted(id);
        t.left(id);
        check("they left and came back: the old minute is gone", !t.look(id, 61_000, 0, 0, 0, 0) && !t.look(id, 121_000, 0, 0, 0, 0));
        t.look(id, 130_000, 0, 0, 0, 0);
        t.acted(id);
        check("the clock went back: the minute starts again", !t.look(id, 10_000, 0, 0, 0, 0));

        Path f = Files.createTempDirectory("founder").resolve("founders.json");
        FounderBook b = FounderBook.load(f);
        check("50 places, not for sale", b.freeLeft() == 50 && !b.forSale() && !b.is("p0"));
        check("19 hours 59: not yet", b.earn("p0", "P0", 1199, 1) == FounderBook.Answer.NOT_YET && !b.is("p0"));
        check("buying is refused", b.bought("rich", "Rich", 1) == FounderBook.Answer.FREE_PLACES_LEFT && !b.is("rich"));
        boolean good = true;
        for (int i = 0; i < 50; i++) {
            good &= b.earn("p" + i, "P" + i, 1200, i) == FounderBook.Answer.DONE && b.freeLeft() == 49 - i;
            if (i < 49) good &= b.bought("rich", "Rich", 1) == FounderBook.Answer.FREE_PLACES_LEFT;
        }
        check("50 players with 20 hours: all Founders, and no sale before the last one", good && b.forSale());
        check("number 51 has to buy", b.earn("p51", "P51", 5000, 1) == FounderBook.Answer.FULL && !b.is("p51"));
        check("nobody twice", b.earn("p3", "P3", 1200, 1) == FounderBook.Answer.ALREADY && b.bought("p3", "P3", 1) == FounderBook.Answer.ALREADY);
        for (int i = 0; i < 200; i++) good &= b.bought("b" + i, "B" + i, i) == FounderBook.Answer.DONE;
        check("then no limit", good && b.all().size() == 250);
        FounderBook again = FounderBook.load(f);
        check("read back after a restart", again.all().equals(b.all()) && again.forSale() && again.is("b199"));
        Files.writeString(f, "{broken");
        boolean said = false;
        try {
            FounderBook.load(f);
        } catch (java.io.IOException e) {
            said = true;
        }
        check("a broken file stops it, so no place is given twice", said && Files.readString(f).equals("{broken"));
        check("everybody 1 stall, a Founder 2; one more island", 1 + FounderBook.MORE_STALLS == 2 && FounderBook.MORE_ISLANDS == 1);
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
