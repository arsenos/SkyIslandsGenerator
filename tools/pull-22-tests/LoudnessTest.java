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

    public static void main(String[] args) throws Exception {
        check("never changed: 100", Loudness.of(null) == 100);
        check("odd numbers in the file", Loudness.of(-900) == 0 && Loudness.of(0) == 0 && Loudness.of(62) == 60 && Loudness.of(63) == 65 && Loudness.of(150) == 150 && Loudness.of(Integer.MAX_VALUE) == 200 && Loudness.of(Integer.MIN_VALUE) == 0);
        check("the slider: its ends, its steps, and back", Loudness.slid(0) == 0 && Loudness.slid(1) == 200 && Loudness.slid(0.349f) == 70 && Loudness.slid(9) == 200 && Loudness.slid(Float.NaN) == 100 && Loudness.slider(140) == 0.7f);
        check("the volume that is sent, within Hytale's 10 dB", Loudness.volume(1, 100) == 1 && Loudness.volume(1, 50) == 0.5f && Loudness.volume(1, 9000) == 2 && Loudness.volume(1, 0) == 0);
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
        for (String t : List.of("EN", "FR")) check("the trailer doesn't: " + t, !Files.readString(dir.resolve("MusicContainers/SkyIslands/SkyIslands_Trailer_" + t + ".json")).contains(IslandMusic.CATEGORY));
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
