package com.skyislands.social;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import com.hypixel.hytale.protocol.packets.interface_.NotificationStyle;

import javax.annotation.Nonnull;
import java.util.logging.Level;

/**
 * Pull #25: a small message in the corner of the screen, with one of our pictures, for things that got lost between the
 * chat lines (Hytale's own notifications). {@code cornerMessages: false} in social.json puts them back in the chat.
 */
public enum Notice {
    VOTE, TROPHY, GIFT, COIN, VISITOR, BOUNTY, CHECK;

    /** The pictures: Common/NotificationIcons/SkyIslands/Vote@2x.png and so on (drawn by tools/clockwork). */
    @Nonnull
    String icon() {
        return "NotificationIcons/SkyIslands/" + name().charAt(0) + name().substring(1).toLowerCase(java.util.Locale.ROOT) + ".png";
    }

    /** {@code text} is in English or already in the player's language, without the "[Sky Islands]" in front. */
    public void show(@Nonnull PlayerRef player, @Nonnull String text) {
        show(player, text, "");
    }

    public void show(@Nonnull PlayerRef player, @Nonnull String text, @Nonnull String second) {
        if (SocialConfig.get().cornerMessages) {
            try {
                Message first = Fr.raw(player, text).color(Tone.NEWS.hex);
                if (second.isEmpty()) {
                    NotificationUtil.sendNotification(player.getPacketHandler(), first, icon(), NotificationStyle.Default);
                } else {
                    NotificationUtil.sendNotification(player.getPacketHandler(), first, Fr.raw(player, second).color(Tone.HELP.hex), icon(),
                            NotificationStyle.Default);
                }
                return;
            } catch (RuntimeException | LinkageError e) {
                SocialStore.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Corner message failed; it goes in the chat");
            }
        }
        player.sendMessage(Tone.GOOD.raw(player, SocialStore.PREFIX + text));
        if (!second.isEmpty()) player.sendMessage(Tone.HELP.raw(player, "  " + second));
    }
}
