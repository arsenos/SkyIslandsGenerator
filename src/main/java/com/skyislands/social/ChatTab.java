package com.skyislands.social;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Pull #49: the seven tabs of the chat, in the order they stand on the screen. Each has its English and French name (Pull #51, Sam's drawing: GROUPE, ÎLE, MONDE). Plain Java. */
public enum ChatTab {
    FR("FR", "FR", "#8FC7FF"),
    EN("EN", "EN", "#FFD773"),
    PARTY("PARTY", "GROUPE", "#7DF0EE"),
    ISLAND("ISLAND", "ÎLE", "#B8F0C8"),
    PSST("PSST!", "PSST!", "#D3B4FF"),
    WORLD("WORLD", "MONDE", "#FFB98A"),
    ADMIN("ADMIN", "ADMIN", "#E9A27C");

    /** What stands on the tab, for English readers (and in the server's log). */
    public final String label;
    /** The same for French readers. */
    public final String french;
    /** The color of a line of this chat in Hytale's chat box. The colors of the tabs are in ChatHud.ui and ChatWindow.ui. */
    public final String ink;

    ChatTab(String label, String french, String ink) {
        this.label = label;
        this.french = french;
        this.ink = ink;
    }

/** What stands on the tab for this reader. */
@Nonnull
public String word(boolean inFrench) {
    return inFrench ? french : label;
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
