package com.skyislands.command;

import com.hypixel.hytale.server.core.command.system.AbstractCommand;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds the mod's real command trees (no server) and checks that every command our texts, buttons and Discord list
 * mention exists and takes that many words. Hytale refuses a command with one word too many or too few before our code
 * runs, so "/title clear" once did nothing. Run from the repo's folder.
 */
public class CommandsTest {

    private static int failures;

    static void check(String name, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + name);
        if (!ok) failures++;
    }

    static final Map<String, AbstractCommand> ROOTS = new LinkedHashMap<>();

    static void root(AbstractCommand c) {
        ROOTS.put(c.getName(), c);
    }

    @SuppressWarnings("unchecked")
    static AbstractCommand sub(AbstractCommand c, String word) {
        for (AbstractCommand s : ((Map<String, AbstractCommand>) c.getSubCommands()).values()) {
            if (s.getName().equalsIgnoreCase(word) || s.getAliases().contains(word.toLowerCase(Locale.ROOT))) return s;
        }
        return null;
    }

    /** True when the command itself, or one of its forms, takes exactly n words. */
    @SuppressWarnings("unchecked")
    static boolean takes(AbstractCommand c, int n) {
        if (n > c.getRequiredArguments().size() && extra(c)) return true;   // Pull #31: "/i turnin 2"
        boolean only = c instanceof com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
        if (!only && c.getRequiredArguments().size() == n) return true;
        for (AbstractCommand v : (java.util.Collection<AbstractCommand>) c.getVariantCommands()) {
            if (v.getRequiredArguments().size() == n) return true;
        }
        return false;
    }

    /** Commands that let more words follow (CommandText.allowExtraWords). */
    static boolean extra(AbstractCommand c) {
        try {
            var f = AbstractCommand.class.getDeclaredField("allowsExtraArguments");
            f.setAccessible(true);
            return f.getBoolean(c);
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    /** null when the typed line is fine, else why not. A line that stops at a group of commands ("/island") is fine. */
    static String problem(String line) {
        List<String> w = new ArrayList<>();
        Matcher m = Pattern.compile("<[^>]+>|\\[[^\\]]+\\]|\\S+").matcher(line);
        while (m.find()) if (!m.group().startsWith("--") && !m.group().startsWith("[")) w.add(m.group());
        AbstractCommand c = ROOTS.get(w.get(0));
        if (c == null) c = ROOTS.values().stream().filter(r -> r.getAliases().contains(w.get(0))).findFirst().orElse(null);   // Pull #49: /psst is /dm
        if (c == null) return "no command /" + w.get(0);
        int i = 1;
        while (i < w.size()) {
            AbstractCommand s = sub(c, w.get(i));
            if (s == null) break;
            c = s;
            i++;
        }
        int left = w.size() - i;
        if (left == 0 && !c.getSubCommands().isEmpty()) return null;
        if (takes(c, left)) return null;
        return left == 0 ? "needs more words" : "\"" + w.get(i) + "\" isn't taken by " + c.getFullyQualifiedName() + " with " + left + " word(s)";
    }

    static final String NAMES = "i|island|market|mod|iadmin|islandadmin|lang|chat|en|fr|all|ic|title|achievements|stats|checklist"
            + "|report|reports|unstuck|skip|createisland|welcome|rules|testlist|pad|mount|worldportal|autotest|dm|bug|friends";

    /** Every command the mod registers (SkyIslandsPlugin, ArrivalService, WelcomeService, ChecklistService). */
    static void roots() {
        root(new IslandCommand(null));
        root(new IslandCommand(null, "i", "Short for /island"));
        root(new CreateIslandCommand(null));
        root(new IslandAdminCommand(null));
        root(new com.skyislands.market.MarketCommand());
        root(new UnstuckCommand(null));
        root(new com.skyislands.social.LangCommand());
        root(new com.skyislands.social.PlayerCommands.Title());
        root(new com.skyislands.social.PlayerCommands.AchievementsCmd());
        root(new com.skyislands.social.PlayerCommands.Stats());
        root(new com.skyislands.social.PlayerCommands.ChecklistCmd());
        root(new com.skyislands.social.PlayerCommands.FriendsCmd());
        root(new com.skyislands.social.PlayerCommands.IslandChatCmd());
        root(new com.skyislands.social.PlayerCommands.LanguageChatCmd("chat"));
        for (String c : new String[]{"en", "fr", "all"}) root(new com.skyislands.social.PlayerCommands.TalkCmd(c));
        root(new com.skyislands.social.ChatKeys.DmCmd());
        root(new com.skyislands.social.ChatKeys.WindowCmd());
        root(new com.skyislands.moderation.ReportCommands.Report());
        root(new com.skyislands.moderation.ReportCommands.Bug());
        root(new com.skyislands.moderation.ReportCommands.ReportsCmd());
        root(new com.skyislands.moderation.ModCommand());
        root(new com.skyislands.arrival.WelcomeCommand(null));
        root(new com.skyislands.arrival.SkipCommand());
        root(new com.skyislands.welcome.RulesCommand());
        root(new com.skyislands.checklist.ChecklistCommand(null, null, null, null));
        root(new com.skyislands.mounts.MountCommand());
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        roots();
        for (AbstractCommand c : new ArrayList<>(ROOTS.values())) FrenchCommands.name(c);   // Pull #31: /i carte works too
        // Pull #52: what the mod does to each command before it registers it. It threw on every command with words after it, so /i and 16 others were missing
        for (AbstractCommand c : ROOTS.values()) {
            String p = null;
            try {
                OwnCommands.openForPlayers(c, false);
            } catch (RuntimeException e) {
                p = e.toString();
            }
            check("/" + c.getName() + " can be registered" + (p == null ? "" : ": " + p), p == null);
        }
        var everyone = AbstractCommand.class.getDeclaredField("openToEveryone");
        everyone.setAccessible(true);
        check("/i welcome is for everybody", everyone.getBoolean(sub(ROOTS.get("i"), "welcome")) && everyone.getBoolean(sub(ROOTS.get("island"), "welcome")));
        for (AbstractCommand s : ((Map<String, AbstractCommand>) ROOTS.get("iadmin").getSubCommands()).values()) if (everyone.getBoolean(s)) check("/iadmin " + s.getName() + " stays for the staff", false);
        // the ones that were refused before Dec 25
        for (String ok : new String[]{"title clear", "title Sky Lord", "title", "stats Sam", "stats", "market shop 3", "market shop",
                "iadmin market release 3", "iadmin tier Sam vip", "iadmin tier Sam", "iadmin mute Sam 10",
                "iadmin mute Sam", "i chest", "i chest list", "i delete", "i delete 2", "lang fr", "unstuck",
                "mod kick Sam", "mod kick Sam be nice please", "mod tempban Sam 10m", "mod tempban Sam 10m breaking things again",
                "reports list 2", "reports close 1", "reports close 1 all good now", "report Sam broke my house"}) {
            String p = problem(ok);
            check("/" + ok + (p == null ? "" : ": " + p), p == null);
        }
        // Pull #29: /iadmin is the name, /islandadmin still works, and the rights keep their old name
        AbstractCommand admin = ROOTS.get("iadmin");
        var node = AbstractCommand.class.getDeclaredMethod("generatePermissionNode");
        node.setAccessible(true);
        check("/islandadmin still works for /iadmin", admin.getAliases().contains("islandadmin"));
        check("the permission of /iadmin is still the one of /islandadmin", "islandadmin".equals(node.invoke(admin)));
        check("a wrong name is seen", problem("island nosuchthing") != null);
        check("a word too many is seen", problem("iadmin chatfilter reload") != null);

        check("number: 12", MultiWord.number("12") == 12);
        check("number: #3", MultiWord.number(" #3 ") == 3);
        check("number: a word is 0", MultiWord.number("two") == 0 && MultiWord.number("") == 0 && MultiWord.number("-1") == 0);
        check("number: a huge one is 0, no error", MultiWord.number("99999999999") == 0);
        check("a command of ours is ours", OwnCommands.ours(ROOTS.get("lang")));
        check("Hytale's or nobody's isn't", !OwnCommands.ours("x") && !OwnCommands.ours(null));

        // every mention
        List<Path> files = new ArrayList<>();
        try (var s = Files.walk(Path.of("src/main/java"))) {
            s.filter(p -> p.toString().endsWith(".java")).forEach(files::add);
        }
        for (String r : new String[]{"whatsnew.json", "discord-features.json", "commands.json", "lang/fr-ui.txt", "lang/fr-messages.txt"}) {
            files.add(Path.of("src/main/resources", r));
        }
        Pattern mention = Pattern.compile("(?<![\\w/.<])/((?:" + NAMES + ")\\b(?: (?:<[^>]+>|\\[[^\\]]+\\]|[a-zA-Z_]+(?:\\|[a-zA-Z_]+)*|--\\w+=\\S+|\\d+))*)");
        Pattern literal = Pattern.compile("\"((?:[^\"\\\\\\n]|\\\\.)*)\"");
        TreeSet<String> bad = new TreeSet<>();
        int seen = 0;
        for (Path f : files) {
            String text = Files.readString(f);
            List<String> strings = new ArrayList<>();
            if (f.toString().endsWith(".java")) {
                Matcher q = literal.matcher(text.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)(?<![:\"/])//.*$", ""));
                while (q.find()) strings.add(q.group(1));
            } else {
                strings.addAll(List.of(text.split("\n")));
            }
            for (String s : strings) {
                Matcher q = mention.matcher(s);
                while (q.find()) {
                    seen++;
                    String why = sentence(q.group(1));
                    if (why != null) bad.add("/" + q.group(1) + " (" + f.getFileName() + "): " + why);
                }
            }
        }
        // draft 22: what the automatic test types. "i zzz" and the like are wrong on purpose
        Matcher run = Pattern.compile("\"run ([^\"]+)\"").matcher(Files.readString(Path.of("src/main/resources/testing-checklist.json")));
        while (run.find()) {
            String why = run.group(1).matches(".*\\b(zzz|xyz|banana|abc)\\b.*") ? null : problem(run.group(1));
            if (why != null) bad.add("/" + run.group(1) + " (testing-checklist.json): " + why);
        }
        bad.forEach(b -> System.out.println("FAIL " + b));
        failures += bad.size();
        check(seen + " mentions of commands in texts and buttons, " + bad.size() + " refused", seen > 300 && bad.isEmpty());
        System.out.println(failures == 0 ? "all ok" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }

    /** A mention sits inside a sentence ("/i home to go back"), so words are dropped from the end until it fits. */
    static String sentence(String line) {
        String first = null;
        String l = line.split("\\|")[0];   // "/chat en|fr": the first choice
        List<String> w = new ArrayList<>();
        Matcher m = Pattern.compile("<[^>]+>|\\[[^\\]]+\\]|\\S+").matcher(l);
        while (m.find()) w.add(m.group());
        for (int n = w.size(); n >= 1; n--) {
            String why = problem(String.join(" ", w.subList(0, n)));
            if (why != null && exists(w.subList(0, n)) && n == w.size()) return null;   // "/i kick" in a list of names
            if (why == null) {
                // a <word> or a number right after it isn't part of the sentence: the command has to take it
                if (n < w.size() && (w.get(n).startsWith("<") || w.get(n).matches("\\d+"))) return first;
                // "/market sell": a dropped word right after a group of commands may be a command that isn't there
                return n < w.size() && !w.get(n).startsWith("[") && group(w.subList(0, n)) && !PLAIN.contains(w.get(n))
                        ? "\"" + w.get(n) + "\" isn't one of its commands" : null;
            }
            if (first == null) first = why;
        }
        return first;
    }

    /** All of the words are names of commands. */
    static boolean exists(List<String> w) {
        AbstractCommand c = ROOTS.get(w.get(0));
        for (int i = 1; i < w.size() && c != null; i++) c = sub(c, w.get(i));
        return c != null;
    }

    static boolean group(List<String> w) {
        AbstractCommand c = ROOTS.get(w.get(0));
        for (int i = 1; i < w.size() && c != null; i++) c = sub(c, w.get(i));
        return c != null && !c.getSubCommands().isEmpty() && c.getVariantCommands().isEmpty();
    }

    /** Words that follow a command's name in our sentences. */
    static final java.util.Set<String> PLAIN = java.util.Set.of("alone", "is", "opens", "or", "ou", "ouvre", "tout", "for", "est", "and", "et");
}
