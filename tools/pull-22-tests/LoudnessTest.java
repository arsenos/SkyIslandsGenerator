package com.skyislands.music;

import java.nio.file.*;
import java.util.List;

/** Pull #42: the music row in My settings: steps of 25 percent, and every song of ours in the category whose volume it changes. */
public class LoudnessTest {

    static int failures;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception {
        check("never changed: 100", Loudness.of(null) == 100);
        check("odd numbers in the file", Loudness.of(-900) == 25 && Loudness.of(0) == 25 && Loudness.of(60) == 50 && Loudness.of(110) == 100 && Loudness.of(Integer.MAX_VALUE) == 150 && Loudness.of(Integer.MIN_VALUE) == 25);
        int p = 100, steps = 0;
        while (Loudness.next(p, false) != p) { p = Loudness.next(p, false); steps++; }
        check("down to 25 in 3 steps, then it stays", p == 25 && steps == 3 && Loudness.next(p, false) == 25);
        steps = 0;
        while (Loudness.next(p, true) != p) { p = Loudness.next(p, true); steps++; }
        check("up to 150 in 5 steps, then it stays", p == 150 && steps == 5);
        check("the volume that is sent", Loudness.volume(1, 100) == 1 && Loudness.volume(1, 50) == 0.5f && Loudness.volume(0.2f, 150) > 0.29f && Loudness.volume(0.2f, 150) < 0.31f);
        Path dir = Path.of("src/main/resources/Server/Audio");
        check("the category is there, below the game's own music", Files.readString(dir.resolve("AudioCategories/SkyIslands/" + IslandMusic.CATEGORY + ".json")).contains("\"Parent\": \"AudioCat_Music_In_Game\""));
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
