package com.skyislands.music;

import java.nio.file.*;
import java.util.*;

/** Pull #43: our own songs take turns. Pull #49: at random, never one of the last 4, a quiet that grows, on at the start; what a player switches off; and their files are as long as we think. */
public class TurnsTest {

    static int failures;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    /** Plays this many seconds and returns every start as "second name". */
    static List<String> run(Turns t, List<Turns.Track> list, boolean atOnce, int from, int to) {
        List<String> out = new ArrayList<>();
        Turns.Track before = null;
        for (int s = from; s < to; s++) {
            Turns.Track now = atOnce ? t.now(List.of(), list.get(0), "isle", s * 1000L) : t.now(list, null, "", s * 1000L);
            if (now != before && now != null) out.add(s + " " + now.id());
            before = now;
        }
        return out;
    }

    static List<Turns.Track> tracks(List<OurSongs.Tune> list) {
        return list.stream().map(x -> new Turns.Track(x.id(), x.seconds())).toList();
    }

    static String song(String start) {
        return start.substring(start.indexOf(' ') + 1);
    }

    static int at(String start) {
        return Integer.parseInt(start.substring(0, start.indexOf(' ')));
    }

    private static void playNow() {
        // Pull #59: Play now
        Turns.Track ask = new Turns.Track("asked", 100), isle = new Turns.Track("isle", 100), other = new Turns.Track("other", 100);
        Turns t9 = new Turns(new Random(1));
        t9.now(List.of(other), null, "", 0);
        t9.ask(ask, 1000);
        check("Play now: at once, also a song that's off", ask.equals(t9.now(List.of(other), null, "", 1000)));
        check("it goes on when they arrive on an island", ask.equals(t9.now(List.of(other), isle, "isle", 50_000)));
        check("it plays to its end, then the island's first song comes", t9.now(List.of(other), isle, "isle", 98_000) == null && isle.equals(t9.now(List.of(other), isle, "isle", 99_000)));
        t9.ask(isle, 99_500);
        check("the song that plays already goes on", isle.equals(t9.now(List.of(), null, "isle", 100_000)));
        t9.unask("isle");
        check("switched off: it stops", t9.now(List.of(), null, "isle", 101_000) == null);
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("songs");
        OurSongs.load(dir);
        Path songs = dir.resolve("Songs");
        OurSongs.scan(songs);
        check("the four songs are in the new folder: " + OurSongs.all().stream().map(s -> s.name() + " " + s.length()).toList(), OurSongs.all().stream().map(s -> s.name() + " " + s.length()).toList().equals(List.of("Carousel 2:00", "Clockwork Waltz 2:10", "Floating Isles Theme 2:17", "Gears Turning 2:10")));
        check("Pull #49: ours are on at the start, each at its own place", !OurSongs.on(OurSongs.Place.EVERYWHERE).isEmpty() && OurSongs.on(OurSongs.Place.MARKET).stream().anyMatch(x -> x.name().equals("Carousel")));
        check("nothing on: silence for an hour", run(new Turns(), List.of(), false, 0, 3600).isEmpty());

        playNow();
        List<Turns.Track> many = new ArrayList<>();
        for (int i = 0; i < 9; i++) many.add(new Turns.Track("song" + i, 100 + i * 10));
        for (int seed = 0; seed < 20; seed++) {
            List<String> day = run(new Turns(new Random(seed)), many, false, 0, 6 * 3600);
            boolean again = false, order = true;
            for (int i = 0; i < day.size(); i++) for (int k = 1; k <= 4 && i - k >= 0; k++) again |= song(day.get(i)).equals(song(day.get(i - k)));
            Map<String, Integer> length = new HashMap<>();
            many.forEach(x -> length.put(x.id(), x.seconds()));
            int most = 0;
            for (int i = 1; i < day.size(); i++) {
                int quiet = at(day.get(i)) - at(day.get(i - 1)) - (length.get(song(day.get(i - 1))) - 4);
                order &= Math.abs(quiet - Math.min(300, 15 * i)) <= 1;
                most = Math.max(most, quiet);
            }
            if (seed == 0 || again || !order) check("six hours, " + day.size() + " songs: never one of the last 4 again, the quiet grows by 15 seconds up to " + most, !again && order && most <= 301);
        }
        Turns rise = new Turns(new Random(1));
        Turns.Track same = new Turns.Track("same", 20), otherSong = new Turns.Track("other", 20);
        rise.now(List.of(same), null, "", 0);
        rise.now(List.of(same), null, "", 4_000);
        rise.now(List.of(same), null, "", 20_000);
        rise.now(List.of(same), null, "", 35_000);
        rise.now(List.of(same), null, "", 51_000);
        rise.now(List.of(otherSong), otherSong, "another-isle", 60_000);
        rise.now(List.of(same), null, "another-isle", 76_000);
        check("another island starts the quiet at 15 seconds again", same.equals(rise.now(List.of(same), null, "another-isle", 91_000)));
        // Pull #60: the gaps of an island's playlist, however long the quiet has become elsewhere
        List<Turns.Track> pool = List.of(new Turns.Track("one", 20), new Turns.Track("two", 20));
        for (boolean first : new boolean[]{true, false}) {
            Turns gaps = new Turns(new Random(3));
            run(gaps, pool, false, 0, 3 * 3600);
            int come = 3 * 3600, heard = -1, silent = 0, most = 0;
            for (int s = come; s < come + 120; s++) {
                Turns.Track x = gaps.now(pool, first ? new Turns.Track("hello", 20) : null, "isle", s * 1000L);
                if (x != null && heard < 0) heard = s - come;
                silent = x == null ? silent + 1 : 0;
                most = Math.max(most, silent);
            }
            check("an island " + (first ? "with" : "without") + " a first song: music after " + heard + " s, longest quiet in two minutes " + most + " s", heard >= 0 && heard <= (first ? 0 : 9) && most <= 46);
        }
        check("two players hear another order", !run(new Turns(new Random(1)), many, false, 0, 3600).equals(run(new Turns(new Random(2)), many, false, 0, 3600)));
        check("the first one waits a few seconds", at(run(new Turns(), many, false, 0, 60).get(0)) == 4);
        List<String> two = run(new Turns(), many.subList(0, 2), false, 0, 7200);
        boolean twice = false;
        for (int i = 1; i < two.size(); i++) twice |= song(two.get(i)).equals(song(two.get(i - 1)));
        check("only two songs: they take turns", two.size() > 10 && !twice);

        OurSongs.Tune carousel = OurSongs.byId("SkyIslands_Own_Song_Carousel_1");
        Turns t = new Turns();
        run(t, many, false, 0, 60);
        List<String> market = run(t, tracks(List.of(carousel)), false, 60, 500);
        check("the market's own song starts there after the fade, and comes again after some quiet: " + market, market.size() >= 2 && at(market.get(0)) == 68);
        check("switched off while it plays: it stops", t.now(List.of(), null, "", 500_000) == null);
        Turns on = new Turns();
        run(on, List.of(), false, 0, 600);
        check("switched on: it starts within seconds", at(run(on, many, false, 600, 700).get(0)) <= 604);
        Turns isle = new Turns();
        run(isle, many, false, 0, 30);
        check("a song picked for the island starts right away", at(run(isle, List.of(new Turns.Track("picked", 90)), true, 30, 60).get(0)) == 30);
        Turns gap = new Turns();
        run(gap, List.of(new Turns.Track("one", 20)), false, 0, 25);
        check("a song picked in the quiet doesn't wait for its end", at(run(gap, List.of(new Turns.Track("picked", 90)), true, 25, 60).get(0)) == 25);

        Turns visit = new Turns(new Random(3));
        Turns.Track hello = new Turns.Track("hello", 100);
        List<String> heard = new ArrayList<>();
        Turns.Track was = null;
        for (int s = 0; s < 3600; s++) {
            Turns.Track now = visit.now(many, hello, "isle", s * 1000L);
            if (now != null && now != was) heard.add(now.id());
            was = now;
        }
        check("Pull #57: an island's first song once, then its playlist: " + heard, heard.size() > 5 && heard.get(0).equals("hello") && !heard.subList(1, heard.size()).contains("hello"));
        visit.now(many, null, "", 3_600_000);
        visit.now(many, hello, "isle", 3_630_000);
        check("back within a minute: the same visit", !hello.equals(visit.now(many, hello, "isle", 3_631_000)));
        visit.now(many, null, "", 3_640_000);
        check("back later: the first song again, at once", hello.equals(visit.now(many, hello, "isle", 3_760_000)));
        Turns.Track other = new Turns.Track("other", 100);
        visit.again();
        check("another first song: it starts now", other.equals(visit.now(many, other, "isle", 3_770_000)));

        MusicChoice c = new MusicChoice();
        List<String> hy = List.of("a", "b", "c");
        check("a new player: ours on, Hytale's off", c.on(MusicChoice.Side.ISLES, "x") && !c.on(MusicChoice.Side.HYTALE, "a"));
        c.set(MusicChoice.Side.HYTALE, "b", true, hy);
        check("one of Hytale's on: that one alone", c.on(MusicChoice.Side.HYTALE) && c.on(MusicChoice.Side.HYTALE, "b") && !c.on(MusicChoice.Side.HYTALE, "a"));
        c.set(MusicChoice.Side.HYTALE, "b", false, hy);
        check("the last one off: the side is off", !c.on(MusicChoice.Side.HYTALE));
        c.set(MusicChoice.Side.HYTALE, true, hy);
        check("the side on again: all of them, not none", hy.stream().allMatch(x -> c.on(MusicChoice.Side.HYTALE, x)));

        // draft 16 (Sam, job 81): Elsewhere, and the one key over each column
        MusicChoice m = new MusicChoice();
        List<String> our = List.of("x", "y", "z");
        MusicChoice.Side is = MusicChoice.Side.ISLES, ht = MusicChoice.Side.HYTALE;
        check("Elsewhere starts at yes: a player's music stays as it was", our.stream().allMatch(s -> m.turnElsewhere(is, s)) && hy.stream().noneMatch(s -> m.turnElsewhere(ht, s)));
        m.elsewhere("y", false);
        check("Elsewhere no: still active, no turn away from islands", m.on(is, "y") && !m.turnElsewhere(is, "y") && m.turnElsewhere(is, "x"));
        m.set(is, "x", false, our);
        check("Active no: no turn either, and its Elsewhere stays", !m.turnElsewhere(is, "x") && m.elsewhere("x"));
        check("mixed columns: the first press is all on", m.nextOn(is, our) && m.nextElsewhere(our));
        m.all(is, m.nextOn(is, our), our);
        check("all on", our.stream().allMatch(s -> m.on(is, s)) && !m.elsewhere("y"));
        m.all(is, m.nextOn(is, our), our);
        check("then all off, and only on this side", our.stream().noneMatch(s -> m.on(is, s)) && m.nextOn(is, our));
        m.all(ht, true, hy);
        check("Hytale's column alone", hy.stream().allMatch(s -> m.on(ht, s)) && our.stream().noneMatch(s -> m.on(is, s)));
        m.elsewhere(our, m.nextElsewhere(our));
        check("Elsewhere all on", our.stream().allMatch(m::elsewhere) && !m.nextElsewhere(our));
        m.elsewhere(our, m.nextElsewhere(our));
        check("Elsewhere all off", our.stream().noneMatch(m::elsewhere) && hy.stream().allMatch(m::elsewhere));
        m.all(is, true, our);
        m.all(is, true, our);
        check("a press that counts twice does no harm", our.stream().allMatch(s -> m.on(is, s)));
        m.notElsewhere = null;
        check("saved by an older version: nothing breaks", m.elsewhere("x") && m.turnElsewhere(is, "x"));

        check("saved, and read back", OurSongs.set(carousel, true, OurSongs.Place.LOBBY) && Files.exists(dir.resolve("our-songs.json")));
        OurSongs.load(dir);
        check("still on, at its new place", OurSongs.on(OurSongs.Place.LOBBY).equals(List.of(carousel)) && !OurSongs.on(OurSongs.Place.EVERYWHERE).contains(carousel));
        Files.writeString(dir.resolve("our-songs.json"), "{\"songs\": {\"SkyIslands_Own_Song_Gears_Turning_1\": null, \"SkyIslands_Own_Song_Carousel_1\": {\"on\": true, \"place\": \"moon\"}}}");
        OurSongs.load(dir);
        check("a strange file: its first place", OurSongs.on(OurSongs.Place.MARKET).contains(carousel));
        Files.writeString(dir.resolve("our-songs.json"), "{broken");
        boolean said = false;
        try {
            OurSongs.load(dir);
        } catch (java.io.IOException e) {
            said = true;
        }
        check("a broken file: it says so", said);

        for (OurSongs.Tune s : OurSongs.all()) {
            com.google.gson.JsonObject o = com.google.gson.JsonParser.parseString(OurSongs.container(s)).getAsJsonObject();
            check(s.name() + ": follows the music buttons, plays its own file, once", o.get("AudioCategory").getAsString().equals(IslandMusic.CATEGORY) && o.get("Track").getAsString().equals(s.sound()) && o.get("LoopCount").getAsInt() == 1);
        }

        Files.delete(songs.resolve("Song_Carousel_1.ogg"));
        Files.copy(songs.resolve("Song_Gears_Turning_1.ogg"), songs.resolve("Chanson d'été n° 2.OGG"));
        Files.writeString(songs.resolve("mine.mp3"), "x");
        Files.writeString(songs.resolve("broken.ogg"), "OggS and nothing else".repeat(20));
        Files.writeString(songs.resolve("Read me.txt"), "x");
        OurSongs.scan(songs);
        check("one taken out stays out, a new one is in the list: " + OurSongs.all().stream().map(OurSongs.Tune::name).toList(), OurSongs.all().size() == 4 && OurSongs.all().stream().anyMatch(s -> s.name().equals("Chanson d'été n° 2") && s.id().matches("[A-Za-z0-9_]+") && s.seconds() == 130));
        check("what can't be played is named: " + OurSongs.unusable(), OurSongs.unusable().equals(List.of("broken.ogg", "mine.mp3")));
        check("the folder is beside the mods folder", OurSongs.folderFor(Path.of("server", "mods", "data")).equals(Path.of("server", "Songs").toAbsolutePath()));
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
