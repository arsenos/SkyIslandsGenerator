package com.skyislands.social;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pull #39: the guest book of an island: every visitor can leave one note, and change it later. Newest first. Kept in guestbook.json in
 * the mod's data folder. Plain Java (no server classes), so tools/pull-22-tests/GuestBookTest runs outside the game.
 */
public final class GuestBook {

    static final int LONGEST = 140, MOST = 200;

    /** One note. {@code by}: the writer's uuid. */
    public record Note(String by, String name, String text, long at) {
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static Map<String, List<Note>> books = new LinkedHashMap<>();
    private static Path file;

    private GuestBook() {
    }

    /** Reads the notes. A file that can't be read is kept beside it, so nothing written in it is lost. */
    public static synchronized void load(@Nonnull Path dataDir) throws IOException {
        file = dataDir.resolve("guestbook.json");
        books = new LinkedHashMap<>();
        if (!Files.exists(file)) return;
        try {
            Map<String, List<Note>> read = GSON.fromJson(Files.readString(file), new TypeToken<LinkedHashMap<String, List<Note>>>() {
            }.getType());
            if (read != null) read.forEach((id, notes) -> {
                List<Note> good = new ArrayList<>();
                if (notes != null) for (Note n : notes) if (n != null && n.by() != null && n.name() != null && n.text() != null) good.add(n);
                books.put(id, good);
            });
        } catch (RuntimeException e) {
            Files.copy(file, file.resolveSibling("guestbook-unreadable.json"), StandardCopyOption.REPLACE_EXISTING);
            throw new IOException("guestbook.json can't be read, a copy is in guestbook-unreadable.json", e);
        }
    }

    /** One line, no line breaks or signs that can't be seen, at most {@link #LONGEST} characters. "" when nothing is left. */
    @Nonnull
    static String clean(@Nullable String typed) {
        if (typed == null) return "";
        String t = typed.replaceAll("[\\p{Cntrl}\\p{Cf}]", " ").replaceAll("\\s+", " ").strip();
        if (t.length() <= LONGEST) return t;
        int end = Character.isHighSurrogate(t.charAt(LONGEST - 1)) ? LONGEST - 1 : LONGEST;
        return t.substring(0, end).strip();
    }

    @Nonnull
    public static synchronized List<Note> of(@Nonnull String island) {
        return List.copyOf(books.getOrDefault(island, List.of()));
    }

    @Nullable
    static synchronized Note by(@Nonnull String island, @Nonnull String who) {
        for (Note n : books.getOrDefault(island, List.of())) if (n.by().equals(who)) return n;
        return null;
    }

    /** Writes a note, or takes the place of that player's old one. True when it's their first here. */
    static synchronized boolean write(@Nonnull String island, @Nonnull Note note) throws IOException {
        List<Note> notes = books.computeIfAbsent(island, k -> new ArrayList<>());
        boolean first = !notes.removeIf(n -> n.by().equals(note.by()));
        notes.add(0, note);
        while (notes.size() > MOST) notes.remove(notes.size() - 1);
        save();
        return first;
    }

    static synchronized boolean remove(@Nonnull String island, @Nonnull String who) throws IOException {
        List<Note> notes = books.get(island);
        if (notes == null || !notes.removeIf(n -> n.by().equals(who))) return false;
        if (notes.isEmpty()) books.remove(island);
        save();
        return true;
    }

    /** The island is gone: its book too. */
    public static synchronized void forgetIsland(@Nonnull String island) {
        if (books.remove(island) == null) return;
        try {
            save();
        } catch (IOException e) {
            // the next note saves it
        }
    }

    private static void save() throws IOException {
        if (file == null) return;
        Path tmp = file.resolveSibling("guestbook.json.tmp");
        Files.writeString(tmp, GSON.toJson(books), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }
}
