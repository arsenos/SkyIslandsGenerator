package com.skyislands.ui;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Pull #47: what a key that switches something asks for: "flag:PVP:on". It names what the player saw and wants, never "the other way": the game can
 * send one press twice, and the second must not undo the first.
 */
public record Wanted(@Nonnull String what, boolean on) {

    /** The action of a key. {@code now}: how it is, so the key asks for the other. */
    @Nonnull
    public static String key(@Nonnull String kind, @Nonnull String what, boolean now) {
        return kind + ":" + what + (now ? ":off" : ":on");
    }

    /** Null when the action isn't one of this kind. */
    @Nullable
    public static Wanted read(@Nonnull String kind, @Nonnull String action) {
        int end = action.lastIndexOf(':');
        if (!action.startsWith(kind + ":") || end <= kind.length()) return null;
        String word = action.substring(end + 1);
        if (!word.equals("on") && !word.equals("off")) return null;
        return new Wanted(action.substring(kind.length() + 1, end), word.equals("on"));
    }
}
