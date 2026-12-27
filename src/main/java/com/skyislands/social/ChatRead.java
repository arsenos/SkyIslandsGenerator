package com.skyislands.social;

import com.hypixel.hytale.server.core.universe.PlayerRef;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Pull #51 (Sam: "we should be able to enable them all"): which tabs a player reads, as many as they like. FR and EN are the two chats of {@link ChatChannels}, where
 * one of the two always stays on; World is always on (Pull #56); the others are kept with the player. Messages of the server itself always show.
 */
final class ChatRead {

    private ChatRead() {
    }

    static boolean reads(@Nonnull UUID id, @Nonnull ChatTab tab) {
        if (tab == ChatTab.WORLD) return true;   // Pull #56 (Sam): always on, for everybody
        if (tab == ChatTab.FR || tab == ChatTab.EN) return ChatChannels.hears(id, tab == ChatTab.FR ? Lang.FR : Lang.EN);
        SocialStore.PlayerData d = SocialStore.playerIfKnown(id.toString());
        return d == null || !d.chatsOff.contains(tab.name());
    }

    /** What this player sees of what they got, the oldest first. */
    @Nonnull
    static List<ChatLog.Line> of(@Nonnull UUID id) {
        boolean[] on = new boolean[ChatTab.values().length];
        for (ChatTab t : ChatTab.values()) on[t.ordinal()] = reads(id, t);
        List<ChatLog.Line> out = new ArrayList<>();
        for (ChatLog.Line l : ChatLog.all(id)) if (l.tab() == null || on[l.tab().ordinal()]) out.add(l);
        return out;
    }

    /** Turns a tab on or off. {@code on} is what the player wants, so a press that comes twice changes nothing. */
    static void turn(@Nonnull UUID id, @Nonnull ChatTab tab, boolean on) {
        SocialStore.PlayerData d = SocialStore.player(id.toString());
        if (on ? d.chatsOff.remove(tab.name()) : d.chatsOff.add(tab.name())) SocialStore.savePlayers();
    }

    /** A press on a tab: "on-PARTY", "off-FR"... Returns what they read about it, in English, or null when it isn't one of these. */
    @javax.annotation.Nullable
    static String press(@Nonnull PlayerRef p, @Nonnull String action) {
        boolean on = action.startsWith("on-");
        ChatTab t = on || action.startsWith("off-") ? ChatTab.named(action.substring(action.indexOf('-') + 1)) : null;
        if (t == null || t == ChatTab.ADMIN && !ChatTabs.staff(p)) return null;
        UUID id = p.getUuid();
        if (t == ChatTab.FR || t == ChatTab.EN) {
            if (!ChatChannels.enabled()) return "The English and French chats are off on this server.";
            String said = ChatChannels.press(id, "chat-" + (t == ChatTab.FR ? Lang.FR : Lang.EN) + (on ? "-on" : "-off"));
            return said == null ? "" : said;
        }
        if (t == ChatTab.WORLD) return "The World chat is always on.";
        turn(id, t, on);
        if (on || ChatTabs.talks(p) != t) return "";
        ChatChannels.home(id);   // nobody writes in a chat they don't see
        return "You talk in " + ChatTabs.talks(p).word(Fr.isFrench(p)) + " now.";
    }
}
