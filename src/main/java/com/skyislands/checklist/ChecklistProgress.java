package com.skyislands.checklist;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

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
 * What the tester ticked or X'd, saved to one file in the mod's data folder so it stays after a restart.
 * Plain Java on purpose, so it can be tested outside the game.
 */
public final class ChecklistProgress {

    public static final String OK = "ok";
    public static final String BAD = "bad";

    /** One test's answer. {@code reasons} are the picked "What's wrong with it?" keys. */
    public static final class Entry {
        public String state;
        public List<String> reasons = new ArrayList<>();
        /** Pull #35: what the tester wrote about it. */
        public String note;
        public String updated;
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;
    private final Map<String, Entry> entries = new LinkedHashMap<>();

    public ChecklistProgress(Path file) {
        this.file = file;
    }

    /** Reads the file if it exists. A damaged file is set aside (as ".damaged") and the list starts empty. */
    public synchronized void load() throws IOException {
        entries.clear();
        if (!Files.exists(file)) return;
        try {
            Map<String, Entry> read = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8),
                    new com.google.gson.reflect.TypeToken<Map<String, Entry>>() { }.getType());
            if (read != null) entries.putAll(read);
        } catch (RuntimeException e) {
            Path aside = file.resolveSibling(file.getFileName() + ".damaged");
            Files.move(file, aside, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public synchronized Entry get(String testId) {
        return entries.get(testId);
    }

    /** Ticks a test (OK) or X's it (BAD). Going back to OK or BAD keeps the old reasons only for BAD. */
    public synchronized Entry mark(String testId, String state, String now) throws IOException {
        Entry e = entries.computeIfAbsent(testId, k -> new Entry());
        e.state = state;
        if (!BAD.equals(state)) {
            e.reasons = new ArrayList<>();
            e.note = null;
        }
        e.updated = now;
        save();
        return e;
    }

    /** Removes a test's answer (back to "not done"). */
    public synchronized void clear(String testId) throws IOException {
        entries.remove(testId);
        save();
    }

    /** Pull #35: the tester's own words about an X (at most {@link #NOTE_MAX} letters). Returns false if the test has no X. */
    public synchronized boolean note(String testId, String text, String now) throws IOException {
        Entry e = entries.get(testId);
        if (e == null || !BAD.equals(e.state)) return false;
        String t = text == null ? "" : text.replaceAll("\\s+", " ").strip();
        e.note = t.isEmpty() ? null : t.substring(0, Math.min(NOTE_MAX, t.length()));
        e.updated = now;
        save();
        return true;
    }

    public static final int NOTE_MAX = 300;

    /** Sets the reasons of an X. Returns false if the test has no X. */
    public synchronized boolean reasons(String testId, List<String> keys, String now) throws IOException {
        Entry e = entries.get(testId);
        if (e == null || !BAD.equals(e.state)) return false;
        e.reasons = new ArrayList<>(keys);
        e.updated = now;
        save();
        return true;
    }

    /** Counts for the top line: {ok, bad, left}. */
    public synchronized int[] counts(List<String> testIds) {
        int ok = 0;
        int bad = 0;
        for (String id : testIds) {
            Entry e = entries.get(id);
            if (e == null) continue;
            if (OK.equals(e.state)) ok++;
            else if (BAD.equals(e.state)) bad++;
        }
        return new int[] {ok, bad, testIds.size() - ok - bad};
    }

    public synchronized void save() throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, GSON.toJson(entries), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }
}
