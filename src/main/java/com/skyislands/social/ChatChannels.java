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
 */
public final class ChatChannels {

    private static final Map<UUID, Set<String>> OFF = new ConcurrentHashMap<>();
    private static volatile Path file;

    private ChatChannels() {
    }

    static void load(@Nonnull Path f) {
        file = f;
        OFF.clear();
        try {
            if (!Files.exists(f)) return;
            JsonObject o = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var e : o.entrySet()) {
                Set<String> s = ConcurrentHashMap.newKeySet();
                for (var v : e.getValue().getAsJsonArray()) s.add(v.getAsString());
                if (!s.isEmpty()) OFF.put(UUID.fromString(e.getKey()), s);
            }
        } catch (Exception e) {
            SocialStore.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read chat-channels.json");
        }
    }

    private static void save() {
        Path f = file;
        if (f == null) return;
        try {
            JsonObject o = new JsonObject();
            OFF.forEach((id, s) -> {
                if (s.isEmpty()) return;
                var arr = new com.google.gson.JsonArray();
                s.forEach(arr::add);
                o.add(id.toString(), arr);
            });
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

    /** Turns one chat on or off for a player. */
    public static void set(@Nonnull UUID player, @Nonnull String channel, boolean on) {
        Set<String> s = OFF.computeIfAbsent(player, k -> ConcurrentHashMap.newKeySet());
        if (on) s.remove(channel);
        else s.add(channel);
        if (s.isEmpty()) OFF.remove(player);
        save();
    }

    /**
     * Called by the chat filter for a normal chat line (after mute, spam, word filter and island chat). Sends the
     * line to everyone who hears that language's chat; the caller cancels the server's own line.
     */
    public static void send(@Nonnull PlayerRef sender, @Nonnull String text) {
        String channel = Lang.FR.equals(Lang.of(sender)) ? Lang.FR : Lang.EN;
        String tag = channel.equals(Lang.FR) ? "[FR] " : "[EN] ";
        String color = channel.equals(Lang.FR) ? "#bfe3ff" : "#ffffff";
        String en = Chat.prefix(sender, Lang.EN), fr = Chat.prefix(sender, Lang.FR);
        for (PlayerRef reader : Universe.get().getPlayers()) {
            try {
                boolean self = reader.getUuid().equals(sender.getUuid());
                if (!self && !hears(reader.getUuid(), channel)) continue;
                String prefix = Lang.FR.equals(Lang.of(reader)) ? fr : en;
                reader.sendMessage(Message.raw(tag + prefix + sender.getUsername() + ": " + text).color(color));
            } catch (RuntimeException ignored) {
                // left mid-send
            }
        }
        SocialStore.LOG.at(Level.INFO).log("[Chat] " + tag + sender.getUsername() + ": " + text);
    }

    /** "/chat": what this player hears. */
    @Nonnull
    public static String status(@Nonnull UUID id) {
        return "English chat " + (hears(id, Lang.EN) ? "on" : "off") + ", French chat " + (hears(id, Lang.FR) ? "on" : "off")
                + ". Turn one off with /chat en off or /chat fr off (and back on with on).";
    }

    /** "en", "english", "anglais" -> en; "fr", "french", "francais", "français" -> fr; else null. */
    static String channelOf(@Nonnull String s) {
        String t = s.strip().toLowerCase(Locale.ROOT);
        if (t.equals("en") || t.equals("english") || t.equals("anglais")) return Lang.EN;
        if (t.equals("fr") || t.equals("french") || t.equals("francais") || t.equals("français")) return Lang.FR;
        return null;
    }
}
