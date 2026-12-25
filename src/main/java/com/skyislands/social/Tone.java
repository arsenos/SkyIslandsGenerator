package com.skyislands.social;

import com.hypixel.hytale.server.core.Message;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Pull #25: the colors of the mod's own chat messages, one per meaning (the Clockwork style in CLAUDE.md). What players
 * write keeps its own colors: white and light blue for the English and French chats, green for the island chat.
 */
public enum Tone {
    /** News and headings. */
    NEWS("#FFE39A"),
    /** It worked, or something nice. */
    GOOD("#7DF0EE"),
    /** Refused, or a warning. */
    NO("#FF9BA9"),
    /** Tips and what to type next. */
    HELP("#B9B2E8"),
    /** Plain lines under a heading. */
    TEXT("#FFF3D0");

    public final String hex;

    Tone(String hex) {
        this.hex = hex;
    }

    /** The text in the reader's language and in this color. */
    @Nonnull
    public Message raw(@Nullable Object reader, @Nonnull String english) {
        return Fr.raw(reader, english).color(hex);
    }
}
