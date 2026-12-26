package com.skyislands.command;

import com.hypixel.hytale.server.core.command.system.AbstractCommand;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Pull #31 (item 19): every command has a French name, it works, and texts for a French reader name commands in French. */
public class FrenchCommandsTest {

    private static int failures;
    private static final Set<String> SEEN = new HashSet<>();
    private static int count;

    static void check(String name, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + name);
        if (!ok) failures++;
    }

    @SuppressWarnings("unchecked")
    static void walk(AbstractCommand c, String path, TreeSet<String> bad) {
        for (AbstractCommand s : ((Map<String, AbstractCommand>) c.getSubCommands()).values()) {
            String key = path + " " + s.getName(), fr = FrenchCommands.NAMES.get(key);
            SEEN.add(key);
            count++;
            if (fr == null) bad.add("no French name for /" + key + ": add a line to lang/fr-commands.txt");
            else if (!FrenchCommands.basic(fr).matches("[a-z]+")) bad.add("/" + key + ": \"" + fr + "\" isn't one word of basic letters");
            else for (String typed : new String[]{fr, FrenchCommands.basic(fr), s.getName()}) {
                if (c.getSubCommand(typed) != s) bad.add("/" + path + " " + typed + " isn't /" + key + " (another command has that name)");
            }
            walk(s, key, bad);
        }
    }

    static void in(String en, String fr) {
        String got = FrenchCommands.in(en);
        check(en + " -> " + got + (got.equals(fr) ? "" : ", expected " + fr), got.equals(fr));
    }

    public static void main(String[] args) throws Exception {
        CommandsTest.roots();
        TreeSet<String> bad = new TreeSet<>();
        Map<String, String> taken = new java.util.HashMap<>();
        for (AbstractCommand c : new java.util.ArrayList<>(CommandsTest.ROOTS.values())) {
            FrenchCommands.name(c);
            count++;
            SEEN.add(c.getName());
            String fr = FrenchCommands.NAMES.get(c.getName());
            if (fr == null) bad.add("no French name for /" + c.getName() + ": add a line to lang/fr-commands.txt");
            for (Object a : c.getAliases()) {
                String other = taken.put(a.toString(), c.getName());
                if (other != null && other != c.getName()) bad.add("/" + a + " is both /" + other + " and /" + c.getName());
                if (CommandsTest.ROOTS.containsKey(a.toString()) && CommandsTest.ROOTS.get(a.toString()) != c) bad.add("/" + a + " is a command already");
            }
            walk(c, c.getName().equals("island") ? "i" : c.getName(), bad);
        }
        for (String k : FrenchCommands.NAMES.keySet()) if (!SEEN.contains(k)) bad.add("fr-commands.txt names /" + k + ", which doesn't exist");
        Map<String, String> back = new java.util.HashMap<>();
        FrenchCommands.WORDS.forEach((en, fr) -> {
            String other = back.put(FrenchCommands.basic(fr), en);
            if (other != null) bad.add("the word " + fr + " is both " + other + " and " + en);
            if (!FrenchCommands.word(fr).equals(en) || !FrenchCommands.word(FrenchCommands.basic(fr)).equals(en)) bad.add("the word " + fr + " isn't read as " + en);
            if (!FrenchCommands.word(en).equals(en)) bad.add("the English word " + en + " is read as " + FrenchCommands.word(en));
        });
        FrenchCommands.OTHERS.values().forEach(fr -> {
            if (taken.containsKey(FrenchCommands.basic(fr)) || CommandsTest.ROOTS.containsKey(FrenchCommands.basic(fr))) bad.add("/" + fr + " is ours already");
        });
        // every form of the All commands page, as a French player reads and types it
        int forms = 0;
        for (CommandGuide.Entry e : CommandGuide.get().entries()) {
            for (CommandGuide.Form f : e.forms()) {
                forms++;
                String shown = e.shown(f, true), problem = typed(shown.substring(1));
                if (problem != null) bad.add(f.write() + " is shown as " + shown + ", but " + problem);
                if (!FrenchCommands.in(shown).equals(shown)) bad.add(shown + " changes when it is translated twice: " + FrenchCommands.in(shown));
            }
        }
        bad.forEach(b -> System.out.println("FAIL " + b));
        failures += bad.size();
        check(count + " commands and " + forms + " forms have a French name that works", bad.isEmpty() && count > 150);

        in("Tape /i trust <joueur> chest pour partager.", "Tape /i confiance <joueur> coffre pour partager.");
        in("Exemple : /i trust Miri chest", "Exemple : /i confiance Miri coffre");
        in("/island home, puis /i list.", "/ile maison, puis /i liste.");
        in("Utilise /chat en on ou /chat fr off.", "Utilise /discussion anglais oui ou /discussion francais non.");
        in("Voir skyislands.com/i/list et 3/i", "Voir skyislands.com/i/list et 3/i");
        in("Tape /warp list", "Tape /warp list");
        check("the rest of a French line is found", FrenchCommands.named("signaler", "report") && FrenchCommands.named("Insérer", "insert")
                && !FrenchCommands.named("Sam", "report"));
        System.out.println(failures == 0 ? "ALL OK" : failures + " FAIL");
        System.exit(failures == 0 ? 0 : 1);
    }

    /** CommandsTest.problem for a line in French. */
    static String typed(String line) {
        String root = line.split(" ")[0], real = root;
        for (AbstractCommand c : CommandsTest.ROOTS.values()) if (c.getAliases().contains(root)) real = c.getName();
        return CommandsTest.problem(real + line.substring(root.length()));
    }
}
