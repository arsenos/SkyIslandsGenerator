package com.skyislands.command;

import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.skyislands.cards.CardStore;
import com.skyislands.cards.TextFit;
import com.skyislands.grid.Tiers;
import com.skyislands.lobby.LobbyBoards;
import com.skyislands.protect.IslandFlags;
import com.skyislands.protect.Partners;
import com.skyislands.social.Visits;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Pull #30: the All commands page (commands.json) against the commands the mod really has: every command has an explanation in English and
 * French, every way to write it is one the server takes, and the texts fit in their boxes. Run from the repo's folder.
 */
public class GuideTest {

    static int failures;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    /** One line for many small checks: what is wrong, or "none". */
    static void none(String what, Set<String> wrong) {
        check(what + (wrong.isEmpty() ? "" : ": " + String.join(" | ", wrong)), wrong.isEmpty());
    }

    static void walk(String path, AbstractCommand c, Set<String> known, Set<String> missing, int[] count) {
        if (!(c instanceof AbstractCommandCollection)) {
            count[0]++;
            if (known.stream().noneMatch(k -> k.equals(path) || k.startsWith(path + " ") && CommandsTest.problem(k.substring(1)) == null)) missing.add(path);
        }
        for (AbstractCommand s : c.getSubCommands().values()) walk(path + " " + s.getName(), s, known, missing, count);
    }

    /** One line of text at this size in a box this wide. */
    static boolean oneLine(String text, int size, int width) {
        return TextFit.lines(text, size, width) <= 1;
    }

    public static void main(String[] args) throws Exception {
        CommandsTest.roots();
        CommandGuide guide = CommandGuide.get();
        List<CommandGuide.Entry> all = guide.entries();
        check("the guide has " + all.size() + " commands", all.size() > 100);

        Set<String> known = new HashSet<>(), twice = new TreeSet<>(), missing = new TreeSet<>();
        for (CommandGuide.Entry e : all) {
            if (!known.add(e.name())) twice.add(e.name());
            for (String a : e.line.also) if (!known.add(a)) twice.add(a);
        }
        none("no command is in it twice", twice);
        int[] count = {0};
        for (Map.Entry<String, AbstractCommand> r : CommandsTest.ROOTS.entrySet()) {
            if (r.getKey().equals("island")) continue;   // the same commands as /i
            walk("/" + r.getKey(), r.getValue(), known, missing, count);
        }
        none("each of the mod's " + count[0] + " commands has an explanation", missing);

        Set<String> gone = new TreeSet<>(), refused = new TreeSet<>(), half = new TreeSet<>(), wide = new TreeSet<>(), same = new TreeSet<>(), words = new TreeSet<>();
        int forms = 0, buttons = 0;
        for (CommandGuide.Entry e : all) {
            if (CommandGuide.find(CommandsTest.ROOTS, e.path()) == null && CommandsTest.problem(e.name().substring(1)) != null) gone.add(e.name());
            for (String also : e.line.also) if (CommandsTest.problem(also.substring(1)) != null) gone.add(also);
            for (String[] t : new String[][]{e.line.en, e.line.fr}) {
                if (t.length != 2 || t[0].isBlank() || t[1].isBlank()) half.add(e.name());
                else if (!oneLine(t[0], 15, 460)) wide.add(e.name() + " short: " + t[0]);
            }
            if (e.line.en[0].equals(e.line.fr[0]) || e.line.en[1].equals(e.line.fr[1])) same.add(e.name());
            for (CommandGuide.Form f : e.forms()) {
                forms++;
                if (f.ready()) buttons++;
                if (!(f.write() + " ").startsWith(e.name() + " ")) refused.add(f.write() + " isn't a form of " + e.name());
                String p = CommandsTest.problem(f.write().substring(1));
                if (p != null) refused.add(f.write() + ": " + p);
                if (e.forms().size() > 1 && f.en().isBlank() != f.fr().isBlank()) half.add(f.write());
                if (!f.en().isBlank() && f.en().equals(f.fr())) same.add(f.write());
                for (String t : new String[]{f.en(), f.fr()}) if (!oneLine(t, 15, 610)) wide.add(f.write() + ": " + t);
                for (boolean fr : new boolean[]{false, true}) if (!oneLine(e.shown(f, fr), 16, 610)) wide.add(e.shown(f, fr));
            }
            for (boolean fr : new boolean[]{false, true}) {
                for (CommandGuide.Word w : e.words(fr)) {
                    if (w.means().isBlank()) words.add(e.name() + " " + w.shown());
                    if (TextFit.lines(w.means(), 15, 640) > 2) wide.add(e.name() + " " + w.shown() + ": " + w.means());
                }
                if (TextFit.lines(e.who(fr), 15, 640) > 2) wide.add(e.name() + ": " + e.who(fr));
            }
            if (!e.example().isEmpty()) {
                String p = CommandsTest.problem(e.example().substring(1));
                if (p != null || !e.example().startsWith(e.name() + " ")) refused.add("example " + e.example() + ": " + p);
            }
            if (e.words(false).size() > 0 && e.example().isEmpty() && !e.line.who.equals("admin") && !e.name().equals("/title")) words.add(e.name() + " has no example");
        }
        none("every command in it is on the server", gone);
        none("every one of the " + forms + " ways to write them is one the server takes", refused);
        none("every text is there in both languages", half);
        none("no French text is still English", same);
        none("every word to fill in is explained, with an example for players", words);
        none("every text fits in its box", wide);
        check(buttons + " of them run from a button, " + (forms - buttons) + " go in the chat box", buttons > 80 && forms > buttons);

        check("\"/i trust <player> chest\" puts \"/i trust \" in the chat box", new CommandGuide.Form("/i trust <player> chest", "", "").start().equals("/i trust "));
        CommandGuide.Entry trust = all.stream().filter(e -> e.name().equals("/i trust")).findFirst().orElseThrow();
        check("French players read <joueur>", trust.shown(trust.forms().get(1), true).equals("/i confiance <joueur>") && trust.words(true).get(0).shown().equals("<joueur>"));
        Set<String> careless = new TreeSet<>(List.of("/i delete", "/market unclaim", "/iadmin votereset", "/iadmin bountyreset", "/iadmin portals reset", "/iadmin landing", "/mod cardpicture"));
        for (CommandGuide.Entry e : all) if (e.ask()) careless.remove(e.name());
        none("the ones that can't be undone ask first", careless);

        // what the texts say is what the code does
        String file = Files.readString(Path.of("src/main/resources/commands.json"));
        check("the gap between partners is still " + Partners.MAX_GAP + " blocks", file.contains("at most " + Partners.MAX_GAP + " blocks apart") && file.contains("à " + Partners.MAX_GAP + " blocs au plus"));
        check("an island's name still has " + Visits.NAME_MAX + " letters at most", file.contains("the new name, " + Visits.NAME_MAX + " letters at most"));
        check("still " + CardStore.MAX_CHARACTERS + " Character Cards and " + CardStore.MAX_ISLAND_CARDS + " Island Cards", file.contains("You can have " + CardStore.MAX_CHARACTERS + " cards")
                && file.contains("An island can have " + CardStore.MAX_ISLAND_CARDS + " cards"));
        Set<IslandFlags.Flag> flags = new HashSet<>();
        for (String s : new String[]{"doors", "chests", "pvp", "furniture", "pickup", "visits"}) flags.add(IslandFlags.Flag.parse(s));
        check("/i permissions takes the names it lists, and all of them are there", !flags.contains(null) && flags.size() == IslandFlags.Flag.values().length);
        Set<String> tiers = new TreeSet<>();
        for (Tiers.Tier t : Tiers.all()) if (!file.contains(t.name())) tiers.add(t.name());
        for (String b : LobbyBoards.NAMES) if (!b.endsWith(LobbyBoards.FR) && !file.contains(b)) tiers.add(b);
        none("every tier and board is named", tiers);
        System.out.println(failures == 0 ? "all ok" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
