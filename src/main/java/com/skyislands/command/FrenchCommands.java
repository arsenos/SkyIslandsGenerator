package com.skyislands.command;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pull #31 (item 19): every command also has a French name, and so do the fixed words after it: {@code /i confiance Miri coffre} is
 * {@code /i trust Miri chest}. All of them are in lang/fr-commands.txt. The names become ordinary aliases of our commands, the fixed words go
 * through {@link #word}, and a French reader's texts through {@link #in}, which writes every command in them in French.
 */
public final class FrenchCommands {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    /** "i trust" -> "confiance", with its accents. */
    static final Map<String, String> NAMES = new LinkedHashMap<>();
    /** English fixed word -> French, and back (basic letters -> English). */
    static final Map<String, String> WORDS = new LinkedHashMap<>(), ENGLISH = new HashMap<>();
    /** Other mods' commands. */
    static final Map<String, String> OTHERS = new LinkedHashMap<>();
    /** "i trust" -> the fixed words its forms have (commands.json). */
    private static volatile Map<String, Set<String>> after;

    private static final Pattern COMMAND = Pattern.compile("(?<![\\p{L}\\d/.<:])/([a-z]+)((?: (?:<[^>]+>|\\[[^\\]]+\\]|[\\p{L}\\d#|]+))*)");

    static {
        try (InputStream in = FrenchCommands.class.getResourceAsStream("/lang/fr-commands.txt")) {
            Map<String, String> to = NAMES;
            for (String raw : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                String l = raw.strip();
                if (l.equals("[words]")) to = WORDS;
                else if (l.equals("[others]")) to = OTHERS;
                int at = l.indexOf(" => ");
                if (at > 0 && !l.startsWith("#")) to.put(l.substring(0, at).strip(), l.substring(at + 4).strip());
            }
            WORDS.forEach((en, fr) -> ENGLISH.putIfAbsent(basic(fr), en));
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The French commands can't be read; the English ones work.");
        }
    }

    private FrenchCommands() {
    }

    /** Basic letters, small: "Créer" is "creer", "œuf" is "oeuf". */
    @Nonnull
    public static String basic(@Nonnull String s) {
        return Normalizer.normalize(s.toLowerCase(Locale.ROOT).replace("œ", "oe"), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    }

    /** The English word for a fixed word typed in French ("liste" is "list"); anything else comes back as it was typed. */
    @Nonnull
    public static String word(@Nonnull String typed) {
        String en = ENGLISH.get(basic(typed.strip()));
        return en == null ? typed : en;
    }

    /** Every way to type this command's own word, for reading the rest of a typed line. */
    public static boolean named(@Nonnull String typed, @Nonnull String english) {
        if (typed.equalsIgnoreCase(english)) return true;
        String t = basic(typed);
        for (Map.Entry<String, String> e : NAMES.entrySet()) {
            String k = e.getKey();
            if (k.substring(k.lastIndexOf(' ') + 1).equals(english) && basic(e.getValue()).equals(t)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ the names

    /** Gives a command that isn't registered yet, and all it holds, their French names. */
    static void name(@Nonnull AbstractCommand root) {
        String key = root.getName().equals("island") ? "i" : root.getName();
        String fr = NAMES.get(root.getName());
        if (fr != null) {
            for (String n : new String[]{basic(fr), fr.toLowerCase(Locale.ROOT)}) if (!n.equals(root.getName())) root.addAliases(n);
        }
        try {
            Field f = AbstractCommand.class.getDeclaredField("subCommandsAliases");
            f.setAccessible(true);
            below(root, key, f);
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The words after /" + root.getName() + " have no French names on this server version.");
        }
    }

    @SuppressWarnings("unchecked")
    private static void below(AbstractCommand c, String path, Field field) throws ReflectiveOperationException {
        Map<String, AbstractCommand> subs = (Map<String, AbstractCommand>) c.getSubCommands();
        Map<String, String> aliases = (Map<String, String>) field.get(c);
        for (AbstractCommand s : new ArrayList<>(subs.values())) {
            String fr = NAMES.get(path + " " + s.getName());
            if (fr != null) {
                String plain = basic(fr);
                if (!subs.containsKey(plain) && aliases.putIfAbsent(plain, s.getName()) == null) s.getAliases().add(plain);   // shown when typing
                if (!subs.containsKey(fr)) aliases.putIfAbsent(fr, s.getName());   // with its accents: works, not shown
            }
            below(s, path + " " + s.getName(), field);
        }
    }

    /**
     * Plugin start: French names for commands of other mods (EssentialsPlus). Ours only passes the line on, as the player, so the other mod
     * still checks everything. Left out when the English command isn't there or somebody has the French name.
     */
    static void others(@Nonnull JavaPlugin plugin) {
        int[] made = {0};
        OTHERS.forEach((en, fr) -> {
            try {
                CommandManager m = CommandManager.get();
                AbstractCommand real = m.resolveCommand(en);
                if (real == null || OwnCommands.ours(real) || m.resolveCommand(basic(fr)) != null) return;
                if (plugin.getCommandRegistry().registerCommand(new Other(en, fr)) != null) made[0]++;
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] No French name for /" + en);
            }
        });
        LOG.at(Level.INFO).log("[SkyIslands] French names for " + made[0] + " commands of other mods.");
    }

    /** A French name of somebody else's command. */
    private static final class Other extends AbstractCommand {
        private final String english;

        Other(String english, String french) {
            super(basic(french), "/" + english);
            this.english = english;
            if (!basic(french).equals(french)) addAliases(french);
            com.skyislands.moderation.CommandText.allowExtraWords(this);
            setPermissionGroup(com.hypixel.hytale.protocol.GameMode.Adventure);   // everybody may type it: the real command decides
        }

        @Override
        @Nullable
        protected CompletableFuture<Void> execute(@Nonnull CommandContext ctx) {
            String line = ctx.getInputString().strip().replaceFirst("^/", "");
            int at = line.indexOf(' ');
            return CommandManager.get().handleCommand(ctx.sender(), at < 0 ? english : english + line.substring(at));
        }
    }

    // ------------------------------------------------------------------ in a text

    /** The text with every command of ours in it written in French. */
    @Nonnull
    public static String in(@Nonnull String text) {
        if (text.indexOf('/') < 0) return text;
        Matcher m = COMMAND.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) m.appendReplacement(out, Matcher.quoteReplacement(line(m.group(1), m.group(2))));
        return m.appendTail(out).toString();
    }

    private static String line(String root, String rest) {
        String fr = NAMES.get(root);
        if (fr == null) return "/" + root + rest;
        StringBuilder out = new StringBuilder("/").append(basic(fr));
        String path = root.equals("island") ? "i" : root;
        List<String> tokens = new ArrayList<>();
        Matcher m = Pattern.compile(" (<[^>]+>|\\[[^\\]]+\\]|\\S+)").matcher(rest);
        while (m.find()) tokens.add(m.group(1));
        int i = 0;
        for (; i < tokens.size(); i++) {
            String[] or = tokens.get(i).split("\\|");   // "/market list|shop"
            List<String> names = new ArrayList<>();
            for (String o : or) if (NAMES.get(path + " " + o) != null) names.add(basic(NAMES.get(path + " " + o)));
            if (names.size() != or.length) break;
            out.append(' ').append(String.join("|", names));
            path = path + " " + or[0];
        }
        Set<String> fixed = after().getOrDefault(path, Set.of());
        boolean on = true;
        for (; i < tokens.size(); i++) {
            String t = tokens.get(i);
            if (on) {
                String[] or = t.split("\\|");
                boolean all = true;
                for (int k = 0; k < or.length; k++) {
                    all &= fixed.contains(or[k]);
                    if (fixed.contains(or[k])) or[k] = basic(WORDS.getOrDefault(or[k], or[k]));
                }
                if (all) t = String.join("|", or);
                else on = t.startsWith("<") || t.startsWith("[") || Character.isUpperCase(t.charAt(0)) || Character.isDigit(t.charAt(0));
            }
            out.append(' ').append(t);
        }
        return out.toString();
    }

    /** The fixed words behind each command, from the forms on the All commands page. */
    private static Map<String, Set<String>> after() {
        Map<String, Set<String>> a = after;
        if (a != null) return a;
        a = new HashMap<>();
        for (CommandGuide.Entry e : CommandGuide.get().entries()) {
            String path = String.join(" ", e.path());
            Set<String> words = a.computeIfAbsent(path, k -> new HashSet<>());
            for (CommandGuide.Form f : e.forms()) {
                for (String w : f.write().replaceAll("<[^>]+>", " ").strip().split("\\s+")) if (WORDS.containsKey(w)) words.add(w);
            }
            for (String w : e.example().split("\\s+")) if (WORDS.containsKey(w)) words.add(w);
            for (String also : e.line.also) a.put(also.substring(1), words);
        }
        a.computeIfAbsent("i permissions", k -> new HashSet<>()).addAll(List.of("doors", "containers", "furniture", "pickup", "visits"));
        a.computeIfAbsent("i trust", k -> new HashSet<>()).add("build");
        return after = a;
    }
}
