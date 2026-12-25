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
 * The tests of the in-game Testing Checklist, read from src/main/resources/testing-checklist.json. Plain Java on
 * purpose (no server classes), so tools/pull-22-tests can check the file outside the game.
 *
 * <p>Staff tool, so the text is English only. Every later pull adds lines to the JSON file; it never edits this class.
 */
public final class ChecklistData {

    public static final String RESOURCE = "/testing-checklist.json";

    /** A group in the left column. */
    public static final class Category {
        public String id;
        public String title;
    }

    /** One test. {@code give} and {@code go} are optional: an item id for "Get it", a command (no slash) for "Take me there". */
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
        public String source;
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

    /** Loads the file from the jar. */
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
