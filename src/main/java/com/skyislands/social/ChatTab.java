package com.skyislands.social;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Pull #49: the seven tabs of the chat, in the order they stand on the screen. Their names are the same in both languages. Plain Java. */
public enum ChatTab {
    FR("FR", "#8FC7FF"),
    EN("EN", "#FFD773"),
    PARTY("PARTY", "#7DF0EE"),
    ISLAND("ISLAND", "#B8F0C8"),
    PSST("PSST!", "#D3B4FF"),
    WORLD("WORLD", "#FFB98A"),
    ADMIN("ADMIN", "#E9A27C");

    /** What stands on the tab. */
    public final String label;
    /** The color of a line of this chat in Hytale's chat box. The colors of the tabs are in ChatLineHud.ui and ChatWindow.ui. */
    public final String ink;

    ChatTab(String label, String ink) {
        this.label = label;
        this.ink = ink;
    }

    /** The end of this tab's names in the .ui files: Fr, En, Party... */
    @Nonnull
    public String id() {
        return name().charAt(0) + name().substring(1).toLowerCase(java.util.Locale.ROOT);
    }

    /** "psst", "PSST!", "private", "monde"... or null. */
    @Nullable
    public static ChatTab named(@Nullable String typed) {
        if (typed == null) return null;
        return switch (typed.strip().toLowerCase(java.util.Locale.ROOT)) {
            case "fr", "french", "français", "francais" -> FR;
            case "en", "english", "anglais" -> EN;
            case "party", "groupe" -> PARTY;
            case "island", "île", "ile" -> ISLAND;
            case "psst", "psst!", "private", "privé", "prive", "dm" -> PSST;
            case "world", "monde" -> WORLD;
            case "admin", "staff" -> ADMIN;
            default -> null;
        };
    }
}
