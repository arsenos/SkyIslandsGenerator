package com.skyislands.progress;

import java.nio.file.Files;
import java.nio.file.Path;

/** Job 102: the donator keys: for show, 20 places, never lost. */
public class DonatorTest {
    static int bad;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) bad++;
    }

    public static void main(String[] a) throws Exception {
        Path f = Files.createTempDirectory("donators").resolve("donators.json");
        DonatorBook b = DonatorBook.load(f);
        check("nobody at the start", b.all().isEmpty() && b.key("p0") == null);
        for (int i = 0; i < 20; i++) b.give("p" + i, "P" + i, DonatorBook.Key.values()[i % 3], i);
        check("20 places, number 21 is refused", b.all().size() == 20 && b.give("p20", "P20", DonatorBook.Key.BRASS, 99) == DonatorBook.Answer.FULL && b.key("p20") == null);
        check("a better key needs no new place", b.give("p0", "P0", DonatorBook.Key.GILDED, 99) == DonatorBook.Answer.DONE && b.key("p0") == DonatorBook.Key.GILDED);
        check("the same key twice", b.give("p0", "P0", DonatorBook.Key.GILDED, 99) == DonatorBook.Answer.SAME);
        check("the highest key first, then who came first", b.all().get(0).id().equals("p0") && b.all().get(0).since() == 0 && b.all().get(19).key() == DonatorBook.Key.BRASS);
        DonatorBook again = DonatorBook.load(f);
        check("still there after a restart", again.all().equals(b.all()));
        check("taken back, and a place is free", again.take("p3") == DonatorBook.Answer.DONE && again.take("p3") == DonatorBook.Answer.NOBODY && again.give("p20", "P20", DonatorBook.Key.BRASS, 5) == DonatorBook.Answer.DONE);
        check("names of keys", DonatorBook.Key.of(" Silver ") == DonatorBook.Key.SILVER && DonatorBook.Key.of("gold") == null && DonatorBook.Key.of(null) == null);
        Files.writeString(f, "{ broken");
        boolean threw = false;
        try {
            DonatorBook.load(f);
        } catch (java.io.IOException e) {
            threw = true;
        }
        check("a broken file is not written over", threw && Files.readString(f).equals("{ broken"));
        System.out.println(bad == 0 ? "ALL GOOD" : bad + " FAILED");
        if (bad > 0) System.exit(1);
    }
}
