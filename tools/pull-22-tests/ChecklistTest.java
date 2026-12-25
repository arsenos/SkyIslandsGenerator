package com.skyislands.checklist;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/** The Testing Checklist: the test list file, the ticks, the X report and the error tail. Plain Java, no server. */
public class ChecklistTest {
    static int failures, checks;

    static void check(String name, boolean ok) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("FAIL " + name);
        }
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("checklist-test");

        ChecklistData data = ChecklistData.load();
        check("the list loads from the jar", data != null);
        check("the list has at least 90 tests", data.tests().size() >= 90);
        check("every test is in a known group", ChecklistData.validate(data.categories(), data.tests()).isEmpty());
        for (ChecklistData.Category c : data.categories()) {
            check("group " + c.id + " has tests", !data.inCategory(c.id).isEmpty());
        }
        check("no test id is empty", data.tests().stream().allMatch(t -> t.id != null && !t.id.isBlank()));
        check("every test has a version", data.tests().stream().allMatch(t -> t.version != null && !t.version.isBlank()));

        boolean broke = false;
        try {
            ChecklistData.parse("{\"categories\":[{\"id\":\"a\",\"title\":\"A\"}],\"tests\":[{\"id\":\"t\",\"category\":\"zzz\",\"version\":\"1\",\"name\":\"n\",\"expect\":\"e\"}]}");
        } catch (IllegalArgumentException e) {
            broke = true;
        }
        check("a test in an unknown group is refused", broke);

        Path file = dir.resolve("testing-checklist.json");
        ChecklistProgress p = new ChecklistProgress(file);
        p.load();
        String first = data.tests().get(0).id;
        String second = data.tests().get(1).id;
        p.mark(first, ChecklistProgress.OK, "t1");
        p.mark(second, ChecklistProgress.BAD, "t2");
        p.reasons(second, List.of("broken", "lag"), "t3");
        int[] counts = p.counts(data.tests().stream().map(t -> t.id).toList());
        check("counts: one good, one X, the rest left", counts[0] == 1 && counts[1] == 1 && counts[2] == data.tests().size() - 2);

        ChecklistProgress again = new ChecklistProgress(file);
        again.load();
        check("ticks survive a restart", ChecklistProgress.OK.equals(again.get(first).state));
        check("X survives a restart with its reasons", ChecklistProgress.BAD.equals(again.get(second).state)
                && again.get(second).reasons.equals(List.of("broken", "lag")));
        again.mark(second, ChecklistProgress.OK, "t4");
        check("going back to OK drops the reasons", again.get(second).reasons.isEmpty());
        check("reasons on a test with no X are refused", !again.reasons(first, List.of("lag"), "t5"));
        again.clear(first);
        check("a cleared test is back to not done", again.get(first) == null);

        Files.writeString(file, "\0\0\0\0\0\0\0\0");
        ChecklistProgress broken = new ChecklistProgress(file);
        broken.load();
        check("a damaged progress file is set aside, not a crash", Files.exists(dir.resolve("testing-checklist.json.damaged")));
        check("and the list starts empty", broken.get(second) == null);

        ChecklistData.Test t = data.test(second);
        ChecklistReport.Snapshot s = new ChecklistReport.Snapshot();
        s.time = "2026-12-25 18:00";
        s.version = "0.14.0 (Pull #22)";
        s.player = "tester";
        s.heldItem = "Food_Bread";
        s.lookedAt = "block 10 64 -3";
        s.position = "12.5 70.0 -4.2";
        s.reasons = List.of("Doesn't work");
        s.recentErrors = List.of("18:00:01 WARNING [SkyIslands] test line");
        Path report = ChecklistReport.write(dir, t, s);
        String text = Files.readString(report, StandardCharsets.UTF_8);
        check("the report file is in test-reports", report.getParent().getFileName().toString().equals("test-reports"));
        check("the report names the test and its version", text.contains(t.id) && text.contains("version " + t.version));
        check("the report has the item, the block and the position", text.contains("Held:      Food_Bread")
                && text.contains("Looked at: block 10 64 -3") && text.contains("Position:  12.5 70.0 -4.2"));
        check("the report has the reasons and the errors", text.contains("Doesn't work") && text.contains("test line"));
        check("the report file name is safe", !ChecklistReport.fileFor(dir, "a/b c").getFileName().toString().contains("/"));

        ErrorTail.install();
        ErrorTail.install();
        ErrorTail.clear();
        Logger.getLogger("some.other.mod").warning("another mod says hello");
        Logger.getLogger("skyislands.test").warning("[SkyIslands] a warning of ours");
        List<String> lines = ErrorTail.recent();
        check("our warning is kept", lines.stream().anyMatch(l -> l.contains("a warning of ours")));
        check("another mod's warning is left out", lines.stream().noneMatch(l -> l.contains("another mod says hello")));
        ErrorTail.clear();
        for (int i = 0; i < ErrorTail.KEEP + 5; i++) ErrorTail.add("line " + i);
        List<String> kept = new ArrayList<>(ErrorTail.recent());
        check("only the last 20 lines are kept", kept.size() == ErrorTail.KEEP && kept.get(0).equals("line 5"));

        System.out.println(failures == 0 ? "ok   checklist: " + checks + " checks, 0 wrong"
                : "     checklist: " + checks + " checks, " + failures + " wrong");
        System.exit(failures == 0 ? 0 : 1);
    }
}
