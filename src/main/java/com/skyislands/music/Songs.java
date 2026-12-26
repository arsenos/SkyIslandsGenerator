package com.skyislands.music;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Pull #39: the songs an island can play. They're the game's own, so every player already has them. Each has a small file of ours in
 * Server/Audio/MusicContainers/SkyIslands that plays it again and again. Plain Java (no server classes).
 */
public final class Songs {

    /** {@code id}: the music container; {@code mood}: in English, for the small line. */
    public record Song(String id, String name, String mood) {
    }

    static final List<Song> GAME = List.of(
            game("SkyIslands_Song_Morning_Breeze", "Morning Breeze", "Sunny"), game("SkyIslands_Song_Peaceful_Days", "Peaceful Days", "Sunny"), game("SkyIslands_Song_Emerald_Wilds", "Emerald Wilds", "Sunny"),
            game("SkyIslands_Song_Sunrise_Of_Lutes", "Sunrise of Lutes", "Sunny"), game("SkyIslands_Song_Bountiful_Harvest", "Bountiful Harvest", "Sunny"), game("SkyIslands_Song_Comradery", "Comradery", "Sunny"),
            game("SkyIslands_Song_Heros_Glade", "Hero's Glade", "Adventure"), game("SkyIslands_Song_Journeymans_Quest", "Journeyman's Quest", "Adventure"), game("SkyIslands_Song_Caravan", "Caravan", "Adventure"),
            game("SkyIslands_Song_Rise_Of_A_Hero", "Rise of a Hero", "Adventure"), game("SkyIslands_Song_Mountain_Hike", "Mountain Hike", "Adventure"), game("SkyIslands_Song_Traveling_Band", "Traveling Band", "Adventure"),
            game("SkyIslands_Song_By_The_Campfire", "By the Campfire", "Night"), game("SkyIslands_Song_Aurora_Cascade", "Aurora Cascade", "Night"), game("SkyIslands_Song_Reflection", "Reflection", "Night"),
            game("SkyIslands_Song_Starlight_Canopy", "Starlight Canopy", "Night"), game("SkyIslands_Song_Stars_Above_The_Campfire", "Stars Above the Campfire", "Night"), game("SkyIslands_Song_Night_On_The_Dunes", "Night on the Dunes", "Night"),
            game("SkyIslands_Song_Coral_Reefs", "Coral Reefs", "Sea"), game("SkyIslands_Song_Solemn_Tides", "Solemn Tides", "Sea"), game("SkyIslands_Song_Sungleam_Lagoon", "Sungleam Lagoon", "Sea"),
            game("SkyIslands_Song_Kweebec_Village_Day", "Kweebec Village, Day", "Village"), game("SkyIslands_Song_Kweebec_Village_Night", "Kweebec Village, Night", "Village"), game("SkyIslands_Song_Sloth_Village", "Sloth Village", "Village"),
            game("SkyIslands_Song_Snowfall", "Snowfall", "Winter"), game("SkyIslands_Song_Frozen_Pines", "Frozen Pines", "Winter"), game("SkyIslands_Song_Glittering_Peaks", "Glittering Peaks", "Winter"));

    private static volatile List<Song> all = GAME;

    private Songs() {
    }

    private static Song game(String id, String name, String mood) {
        return new Song(id, name, mood);
    }

    /** songs.json: songs of the server's own (an asset pack with .ogg files), added to the list. Its first version is an empty list with an example. */
    static final class File {
        String about = "Songs of your own, after the game's. Each needs a music container in an asset pack: id = its name, name = what players see.";
        List<Song> example = List.of(new Song("mypack_lobby_song", "My lobby song", "Village"));
        List<Song> songs = List.of();
    }

    public static void load(@Nonnull Path dataDir) throws IOException {
        Path file = dataDir.resolve("songs.json");
        Gson gson = new GsonBuilder().setPrettyPrinting().create();
        all = GAME;
        if (!Files.exists(file)) {
            Files.createDirectories(dataDir);
            Files.writeString(file, gson.toJson(new File()));
            return;
        }
        File f;
        try {
            f = gson.fromJson(Files.readString(file), File.class);
        } catch (RuntimeException e) {
            throw new IOException("songs.json can't be read", e);
        }
        List<Song> out = new ArrayList<>(GAME);
        if (f != null && f.songs != null) for (Song s : f.songs) {
            if (s != null && s.id() != null && !s.id().isBlank() && s.name() != null) out.add(new Song(s.id().strip(), s.name(), s.mood() == null ? "" : s.mood()));
        }
        all = List.copyOf(out);
    }

    @Nonnull
    public static List<Song> all() {
        return all;
    }

    @Nullable
    public static Song byId(@Nullable String id) {
        if (id == null || id.isEmpty()) return null;
        for (Song s : all) if (s.id().equals(id)) return s;
        return null;
    }
}
