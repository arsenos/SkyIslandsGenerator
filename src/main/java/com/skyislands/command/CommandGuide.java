package com.skyislands.command;

import com.google.gson.Gson;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.skyislands.moderation.Reports;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pull #30: what every command does, in English and French ({@code commands.json}), for the All commands page. GuideTest compares it with
 * the commands the mod really has, so a new command without an explanation is noticed.
 */
public final class CommandGuide {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final Pattern BLANK = Pattern.compile("<([^>]+)>");

    /** One way to write a command. */
    public record Form(@Nonnull String write, @Nonnull String en, @Nonnull String fr) {
        /** Nothing to fill in: a button can run it. */
        public boolean ready() {
            return write.indexOf('<') < 0;
        }

        /** For the chat box: everything up to the first word the player has to type, "/i trust ". */
        @Nonnull
        public String start() {
            int at = write.indexOf('<');
            return at < 0 ? write : write.substring(0, at);
        }
    }

    /** A word to fill in: how it's shown, "&lt;player&gt;", and what to type there. */
    public record Word(@Nonnull String shown, @Nonnull String means) {
    }

    /** One line of the file. */
    static final class Line {
        String in, name, who = "all", example = "";
        boolean ask;
        String[] also = {}, en = {}, fr = {};
        String[][] forms = {};
        Map<String, String[]> words = Map.of();
    }

    static final class Group {
        String id, en, fr;
    }

    private static final class File {
        Map<String, String[]> words = Map.of(), who = Map.of();
        List<Group> groups = List.of();
        List<Line> commands = List.of();
    }

    /** A command and its explanation. */
    public final class Entry {
        final Line line;
        private final List<Form> forms = new ArrayList<>();

        Entry(Line line) {
            this.line = line;
            for (String[] f : line.forms) forms.add(new Form(f[0], f[1], f[2]));
            if (forms.isEmpty()) forms.add(new Form(line.name, "", ""));
        }

        @Nonnull
        public String name() {
            return line.name;
        }

        @Nonnull
        public String name(boolean french) {
            return french ? FrenchCommands.in(name()) : name();
        }

        @Nonnull
        public List<Form> forms() {
            return forms;
        }

        /** Asks "are you sure?" before a button runs it. */
        public boolean ask() {
            return line.ask;
        }

        @Nonnull
        public String about(boolean french) {
            return french ? FrenchCommands.in(line.fr[0]) : line.en[0];
        }

        @Nonnull
        public String more(boolean french) {
            return french ? FrenchCommands.in(line.fr[1]) : line.en[1];
        }

        /** Other names of the same command, "/unstuck". */
        @Nonnull
        public String also() {
            return String.join(", ", line.also);
        }

        @Nonnull
        public String also(boolean french) {
            return french ? FrenchCommands.in(also()) : also();
        }

        @Nonnull
        public String example() {
            return line.example;
        }

        @Nonnull
        public String example(boolean french) {
            return french ? FrenchCommands.in(example()) : example();
        }

        @Nonnull
        public String who(boolean french) {
            return file.who.get(line.who)[french ? 1 : 0];
        }

        /** The form as players read it: {@code /i trust <joueur>} in French. */
        @Nonnull
        public String shown(@Nonnull Form f, boolean french) {
            return french ? FrenchCommands.in(BLANK.matcher(f.write()).replaceAll(m -> Matcher.quoteReplacement("<" + file.words.get(m.group(1))[1] + ">"))) : f.write();
        }

        /** Pull #31: for the chat box, in the language of the reader. */
        @Nonnull
        public String start(@Nonnull Form f, boolean french) {
            String s = f.start(), t = french ? FrenchCommands.in(s) : s;
            return s.endsWith(" ") && !t.endsWith(" ") ? t + " " : t;
        }

        /** Every word to fill in, once, in the order of the forms. */
        @Nonnull
        public List<Word> words(boolean french) {
            Map<String, Word> out = new LinkedHashMap<>();
            for (Form f : forms) {
                Matcher m = BLANK.matcher(f.write());
                while (m.find()) {
                    String[] all = file.words.get(m.group(1)), own = line.words.get(m.group(1));
                    out.putIfAbsent(m.group(1), new Word("<" + all[french ? 1 : 0] + ">", say(own != null ? own[french ? 1 : 0] : all[french ? 3 : 2], french)));
                }
            }
            return new ArrayList<>(out.values());
        }

        private static String say(String text, boolean french) {
            return french ? FrenchCommands.in(text) : text;
        }

        /** The words of the command itself, without the slash: {@code i, trust}. */
        @Nonnull
        String[] path() {
            return line.name.substring(1).split(" ");
        }
    }

    private static volatile CommandGuide loaded;

    private final File file;
    private final List<Entry> entries = new ArrayList<>();

    private CommandGuide(File file) {
        this.file = file;
        for (Line l : file.commands) entries.add(new Entry(l));
    }

    /** Never null: without its file the page is empty and the commands themselves still work. */
    @Nonnull
    public static CommandGuide get() {
        CommandGuide g = loaded;
        if (g != null) return g;
        try (InputStream in = CommandGuide.class.getResourceAsStream("/commands.json")) {
            if (in == null) throw new IllegalStateException("commands.json is missing");
            g = new CommandGuide(new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), File.class));
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The list of commands can't be read");
            g = new CommandGuide(new File());
        }
        return loaded = g;
    }

    @Nonnull
    public List<Entry> entries() {
        return entries;
    }

    /** The groups that have something for this player, in order: id and title. */
    @Nonnull
    public Map<String, String> groups(@Nonnull PlayerRef player, boolean french) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Group g : file.groups) {
            if (entries.stream().anyMatch(e -> e.line.in.equals(g.id) && may(player, e))) out.put(g.id, french ? g.fr : g.en);
        }
        return out;
    }

    public boolean in(@Nonnull Entry e, @Nonnull String group) {
        return e.line.in.equals(group);
    }

    /** True when the server has this command and the player may use it. */
    public boolean may(@Nonnull PlayerRef player, @Nonnull Entry e) {
        try {
            // Pull #31, by rank and not by what the command itself lets through: players see no staff command, moderators only theirs
            if (e.line.who.equals("mod") && !Reports.isStaff(player)) return false;
            if (e.line.who.equals("admin") && !com.skyislands.protect.IslandProtection.isAdmin(player)) return false;
            AbstractCommand c = find(CommandManager.get().getCommandRegistration(), e.path());
            return c != null && c.hasPermission(player);
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    /** The command behind these words, or null when the server doesn't have it (cards switched off, taken by another mod). */
    @Nullable
    static AbstractCommand find(@Nonnull Map<String, AbstractCommand> all, @Nonnull String[] path) {
        AbstractCommand c = all.get(path[0]);
        if (c == null || !OwnCommands.ours(c)) return null;
        for (int i = 1; i < path.length && c != null; i++) c = c.getSubCommands().get(path[i]);
        return c;
    }

    /** For the console: every command with its short line. */
    @Nonnull
    public List<String> text() {
        List<String> out = new ArrayList<>();
        out.add("=== All commands ===");
        for (Group g : file.groups) {
            out.add("-- " + g.en);
            for (Entry e : entries) if (in(e, g.id)) out.add("  " + e.name() + "  -  " + e.about(false));
        }
        return out;
    }
}
