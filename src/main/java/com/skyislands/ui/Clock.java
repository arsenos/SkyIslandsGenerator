package com.skyislands.ui;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.modules.item.ItemModule;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.Universe;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.UUID;

/**
 * Pull #24: small helpers for the Clockwork menus. A key can't change its color from Java, so where the color says something
 * the .ui file has the same key twice in one place, and these show the right one.
 */
public final class Clock {

    private Clock() {
    }

    /** A tab: {@code #Id} is the purple key, {@code #IdOn} the gold one of the picked tab. */
    public static void tab(@Nonnull UICommandBuilder cmd, @Nonnull String id, @Nonnull String text, boolean picked) {
        cmd.set(id + ".Text", text);
        cmd.set(id + "On.Text", text);
        cmd.set(id + ".Visible", !picked);
        cmd.set(id + "On.Visible", picked);
    }

    /** A key in a row that is there in teal ({@code #A}) and in red ({@code #ARed}). Returns the selector of the one shown. */
    @Nonnull
    public static String key(@Nonnull UICommandBuilder cmd, @Nonnull String row, @Nonnull String id, @Nonnull String text, boolean red) {
        String on = row + " " + id + (red ? "Red" : "");
        cmd.set(on + ".Text", text);
        cmd.set(on + ".Visible", true);
        return on;
    }

    /** The gear at the start of a row: green ({@code #Online}) or dark ({@code #Away}). */
    public static void gear(@Nonnull UICommandBuilder cmd, @Nonnull String row, boolean green) {
        cmd.set(row + " #Online.Visible", green);
        cmd.set(row + " #Away.Visible", !green);
    }

    /** The item to show in an ItemIcon: Hytale's own barter shop also shows "Unknown" for an item that doesn't exist. */
    @Nonnull
    public static String item(@Nullable String id) {
        return id != null && ItemModule.exists(id) ? id : "Unknown";
    }

    /**
     * The item's own name, in the language of each player's game: the game looks it up itself. An item without a name in the
     * language files (some of the furniture packs) shows {@code otherwise} instead of a bare key.
     */
    @Nonnull
    public static Message name(@Nonnull String id, @Nonnull String otherwise) {
        try {
            Item item = Item.getAssetMap().getAsset(id);
            String key = item == null ? null : item.getTranslationKey();
            if (key != null && I18nModule.get().getMessage(I18nModule.DEFAULT_LANGUAGE, key) != null) return Message.translation(key);
        } catch (RuntimeException ignored) {
            // the plain name below
        }
        return Message.raw(otherwise);
    }

    /** True while that player is on the server. */
    public static boolean online(@Nullable String uuid) {
        if (uuid == null) return false;
        try {
            return Universe.get().getPlayer(UUID.fromString(uuid)) != null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
