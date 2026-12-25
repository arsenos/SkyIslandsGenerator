package com.skyislands.util;

import com.hypixel.hytale.protocol.Color;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;

import javax.annotation.Nonnull;

/** Pull #25: the colors of the names above heads and of the floating texts. Hytale draws them itself, so only the color can be ours. */
public final class Names {

    /** Titles and stall keepers, plain lines, what you can do here, the boss, a player who is away. */
    public static final int GOLD = 0xFFE39A, PLAIN = 0xFFF3D0, TEAL = 0x7DF0EE, RED = 0xFF9BA9, AWAY = 0x8F8BC0;

    private Names() {
    }

    @Nonnull
    public static Color color(int rgb) {
        return new Color((byte) (rgb >> 16), (byte) (rgb >> 8), (byte) rgb);
    }

    @Nonnull
    public static Nameplate plate(@Nonnull String text, int rgb) {
        Nameplate n = new Nameplate(text);
        n.setColor(color(rgb));
        return n;
    }

    /** One line of a floating text: titles are written "~ like this ~"; lines with a command or a click say what you can do. */
    @Nonnull
    public static Nameplate line(@Nonnull String text) {
        String t = text.strip();
        boolean act = t.contains("/") && t.matches(".*(^|[ (])/[a-z].*") || t.contains("click to") || t.contains("clique pour");
        return plate(text, t.startsWith("~") || t.startsWith("=") ? GOLD : act ? TEAL : PLAIN);
    }
}
