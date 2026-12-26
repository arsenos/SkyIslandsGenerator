package com.skyislands.music;

import java.nio.file.*;
import java.util.*;

/** Pull #43: our own songs take turns, never one twice in a row when there are more, all off at the start, and their files are as long as we think. */
public class TurnsTest {

    static int failures;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    /** Plays this many seconds and returns every start as "second name". */
    static List<String> run(Turns t, OurSongs.Place where, List<OurSongs.Tune> list, long pause, int from, int to) {
        List<String> out = new ArrayList<>();
        OurSongs.Tune before = null;
        for (int s = from; s < to; s++) {
            OurSongs.Tune now = t.now(where, list, pause, s * 1000L);
            if (now != before && now != null) out.add(s + " " + now.name());
            before = now;
        }
        return out;
    }

    static String song(String start) {
        return start.substring(start.indexOf(' ') + 1);
    }

    static int at(String start) {
        return Integer.parseInt(start.substring(0, start.indexOf(' ')));
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("songs");
        OurSongs.load(dir);
        Path songs = dir.resolve("Songs");
        OurSongs.scan(songs);
        check("the four songs are in the new folder: " + OurSongs.all().stream().map(s -> s.name() + " " + s.length()).toList(), OurSongs.all().stream().map(s -> s.name() + " " + s.length()).toList().equals(List.of("Carousel 2:00", "Clockwork Waltz 2:10", "Floating Isles Theme 2:17", "Gears Turning 2:02")));
        check("all off at the start: players hear nothing of ours", Arrays.stream(OurSongs.Place.values()).allMatch(p -> OurSongs.on(p).isEmpty()));
        check("nothing on: silence for an hour", run(new Turns(), OurSongs.Place.EVERYWHERE, List.of(), 240_000, 0, 3600).isEmpty());

        List<String> six = run(new Turns(), OurSongs.Place.EVERYWHERE, OurSongs.all(), 240_000, 0, 6 * 3600);
        boolean twice = false, close = false;
        for (int i = 1; i < six.size(); i++) {
            twice |= song(six.get(i)).equals(song(six.get(i - 1)));
            close |= at(six.get(i)) - at(six.get(i - 1)) < 120 + 240;
        }
        check("six hours, " + six.size() + " songs: never the same one twice in a row", six.size() > 50 && !twice);
        check("always the whole song and the pause in between", !close);
        check("all four come by in four turns", new HashSet<>(six.subList(0, 4).stream().map(TurnsTest::song).toList()).size() == 4);
        check("the first one waits a few seconds", at(six.get(0)) == 4);

        Turns t = new Turns();
        OurSongs.Tune carousel = OurSongs.byId("SkyIslands_Own_Song_Carousel_1");
        run(t, OurSongs.Place.EVERYWHERE, OurSongs.all(), 240_000, 0, 60);
        List<String> market = run(t, OurSongs.Place.MARKET, List.of(carousel), 45_000, 60, 400);
        check("the market's own song starts there, with a pause before it comes again: " + market, market.size() == 3 && at(market.get(0)) == 64 && at(market.get(1)) - at(market.get(0)) >= 165);
        check("switched off while it plays: it stops", t.now(OurSongs.Place.MARKET, List.of(), 45_000, 400_000) == null);
        Turns on = new Turns();
        run(on, OurSongs.Place.EVERYWHERE, List.of(), 240_000, 0, 600);
        check("switched on: it starts within seconds", at(run(on, OurSongs.Place.EVERYWHERE, OurSongs.all(), 240_000, 600, 700).get(0)) <= 604);

        check("saved, and read back", OurSongs.set(carousel, true, OurSongs.Place.LOBBY) && Files.exists(dir.resolve("our-songs.json")));
        OurSongs.load(dir);
        check("still on, at its new place", OurSongs.on(OurSongs.Place.LOBBY).equals(List.of(carousel)) && OurSongs.on(OurSongs.Place.EVERYWHERE).isEmpty());
        Files.writeString(dir.resolve("our-songs.json"), "{\"pauseEverywhere\": -5, \"songs\": {\"SkyIslands_Own_Song_Gears_Turning_1\": null, \"SkyIslands_Own_Song_Carousel_1\": {\"on\": true, \"place\": \"moon\"}}}");
        OurSongs.load(dir);
        check("a strange file: its first place, and a pause that is long enough", OurSongs.on(OurSongs.Place.MARKET).size() == 1 && OurSongs.pauseMillis(OurSongs.Place.EVERYWHERE) == 5000);
        Files.writeString(dir.resolve("our-songs.json"), "{broken");
        boolean said = false;
        try {
            OurSongs.load(dir);
        } catch (java.io.IOException e) {
            said = true;
        }
        check("a broken file: it says so, and nothing plays", said && OurSongs.on(OurSongs.Place.MARKET).isEmpty());

        for (OurSongs.Tune s : OurSongs.all()) {
            com.google.gson.JsonObject c = com.google.gson.JsonParser.parseString(OurSongs.container(s)).getAsJsonObject();
            check(s.name() + ": follows the music buttons, plays its own file, once", c.get("AudioCategory").getAsString().equals(IslandMusic.CATEGORY) && c.get("Track").getAsString().equals(s.sound()) && c.get("LoopCount").getAsInt() == 1);
        }

        Files.delete(songs.resolve("Song_Carousel_1.ogg"));
        Files.copy(songs.resolve("Song_Gears_Turning_1.ogg"), songs.resolve("Chanson d'été n° 2.OGG"));
        Files.writeString(songs.resolve("mine.mp3"), "x");
        Files.writeString(songs.resolve("broken.ogg"), "OggS and nothing else".repeat(20));
        Files.writeString(songs.resolve("Read me.txt"), "x");
        OurSongs.scan(songs);
        check("one taken out stays out, a new one is in the list: " + OurSongs.all().stream().map(OurSongs.Tune::name).toList(), OurSongs.all().size() == 4 && OurSongs.all().stream().anyMatch(s -> s.name().equals("Chanson d'été n° 2") && s.id().matches("[A-Za-z0-9_]+") && s.seconds() == 122));
        check("what can't be played is named: " + OurSongs.unusable(), OurSongs.unusable().equals(List.of("broken.ogg", "mine.mp3")));
        check("the folder is beside the mods folder", OurSongs.folderFor(Path.of("server", "mods", "data")).equals(Path.of("server", "Songs").toAbsolutePath()));
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
