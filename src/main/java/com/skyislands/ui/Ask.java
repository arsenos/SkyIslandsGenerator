package com.skyislands.ui;

import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.skyislands.social.Fr;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Pull #33: a question in a window over a page. The page's file ends with {@code Group #AskHolder { Anchor: (Full: 0); Visible: false; }};
 * the answers come back as the page's own action: {@link #YES}, {@link #MORE} or {@link #NO}. While it's up the page has to ignore
 * every other click but X (the keys under it can still send theirs).
 */
public final class Ask {

    static final String UI = "Pages/SkyIslands/AskWindow.ui";
    public static final String YES = "ask-yes", MORE = "ask-more", NO = "ask-no";

    private Ask() {
    }

    /**
     * @param alarm the big red warning
     * @param yes   the red key, or null
     * @param more  the teal key beside it, or null
     * @param no    the key that only shuts the window
     */
    public static void show(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull PlayerRef player, boolean alarm,
                            @Nonnull String title, @Nonnull String text, @Nullable String yes, @Nullable String more, @Nonnull String no) {
        cmd.clear("#AskHolder");
        cmd.append("#AskHolder", UI);
        cmd.set("#Band.Visible", alarm);
        cmd.set("#AskTitle.Text", Fr.text(player, title));
        cmd.set("#AskText.Text", Fr.text(player, text));
        key(cmd, events, player, "#AskYes", yes, YES);
        key(cmd, events, player, "#AskMore", more, MORE);
        key(cmd, events, player, "#AskNo", no, NO);
        cmd.set("#AskHolder.Visible", true);
    }

    /** Another text, already in the reader's language (with a name in it that must stay as it is). */
    public static void text(@Nonnull UICommandBuilder cmd, @Nonnull String ready) {
        cmd.set("#AskText.Text", ready);
    }

    private static void key(UICommandBuilder cmd, UIEventBuilder events, PlayerRef player, String id, @Nullable String label, String action) {
        cmd.set(id + ".Visible", label != null);
        if (label == null) return;
        cmd.set(id + ".Text", Fr.text(player, label));
        events.addEventBinding(CustomUIEventBindingType.Activating, id, new EventData().append("Action", action), false);
    }

    public static void hide(@Nonnull UICommandBuilder cmd) {
        cmd.set("#AskHolder.Visible", false);
        cmd.clear("#AskHolder");
    }
}
