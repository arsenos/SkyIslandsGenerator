package com.skyislands.music;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Pull #43: the server's own songs, made for The Floating Isles. Players hear only the ones an admin switched on ({@link OurSongsPage}):
 * all of them start switched off. The files are in the Songs folder beside the server; what's on is kept in our-songs.json. Plain Java (no server classes).
 */
public final class OurSongs {

    /** Where a song belongs. EVERYWHERE = it takes turns with the others while you play. */
    public enum Place {
        EVERYWHERE("Everywhere"), LOBBY("Lobby"), MARKET("Market");

        /** In English, for the menu. */
        final String label;

        Place(String label) {
            this.label = label;
        }

        @Nonnull
        Place next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    /** {@code id}: its music container; {@code file}: its file in the Songs folder; {@code first}: its place until an admin picks another. */
    public record Tune(String id, String name, Path file, int seconds, Place first) {
        @Nonnull
        String length() {
            return seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
        }

        /** Where the game finds its sound. */
        @Nonnull
        String sound() {
            return "Music/SkyIslands/Songs/" + id + ".ogg";
        }
    }

    /** The four that come with the mod: put in the folder when there is no folder yet, so one that's taken out stays out. */
    static final List<String> FIRST = List.of("Song_Floating_Isles_Theme_1.ogg", "Song_Clockwork_Waltz_1.ogg", "Song_Gears_Turning_1.ogg", "Song_Carousel_1.ogg");
    /** Every player downloads all songs once: more or bigger files than this are left out. */
    static final int MOST = 40, BIGGEST = 12_000_000;

    private static volatile List<Tune> all = List.of();
    /** Files in the folder the game can't play. */
    private static volatile List<String> unusable = List.of();
    private static volatile Path folder;

    /** our-songs.json. */
    static final class File {
        String about = "Our own songs. on = players hear it; place = EVERYWHERE, LOBBY or MARKET. Change them in the game: /iadmin music. The two pauses are in seconds.";
        int pauseEverywhere = 240;
        int pauseInAPlace = 45;
        Map<String, Choice> songs = new LinkedHashMap<>();
    }

    static final class Choice {
        boolean on;
        String place;
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Path file;
    private static File now = new File();

    private OurSongs() {
    }

    public static synchronized void load(@Nonnull Path dataDir) throws IOException {
        file = dataDir.resolve("our-songs.json");
        now = new File();
        if (!Files.exists(file)) return;
        try {
            File f = GSON.fromJson(Files.readString(file), File.class);
            if (f == null) return;
            if (f.songs == null) f.songs = new LinkedHashMap<>();
            f.songs.values().removeIf(c -> c == null);
            f.pauseEverywhere = Math.clamp(f.pauseEverywhere, 5, 3600);
            f.pauseInAPlace = Math.clamp(f.pauseInAPlace, 5, 3600);
            now = f;
        } catch (RuntimeException e) {
            throw new IOException("our-songs.json can't be read", e);
        }
    }

    /** Beside the server's own files, where it's easy to find: [server]/Songs. A data folder that isn't in a mods folder keeps it inside. */
    @Nonnull
    static Path folderFor(@Nonnull Path dataDir) {
        Path mods = dataDir.toAbsolutePath().normalize().getParent();
        return mods != null && mods.getFileName() != null && mods.getFileName().toString().equalsIgnoreCase("mods") && mods.getParent() != null ? mods.getParent().resolve("Songs") : dataDir.resolve("Songs");
    }

    /** Reads the folder: once, while the server starts. */
    static void scan(@Nonnull Path songs) throws IOException {
        folder = songs;
        if (!Files.exists(songs)) {
            Files.createDirectories(songs);
            for (String f : FIRST) try (InputStream in = OurSongs.class.getResourceAsStream("/songs/" + f)) {
                if (in != null) Files.copy(in, songs.resolve(f));
            }
        }
        List<Path> files;
        try (Stream<Path> s = Files.list(songs)) {
            files = s.filter(Files::isRegularFile).sorted((a, b) -> a.getFileName().toString().compareToIgnoreCase(b.getFileName().toString())).toList();
        }
        List<Tune> found = new ArrayList<>();
        List<String> bad = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (Path f : files) {
            String n = f.getFileName().toString();
            if (n.matches("(?i).*\\.(txt|bat|ps1|py|ini|lnk)")) continue;
            int seconds = 0;
            if (n.toLowerCase(java.util.Locale.ROOT).endsWith(".ogg") && found.size() < MOST && Files.size(f) <= BIGGEST) seconds = OggLength.seconds(Files.readAllBytes(f));
            if (seconds == 0) {
                bad.add(n);
                continue;
            }
            String id = "SkyIslands_Own_" + java.text.Normalizer.normalize(n.substring(0, n.length() - 4), java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").replaceAll("[^A-Za-z0-9]+", "_");
            while (!ids.add(id.toLowerCase(java.util.Locale.ROOT))) id += "_B";
            found.add(new Tune(id, title(n), f, seconds, n.equals("Song_Carousel_1.ogg") ? Place.MARKET : Place.EVERYWHERE));
        }
        all = List.copyOf(found);
        unusable = List.copyOf(bad);
    }

    /** Song_Clockwork_Waltz_1.ogg = Clockwork Waltz. */
    @Nonnull
    static String title(@Nonnull String file) {
        String t = file.replaceFirst("\\.[^.]*$", "").replaceFirst("(?i)^song[_ ]+(?=.)", "").replace('_', ' ').replaceFirst(" 1$", "").replaceAll(" +", " ").strip();
        return t.isEmpty() ? file : t;
    }

    @Nonnull
    static List<Tune> all() {
        return all;
    }

    /** Files in the folder that can't be played: not an .ogg, too big, or one too many. */
    @Nonnull
    static List<String> unusable() {
        return unusable;
    }

    @Nullable
    static Path folder() {
        return folder;
    }

    @Nullable
    static Tune byId(@Nullable String id) {
        for (Tune t : all) if (t.id().equals(id)) return t;
        return null;
    }

    static synchronized boolean isOn(@Nonnull Tune t) {
        Choice c = now.songs.get(t.id());
        return c != null && c.on;
    }

    @Nonnull
    static synchronized Place place(@Nonnull Tune t) {
        Choice c = now.songs.get(t.id());
        if (c != null && c.place != null) for (Place p : Place.values()) if (p.name().equalsIgnoreCase(c.place.strip())) return p;
        return t.first();
    }

    /** False when it couldn't be saved; then nothing has changed. */
    static synchronized boolean set(@Nonnull Tune t, boolean on, @Nonnull Place place) {
        Choice c = new Choice();
        c.on = on;
        c.place = place.name();
        Choice before = now.songs.put(t.id(), c);
        try {
            if (file != null) {
                Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
                Files.writeString(tmp, GSON.toJson(now));
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException e) {
            if (before == null) now.songs.remove(t.id());
            else now.songs.put(t.id(), before);
            return false;
        }
    }

    /** Its music container: once, in our own category, 14 dB down: our songs are mixed that much louder than the game's music. */
    @Nonnull
    static String container(@Nonnull Tune t) {
        return "{\"Type\": \"SingleTrack\", \"AudioCategory\": \"" + IslandMusic.CATEGORY + "\", \"Track\": \"" + t.sound() + "\", \"Volume\": -14, \"LoopCount\": 1, \"FadeInDuration\": 0.5, \"FadeOutDuration\": 2, "
                + "\"TransitionType\": \"FadeOutFadeIn\", \"TransitionDuration\": 2, \"ResumeMemoryDuration\": 0}";
    }

    /** The songs players hear in this place. */
    @Nonnull
    static List<Tune> on(@Nonnull Place place) {
        return all.stream().filter(t -> isOn(t) && place(t) == place).toList();
    }

    static synchronized long pauseMillis(@Nonnull Place place) {
        return 1000L * (place == Place.EVERYWHERE ? now.pauseEverywhere : now.pauseInAPlace);
    }
}
