package com.skyislands.checklist;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The tests the admins add in the game, saved to custom-tests.json in the mod's data folder. Kept apart from the
 * built-in list in the jar, so an update of the mod never erases them. Plain Java on purpose (tested outside the game).
 */
public final class CustomTests {

    public static final String FILE = "custom-tests.json";
    public static final int MAX_NAME = 80;
    public static final int MAX_EXPECT = 300;
    public static final int MAX_GROUP = 40;
    static final String GROUP_PREFIX = "own-group-";

    /** What the form sends. {@code group} is an existing group id, or "" when {@code newGroup} names a new one. */
    public static final class Input {
        public String name = "";
        public String expect = "";
        public String group = "";
        public String newGroup = "";
        public String give;
        public ChecklistData.Place place;
        public String addedBy = "";
        /** What the game showed when it was added ({@link ChecklistReport#lines}), or null. Only read by {@link #add}. */
        public List<String> debug;
    }

    private static final class File {
        List<ChecklistData.Category> categories = new ArrayList<>();
        List<ChecklistData.Test> tests = new ArrayList<>();
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;
    private final ChecklistData builtIn;
    private final List<ChecklistData.Category> categories = new ArrayList<>();
    private final List<ChecklistData.Test> tests = new ArrayList<>();

    public CustomTests(Path file, ChecklistData builtIn) {
        this.file = file;
        this.builtIn = builtIn;
    }

    /** Reads the file if it exists. A damaged file is set aside (as ".damaged") and the list starts empty. */
    public synchronized void load() throws IOException {
        categories.clear();
        tests.clear();
        if (!Files.exists(file)) return;
        File f;
        try {
            f = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), File.class);
        } catch (RuntimeException e) {
            f = null;
        }
        if (f == null) {
            Files.move(file, file.resolveSibling(file.getFileName() + ".damaged"), StandardCopyOption.REPLACE_EXISTING);
            return;
        }
        if (f.categories != null) categories.addAll(f.categories);
        if (f.tests != null) tests.addAll(f.tests);
    }

    public synchronized List<ChecklistData.Category> categories() {
        return List.copyOf(categories);
    }

    public synchronized List<ChecklistData.Test> tests() {
        return List.copyOf(tests);
    }

    /** Adds a test. Throws IllegalArgumentException with a message for the menu when the input is not valid. */
    public synchronized ChecklistData.Test add(Input in, String now) throws IOException {
        String name = cleanName(in.name);
        String expect = cleanExpect(in.expect);
        String group = groupFor(in);
        ChecklistData.Test t = new ChecklistData.Test();
        t.id = ChecklistData.OWN_PREFIX + UUID.randomUUID().toString().substring(0, 8);
        t.category = group;
        t.pull = "in game";
        t.version = "in game";
        t.name = name;
        t.expect = expect;
        t.give = blankToNull(in.give);
        t.place = in.place;
        t.source = "added in game by " + (in.addedBy == null || in.addedBy.isBlank() ? "an admin" : in.addedBy) + ", " + now;
        t.debug = in.debug == null ? null : new ArrayList<>(in.debug);
        tests.add(t);
        save();
        return t;
    }

    /**
     * BUG-004: starts a bug report in the group Bug Report, before any word is written. With {@code reuse}, the one this player
     * started and never sent is brought up to date instead, so a player has at most one.
     */
    public synchronized ChecklistData.Test startBug(String uuid, String who, boolean reuse, String give, ChecklistData.Place place,
                                                    List<String> debug, String now) throws IOException {
        if (!knownGroup(ChecklistData.BUG_GROUP)) throw new IllegalArgumentException("The group Bug Report is not in the list.");
        ChecklistData.Test t = null;
        if (reuse) for (ChecklistData.Test old : tests) if (old.bug() && old.report == null && uuid.equals(old.byUuid)) t = old;
        if (t == null) {
            t = new ChecklistData.Test();
            t.id = ChecklistData.OWN_PREFIX + UUID.randomUUID().toString().substring(0, 8);
            tests.add(t);
        }
        t.category = ChecklistData.BUG_GROUP;
        t.pull = "in game";
        t.version = "in game";
        t.kind = ChecklistData.BUG;
        t.byUuid = uuid;
        t.name = cut("Bug from " + who + ", " + now, MAX_NAME);
        t.expect = "Nothing written yet.";
        t.give = blankToNull(give);
        t.place = place;
        t.debug = new ArrayList<>(debug);
        t.source = "bug menu, " + who + ", " + now;
        save();
        return t;
    }

    /** BUG-004: a started bug report was sent: its words, and the number the staff sees in /reports. Null when it isn't there, or was sent before. */
    public synchronized ChecklistData.Test sentBug(String id, int report, String what, String expected, String again) throws IOException {
        ChecklistData.Test t = find(id);
        if (t == null || !t.bug() || t.report != null) return null;
        List<String> words = new ArrayList<>();
        words.add("What happened: " + what);
        if (expected != null && !expected.isBlank()) words.add("Expected: " + expected);
        if (again != null && !again.isBlank()) words.add("How to make it happen again: " + again);
        t.report = report;
        t.name = cut("Bug #" + report + ": " + what, MAX_NAME);
        t.expect = cut(String.join("  ", words), MAX_EXPECT);   // the menu's Edit takes no more; the whole words are in the report file
        List<String> all = new ArrayList<>(words);
        if (t.debug != null) all.addAll(t.debug);
        t.debug = all;
        save();
        return t;
    }

    private static String cut(String s, int most) {
        String t = clean(s);
        return t.length() <= most ? t : t.substring(0, most - 3).trim() + "...";
    }

    /** Changes a test added in the game. Keeps its id, its saved bug reports and who added it. */
    public synchronized ChecklistData.Test edit(String id, Input in) throws IOException {
        ChecklistData.Test t = find(id);
        if (t == null) throw new IllegalArgumentException("That test is not there any more.");
        t.name = cleanName(in.name);
        t.expect = cleanExpect(in.expect);
        t.category = groupFor(in);
        t.give = blankToNull(in.give);
        t.place = in.place;
        save();
        return t;
    }

    /** Removes a test added in the game. Built-in tests are never removed here. */
    public synchronized boolean remove(String id) throws IOException {
        if (id == null || !id.startsWith(ChecklistData.OWN_PREFIX)) return false;
        boolean gone = tests.removeIf(t -> id.equals(t.id));
        if (gone) save();
        return gone;
    }

    /** The test with this id, if it was added in the game. */
    public synchronized ChecklistData.Test find(String id) {
        for (ChecklistData.Test t : tests) if (t.id != null && t.id.equals(id)) return t;
        return null;
    }

    /** A group id for the form's choice: the chosen existing group, or a new one with the typed name. */
    private String groupFor(Input in) {
        String typed = in.newGroup == null ? "" : in.newGroup.trim();
        if (!typed.isEmpty()) {
            if (typed.length() > MAX_GROUP) throw new IllegalArgumentException("The group name is longer than " + MAX_GROUP + " letters.");
            for (ChecklistData.Category c : builtIn.categories()) if (c.title.equalsIgnoreCase(typed)) return c.id;
            for (ChecklistData.Category c : categories) if (c.title.equalsIgnoreCase(typed)) return c.id;
            ChecklistData.Category c = new ChecklistData.Category();
            c.id = GROUP_PREFIX + UUID.randomUUID().toString().substring(0, 8);
            c.title = typed;
            categories.add(c);
            return c.id;
        }
        String chosen = in.group == null ? "" : in.group;
        if (knownGroup(chosen)) return chosen;
        throw new IllegalArgumentException("Pick a group, or type the name of a new one.");
    }

    private boolean knownGroup(String id) {
        for (ChecklistData.Category c : builtIn.categories()) if (c.id.equals(id)) return true;
        for (ChecklistData.Category c : categories) if (c.id.equals(id)) return true;
        return false;
    }

    static String cleanName(String s) {
        String t = clean(s);
        if (t.isEmpty()) throw new IllegalArgumentException("The test needs a name.");
        if (t.length() > MAX_NAME) throw new IllegalArgumentException("The name is longer than " + MAX_NAME + " letters.");
        return t;
    }

    static String cleanExpect(String s) {
        String t = clean(s);
        if (t.isEmpty()) throw new IllegalArgumentException("Write what should happen.");
        if (t.length() > MAX_EXPECT) throw new IllegalArgumentException("What should happen is longer than " + MAX_EXPECT + " letters.");
        return t;
    }

    private static String clean(String s) {
        return s == null ? "" : s.replaceAll("[\\p{Cntrl}]", " ").replaceAll(" +", " ").trim();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private void save() throws IOException {
        File f = new File();
        f.categories = new ArrayList<>(categories);
        f.tests = new ArrayList<>(tests);
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, GSON.toJson(f), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }
}
