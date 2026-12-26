package com.skyislands.social;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Batch 13 (item 3): French for every chat message the mod sends, without touching each message. Every
 * {@code sendMessage(Message.raw(text))} to a player goes through {@link #raw(Object, String)}: for a player who
 * picked French, the English text is looked up in fr-messages.txt (exact lines first, then lines with {} parts)
 * and sent in French. Parts in {} that are known phrases ("break blocks", "the Starter Lobby"...) are put in
 * French too. A message with no French line yet is sent in English.
 */
public final class Fr {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    public static final String PREFIX = "[Sky Islands] ";
    private static final Map<String, String> EXACT = new HashMap<>();
    /** {Pattern, String french, how many fixed characters}; the most exact line first. */
    private static final List<Object[]> PATTERNS = new ArrayList<>();
    /** Phrases that fill {} parts. */
    private static final Map<String, String> PARTS = new LinkedHashMap<>();
    private static volatile boolean loaded;
    /** How the copy of all our lines starts that every server got until Pull #29. */
    private static final String FULL_COPY = "# French for the mod's chat messages";
    /** What the server's own file holds until somebody writes a line in it. */
    private static final String OWN_LINES = """
            # Your own French for the mod's chat messages, when you want to say something in another way.
            # The mod has French for all of them built in, and every update brings its corrections. A line in this file wins from the mod's own.
            # One line each: English => French. {} stands for a part that changes (a name, a number...). The English must match the message
            # exactly, without the "[Sky Islands] " in front. Read again when the server starts. An example, without its # it counts:
            # Here comes your boat. => Voici ton bateau.
            """;

    static {
        String[][] parts = {
                {"break blocks", "casser des blocs"}, {"place blocks", "poser des blocs"}, {"use that", "utiliser ça"},
                {"open doors", "ouvrir les portes"}, {"edit signs", "modifier les panneaux"},
                {"open containers", "ouvrir les coffres"}, {"harvest crops", "récolter"},
                {"take fluids", "prendre des liquides"}, {"use furniture", "utiliser les meubles"},
                {"use buckets", "utiliser des seaux"}, {"pick up items", "ramasser des objets"},
                {"ride creatures", "monter les créatures"}, {"place water or lava", "poser de l'eau ou de la lave"},
                {"This is the Starter Lobby (server island)", "C'est l'île de départ (île du serveur)"},
                {"This is the market island (server island)", "C'est l'île du marché (île du serveur)"},
                {"the Starter Lobby", "l'île de départ"}, {"the market island", "l'île du marché"},
                {"market island", "île du marché"}, {"your island", "ton île"}, {"someone else's island", "l'île de quelqu'un d'autre"},
                {"build", "construire"}, {"visit", "visiter"}, {"chest", "coffre"},
                {"this island", "cette île"}, {"that island", "cette île"},
        };
        for (String[] p : parts) PARTS.put(p[0], p[1]);
    }

    private Fr() {
    }

    /** Loads the built-in French lines, then the server's own ones: the plugin folder's fr-messages.txt. */
    public static synchronized void install(@Nonnull JavaPlugin plugin) {
        EXACT.clear();
        PATTERNS.clear();
        String builtIn = null;
        try (InputStream in = Fr.class.getResourceAsStream("/lang/fr-messages.txt")) {
            if (in != null) builtIn = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read the built-in French messages");
        }
        if (builtIn != null) parse(builtIn);
        // Pull #15 (item 21): French for the menus (island creator, map, list, market stall...). Built in only.
        try (InputStream in = Fr.class.getResourceAsStream("/lang/fr-ui.txt")) {
            if (in != null) parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read the built-in French menu texts");
        }
        try {
            parse(ownLines(plugin.getDataDirectory().resolve("fr-messages.txt")));   // the admin's lines win
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read or write fr-messages.txt");
        }
        loaded = true;
        LOG.at(Level.INFO).log("[SkyIslands] French messages: " + EXACT.size() + " lines, " + PATTERNS.size() + " with parts.");
    }

    /**
     * What the server's own file says. Until Pull #29 that file was a copy of all our lines, and as its lines win, no corrected French ever reached a server
     * that had one: such a copy is put aside, once, as fr-messages-old.txt.
     */
    static String ownLines(Path file) throws IOException {
        if (Files.exists(file)) {
            String text = Files.readString(file, StandardCharsets.UTF_8);
            if (!text.startsWith(FULL_COPY)) return text;
            Files.move(file, file.resolveSibling("fr-messages-old.txt"), StandardCopyOption.REPLACE_EXISTING);
            LOG.at(Level.INFO).log("[SkyIslands] fr-messages.txt was a copy of the mod's older French. It is fr-messages-old.txt now, and the mod's own French counts. "
                    + "Lines you changed yourself go in the new fr-messages.txt.");
        }
        Files.createDirectories(file.getParent());
        Files.writeString(file, OWN_LINES, StandardCharsets.UTF_8);
        return "";
    }

    private static void parse(String text) {
        for (String line : text.split("\\R")) {
            if (line.isBlank() || line.startsWith("#") && !line.startsWith("#{}")) continue;   // "#{}" is a text ("#3 Sam: ...")
            int at = line.indexOf(" => ");
            if (at <= 0) continue;
            String en = line.substring(0, at);
            String fr = line.substring(at + 4);
            if (!en.contains("{}")) {
                EXACT.put(en, fr);
                continue;
            }
            StringBuilder re = new StringBuilder("^");
            String[] bits = en.split("\\{\\}", -1);
            for (int i = 0; i < bits.length; i++) {
                if (i > 0) re.append("(.*?)");
                re.append(Pattern.quote(bits[i]));
            }
            re.append("$");
            // replace an older line for the same English
            String key = re.toString();
            PATTERNS.removeIf(o -> ((Pattern) o[0]).pattern().equals(key));
            PATTERNS.add(new Object[]{Pattern.compile(key, Pattern.DOTALL), fr, String.join("", bits).length()});
        }
        // Pull #29: a vague line ("{}: you can't {} here.{}") never wins from an exact one, which would leave English inside
        PATTERNS.sort(java.util.Comparator.comparingInt((Object[] o) -> (Integer) o[2]).reversed());
    }

    /** True if this player picked French. */
    public static boolean isFrench(@Nullable PlayerRef p) {
        try {
            return p != null && Lang.FR.equals(Lang.of(p));
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    /** The player a command was typed by, or null (console). */
    @Nullable
    static PlayerRef senderOf(CommandContext ctx) {
        try {
            if (!ctx.isPlayer()) return null;
            return Universe.get().getPlayer(ctx.sender().getUuid());
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    /** The text in the reader's language (PlayerRef or CommandContext; anything else gets it as is). */
    @Nonnull
    public static String text(@Nullable Object reader, @Nonnull String english) {
        PlayerRef p = reader instanceof PlayerRef pr ? pr : reader instanceof CommandContext c ? senderOf(c) : null;
        if (!isFrench(p)) return english;
        return com.skyislands.command.FrenchCommands.in(toFrench(english));   // Pull #31: the commands in it too
    }

    /**
     * Pull #15 (item 21): for a French reader, sets each menu text written in the page's .ui file in English
     * ("#Selector.Text", "English", "#Other.Text", "English"...) to its French. English readers keep the .ui text.
     */
    public static void ui(@Nonnull com.hypixel.hytale.server.core.ui.builder.UICommandBuilder cmd, @Nullable Object reader,
                          @Nonnull String... selectorAndEnglish) {
        PlayerRef p = reader instanceof PlayerRef pr ? pr : reader instanceof CommandContext c ? senderOf(c) : null;
        if (!isFrench(p)) return;
        for (int i = 0; i + 1 < selectorAndEnglish.length; i += 2) {
            cmd.set(selectorAndEnglish[i], com.skyislands.command.FrenchCommands.in(toFrench(selectorAndEnglish[i + 1])));
        }
    }

    /** Message.raw in the reader's language. */
    @Nonnull
    public static Message raw(@Nullable Object reader, @Nonnull String english) {
        return Message.raw(text(reader, english));
    }

    /** The French for this English text, or the text itself when there's no line for it. */
    @Nonnull
    public static String toFrench(@Nonnull String english) {
        if (!loaded) return english;
        String prefix = "";
        String body = english;
        if (body.startsWith(PREFIX)) {
            prefix = PREFIX;
            body = body.substring(PREFIX.length());
        }
        String exact = EXACT.get(body);
        if (exact != null) return prefix + exact;
        synchronized (Fr.class) {
            for (Object[] o : PATTERNS) {
                Matcher m = ((Pattern) o[0]).matcher(body);
                if (!m.matches()) continue;
                String fr = (String) o[1];
                StringBuilder out = new StringBuilder();
                int g = 1, from = 0;
                while (true) {
                    int at = fr.indexOf("{}", from);
                    if (at < 0) break;
                    out.append(fr, from, at);
                    if (g <= m.groupCount()) join(out, part(m.group(g)));
                    g++;
                    from = at + 2;
                }
                out.append(fr.substring(from));
                return prefix + out;
            }
        }
        return english;
    }

    /**
     * Pull #31: a French line with %s parts, each part in French too: "Derniers visiteurs de %s" with "Arseno's island" gives "Derniers
     * visiteurs de l'île d'Arseno". Before, the English part stayed in, and the finished line was translated a second time.
     */
    @Nonnull
    static String fill(@Nonnull String french, @Nonnull Object... args) {
        StringBuilder out = new StringBuilder();
        int from = 0, n = 0;
        while (true) {
            int at = french.indexOf("%s", from);
            if (at < 0 || n >= args.length) break;
            out.append(french, from, at);
            join(out, part(String.valueOf(args[n++])));
            from = at + 2;
        }
        return com.skyislands.command.FrenchCommands.in(out.append(french.substring(from)).toString().replace("%%", "%"));
    }

    /** Pull #29: "de Sam", but "d'Arseno". */
    @Nonnull
    public static String of(@Nonnull String name) {
        return vowel(name) ? "d'" + name : "de " + name;
    }

    private static boolean vowel(String s) {
        return !s.isEmpty() && "aeiouàâäéèêëîïôöûüAEIOUÀÂÄÉÈÊËÎÏÔÖÛÜ".indexOf(s.charAt(0)) >= 0;
    }

    /** Adds a part; a "de" or "que" right before it becomes d' or qu' before a vowel. */
    private static void join(StringBuilder out, String part) {
        if (vowel(part) && SHORT.matcher(out).find()) out.setLength(out.length() - 2);   // the "e "
        else {
            out.append(part);
            return;
        }
        out.append('\'').append(part);
    }

    private static final Pattern SHORT = Pattern.compile("(?:^|[^\\p{L}])(?:[Dd]|[Qq]u)e $");
    private static final Pattern ISLAND = Pattern.compile("(?:(.+)'s )?island(?: #([0-9]+))?");

    /** A {} part: a known phrase in French, "Sam's island #2" as "l'île de Sam n° 2", else as is. */
    private static String part(String v) {
        if (v == null) return "";
        String fr = PARTS.get(v);
        if (fr != null) return fr;
        Matcher i = ISLAND.matcher(v);
        if (i.matches()) return "l'île" + (i.group(1) == null ? "" : " " + of(i.group(1))) + (i.group(2) == null ? "" : " n° " + i.group(2));
        String exact = EXACT.get(v);
        if (exact != null) return exact;
        if (WHERE.matcher(v).matches()) return toFrench(v);   // Pull #31: "3349 blocks, west"
        if (COINS.matcher(v).matches()) return v.replace("coin", "pièce");   // Pull #38: "25 coins"
        // Pull #22: "3 seconds", "1 hour"
        Matcher t = TIME.matcher(v);
        if (!t.matches()) return v;
        String unit = t.group(2);
        return t.group(1) + (unit.equals("hour") ? " heure" : unit.equals("day") ? " jour" : " " + unit) + t.group(3);
    }

    private static final Pattern COINS = Pattern.compile("[0-9]+ coins?");
    private static final Pattern WHERE = Pattern.compile("[0-9]+ blocks, [a-z-]+");
    private static final Pattern TIME = Pattern.compile("([0-9]+) (second|minute|hour|day)(s?)");
}
