package com.skyislands.social;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Locale;

/**
 * Pull #51: whose chat box is on the screen, for the whole server ({@code chatMode} in social.json, switched in the game with /iadmin chat).
 *
 * <p>OURS: Hytale's chat box is hidden and T opens ours. HYTALE: people write in Hytale's box, which holds no messages; ours shows them, and another key frees
 * the mouse for its tabs. NORMAL: Hytale's chat as it always was, ours only with that key or /chatbox.
 */
public enum ChatMode {
    OURS, HYTALE, NORMAL;

    @Nonnull
    public static ChatMode now() {
        SocialConfig c = SocialConfig.get();
        ChatMode m = c.chatLineOnScreen ? named(c.chatMode) : NORMAL;
        return m == null ? OURS : m;
    }

    @Nullable
    static ChatMode named(@Nullable String typed) {
        if (typed == null) return null;
        return switch (typed.strip().toLowerCase(Locale.ROOT)) {
            case "ours", "nôtre", "notre" -> OURS;
            case "hytale" -> HYTALE;
            case "normal" -> NORMAL;
            default -> null;
        };
    }

    /** Ours stands on the screen. */
    boolean shows() {
        return this != NORMAL;
    }
}
