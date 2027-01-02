package com.skyislands.checklist;

import com.google.gson.Gson;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The tests of the in-game Testing Checklist: the built-in ones from src/main/resources/testing-checklist.json, plus
 * the ones the admins add in the game (custom-tests.json, see CustomTests). Plain Java on purpose (no server
 * classes), so tools/pull-22-tests can check them outside the game.
 *
 * <p>Staff tool, so the text is English only. Every later pull adds lines to the JSON file; it never edits this class.
 */
public final class ChecklistData {

    public static final String RESOURCE = "/testing-checklist.json";
    /** Ids of tests added in the game start with this, so they can be told apart and edited or removed. */
    public static final String OWN_PREFIX = "own-";
    /** The built-in group where the bug menu's reports go, and the kind of such a report. */
    public static final String BUG_GROUP = "bugs", BUG = "bug";

    /** A group in the left column. */
    public static final class Category {
        public String id;
        public String title;
    }

    /** A saved spot: "Take me there" teleports to it, in the same world only. */
    public static final class Place {
        public String world;
        public double x;
        public double y;
        public double z;
    }

    /**
     * One test. {@code give} (the items for "Get it": ids with a comma between them, "id*4" for four), {@code go} (a command without the slash for "Take me there")
     * and {@code place} (a spot) are optional.
     */
    public static final class Test {
        public String id;
        public String category;
        public String pull;
        public String version;
        public String name;
        public String expect;
        public boolean guess;
        public String give;
        public String go;
        public Place place;
        public String source;
        /** BUG-004, only for the ones added in the game: {@link #BUG} or null, the number of the staff's report, who sent it (uuid), and what the game showed then. */
        public String kind;
        public Integer report;
        public String byUuid;
        public List<String> debug;

        /** True for a report from the bug menu. */
        public boolean bug() {
            return BUG.equals(kind);
        }

        /** The items of "Get it", in order. Empty when the test needs none. */
        public List<Give> gives() {
            List<Give> out = new ArrayList<>();
            if (give == null) return out;
            for (String part : give.split(",")) {
                String p = part.trim();
                if (p.isEmpty()) continue;
                int star = p.indexOf('*');
                int amount = 1;
                if (star > 0) {
                    try {
                        amount = Math.clamp(Integer.parseInt(p.substring(star + 1).trim()), 1, 64);
                    } catch (NumberFormatException e) {
                        amount = 1;
                    }
                    p = p.substring(0, star).trim();
                }
                out.add(new Give(p, amount));
            }
            return out;
        }

        /** True for a test added in the game (it can be edited and removed there). */
        public boolean own() {
            return id != null && id.startsWith(OWN_PREFIX);
        }
    }

    /** One item of "Get it". */
    public record Give(String item, int amount) {
    }

    private static final class File {
        List<Category> categories;
        List<Test> tests;
    }

    private final List<Category> categories;
    private final List<Test> tests;
    private final Map<String, Test> byId = new LinkedHashMap<>();

    public ChecklistData(List<Category> categories, List<Test> tests) {
        this.categories = List.copyOf(categories);
        this.tests = List.copyOf(tests);
        for (Test t : this.tests) byId.put(t.id, t);
    }

    public List<Category> categories() {
        return categories;
    }

    public List<Test> tests() {
        return tests;
    }

    public Test test(String id) {
        return id == null ? null : byId.get(id);
    }

    /** Tests of one category, in file order. */
    public List<Test> inCategory(String categoryId) {
        List<Test> out = new ArrayList<>();
        for (Test t : tests) if (t.category.equals(categoryId)) out.add(t);
        return out;
    }

    /**
     * The built-in tests with the in-game ones added after them. Groups added in the game come after the built-in
     * groups. Throws if the result is not valid (so a bad in-game test is caught before it is shown).
     */
    public static ChecklistData merged(ChecklistData builtIn, List<Category> extraCategories, List<Test> extraTests) {
        List<Category> cats = new ArrayList<>(builtIn.categories());
        Set<String> have = new HashSet<>();
        for (Category c : cats) have.add(c.id);
        for (Category c : extraCategories) if (have.add(c.id)) cats.add(c);
        List<Test> all = new ArrayList<>(builtIn.tests());
        all.addAll(extraTests);
        List<String> problems = validate(cats, all);
        if (!problems.isEmpty()) throw new IllegalArgumentException(String.join("; ", problems));
        return new ChecklistData(cats, all);
    }

    /** Parses the file. Throws if it is broken, so a bad edit shows at the first test run, not in game. */
    public static ChecklistData parse(String json) {
        File f = new Gson().fromJson(JsonParser.parseString(json), File.class);
        if (f == null || f.categories == null || f.tests == null) throw new IllegalArgumentException("no categories or tests");
        List<String> problems = validate(f.categories, f.tests);
        if (!problems.isEmpty()) throw new IllegalArgumentException(String.join("; ", problems));
        return new ChecklistData(f.categories, f.tests);
    }

    /** Every problem found in the lists, empty when all is well. */
    public static List<String> validate(List<Category> categories, List<Test> tests) {
        List<String> problems = new ArrayList<>();
        Set<String> cats = new HashSet<>();
        for (Category c : categories) {
            if (blank(c.id) || blank(c.title)) problems.add("category without id or title");
            else if (!cats.add(c.id)) problems.add("category " + c.id + " twice");
        }
        Set<String> ids = new HashSet<>();
        for (Test t : tests) {
            if (blank(t.id)) { problems.add("test without id"); continue; }
            if (!ids.add(t.id)) problems.add("test " + t.id + " twice");
            if (blank(t.name) || blank(t.expect)) problems.add("test " + t.id + " has no name or no expected result");
            if (blank(t.category) || !cats.contains(t.category)) problems.add("test " + t.id + " has an unknown category");
            if (blank(t.version)) problems.add("test " + t.id + " has no version");
        }
        return problems;
    }

    /** Loads the built-in file from the jar. */
    public static ChecklistData load() throws IOException {
        try (InputStream in = ChecklistData.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IOException("missing " + RESOURCE);
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
