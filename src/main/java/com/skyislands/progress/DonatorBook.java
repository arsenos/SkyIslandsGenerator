package com.skyislands.progress;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Job 102: who helps the server, and which key they have. Only for show: a colored name and a tag, nothing that helps in the game. At most
 * {@link #PLACES} players. Kept in donators.json. Plain Java. Nothing here takes money: an admin writes down who has a key.
 */
public final class DonatorBook {

    public static final int PLACES = 20;

    /** Gold over the head belongs to the Founders, so the highest key is violet. */
    public enum Key {
        BRASS("Brass Key", "Clé de laiton", "[BRASS KEY] ", "[CLÉ DE LAITON] ", 0xE0A060),
        SILVER("Silver Key", "Clé d'argent", "[SILVER KEY] ", "[CLÉ D'ARGENT] ", 0xD5DCEB),
        GILDED("Gilded Key", "Clé dorée", "[GILDED KEY] ", "[CLÉ DORÉE] ", 0xB79BFF);

        public final String english, french, tag, tagFrench;
        public final int color;

        Key(String english, String french, String tag, String tagFrench, int color) {
            this.english = english;
            this.french = french;
            this.tag = tag;
            this.tagFrench = tagFrench;
            this.color = color;
        }

        public static Key of(String text) {
            if (text != null) for (Key k : values()) if (k.name().equals(text.strip().toUpperCase(Locale.ROOT))) return k;
            return null;
        }
    }

    public record Donator(String id, String name, Key key, long since) {
    }

    public enum Answer { DONE, SAME, FULL, NOBODY, NOT_SAVED }

    private static final class Saved {
        List<Donator> donators = new ArrayList<>();
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Path file;
    private final Map<String, Donator> all = new ConcurrentHashMap<>();

    private DonatorBook(Path file) {
        this.file = file;
    }

    /** A file that can't be read is never written over. */
    public static DonatorBook load(Path file) throws IOException {
        DonatorBook b = new DonatorBook(file);
        if (!Files.exists(file)) return b;
        try {
            Saved s = GSON.fromJson(Files.readString(file), Saved.class);
            if (s == null || s.donators == null) throw new IOException("donators.json is empty");
            for (Donator d : s.donators) if (d != null && d.id != null && d.key != null) b.all.put(d.id, d);
        } catch (RuntimeException e) {
            throw new IOException("donators.json can't be read", e);
        }
        return b;
    }

    /** Their key, or null. */
    public Key key(String id) {
        Donator d = all.get(id);
        return d == null ? null : d.key;
    }

    /** The highest key first, then who came first. */
    public List<Donator> all() {
        List<Donator> l = new ArrayList<>(all.values());
        l.sort(java.util.Comparator.comparing((Donator d) -> -d.key.ordinal()).thenComparingLong(Donator::since));
        return l;
    }

    public synchronized Answer give(String id, String name, Key key, long now) {
        Donator old = all.get(id);
        if (old != null && old.key == key) return Answer.SAME;
        if (old == null && all.size() >= PLACES) return Answer.FULL;
        all.put(id, new Donator(id, name, key, old == null ? now : old.since));
        return saved(id, old);
    }

    public synchronized Answer take(String id) {
        Donator old = all.remove(id);
        return old == null ? Answer.NOBODY : saved(id, old);
    }

    private Answer saved(String id, Donator before) {
        try {
            Saved s = new Saved();
            s.donators = all();
            Path part = file.resolveSibling(file.getFileName() + ".part");
            Files.writeString(part, GSON.toJson(s));
            Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
            return Answer.DONE;
        } catch (IOException e) {
            if (before == null) all.remove(id);
            else all.put(id, before);
            return Answer.NOT_SAVED;
        }
    }
}
