package com.skyislands.checklist;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The file an X writes: one readable text file per test, in the mod's data folder under "test-reports".
 * Only what Claude needs to fix a bug: the test, the reasons, the item in hand, the block looked at, the position,
 * the version and the last mod errors. No chat, nothing about other players.
 */
public final class ChecklistReport {

    /** What the game told us at the moment of the X. Any field may be "none" when it could not be read. */
    public static final class Snapshot {
        public String time;
        public String version;
        public String player;
        public String heldItem = "none";
        public String lookedAt = "none";
        public String position = "none";
        public List<String> reasons = new ArrayList<>();
        /** The tester's own words, or null. */
        public String note;
        public List<String> recentErrors = new ArrayList<>();
    }

    private ChecklistReport() {
    }

    /** The folder for the reports, inside the mod's data folder. */
    public static Path folder(Path dataFolder) {
        return dataFolder.resolve("test-reports");
    }

    /** The file for one test. Only the test id is in the name: the last X for a test replaces the earlier one. */
    public static Path fileFor(Path dataFolder, String testId) {
        return folder(dataFolder).resolve(safe(testId) + ".txt");
    }

    /** Writes (or rewrites) the report of one X. Returns the file. */
    public static Path write(Path dataFolder, ChecklistData.Test test, Snapshot s) throws IOException {
        Path file = fileFor(dataFolder, test.id);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text(test, s), StandardCharsets.UTF_8);
        return file;
    }

    /** The text of a report, for the file and for the tests. */
    public static String text(ChecklistData.Test test, Snapshot s) {
        StringBuilder b = new StringBuilder();
        b.append("Testing checklist: X report").append(System.lineSeparator());
        b.append("Test:      ").append(test.id).append(" (pull ").append(test.pull).append(", version ")
                .append(test.version).append(")").append(System.lineSeparator());
        b.append("Name:      ").append(test.name).append(System.lineSeparator());
        b.append("Expected:  ").append(test.expect).append(System.lineSeparator());
        b.append("Time:      ").append(s.time).append(System.lineSeparator());
        b.append("Version:   ").append(s.version).append(System.lineSeparator());
        b.append("Tester:    ").append(s.player).append(System.lineSeparator());
        b.append("Position:  ").append(s.position).append(System.lineSeparator());
        b.append("Held:      ").append(s.heldItem).append(System.lineSeparator());
        b.append("Looked at: ").append(s.lookedAt).append(System.lineSeparator());
        b.append("What's wrong: ").append(s.reasons.isEmpty() ? "(not picked yet)" : String.join(", ", s.reasons))
                .append(System.lineSeparator());
        b.append("In their words: ").append(s.note == null ? "(nothing written)" : s.note).append(System.lineSeparator());
        b.append(System.lineSeparator()).append("Last mod errors (the ones the mod's log handler saw; none here does not mean none happened):")
                .append(System.lineSeparator());
        if (s.recentErrors.isEmpty()) b.append("  (none seen)").append(System.lineSeparator());
        for (String e : s.recentErrors) b.append("  ").append(e).append(System.lineSeparator());
        return b.toString();
    }

    /** A test id as a file name: letters, digits, dash and underscore only. */
    static String safe(String id) {
        return id.replaceAll("[^A-Za-z0-9_-]", "_");
    }
}
