package com.skyislands.checklist;

import com.hypixel.hytale.logger.HytaleLogger;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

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
        check("no test id is used twice", data.tests().stream().map(t -> t.id).distinct().count() == data.tests().size());
        String removed = java.util.regex.Pattern.compile("\"_removed\": \"([^\"]*)\"").matcher(new String(ChecklistTest.class.getResourceAsStream("/testing-checklist.json").readAllBytes(), StandardCharsets.UTF_8))
                .results().map(m -> m.group(1)).findFirst().orElse("");
        List<String> old = List.of(removed.substring(removed.lastIndexOf(':') + 1).trim().split(", "));
        check("none of the " + old.size() + " removed ids is used again", old.size() >= 24 && data.tests().stream().noneMatch(t -> old.contains(t.id)));
        // Pull #48: a test never names a command that does not exist (French names and other mods' commands are the exceptions)
        String known = new String(ChecklistTest.class.getResourceAsStream("/commands.json").readAllBytes(), StandardCharsets.UTF_8);
        for (var t : data.tests()) {
            if (t.id.equals("chat-31-commands")) continue;
            var m = java.util.regex.Pattern.compile("(?<!\\w)/(?:(iadmin|islandadmin|i|mod|market) [a-z]+|[a-z]+)").matcher(t.expect);
            while (m.find()) {
                String c = m.group().replace("/islandadmin", "/iadmin");
                if (List.of("/tpa", "/tpaccept", "/i partner", "/i march", "/march").contains(c)) continue;
                check("a command that exists in " + t.id + ": " + c, known.contains(c));
            }
        }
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
        s.note = "It opens, but too low";
        Path report = ChecklistReport.write(dir, t, s);
        check("the tester's own words are in the report", java.nio.file.Files.readString(report).contains("In their words: It opens, but too low"));
        p.note(second, "  two   blocks\n too low ", "t6");
        check("the words are kept with the X", "two blocks too low".equals(p.get(second).note));
        check("no words without an X", !p.note(first, "hm", "t6"));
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
        // through Hytale's real logger, the one the mod writes with
        HytaleLogger log = HytaleLogger.getLogger();
        log.at(Level.WARNING).log("another mod says hello");
        log.at(Level.INFO).log("[SkyIslands] just news");
        log.at(Level.WARNING).withCause(new IllegalStateException("why")).log("[SkyIslands] a warning of ours with %s", "a value");
        List<String> lines = ErrorTail.recent();
        check("our warning is kept, once, with its value and its cause", lines.stream().filter(l -> l.contains("a warning of ours with a value") && l.contains("why")).count() == 1);
        check("news is left out", lines.stream().noneMatch(l -> l.contains("just news")));
        check("another mod's warning is left out", lines.stream().noneMatch(l -> l.contains("another mod says hello")));
        ErrorTail.clear();
        for (int i = 0; i < ErrorTail.KEEP + 5; i++) ErrorTail.add("line " + i);
        List<String> kept = new ArrayList<>(ErrorTail.recent());
        check("only the last 20 lines are kept", kept.size() == ErrorTail.KEEP && kept.get(0).equals("line 5"));

        ErrorTail.stop();
        ErrorTail.clear();
        log.at(Level.WARNING).log("[SkyIslands] after the stop");
        check("nothing is kept after the stop", ErrorTail.recent().isEmpty());

        // Get it: one or more items, each with a number
        ChecklistData.Test g = new ChecklistData.Test();
        check("no item: nothing to give", g.gives().isEmpty());
        g.give = "Food_Bread";
        check("one item", g.gives().equals(List.of(new ChecklistData.Give("Food_Bread", 1))));
        g.give = "Rock_Stone_Cobble_Stairs*4, Furniture_Crude_Door,, Food_Bread*x";
        check("several items", g.gives().equals(List.of(new ChecklistData.Give("Rock_Stone_Cobble_Stairs", 4), new ChecklistData.Give("Furniture_Crude_Door", 1),
                new ChecklistData.Give("Food_Bread", 1))));

        // Tests added in the game: add, edit, remove, saved, merged, built-in ones never removed.
        Path custFile = dir.resolve(CustomTests.FILE);
        CustomTests ct = new CustomTests(custFile, data);
        ct.load();
        CustomTests.Input in = new CustomTests.Input();
        in.name = "  Lantern   works  ";
        in.expect = "The lantern lights up.";
        in.newGroup = "My own group";
        in.give = "Food_Bread";
        in.place = new ChecklistData.Place();
        in.place.world = "Sky";
        in.place.x = 1;
        in.place.y = 64;
        in.place.z = -2;
        in.addedBy = "Sam";
        ChecklistData.Test mine = ct.add(in, "2026-12-25 18:00");
        check("an in-game test gets an own id", mine.own());
        check("the name is tidied", mine.name.equals("Lantern works"));
        check("a new group is made", ct.categories().size() == 1);
        CustomTests.Input again1 = new CustomTests.Input();
        again1.name = "Second";
        again1.expect = "Works.";
        again1.newGroup = "my OWN group";
        ct.add(again1, "t");
        check("a typed group that exists (any capitals) is reused", ct.categories().size() == 1);
        CustomTests.Input empty = new CustomTests.Input();
        empty.name = "   ";
        empty.expect = "x";
        empty.group = data.categories().get(0).id;
        boolean noName = false;
        try { ct.add(empty, "t"); } catch (IllegalArgumentException e) { noName = true; }
        check("a test with no name is refused", noName);
        CustomTests.Input unknown = new CustomTests.Input();
        unknown.name = "x";
        unknown.expect = "y";
        unknown.group = "nope";
        boolean noGroup = false;
        try { ct.add(unknown, "t"); } catch (IllegalArgumentException e) { noGroup = true; }
        check("a test with an unknown group and no new group is refused", noGroup);
        CustomTests.Input changed = new CustomTests.Input();
        changed.name = "Lantern edited";
        changed.expect = "The lantern lights up, a bit brighter.";
        changed.group = mine.category;
        changed.give = "Food_Bread";
        changed.place = in.place;
        ChecklistData.Test edited = ct.edit(mine.id, changed);
        check("editing keeps the id and changes the name", edited.id.equals(mine.id) && edited.name.equals("Lantern edited"));
        check("editing keeps the item and the spot when they are kept", "Food_Bread".equals(edited.give) && edited.place != null);
        CustomTests.Input cleared = new CustomTests.Input();
        cleared.name = "Lantern edited";
        cleared.expect = "No item, no spot.";
        cleared.group = mine.category;
        ChecklistData.Test none = ct.edit(mine.id, cleared);
        check("editing without the item and the spot clears them", none.give == null && none.place == null);
        ct.edit(mine.id, changed);
        CustomTests reread = new CustomTests(custFile, data);
        reread.load();
        check("in-game tests survive a restart", reread.find(mine.id) != null && reread.tests().size() == ct.tests().size());
        check("the saved spot survives a restart", reread.find(mine.id).place != null && "Sky".equals(reread.find(mine.id).place.world));
        ChecklistData merged = ChecklistData.merged(data, reread.categories(), reread.tests());
        check("the merged list has the built-in and the in-game tests", merged.tests().size() == data.tests().size() + reread.tests().size());
        check("a built-in test cannot be removed here", !reread.remove(data.tests().get(0).id));
        check("an in-game test can be removed", reread.remove(mine.id) && reread.find(mine.id) == null);
        // BUG-004: the bug menu's reports
        ChecklistReport.Snapshot seen = new ChecklistReport.Snapshot();
        seen.time = "2027-01-01 12:00:00";
        seen.version = "test";
        seen.world = "Sky";
        seen.facing = "north (yaw 0, pitch 0)";
        seen.recentErrors = List.of("12:00:00 WARNING [SkyIslands] a test error");
        List<String> dbg = ChecklistReport.lines(seen);
        ChecklistData.Test b1 = reread.startBug("u1", "Tomo", true, "Food_Bread", in.place, dbg, "t1");
        ChecklistData.Test b2 = reread.startBug("u1", "Tomo", true, null, null, dbg, "t2");
        check("a player has one report that isn't sent", b1.id.equals(b2.id) && b2.name.contains("t2") && b2.give == null);
        check("somebody else has their own, and an admin a new one each time", !reread.startBug("u2", "Ana", true, null, null, dbg, "t").id.equals(b1.id)
                && !reread.startBug("u1", "Tomo", false, null, null, dbg, "t").id.equals(b1.id));
        ChecklistData.Test sent = reread.sentBug(b1.id, 12, "The door is gone " + "x".repeat(280), "A door", "");
        check("a sent one has its number and short words", sent != null && sent.report == 12 && sent.name.startsWith("Bug #12: The door") && sent.name.length() <= CustomTests.MAX_NAME
                && sent.expect.length() <= CustomTests.MAX_EXPECT && sent.category.equals(ChecklistData.BUG_GROUP));
        check("it is sent once", reread.sentBug(b1.id, 13, "again", "", "") == null && reread.sentBug("own-none", 13, "again", "", "") == null);
        String bugFile = Files.readString(ChecklistReport.writeAdded(dir, sent));
        check("its file has the whole words, the snapshot and the errors", bugFile.contains("x".repeat(280)) && bugFile.contains("World: Sky") && bugFile.contains("Facing: north")
                && bugFile.contains("a test error") && bugFile.contains("Staff report: #12"));
        check("an X later keeps the snapshot", ChecklistReport.text(sent, s).contains("World: Sky"));
        check("the menu shows the errors as a number", ChecklistReport.shortDebug(sent).endsWith("Mod errors: 1") && !ChecklistReport.shortDebug(sent).contains("The door"));
        CustomTests bugsAgain = new CustomTests(custFile, data);
        bugsAgain.load();
        check("the number and the snapshot survive a restart", bugsAgain.find(b1.id).report == 12 && bugsAgain.find(b1.id).debug.contains("World: Sky"));
        check("the list with bug reports is valid", ChecklistData.merged(data, bugsAgain.categories(), bugsAgain.tests()).inCategory(ChecklistData.BUG_GROUP).contains(bugsAgain.find(b1.id)));

        Files.writeString(custFile, "\0\0\0\0");
        CustomTests broken2 = new CustomTests(custFile, data);
        broken2.load();
        check("a damaged in-game file is set aside, not a crash", Files.exists(dir.resolve(CustomTests.FILE + ".damaged")) && broken2.tests().isEmpty());

        System.out.println(failures == 0 ? "ok   checklist: " + checks + " checks, 0 wrong"
                : "     checklist: " + checks + " checks, " + failures + " wrong");
        System.exit(failures == 0 ? 0 : 1);
    }
}
