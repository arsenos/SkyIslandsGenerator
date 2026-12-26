package com.skyislands.social;

import java.nio.file.Files;
import java.nio.file.Path;

/** Pull #39: the guest book's rules and its file. */
public final class GuestBookTest {
    static void check(boolean ok, String what) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
    }

    public static void main(String[] a) throws Exception {
        Path dir = Files.createTempDirectory("guestbook");
        GuestBook.load(dir);
        check(GuestBook.of("i1").isEmpty(), "an island without notes");
        check(GuestBook.write("i1", new GuestBook.Note("u1", "Ann", "h\u00e9 \u00ab ok \u00bb <3", 1)), "the first note is new");
        check(GuestBook.write("i1", new GuestBook.Note("u2", "Bob", "Nice", 2)), "a second writer is new");
        check(GuestBook.of("i1").get(0).by().equals("u2"), "newest first");
        check(!GuestBook.write("i1", new GuestBook.Note("u1", "Ann", "Changed", 3)), "a second note of the same player takes the place of the first");
        check(GuestBook.of("i1").size() == 2 && GuestBook.by("i1", "u1").text().equals("Changed"), "one note each");
        GuestBook.write("i2", new GuestBook.Note("u1", "Ann", "\u00e9t\u00e9 <3", 4));
        GuestBook.load(dir);
        check(GuestBook.of("i1").size() == 2 && GuestBook.by("i2", "u1").text().equals("\u00e9t\u00e9 <3"), "all there after a restart, with accents");
        check(GuestBook.remove("i1", "u2") && !GuestBook.remove("i1", "u2") && GuestBook.of("i1").size() == 1, "a deleted note is gone");
        GuestBook.forgetIsland("i2");
        GuestBook.load(dir);
        check(GuestBook.of("i2").isEmpty() && GuestBook.of("i1").size() == 1, "a deleted island takes its book along");
        for (int i = 0; i < GuestBook.MOST + 5; i++) GuestBook.write("i3", new GuestBook.Note("w" + i, "W", "x" + i, i));
        check(GuestBook.of("i3").size() == GuestBook.MOST && GuestBook.of("i3").get(0).by().equals("w" + (GuestBook.MOST + 4)), "a full book drops the oldest");
        check(GuestBook.clean("  a\n\tb\u200b  c ").equals("a b c"), "one clean line");
        check(GuestBook.clean(null).isEmpty() && GuestBook.clean("x".repeat(500)).length() == GuestBook.LONGEST, "never empty or too long");
        check(!Character.isHighSurrogate(GuestBook.clean("x".repeat(139) + "\ud83d\ude00").charAt(GuestBook.clean("x".repeat(139) + "\ud83d\ude00").length() - 1)), "no half picture sign at the end");
        Files.writeString(dir.resolve("guestbook.json"), "{broken");
        boolean told = false;
        try {
            GuestBook.load(dir);
        } catch (java.io.IOException e) {
            told = true;
        }
        check(told && Files.exists(dir.resolve("guestbook-unreadable.json")), "a broken file is kept and told");
    }
}
