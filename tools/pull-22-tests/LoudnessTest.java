package com.skyislands.music;

import java.nio.file.*;
import java.util.List;

/** Pull #42: the music row in My settings: a slider from 0 to 100 (Pull #49), and every song of ours in the category whose volume it changes. */
public class LoudnessTest {

    static int failures;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    /** How high the feet are above the walkway this far from the swirl, on the way up: grass, eight steps, the landing, eight steps, the walkway. */
    static double feet(double far) {
        return far >= 49 ? -16 : far >= 41 ? 33 - far : far >= 38 ? -8 : far >= 30 ? 30 - far : 0;
    }

    public static void main(String[] args) throws Exception {
        check("never changed: 100", Loudness.of(null) == 100);
        check("odd numbers in the file", Loudness.of(-900) == 0 && Loudness.of(0) == 0 && Loudness.of(62) == 60 && Loudness.of(63) == 65 && Loudness.of(150) == 150 && Loudness.of(Integer.MAX_VALUE) == 200 && Loudness.of(Integer.MIN_VALUE) == 0);
        check("the slider: its ends, its steps, and back", Loudness.slid(0) == 0 && Loudness.slid(1) == 200 && Loudness.slid(0.349f) == 70 && Loudness.slid(9) == 200 && Loudness.slid(Float.NaN) == 100 && Loudness.slider(140) == 0.7f);
        check("the volume that is sent, within Hytale's 10 dB", Loudness.volume(1, 100) == 1 && Loudness.volume(1, 50) == 0.5f && Loudness.volume(1, 9000) == 2 && Loudness.volume(1, 0) == 0);
        check("a fade goes between the steps of the slider", Math.abs(Loudness.volume(1, 52) - 0.52f) < 1e-6f && Loudness.volume(1, 3) > 0);
        Path dir = Path.of("src/main/resources/Server/Audio");
        String file = Files.readString(dir.resolve("AudioCategories/SkyIslands/" + IslandMusic.CATEGORY + ".json"));
        check("the category is there, below the Music slider, and beside Hytale's quieter in-game music", file.contains("\"Parent\": \"AudioCat_Music\""));
        check("the file is as loud as the start of the slider", file.contains("\"Volume\": 0"));
        int songs = 0;
        for (Songs.Song s : Songs.GAME) {
            Path f = dir.resolve("MusicContainers/SkyIslands/" + s.id() + ".json");
            if (Files.exists(f) && Files.readString(f).contains("\"AudioCategory\": \"" + IslandMusic.CATEGORY + "\"")) songs++;
            else check(s.id() + " has our category", false);
        }
        check("all " + songs + " songs follow the buttons", songs == Songs.GAME.size());
        // Pull #60: near the World portal
        check("the portal: the clock from the grass before the stairs, the song three blocks below their top", PortalHearing.zone(0, 53.1, -16) == 0 && PortalHearing.zone(0, 51, -16) == 1 && PortalHearing.zone(0, 49, -15) == 1 && PortalHearing.zone(1, 33.7, -3) == 1 && PortalHearing.zone(1, 33.4, -3) == 2 && PortalHearing.zone(1, 3, 0) == 2);
        check("the portal: under the walkway no song", PortalHearing.zone(0, 10, -12) == 1);
        check("the portal: no switching along an edge", PortalHearing.zone(2, 36, -4.5) == 2 && PortalHearing.zone(2, 36.2, -5) == 1 && PortalHearing.zone(1, 55.4, -16) == 1 && PortalHearing.zone(1, 55.6, -16) == 0);
        check("the portal: the spin three blocks below the top of the stairs, not further down or under the walkway", PortalHearing.opens(33.4, -3) && PortalHearing.opens(13.9, 0) && !PortalHearing.opens(34.5, -3) && !PortalHearing.opens(34.5, -4) && !PortalHearing.opens(20, -12) && !PortalHearing.opens(9, -5));
        check("the portal: its locks on the landing in the middle of the stairs, not before", PortalHearing.unlocks(40, -8) && PortalHearing.unlocks(38.1, -8) && !PortalHearing.unlocks(42, -9) && !PortalHearing.unlocks(42, -8) && !PortalHearing.unlocks(20, -12));
        check("the portal: open for who is on the walkway, at the goblins or on the island, not for who is on the landing or the grass", PortalHearing.holds(37, -7) && PortalHearing.holds(28, -6) && PortalHearing.holds(20, 22) && PortalHearing.holds(0, 0) && !PortalHearing.holds(38, -8) && !PortalHearing.holds(50, -16));
        boolean song = true, holds = true, hears = true;
        for (double far = 0; far <= 60; far += 0.1) for (double up = -40; up <= 60; up += 0.25) for (int was = 0; was <= 2; was++) {
            int zone = PortalHearing.zone(was, far, up);
            if (PortalHearing.opens(far, up)) {
                song &= zone == PortalHearing.SONG;
                holds &= PortalHearing.holds(far, up) && PortalHearing.unlocks(far, up);
            }
            if (PortalHearing.holds(far, up)) hears &= zone != PortalHearing.AWAY;
        }
        check("the portal: who opens it hears its song, and holds it open", song && holds);
        check("the portal: who keeps it open hears it", hears);
        double closes = 0, ends = 0;
        for (double far = 20; far < 70; far += 0.1) {   // down the stairs and away
            if (closes == 0 && !PortalHearing.holds(far, feet(far))) closes = far;
            if (ends == 0 && PortalHearing.zone(1, far, feet(far)) == PortalHearing.AWAY) ends = far;
        }
        check("the portal: down the stairs it closes at " + Math.round(closes) + ", before the sounds end at " + Math.round(ends), closes > 37 && closes < PortalHearing.FOOT && ends > PortalHearing.FOOT);
        int before = 101;
        boolean down = true;
        for (double far = 57; far >= 25; far -= 0.5) {
            int left = PortalHearing.left(PortalHearing.zone(1, far, feet(far)), far);
            down &= left <= before;
            before = left;
        }
        check("the portal: the other music fades out on the way up, and is gone before the song", down && PortalHearing.left(1, 50) == 100 && PortalHearing.left(1, 43.5) == 50 && PortalHearing.left(1, 37) == 0 && PortalHearing.left(1, 33.6) == 0 && PortalHearing.left(2, 33.4) == 0 && PortalHearing.left(0, 60) == 100 && PortalHearing.zone(1, 37, feet(37)) == 1);
        check("the volume follows in steps", IslandMusic.faded(100, 50) == 90 && IslandMusic.faded(52, 50) == 50 && IslandMusic.faded(0, 100) == 10);
        boolean clear = true;
        for (double far = 0; far < 56; far += 0.5) clear &= PortalHearing.heard(far) >= 3 && PortalHearing.heard(far) <= 14 && PortalHearing.heard(far + 0.5) >= PortalHearing.heard(far);
        check("the clock is clear on the grass already, and heard all along the stairs", clear && PortalHearing.heard(51) <= 14 && PortalHearing.heard(51) >= 12 && Math.abs(PortalHearing.heard(33.6) - 9) < 1e-9 && PortalHearing.heard(0) == 3);
        String waltz = Files.readString(dir.resolve("MusicContainers/SkyIslands/SkyIslands_Portal_Waltz.json"));
        check("the portal's song starts at once, again and again, and follows the music buttons", waltz.contains("\"Immediate\"") && waltz.contains("\"LoopCount\": 0") && waltz.contains("\"FadeInDuration\": 0") && waltz.contains("\"ResumeMemoryDuration\": 0") && waltz.contains(IslandMusic.CATEGORY));
        int seconds = OggLength.seconds(Files.readAllBytes(Path.of("src/main/resources/Common/Music/SkyIslands/Portal_Waltz.ogg")));
        check("the portal's song is whole rounds of the clock: " + seconds + " seconds", seconds == PortalHearing.SONG_SECONDS);
        java.util.Set<Integer> chords = new java.util.TreeSet<>();
        for (int i = -1; i < 2 * PortalHearing.SONG_SECONDS; i++) chords.add(PortalHearing.chord(i));
        List<String> gate = new java.util.ArrayList<>(List.of("Spin", "Locks", "Close", "Hum_0", "Hum_1"));
        for (int c : chords) gate.addAll(List.of("Burst_" + c, "Stand_" + c, "Land_" + c + "_0", "Land_" + c + "_1", "Land_" + c + "_2"));
        for (String g : gate) if (!Files.exists(dir.resolve("SoundEvents/SkyIslands/SkyIslands_Gate_" + g + ".json")) || !Files.exists(Path.of("src/main/resources/Common/Sounds/SkyIslands/Gate_" + g + ".ogg"))) check("gate sound " + g, false);
        check("the gate's sounds in all nine chords of the song: " + gate.size(), chords.size() == 9 && PortalHearing.chord(76) == PortalHearing.chord(0));
        StringBuilder hum = new StringBuilder();
        for (int i = 0; i < 24; i++) hum.append(PortalHearing.hum(i) < 0 ? "-" : PortalHearing.hum(i));
        check("the hum goes round in two halves, 1 second over each other: " + hum, hum.toString().equals("0-----1-----0-----1-----"));
        for (int i = 0; i < 2; i++) {
            check("half " + i + " of the hum is as long as it should be", OggLength.seconds(Files.readAllBytes(Path.of("src/main/resources/Common/Sounds/SkyIslands/Gate_Hum_" + i + ".ogg"))) == PortalHearing.HUM + 1);
            for (String low : List.of("", "Low_")) {
                String j = Files.readString(dir.resolve("SoundEvents/SkyIslands/SkyIslands_Gate_Hum_" + low + i + ".json"));
                check("the hum " + low + i + " reaches as far as the clock", j.contains("\"MaxDistance\": 22") && j.contains("Gate_Hum_" + i + ".ogg") && j.contains(low.isEmpty() ? "\"Volume\": -8" : "\"Volume\": -15"));
            }
        }
        check("the closing is heard by who just left, softer further away", PortalHearing.closing(38) >= 12 && PortalHearing.closing(38) <= 13 && PortalHearing.closing(44.6) > 14 && PortalHearing.closing(44.6) < 17 && PortalHearing.closing(80) <= 38 && PortalHearing.closing(80) > 30 && PortalHearing.closing(86) == 0);
        StringBuilder isles = new StringBuilder();
        for (int i = 0; i < PortalHearing.TICKS; i++) isles.append(PortalHearing.isle(i));
        check("seven isles in order, one tick of rest: " + isles, isles.toString().equals("1234567012345670"));
        for (int i = 1; i <= PortalHearing.TICKS; i++) {
            String n = (i < 10 ? "0" : "") + i;
            boolean there = Files.exists(dir.resolve("SoundEvents/SkyIslands/SkyIslands_Isle_" + n + ".json")) && Files.exists(Path.of("src/main/resources/Common/Sounds/SkyIslands/Isle_" + n + ".ogg"));
            if (there != (PortalHearing.isle(i - 1) > 0)) check("isle sound " + n, false);
        }
        for (int i = 1; i <= PortalHearing.TICKS; i++) {
            String tick = Files.readString(dir.resolve("SoundEvents/SkyIslands/SkyIslands_Clock_" + (i < 10 ? "0" : "") + i + ".json"));
            if (!tick.contains("\"MaxDistance\": 22") || !tick.contains("\"StartAttenuationDistance\": 8") || !Files.exists(Path.of("src/main/resources/Common/Sounds/SkyIslands/Clock_" + (i < 10 ? "0" : "") + i + ".ogg"))) check("tick " + i + " of the portal's clock", false);
        }
        for (String t : List.of("EN", "FR")) check("the trailer doesn't: " + t, !Files.readString(dir.resolve("MusicContainers/SkyIslands/SkyIslands_Trailer_" + t + ".json")).contains(IslandMusic.CATEGORY));
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
