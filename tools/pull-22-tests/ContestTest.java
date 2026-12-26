// Pull #38: the weekly themes, the surprise visit, the coin settings and the two new lines of the rules. Every line must start with "ok".
package com.skyislands.vote;

import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;

public class ContestTest {
    static int failures;

    static void ok(String n, boolean b) {
        System.out.println((b ? "ok   " : "FAIL ") + n);
        if (!b) failures++;
    }

    static Method open(String type, String name) throws Exception {
        for (Method m : Class.forName(type).getDeclaredMethods()) if (m.getName().equals(name)) {
            m.setAccessible(true);
            return m;
        }
        throw new NoSuchMethodException(name);
    }

    static Object field(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    public static void main(String[] a) throws Exception {
        List<VoteTheme> all = VoteTheme.DEFAULTS;
        Set<String> en = new HashSet<>(), fr = new HashSet<>(), seen = new HashSet<>();
        List<String> cut = new ArrayList<>();
        for (VoteTheme t : all) {
            en.add(t.en());
            fr.add(t.fr());
            if (!t.equals(t.clean())) cut.add(t.en());
        }
        ok("20 themes, each its own in both languages", all.size() == 20 && en.size() == 20 && fr.size() == 20);
        ok("no built-in theme is too long " + cut, cut.isEmpty());
        String last = "";
        for (int i = 0; i < 20; i++) seen.add(last = VoteTheme.next(all, last).en());
        ok("none comes back before all had their turn", seen.size() == 20 && VoteTheme.next(all, last).equals(all.getFirst()));
        ok("a theme that was removed: the list starts again", VoteTheme.next(all, "gone").equals(all.getFirst()));
        Path dir = Files.createTempDirectory("contest"), f = dir.resolve("contest-themes.json");
        ok("the file is written once and reads back the same", VoteTheme.load(f).equals(all) && Files.exists(f) && VoteTheme.load(f).equals(all));
        Files.writeString(f, "[{\"en\":\"  My   theme that is far too long for a board \"},{\"fr\":\"x\"},null]");
        List<VoteTheme> own = VoteTheme.load(f);
        ok("own themes: cut to fit, without a name left out, English when there is no French", own.size() == 1 && own.getFirst().en().length() <= 24 && own.getFirst().fr().equals(own.getFirst().en()));
        Files.writeString(f, "[{oops");
        ok("a broken file: the built-in themes, and the file is left alone", VoteTheme.load(f).equals(all) && Files.readString(f).equals("[{oops"));

        Random r = new Random(5);
        Set<String> got = new TreeSet<>();
        for (int i = 0; i < 200; i++) got.add(SurprisePick.pick(List.of("a", "b", "c", "d"), Set.of("a"), "b", "c", r));
        ok("surprise: a new island first, never the last one or where you stand " + got, got.equals(Set.of("d")));
        got.clear();
        for (int i = 0; i < 200; i++) got.add(SurprisePick.pick(List.of("a", "b", "c"), Set.of("a", "b", "c"), "b", null, r));
        ok("surprise: all visited, then any but the last " + got, got.equals(Set.of("a", "c")));
        ok("surprise: only the last one left", "a".equals(SurprisePick.pick(List.of("a", "b"), Set.of(), "a", "b", r)));
        ok("surprise: nothing open", SurprisePick.pick(List.of("a"), Set.of(), null, "a", r) == null);

        Method load = open("com.skyislands.market.MarketConfig", "load");
        Path m = dir.resolve("market-config.json");
        Files.writeString(m, "{\"currency\": \"none\"}");
        Object c = load.invoke(null, m);
        ok("market: a server with buying off opens it once", "essentialsplus".equals(field(c, "currency")) && Files.readString(m).contains("\"eggPrices\""));
        Files.writeString(m, Files.readString(m).replace("\"essentialsplus\"", "\"none\""));
        ok("...and off again stays off", "none".equals(field(load.invoke(null, m), "currency")));
        Files.writeString(m, "{\"currency\": \"orbis\"}");
        ok("another currency stays", "orbis".equals(field(load.invoke(null, m), "currency")));

        Method add = open("com.skyislands.welcome.WelcomeService", "addRuleLine"), swap = open("com.skyislands.welcome.WelcomeService", "swapRuleLine");
        Path rules = dir.resolve("rules.txt");
        String[] now = {"## Server", "8. Be kind in chat.", "Rollbacks: staff can undo.", "Voice chat: be kind.", "Allies: both owners agree."};
        Files.write(rules, List.of("## Server", "8. Be kind in chat.", "Rollbacks: staff can undo.", "Old line", "my own line"));
        for (int i = 0; i < 2; i++) {
            add.invoke(null, rules, "Voice chat:", "voice chat", "Rollbacks:", now);
            swap.invoke(null, rules, "Old line", "Allies:", now);
        }
        ok("rules: the voice line comes once, after Rollbacks; own lines stay", Files.readAllLines(rules).equals(List.of("## Server", "8. Be kind in chat.", "Rollbacks: staff can undo.", "Voice chat: be kind.", "Allies: both owners agree.", "my own line")));
        System.exit(failures == 0 ? 0 : 1);
    }
}
