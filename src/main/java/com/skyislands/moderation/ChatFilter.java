package com.skyislands.moderation;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.skyislands.protect.IslandProtection;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chat moderation for the public server: a word filter (chat-filter.txt), simple anti-spam and
 * mutes (muted.json, set with /iadmin mute). All files live in the plugin data folder.
 *
 * <p>The chat event is hooked by reflection on purpose: if the server's chat event ever changes
 * name, the plugin still loads (and logs that the filter is off) instead of failing to start.
 * Players with skyislands.admin (ops) skip the spam limits and can't be muted by accident.
 */
public final class ChatFilter {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final String PREFIX = "[Sky Islands] ";
    private static final String EVENT_CLASS = "com.hypixel.hytale.server.core.event.events.player.PlayerChatEvent";

    /** Anti-spam: at most this many messages in WINDOW_MS ... */
    private static final int MAX_MESSAGES = 5;
    private static final long WINDOW_MS = 8_000L;
    /** ... and the same message at most this many times in REPEAT_MS. */
    private static final int MAX_REPEATS = 2;
    private static final long REPEAT_MS = 30_000L;
    private static final long WARN_GAP_MS = 3_000L;

    static final String[] DEFAULT_WORDS = {
            "# Sky Islands chat filter: one word or phrase per line. Lines starting with # are ignored.",
            "# Matching words are replaced with *** in chat. Matching ignores upper/lower case and",
            "# catches simple tricks (f.u.c.k, sh1t). Edit this file, then run /iadmin chatfilter.",
            "fuck",
            "shit",
            "bitch",
            "cunt",
            "asshole",
            "dickhead",
            "faggot",
            "nigger",
            "nigga",
            "putain",
            "salope",
            "connard",
            "enculé",
    };

    private static Path wordsFile;
    private static Path mutesFile;
    private static volatile List<Pattern> patterns = List.of();
    /** uuid -> epoch millis when the mute ends (Long.MAX_VALUE = until unmuted). */
    private static final Map<String, Long> MUTES = new ConcurrentHashMap<>();
    private static final Map<String, String> MUTE_NAMES = new ConcurrentHashMap<>();
    private static final java.util.Set<String> ENDED_WHILE_OFF = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, Deque<Long>> RECENT = new ConcurrentHashMap<>();
    private static final Map<UUID, Deque<Object[]>> RECENT_TEXT = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_WARN = new ConcurrentHashMap<>();
    private static volatile boolean hooked;

    private static Method getSender, getContent, setContent, setCancelled;

    private ChatFilter() {
    }

    /** Call from plugin setup. Never throws: on any problem the filter is just off (logged). */
    public static synchronized void install(@Nonnull JavaPlugin plugin) {
        Path dir = plugin.getDataDirectory();
        wordsFile = dir.resolve("chat-filter.txt");
        mutesFile = dir.resolve("muted.json");
        ensureWordsFile();
        reloadWords();
        loadMutes();
        VoiceMute.restoreAll();   // Pull #22, item 13: the voice mutes come back after a restart
        try {
            hook(plugin);
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Chat filter / mutes / anti-spam are OFF: could not hook "
                    + "the chat event on this server version. Use EssentialsPlus for chat moderation instead.");
        }
    }

    public static boolean active() {
        return hooked;
    }

    // ------------------------------------------------------------------ hook (reflection)

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void hook(JavaPlugin plugin) throws Exception {
        Class<?> evt = Class.forName(EVENT_CLASS);
        getSender = findMethod(evt, "getSender", 0);
        getContent = findMethod(evt, "getContent", 0);
        setContent = findMethod(evt, "setContent", 1);
        setCancelled = findMethod(evt, "setCancelled", 1);
        if (getSender == null || getContent == null || setCancelled == null) {
            throw new IllegalStateException("chat event has no getSender/getContent/setCancelled");
        }
        Object registry = plugin.getEventRegistry();
        getFormatter = findMethod(evt, "getFormatter", 0);
        setFormatter = findMethod(evt, "setFormatter", 1);
        isCancelled = findMethod(evt, "isCancelled", 0);
        // batch 13 (item 12): run before other chat mods (EssentialsPlus formats and sends chat itself), so island
        // chat is taken out of general chat before anyone else sends it on. Async with a priority first.
        for (Method m : registry.getClass().getMethods()) {
            if (hooked || !m.getName().equals("registerAsyncGlobal") || m.getParameterCount() != 3) continue;
            Class<?>[] pt = m.getParameterTypes();
            if (!pt[0].isEnum() || !pt[1].equals(Class.class) || !pt[2].isAssignableFrom(Function.class)) continue;
            Object first = null;
            for (Object k : pt[0].getEnumConstants()) {
                if (k.toString().equals("FIRST")) first = k;
            }
            if (first == null) continue;
            m.trySetAccessible();
            Function<CompletableFuture<Object>, CompletableFuture<Object>> f =
                    future -> future.thenApply(e -> {
                        handleSafe(e);
                        return e;
                    });
            try {
                m.invoke(registry, first, evt, f);
                hooked = true;
                LOG.at(Level.INFO).log("[SkyIslands] Chat hook runs first (before other chat mods).");
            } catch (ReflectiveOperationException | RuntimeException e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Priority chat hook failed; trying the plain one");
            }
        }
        // Chat is an async event on Hytale: try the async registration first, then the plain one.
        for (Method m : registry.getClass().getMethods()) {
            if (hooked) break;
            if (!m.getName().equals("registerAsyncGlobal") || m.getParameterCount() != 2) continue;
            if (!m.getParameterTypes()[0].equals(Class.class) || !m.getParameterTypes()[1].isAssignableFrom(Function.class)) continue;
            m.trySetAccessible();
            Function<CompletableFuture<Object>, CompletableFuture<Object>> f =
                    future -> future.thenApply(e -> {
                        handleSafe(e);
                        return e;
                    });
            try {
                m.invoke(registry, evt, f);
                hooked = true;
                break;
            } catch (ReflectiveOperationException | RuntimeException e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Async chat hook failed; trying the plain one");
            }
        }
        if (!hooked) {
            for (Method m : registry.getClass().getMethods()) {
                if (!m.getName().equals("registerGlobal") || m.getParameterCount() != 2) continue;
                if (!m.getParameterTypes()[0].equals(Class.class) || !m.getParameterTypes()[1].isAssignableFrom(Consumer.class)) continue;
                m.trySetAccessible();
                Consumer<Object> c = ChatFilter::handleSafe;
                m.invoke(registry, evt, c);
                hooked = true;
                break;
            }
        }
        if (!hooked) throw new IllegalStateException("no matching event registration method");
        LOG.at(Level.INFO).log("[SkyIslands] Chat moderation on: " + patterns.size() + " filtered words, anti-spam ("
                + MAX_MESSAGES + " messages / " + WINDOW_MS / 1000 + " s), " + MUTES.size() + " muted player(s).");
    }

    @Nullable
    private static Method findMethod(Class<?> c, String name, int params) {
        for (Method m : c.getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == params) {
                m.trySetAccessible();
                return m;
            }
        }
        return null;
    }

    private static void handleSafe(Object event) {
        try {
            handle(event);
        } catch (Throwable t) {
            LOG.at(Level.FINE).withCause(t).log("[SkyIslands] Chat filter error");
        }
    }

    private static void handle(Object event) throws Exception {
        if (isCancelled != null && Boolean.TRUE.equals(isCancelled.invoke(event))) return;
        Object s = getSender.invoke(event);
        if (!(s instanceof PlayerRef player)) return;
        Object c = getContent.invoke(event);
        if (!(c instanceof String text)) return;
        UUID id = player.getUuid();
        boolean admin = IslandProtection.isAdmin(player);

        // 1. muted
        Long until = MUTES.get(id.toString());
        if (until != null) {
            if (until > System.currentTimeMillis()) {
                setCancelled.invoke(event, true);
                warn(player, "You are muted" + (until == Long.MAX_VALUE ? "." : " for "
                        + com.skyislands.IslandService.formatWait(until - System.currentTimeMillis()) + "."));
                return;
            }
            unmute(id.toString());
        }

        // Pull #52 (Sam): this event is only for Hytale's own box; ours sends its lines itself (ChatTabs.written)
        if (com.skyislands.social.ChatWindow.wrongBox(player, text)) {
            setCancelled.invoke(event, true);
            noReaders(event);
            return;
        }

        // 2. spam
        if (!admin && isSpam(id, text)) {
            setCancelled.invoke(event, true);
            warn(player, "Slow down: you're sending messages too fast (or repeating yourself).");
            return;
        }

        // 3. words
        String clean = filter(text);
        if (!clean.equals(text) && setContent == null) {
            setCancelled.invoke(event, true);
            warn(player, "Please keep chat friendly. See /i rules.");
            return;
        }

        // Pull #21: Y or N to "that chat is off for you, turn it on?"
        if (com.skyislands.social.ChatChannels.enabled() && com.skyislands.social.ChatChannels.answered(player, text)) {
            setCancelled.invoke(event, true);
            noReaders(event);
            return;
        }

        // 4. batch 11: AFK ends on chat; island chat takes the message; rank and titles in front of it
        com.skyislands.social.Afk.activity(player);
        com.skyislands.progress.Founders.acted(player.getUuid());
        if (com.skyislands.social.ChatTabs.redirect(player, clean) || com.skyislands.social.Chat.redirect(player, clean)) {   // Pull #49: PARTY, PSST!, WORLD, ADMIN
            setCancelled.invoke(event, true);
            noReaders(event);   // Pull #15 (item 23)
            return;
        }
        // Pull #14 (items 4 and 17): English and French chats. The mod sends each reader their own line (titles in
        // their language) and cancels the server's line.
        if (com.skyislands.social.ChatChannels.enabled()) {
            setCancelled.invoke(event, true);
            noReaders(event);   // Pull #15 (item 23)
            com.skyislands.social.ChatChannels.send(player, clean);
            return;
        }
        String prefix = com.skyislands.social.Chat.prefix(player);
        if (setContent != null && (!prefix.isEmpty() || !clean.equals(text))) {
            setContent.invoke(event, prefix + clean);
        }
        // batch 13 (item 9): French readers see the rank and titles in French. Wraps the chat line's formatter, so it
        // works while the server (not another mod) sends the line; another chat mod that sends it itself shows the
        // sender's English titles to everyone.
        String prefixFr = com.skyislands.social.Chat.prefix(player, com.skyislands.social.Lang.FR);
        if (!prefix.isEmpty() && !prefix.equals(prefixFr)) wrapFormatter(event, prefix, prefixFr);
    }

    /**
     * Pull #21: a line sent with a command (/en, /fr, /all) goes through the same checks as normal chat. Returns the
     * filtered text, or null when it may not be sent (the player was told why).
     */
    @Nullable
    public static String checkedLine(@Nonnull PlayerRef player, @Nonnull String text) {
        Long until = MUTES.get(player.getUuid().toString());
        if (until != null && until > System.currentTimeMillis()) {
            warn(player, "You are muted" + (until == Long.MAX_VALUE ? "." : " for "
                    + com.skyislands.IslandService.formatWait(until - System.currentTimeMillis()) + "."));
            return null;
        }
        if (!IslandProtection.isAdmin(player) && isSpam(player.getUuid(), text)) {
            warn(player, "Slow down: you're sending messages too fast (or repeating yourself).");
            return null;
        }
        com.skyislands.social.Afk.activity(player);
        com.skyislands.progress.Founders.acted(player.getUuid());
        return filter(text);
    }

    private static volatile boolean readersLogged;

    /**
     * Pull #15 (item 23): Sam still saw a second, untagged copy of each line (the server's or EssentialsPlus's general
     * chat) next to the [EN] / [FR] one. Cancelling the event isn't enough for a chat mod that sends the line anyway,
     * so the line's list of readers is emptied too: whoever still sends it sends it to nobody. Unconfirmed: if the
     * copy still shows, it comes from EssentialsPlus's own chat setting (Thursday list).
     */
    private static void noReaders(Object event) {
        String how = null;
        try {
            Method get = findMethod(event.getClass(), "getTargets", 0);
            if (get == null) get = findMethod(event.getClass(), "getRecipients", 0);
            Object t = get == null ? null : get.invoke(event);
            if (t instanceof java.util.Collection<?> col) {
                try {
                    col.clear();
                    how = "emptied";
                } catch (UnsupportedOperationException e) {
                    // fixed list: replace it below
                }
            }
            if (how == null) {
                Method set = findMethod(event.getClass(), "setTargets", 1);
                if (set == null) set = findMethod(event.getClass(), "setRecipients", 1);
                if (set != null && set.getParameterTypes()[0].isAssignableFrom(java.util.ArrayList.class)) {
                    set.invoke(event, new java.util.ArrayList<>());
                    how = "replaced";
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            how = "failed (" + e + ")";
        }
        if (!readersLogged) {
            readersLogged = true;
            LOG.at(Level.INFO).log("[SkyIslands] Chat: the server's own copy of each line is cancelled; its reader list "
                    + (how == null ? "couldn't be found on this server" : how) + ".");
        }
    }

    @Nullable
    private static Method getFormatter, setFormatter, isCancelled;

    private static void wrapFormatter(Object event, String en, String fr) {
        if (getFormatter == null || setFormatter == null) return;
        try {
            Object old = getFormatter.invoke(event);
            if (old == null) return;
            Class<?> type = setFormatter.getParameterTypes()[0];
            if (!type.isInterface()) return;
            Object proxy = java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (pr, m, args) -> {
                if (m.getDeclaringClass() == Object.class) {
                    return switch (m.getName()) {
                        case "hashCode" -> System.identityHashCode(pr);
                        case "equals" -> pr == args[0];
                        default -> "SkyIslandsChatFormatter";
                    };
                }
                if (args != null && args.length == 2 && args[0] instanceof PlayerRef reader && args[1] instanceof String msg
                        && com.skyislands.social.Fr.isFrench(reader) && msg.startsWith(en)) {
                    args = new Object[]{reader, fr + msg.substring(en.length())};
                }
                return m.invoke(old, args);
            });
            setFormatter.invoke(event, proxy);
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Chat formatter wrap failed");
        }
    }

    private static void warn(PlayerRef player, String text) {
        long now = System.currentTimeMillis();
        Long last = LAST_WARN.get(player.getUuid());
        if (last != null && now - last < WARN_GAP_MS) return;
        LAST_WARN.put(player.getUuid(), now);
        player.sendMessage(com.skyislands.social.Fr.raw(player, PREFIX + text).color(com.skyislands.social.Tone.NO.hex));
    }

    private static boolean isSpam(UUID id, String text) {
        long now = System.currentTimeMillis();
        Deque<Long> times = RECENT.computeIfAbsent(id, k -> new ArrayDeque<>());
        Deque<Object[]> texts = RECENT_TEXT.computeIfAbsent(id, k -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && now - times.peekFirst() > WINDOW_MS) times.pollFirst();
            if (times.size() >= MAX_MESSAGES) return true;
            String norm = text.trim().toLowerCase(Locale.ROOT);
            while (!texts.isEmpty() && now - (Long) texts.peekFirst()[1] > REPEAT_MS) texts.pollFirst();
            int same = 0;
            for (Object[] t : texts) if (norm.equals(t[0])) same++;
            if (same >= MAX_REPEATS) return true;
            times.addLast(now);
            texts.addLast(new Object[]{norm, now});
            return false;
        }
    }

    // ------------------------------------------------------------------ word filter

    /** The text with every filtered word replaced by asterisks. */
    @Nonnull
    public static String filter(@Nonnull String text) {
        String out = text;
        for (Pattern p : patterns) {
            Matcher m = p.matcher(out);
            if (!m.find()) continue;
            StringBuilder sb = new StringBuilder();
            m.reset();
            while (m.find()) m.appendReplacement(sb, "*".repeat(Math.max(3, m.group().length())));
            m.appendTail(sb);
            out = sb.toString();
        }
        return out;
    }

    /** Re-reads chat-filter.txt. Returns how many words are active. */
    public static synchronized int reloadWords() {
        List<Pattern> list = new ArrayList<>();
        try {
            List<String> lines = wordsFile != null && Files.exists(wordsFile)
                    ? Files.readAllLines(wordsFile, StandardCharsets.UTF_8) : List.of(DEFAULT_WORDS);
            for (String l : lines) {
                String w = l.strip().toLowerCase(Locale.ROOT);
                if (w.isEmpty() || w.startsWith("#")) continue;
                list.add(patternFor(w));
            }
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read chat-filter.txt");
        }
        patterns = List.copyOf(list);
        return list.size();
    }

    /**
     * "shit" matches shit, SHIT, s.h.i.t, sh1t, shiiit, shits, shitty; whole words only (plus a few
     * common endings), so "assess", "shitake" and French words that merely contain a listed word stay clean.
     */
    private static Pattern patternFor(String word) {
        StringBuilder sb = new StringBuilder("(?<![\\p{L}\\p{N}])");
        for (int i = 0; i < word.length(); i++) {
            char ch = word.charAt(i);
            if (ch == ' ') {
                sb.append("[\\s._-]*");
                continue;
            }
            String cls = switch (ch) {
                case 'a' -> "[a@4àâä]";
                case 'e' -> "[e3éèêë]";
                case 'i' -> "[i1!íìîï|]";
                case 'o' -> "[o0óòôö]";
                case 's' -> "[s5$]";
                case 'u' -> "[uùûü]";
                case 'c' -> "[cç]";
                case 't' -> "[t7]";
                default -> Pattern.quote(String.valueOf(ch));
            };
            sb.append(cls).append('+');
            if (i < word.length() - 1) sb.append("[\\s._*-]?");
        }
        sb.append("(?:s|es|ed|er|ers|ing|in|y|ty|tty|face|head|hole)?(?![\\p{L}\\p{N}])");
        return Pattern.compile(sb.toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static void ensureWordsFile() {
        try {
            if (!Files.exists(wordsFile)) {
                Files.createDirectories(wordsFile.getParent());
                Files.write(wordsFile, List.of(DEFAULT_WORDS), StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not create chat-filter.txt");
        }
    }

    // ------------------------------------------------------------------ mutes

    /** Mutes a player for this many minutes (0 or less = until unmuted). */
    public static void mute(@Nonnull String uuid, @Nonnull String name, int minutes) {
        long until = minutes <= 0 ? Long.MAX_VALUE : System.currentTimeMillis() + minutes * 60_000L;
        MUTES.put(uuid, until);
        MUTE_NAMES.put(uuid, name);
        saveMutes();
        VoiceMute.apply(uuid, minutes);   // Pull #22: the voice is muted with the chat
    }

    /** When this player's chat mute ends (Long.MAX_VALUE = until unmuted), or null without one. */
    @Nullable
    static Long muteEnd(@Nonnull String uuid) {
        return MUTES.get(uuid);
    }

    /** Mutes that ended while the server was off: Hytale kept the voice muted, so it still has to be lifted. */
    static List<String> endedWhileOff() {
        return List.copyOf(ENDED_WHILE_OFF);
    }

    /** Their voices are lifted: they leave muted.json too, so it isn't done again after the next restart. */
    static void endedAreLifted() {
        if (ENDED_WHILE_OFF.isEmpty()) return;
        ENDED_WHILE_OFF.clear();
        saveMutes();
    }

    /** True while a chat mute of this player is running (its end is in the future). */
    static boolean muteActive(@Nonnull String uuid) {
        Long until = MUTES.get(uuid);
        return until != null && until > System.currentTimeMillis();
    }

    /** The running chat mutes: uuid -> epoch millis of the end (Long.MAX_VALUE = until unmuted). */
    static Map<String, Long> activeMutes() {
        long now = System.currentTimeMillis();
        Map<String, Long> out = new java.util.HashMap<>();
        for (var e : MUTES.entrySet()) if (e.getValue() > now) out.put(e.getKey(), e.getValue());
        return out;
    }

    /** Returns true if the player was muted. */
    public static boolean unmute(@Nonnull String uuid) {
        boolean had = MUTES.remove(uuid) != null;
        MUTE_NAMES.remove(uuid);
        if (had) saveMutes();
        VoiceMute.lift(uuid);
        return had;
    }

    /** uuid of a muted player by their remembered name (case-insensitive), or null. */
    @Nullable
    public static String mutedUuidByName(@Nonnull String name) {
        for (Map.Entry<String, String> e : MUTE_NAMES.entrySet()) {
            if (e.getValue().equalsIgnoreCase(name)) return e.getKey();
        }
        return null;
    }

    /** "Name (12 min)" lines for every current mute. */
    @Nonnull
    public static List<String> muteList() {
        List<String> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        MUTES.forEach((u, until) -> {
            if (until <= now) return;
            out.add(MUTE_NAMES.getOrDefault(u, u) + (until == Long.MAX_VALUE ? " (until unmuted)"
                    : " (" + com.skyislands.IslandService.formatWait(until - now) + " left)"));
        });
        return out;
    }

    private static void loadMutes() {
        MUTES.clear();
        MUTE_NAMES.clear();
        ENDED_WHILE_OFF.clear();
        try {
            if (!Files.exists(mutesFile)) return;
            JsonObject root = JsonParser.parseString(Files.readString(mutesFile, StandardCharsets.UTF_8)).getAsJsonObject();
            long now = System.currentTimeMillis();
            for (var e : root.entrySet()) {
                JsonObject m = e.getValue().getAsJsonObject();
                long until = m.get("until").getAsLong();
                if (until <= now) {
                    ENDED_WHILE_OFF.add(e.getKey());
                    continue;
                }
                MUTES.put(e.getKey(), until);
                if (m.has("name")) MUTE_NAMES.put(e.getKey(), m.get("name").getAsString());
            }
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read muted.json; nobody is muted.");
        }
    }

    private static synchronized void saveMutes() {
        if (mutesFile == null) return;
        try {
            JsonObject root = new JsonObject();
            MUTES.forEach((u, until) -> {
                JsonObject m = new JsonObject();
                m.addProperty("until", until);
                m.addProperty("name", MUTE_NAMES.getOrDefault(u, ""));
                root.add(u, m);
            });
            Files.createDirectories(mutesFile.getParent());
            Path tmp = mutesFile.resolveSibling(mutesFile.getFileName() + ".tmp");
            Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(root), StandardCharsets.UTF_8);
            Files.move(tmp, mutesFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save muted.json");
        }
    }
}
