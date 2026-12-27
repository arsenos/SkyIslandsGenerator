package com.skyislands.social;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;

import javax.annotation.Nonnull;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Pull #14 (items 4 and 17): two general chats, English and French (Sam: "make 2 general chats, one for english
 * and one for french, both toogled on by default but with an option to turn it off").
 * <p>
 * A player's line goes to the chat of the language they picked and starts with [EN] or [FR]. Everyone hears both
 * chats until they turn one off with /chat en off or /chat fr off (saved in chat-channels.json). The mod sends each
 * reader their own line, so rank and titles show in the reader's language (the server's own line is cancelled,
 * which also keeps EssentialsPlus from sending a second copy). Island chat (/ic) is unchanged.
 * <p>
 * Pull #21: /en, /fr and /all pick the chat a player talks in (and turn the other one off or on); with a message they
 * send just that one line there. The pick is saved in the same file as "talk:en", "talk:fr" or "talk:all".
 * <p>
 * Pull #30 (Sam: "Must have one enabled or both"): one of the two chats always stays on, whoever switches ({@link #set}).
 */
public final class ChatChannels {

    private static final Map<UUID, Set<String>> OFF = new ConcurrentHashMap<>();
    /** Pull #21: talking to both chats at once. */
    public static final String ALL = "all";
    private static final String TALK = "talk:";
    static final String BLUE = "#5aa9ff", RED = Tone.NO.hex;
    /** The chat each player picked with /en, /fr or /all; nobody here = the chat of their language, as before. */
    private static final Map<UUID, String> TALKS = new ConcurrentHashMap<>();
    /** Players who were just asked "turn that chat on?": which chat, and until when Y or N counts. */
    private record Asked(String channel, long until) {
    }

    private static final Map<UUID, Asked> ASKED = new ConcurrentHashMap<>();
    private static final long ASK_MS = 60_000L;
    private static volatile Path file;

    private ChatChannels() {
    }

    static void load(@Nonnull Path f) {
        file = f;
        OFF.clear();
        TALKS.clear();
        try {
            if (!Files.exists(f)) return;
            JsonObject o = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var e : o.entrySet()) {
                Set<String> s = ConcurrentHashMap.newKeySet();
                for (var v : e.getValue().getAsJsonArray()) {
                    String word = v.getAsString();
                    if (word.startsWith(TALK)) TALKS.put(UUID.fromString(e.getKey()), word.substring(TALK.length()));
                    else s.add(word);
                }
                if (!s.isEmpty()) OFF.put(UUID.fromString(e.getKey()), s);
            }
            oneStaysOn();
        } catch (Exception e) {
            SocialStore.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read chat-channels.json");
        }
    }

    /** Pull #30: players who had switched both off before that was stopped get the chat of their own language back. */
    private static void oneStaysOn() {
        boolean changed = false;
        for (var e : OFF.entrySet()) {
            if (!e.getValue().contains(Lang.EN) || !e.getValue().contains(Lang.FR)) continue;
            SocialStore.PlayerData d = SocialStore.playerIfKnown(e.getKey().toString());
            e.getValue().remove(d != null && Lang.FR.equals(d.lang) ? Lang.FR : Lang.EN);
            changed = true;
        }
        if (changed) save();
    }

    private static synchronized void save() {
        Path f = file;
        if (f == null) return;
        try {
            JsonObject o = new JsonObject();
            Set<UUID> ids = new java.util.HashSet<>(OFF.keySet());
            ids.addAll(TALKS.keySet());
            for (UUID id : ids) {
                var arr = new com.google.gson.JsonArray();
                OFF.getOrDefault(id, Set.of()).forEach(arr::add);
                if (TALKS.containsKey(id)) arr.add(TALK + TALKS.get(id));
                if (!arr.isEmpty()) o.add(id.toString(), arr);
            }
            Files.writeString(f, SocialStore.GSON.toJson(o), StandardCharsets.UTF_8);
        } catch (Exception e) {
            SocialStore.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save chat-channels.json");
        }
    }

    public static boolean enabled() {
        return SocialConfig.get().languageChats;
    }

    public static boolean hears(@Nonnull UUID reader, @Nonnull String channel) {
        Set<String> s = OFF.get(reader);
        return s == null || !s.contains(channel);
    }

    /**
     * Turns one chat on or off for a player. Pull #30: one of the two always stays on, so turning one off while the other is
     * off already turns that other one back on. True when that happened: tell them with {@link #backOn}.
     */
    public static boolean set(@Nonnull UUID player, @Nonnull String channel, boolean on) {
        Set<String> s = OFF.computeIfAbsent(player, k -> ConcurrentHashMap.newKeySet());
        boolean back = false;
        if (on) s.remove(channel);
        else {
            s.add(channel);
            back = s.remove(Lang.FR.equals(channel) ? Lang.EN : Lang.FR);
        }
        if (s.isEmpty()) OFF.remove(player);
        save();
        return back;
    }

    /**
     * Pull #46: a key of My settings, "chat-en-on", "chat-fr-off"...: it says what the player saw and wants, never just "the other way". The game can
     * send one press twice, and a second press on a slow answer must not undo the first. Null when it isn't one of these keys, else what they read, in English.
     */
    @javax.annotation.Nullable
    static String press(@Nonnull UUID player, @Nonnull String action) {
        String[] w = action.split("-");
        if (w.length != 3 || !w[0].equals("chat") || !w[1].equals(Lang.EN) && !w[1].equals(Lang.FR) || !w[2].equals("on") && !w[2].equals("off")) return null;
        boolean on = w[2].equals("on");
        if (hears(player, w[1]) == on) return "";   // done already
        return set(player, w[1], on) ? backOn(w[1]) : "";
    }

    /** What a player reads when the other chat came back by itself, in English. */
    @Nonnull
    public static String backOn(@Nonnull String switchedOff) {
        return Lang.FR.equals(switchedOff) ? "The French chat is off, so the English one is back on: one of the two always stays on."
                : "The English chat is off, so the French one is back on: one of the two always stays on.";
    }

    /**
     * Called by the chat filter for a normal chat line (after mute, spam, word filter and island chat). Sends the
     * line to everyone who hears that language's chat; the caller cancels the server's own line.
     */
    public static void send(@Nonnull PlayerRef sender, @Nonnull String text) {
        send(sender, text, talksIn(sender));
    }

    /**
     * Pull #21: the chat this player's normal lines go to: "en", "fr" or "all". Pull #30: never one they switched off, or they
     * wouldn't see the answers; then it's the other one.
     */
    @Nonnull
    public static String talksIn(@Nonnull PlayerRef p) {
        String t = TALKS.get(p.getUuid());
        return talksIn(p.getUuid(), t != null ? t : Lang.FR.equals(Lang.of(p)) ? Lang.FR : Lang.EN);
    }

    static String talksIn(UUID id, String picked) {
        if (ALL.equals(picked) || hears(id, picked)) return picked;
        return Lang.FR.equals(picked) ? Lang.EN : Lang.FR;
    }

    static void send(@Nonnull PlayerRef sender, @Nonnull String text, @Nonnull String channel) {
        boolean all = ALL.equals(channel);
        String tag = all ? "[EN+FR] " : channel.equals(Lang.FR) ? "[FR] " : "[EN] ";
        String color = channel.equals(Lang.FR) ? "#bfe3ff" : "#ffffff";
        String en = Chat.prefix(sender, Lang.EN), fr = Chat.prefix(sender, Lang.FR);
        for (PlayerRef reader : Universe.get().getPlayers()) {
            try {
                boolean self = reader.getUuid().equals(sender.getUuid());
                boolean hears = all ? hears(reader.getUuid(), Lang.EN) || hears(reader.getUuid(), Lang.FR) : hears(reader.getUuid(), channel);
                if (!self && !hears) continue;
                String prefix = Lang.FR.equals(Lang.of(reader)) ? fr : en;
                ChatTab tab = Lang.FR.equals(all ? Lang.of(reader) : channel) ? ChatTab.FR : ChatTab.EN;
                ChatTabs.say(reader, tab, prefix + sender.getUsername(), text, Message.raw(tag + prefix + sender.getUsername() + ": " + text).color(color));
            } catch (RuntimeException ignored) {
                // left mid-send
            }
        }
        SocialStore.LOG.at(Level.INFO).log("[Chat] " + tag + sender.getUsername() + ": " + text);
    }

    /** Pull #21: /en, /fr or /all on its own: talk in that chat from now on; the other one goes off (/all: both on). */
    static void switchTo(@Nonnull PlayerRef p, @Nonnull String channel) {
        UUID id = p.getUuid();
        ASKED.remove(id);
        TALKS.put(id, channel);
        Chat.forget(id);   // out of island chat, or the next line would still go there
        set(id, Lang.EN, !channel.equals(Lang.FR));
        set(id, Lang.FR, !channel.equals(Lang.EN));
        showWhere(p);
    }

    /** Pull #49: the FR or EN tab: talk there from now on, and read it. Unlike /fr and /en, the other chat stays as it is. */
    static void talk(@Nonnull UUID id, @Nonnull String channel) {
        ASKED.remove(id);
        TALKS.put(id, channel);
        Chat.forget(id);
        set(id, channel, true);
    }

    /** Pull #51: out of the other chats, back to the French or English one this player talked in before. */
    static void home(@Nonnull UUID id) {
        Chat.forget(id);
    }

    /** Pull #51: "Normal settings": both chats on, and they talk in the one of their language. */
    static void normal(@Nonnull UUID id) {
        ASKED.remove(id);
        TALKS.remove(id);
        Chat.forget(id);
        set(id, Lang.EN, true);
        set(id, Lang.FR, true);
    }

    /** Pull #21: /en hello: only this line goes there, nothing switches. */
    static void sendOnce(@Nonnull PlayerRef p, @Nonnull String channel, @Nonnull String raw) {
        String text = com.skyislands.moderation.ChatFilter.checkedLine(p, raw);
        if (text == null) return;   // muted or too fast; they were told
        send(p, text, channel);
        if (!ALL.equals(channel) && !hears(p.getUuid(), channel)) {
            ASKED.put(p.getUuid(), new Asked(channel, System.currentTimeMillis() + ASK_MS));
            p.sendMessage(Fr.raw(p, Lang.FR.equals(channel)
                    ? "The French chat is off for you, so you won't see the answers. Turn it on? Type Y or N."
                    : "The English chat is off for you, so you won't see the answers. Turn it on? Type Y or N.").color(RED));
        }
    }

    /** Pull #21: a chat line that answers the question above. True if it was one (then nobody else sees it). */
    public static boolean answered(@Nonnull PlayerRef p, @Nonnull String text) {
        Asked a = ASKED.get(p.getUuid());
        if (a == null) return false;
        if (System.currentTimeMillis() > a.until()) {
            ASKED.remove(p.getUuid());
            return false;
        }
        boolean yes, no;
        switch (text.strip().toLowerCase(Locale.ROOT)) {
            case "y", "yes", "o", "oui" -> { yes = true; no = false; }
            case "n", "no", "non" -> { yes = false; no = true; }
            default -> { yes = false; no = false; }
        }
        if (!yes && !no) return false;
        ASKED.remove(p.getUuid());
        if (yes) set(p.getUuid(), a.channel(), true);
        p.sendMessage(Fr.raw(p, yes ? "It's on now." : "It stays off.").color(BLUE));
        if (yes) showWhere(p);
        return true;
    }

    /** Pull #21: the small blue line that says which chat you're in. Shown on joining and on every switch. */
    public static void showWhere(@Nonnull PlayerRef p) {
        if (!enabled()) return;
        p.sendMessage(Fr.raw(p, where(p)).color(BLUE));
        p.sendMessage(Fr.raw(p, "Switch with /en, /fr or /all.").color(BLUE));
    }

    /** Which chat this player talks in and sees, in English. */
    @Nonnull
    public static String where(@Nonnull PlayerRef p) {
        String t = talksIn(p);
        boolean en = hears(p.getUuid(), Lang.EN), fr = hears(p.getUuid(), Lang.FR);
        return ALL.equals(t) ? "You're in both chats, English and French."
                : Lang.FR.equals(t) ? (en ? "You're in the French chat. You see the English one too." : "You're in the French chat. The English one is off.")
                : fr ? "You're in the English chat. You see the French one too." : "You're in the English chat. The French one is off.";
    }

    /** "/chat": what this player hears. */
    @Nonnull
    public static String status(@Nonnull UUID id) {
        return "English chat " + (hears(id, Lang.EN) ? "on" : "off") + ", French chat " + (hears(id, Lang.FR) ? "on" : "off")
                + ". Turn one off with /chat en off or /chat fr off (and back on with on). One of the two always stays on.";
    }

    /** "en", "english", "anglais" -> en; "fr", "french", "francais", "français" -> fr; else null. */
    static String channelOf(@Nonnull String s) {
        String t = s.strip().toLowerCase(Locale.ROOT);
        if (t.equals("en") || t.equals("english") || t.equals("anglais")) return Lang.EN;
        if (t.equals("fr") || t.equals("french") || t.equals("francais") || t.equals("français")) return Lang.FR;
        return null;
    }
}
