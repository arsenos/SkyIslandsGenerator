package com.skyislands.social;

import com.hypixel.hytale.protocol.FormattedMessage;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.protocol.StringParamValue;
import com.hypixel.hytale.protocol.packets.interface_.ServerMessage;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketFilter;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketFilter;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.skyislands.moderation.ChatFilter;
import com.skyislands.moderation.Reports;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Pull #49 (Sam's drawing): FR, EN, PARTY, ISLAND, PSST!, WORLD and ADMIN. Which one a player talks in, and where a line goes. FR, EN and ISLAND are the chats that
 * were there before ({@link ChatChannels}, {@link Chat}); the four others are picked here. Every line that is sent is also kept for the chat window ({@link ChatLog}).
 */
public final class ChatTabs {

    /** PARTY, PSST, WORLD or ADMIN; nobody here = one of the chats that were there before. */
    private static final Map<UUID, ChatTab> PICKED = new ConcurrentHashMap<>();
    /** Who each player last wrote with in private. */
    private static final Map<UUID, UUID> PARTNER = new ConcurrentHashMap<>();
    /** When each player's chat last moved, for the line on screen. */
    private static final Map<UUID, Long> LAST = new ConcurrentHashMap<>();
    /** True while we send a line that is written down by ourselves. */
    private static final ThreadLocal<Boolean> OURS = ThreadLocal.withInitial(() -> false);
    private static PacketFilter watcher;

    private ChatTabs() {
    }

    static synchronized void install() {
        stop();
        try {
            PlayerPacketFilter w = (p, packet) -> {
                if (!(packet instanceof ServerMessage m) || p == null) return false;
                came(p, m);
                return ChatMode.now() != ChatMode.NORMAL;   // ours shows it. Pull #52: Enter always opens Hytale's box (no server can stop that), so it holds no messages while ours is on
            };
            watcher = PacketAdapters.registerOutbound(w);
        } catch (RuntimeException | LinkageError e) {
            SocialStore.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The chat window won't show the server's own messages");
        }
    }

    static synchronized void stop() {
        if (watcher != null) {
            try {
                PacketAdapters.deregisterOutbound(watcher);
            } catch (RuntimeException e) {
                // gone already
            }
        }
        watcher = null;
    }

    // ------------------------------------------------------------------ what comes in

    private static void came(PlayerRef p, ServerMessage m) {
        if (OURS.get()) return;
        String text = plain(p, m.message, 0).strip();
        if (text.isEmpty()) return;
        ChatLog.add(p.getUuid(), new ChatLog.Line(null, "", text, color(m.message, 0)));
        moved(p);
    }

    /** The first color in a message, as #rrggbb, or null. */
    @Nullable
    static String color(@Nullable FormattedMessage m, int deep) {
        if (m == null || deep > 8) return null;
        if (m.color != null && m.color.matches("#[0-9a-fA-F]{6}")) return m.color;
        if (m.children != null) for (FormattedMessage c : m.children) {
            String s = color(c, deep + 1);
            if (s != null) return s;
        }
        return null;
    }

    /** This player's chat got a line: show it, open or closed. */
    private static void moved(PlayerRef p) {
        LAST.put(p.getUuid(), System.currentTimeMillis());
        ChatWindow.changed(p);
        ChatLine.changed(p);
    }

    /** A message of the game as plain words, without its colors. */
    private static String plain(PlayerRef p, FormattedMessage m, int deep) {
        if (m == null || deep > 8) return "";
        StringBuilder out = new StringBuilder();
        if (m.rawText != null) out.append(m.rawText);
        else if (m.messageId != null) {
            String t = null;
            try {
                t = I18nModule.get().getMessage(p.getLanguage(), m.messageId);
            } catch (RuntimeException | LinkageError e) {
                // no words for it
            }
            if (t != null) {
                if (m.params != null) for (var e : m.params.entrySet()) if (e.getValue() instanceof StringParamValue s) t = t.replace("{" + e.getKey() + "}", String.valueOf(s.value));
                if (m.messageParams != null) for (var e : m.messageParams.entrySet()) t = t.replace("{" + e.getKey() + "}", plain(p, e.getValue(), deep + 1));
                out.append(t);
            }
        }
        if (m.children != null) for (FormattedMessage c : m.children) out.append(plain(p, c, deep + 1));
        return out.toString();
    }

    /** Sends one line to one reader and writes it down for their chat window. */
    static void say(@Nonnull PlayerRef reader, @Nonnull ChatTab tab, @Nonnull String who, @Nonnull String text, @Nonnull Message line) {
        if (!ChatRead.reads(reader.getUuid(), tab)) {   // Pull #51: they turned this tab off; the line is there when they turn it on
            ChatLog.add(reader.getUuid(), new ChatLog.Line(tab, who, text));
            return;
        }
        OURS.set(true);
        try {
            reader.sendMessage(line);
        } finally {
            OURS.set(false);
        }
        ChatLog.add(reader.getUuid(), new ChatLog.Line(tab, who, text));
        moved(reader);
    }

    /** How long ago this player's chat got a line, in ms. */
    static long quiet(@Nonnull UUID id) {
        long now = System.currentTimeMillis();
        Long last = LAST.putIfAbsent(id, now);   // just joined: the chat starts full
        return last == null ? 0 : now - last;
    }

    /** Pull #51: the chat was opened or closed: full again, and the 10 seconds start again. */
    static void touched(@Nonnull UUID id) {
        LAST.put(id, System.currentTimeMillis());
    }

    /** Who left is forgotten. */
    static void keep(@Nonnull Set<UUID> here) {
        LAST.keySet().retainAll(here);
    }

    // ------------------------------------------------------------------ which tab

    public static boolean staff(@Nonnull PlayerRef p) {
        return Reports.isStaff(p);
    }

    /** The chat this player's normal lines go to. */
    @Nonnull
    public static ChatTab talks(@Nonnull PlayerRef p) {
        ChatTab t = PICKED.get(p.getUuid());
        if (t != null) return t;
        if (Chat.inIslandChat(p.getUuid())) return ChatTab.ISLAND;
        return Lang.FR.equals(ChatChannels.talksIn(p)) || ChatChannels.ALL.equals(ChatChannels.talksIn(p)) && Lang.FR.equals(Lang.of(p)) ? ChatTab.FR : ChatTab.EN;
    }

    /** True when FR and EN are both lit: this player talks in both. */
    static boolean both(@Nonnull PlayerRef p) {
        ChatTab t = talks(p);
        return (t == ChatTab.FR || t == ChatTab.EN) && ChatChannels.ALL.equals(ChatChannels.talksIn(p));
    }

    /** Back to the chats that were there before (/en, /fr, /all, /ic). */
    static void clear(@Nonnull UUID id) {
        PICKED.remove(id);
    }

    /**
     * A chat to talk in was picked, with the gold key or with a tab's own key; its tab goes on too. Null when this player talks there from now on; else why not, in English, and nothing changed.
     */
    @Nullable
    public static String pick(@Nonnull PlayerRef p, @Nonnull ChatTab tab) {
        UUID id = p.getUuid();
        switch (tab) {
            case FR, EN -> {
                if (!ChatChannels.enabled()) return "The English and French chats are off on this server.";
                ChatChannels.talk(id, tab == ChatTab.FR ? Lang.FR : Lang.EN);
            }
            case ISLAND -> {
                PICKED.remove(id);
                Chat.enterIslandChat(id);
                ChatRead.turn(id, tab, true);
            }
            case PARTY -> {
                String no = noParty(p);
                if (no != null) return no;
                set(id, tab);
            }
            case PSST -> {
                ChatLog.seen(id);
                if (partner(p) == null) return "Write a name first, then your message. Or type /dm <name> <message>.";
                set(id, tab);
            }
            case WORLD -> {
                if (!staff(p)) return "Everybody reads WORLD, only the staff writes there.";
                set(id, tab);
            }
            case ADMIN -> {
                if (!staff(p)) return "This tab is for the staff.";
                set(id, tab);
            }
        }
        return null;
    }

    private static void set(UUID id, ChatTab tab) {
        Chat.forget(id);
        PICKED.put(id, tab);
        ChatRead.turn(id, tab, true);
    }

    @Nullable
    private static String noParty(PlayerRef p) {
        if (!PartyLink.there()) return "There are no parties on this server yet.";
        return PartyLink.of(p).size() < 2 ? "You're not in a party." : null;
    }

    /** "You're in the English chat...", for the line on screen, in English. */
    @Nonnull
    static String where(@Nonnull PlayerRef p) {
        return switch (talks(p)) {
            case FR, EN -> ChatChannels.where(p);
            case ISLAND -> "You talk to this island.";
            case PARTY -> "You talk to your party.";
            case PSST -> {
                PlayerRef to = partner(p);
                yield to == null ? "PSST! Nobody to write to right now." : "PSST! You write to " + to.getUsername() + ".";
            }
            case WORLD -> "You talk to everybody, in WORLD.";
            case ADMIN -> "You talk to the staff.";
        };
    }

    // ------------------------------------------------------------------ sending

    /** Called by the chat filter, after its checks: true if one of the four new chats took the line. */
    public static boolean redirect(@Nonnull PlayerRef p, @Nonnull String text) {
        ChatTab t = PICKED.get(p.getUuid());
        if (t == null) return false;
        String no = send(p, t, text);
        if (no != null) p.sendMessage(Tone.NO.raw(p, no));
        return true;
    }

    /** Sends a line that went through the checks of the chat. Null when it went; else why not, in English. */
    @Nullable
    static String send(@Nonnull PlayerRef p, @Nonnull ChatTab tab, @Nonnull String text) {
        switch (tab) {
            case FR, EN -> ChatChannels.send(p, text, tab == ChatTab.FR ? Lang.FR : Lang.EN);
            case ISLAND -> {
                if (Chat.islandUnder(p) == null) return "You're not on an island.";
                Chat.sendIslandChat(p, text);
            }
            case PARTY -> {
                String no = noParty(p);
                if (no != null) return no;
                Set<UUID> party = PartyLink.of(p);
                toAll(p, tab, text, r -> party.contains(r.getUuid()));
            }
            case PSST -> {
                PlayerRef to = partner(p);
                if (to == null) return "They're not here anymore.";
                whisper(p, to, text);
            }
            case WORLD -> {
                if (!staff(p)) return "Everybody reads WORLD, only the staff writes there.";
                toAll(p, tab, text, r -> true);
            }
            case ADMIN -> {
                if (!staff(p)) return "This tab is for the staff.";
                toAll(p, tab, text, ChatTabs::staff);
            }
        }
        return null;
    }

    private static void toAll(PlayerRef p, ChatTab tab, String text, java.util.function.Predicate<PlayerRef> who) {
        String en = Chat.prefix(p, Lang.EN) + p.getUsername(), fr = Chat.prefix(p, Lang.FR) + p.getUsername();
        for (PlayerRef r : Universe.get().getPlayers()) {
            try {
                if (!r.getUuid().equals(p.getUuid()) && !who.test(r)) continue;
                String name = Lang.FR.equals(Lang.of(r)) ? fr : en;
                say(r, tab, name, text, Message.raw("[" + tab.word(Lang.FR.equals(Lang.of(r))) + "] " + name + ": " + text).color(tab.ink));
            } catch (RuntimeException e) {
                // left mid-send
            }
        }
        SocialStore.LOG.at(Level.INFO).log("[Chat] [" + tab.label + "] " + p.getUsername() + ": " + text);
    }

    // ------------------------------------------------------------------ private messages

    /** Who this player's private lines go to, or null when nobody or not here. */
    @Nullable
    static PlayerRef partner(@Nonnull PlayerRef p) {
        UUID id = PARTNER.get(p.getUuid());
        PlayerRef to = id == null ? null : Universe.get().getPlayer(id);
        return to != null && to.isValid() ? to : null;
    }

    /** The player with this name, or the only one whose name starts like that; null when there is none. A @ in front is fine. */
    @Nullable
    static PlayerRef byName(@Nonnull String typed) {
        java.util.List<PlayerRef> all = new java.util.ArrayList<>(Universe.get().getPlayers());
        int at = pickName(typed, all.stream().map(PlayerRef::getUsername).toList());
        return at < 0 ? null : all.get(at);
    }

    /** Which of these names is meant, or -1. */
    static int pickName(@Nonnull String typed, @Nonnull java.util.List<String> names) {
        String t = typed.strip().replaceFirst("^@", "").replaceFirst("[:,]$", "").toLowerCase(java.util.Locale.ROOT);
        if (t.isEmpty()) return -1;
        int start = -1, starts = 0;
        for (int i = 0; i < names.size(); i++) {
            String n = names.get(i).toLowerCase(java.util.Locale.ROOT);
            if (n.equals(t)) return i;
            if (n.startsWith(t)) {
                start = i;
                starts++;
            }
        }
        return starts == 1 ? start : -1;
    }

    /** /dm name message. The message goes to the PSST! tab of both; the chat you talk in doesn't change. */
    static void command(@Nonnull PlayerRef p, @Nonnull String name, @Nonnull String raw) {
        PlayerRef to = byName(name);
        String no = to == null ? "Nobody here is called " + name + "." : to.getUuid().equals(p.getUuid()) ? "That's you." : null;
        if (no != null) {
            p.sendMessage(Tone.NO.raw(p, no));
            return;
        }
        if (raw.isBlank()) {   // only a name: everything from now on goes to them
            PARTNER.put(p.getUuid(), to.getUuid());
            pick(p, ChatTab.PSST);
            p.sendMessage(Tone.HELP.raw(p, "You write to " + to.getUsername() + " from now on. Back to normal with /en or /fr."));
            return;
        }
        String text = ChatFilter.checkedLine(p, raw);
        if (text != null) whisper(p, to, text);
    }

    private static void whisper(PlayerRef from, PlayerRef to, String text) {
        PARTNER.put(from.getUuid(), to.getUuid());
        PARTNER.put(to.getUuid(), from.getUuid());
        String mine = Fr.text(from, "You to " + to.getUsername());
        say(from, ChatTab.PSST, mine, text, Message.raw("[" + ChatTab.PSST.word(Fr.isFrench(from)) + "] " + mine + ": " + text).color(ChatTab.PSST.ink));
        ChatLog.unread(to.getUuid());
        psst(to);
        say(to, ChatTab.PSST, from.getUsername(), text, Message.raw("[" + ChatTab.PSST.word(Fr.isFrench(to)) + "] " + from.getUsername() + ": " + text).color(ChatTab.PSST.ink));
        if (Afk.isAfk(to.getUuid())) from.sendMessage(Tone.HELP.raw(from, to.getUsername() + " is away right now."));
    }

    /** Pull #51: the small sound of a new private message. */
    private static void psst(PlayerRef to) {
        SocialConfig c = SocialConfig.get();
        if (c.psstSound.isBlank() || SocialStore.player(to.getUuid().toString()).psstQuiet) return;
        try {
            var map = SoundEvent.getAssetMap();
            int sound = map == null ? -1 : map.getIndexOrDefault(c.psstSound, -1);
            if (sound >= 0) SoundUtil.playSoundEvent2dToPlayer(to, sound, SoundCategory.UI, (float) Math.clamp(c.psstSoundVolume, 0.0, 2.0), 1.0f);
        } catch (RuntimeException | LinkageError e) {
            SocialStore.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] The sound of a private message failed");
        }
    }

    /** A line written in the chat window, from the tab that is open there. Null when it went (or they were told why not); else why not, in English. */
    @Nullable
    static String written(@Nonnull PlayerRef p, @Nonnull ChatTab tab, @Nonnull String raw) {
        String line = raw.strip();
        if (tab == ChatTab.PSST && (line.startsWith("@") || partner(p) == null)) {   // the name first
            String[] w = line.split("\\s+", 2);
            PlayerRef to = byName(w[0]);
            if (to == null || to.getUuid().equals(p.getUuid())) return "Nobody here is called " + w[0].replaceFirst("^@", "") + ".";
            PARTNER.put(p.getUuid(), to.getUuid());
            set(p.getUuid(), tab);
            if (w.length < 2) return null;
            line = w[1];
        }
        if (ChatChannels.enabled() && ChatChannels.answered(p, line)) return null;   // Pull #51: Y or N to "turn that chat on?"
        String text = ChatFilter.checkedLine(p, line);
        if (text == null) return "That line wasn't sent.";
        if ((tab == ChatTab.FR || tab == ChatTab.EN) && both(p)) {   // /all: one line in both
            ChatChannels.send(p, text);
            return null;
        }
        return send(p, tab, text);
    }
}
