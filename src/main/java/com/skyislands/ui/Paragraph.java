package com.skyislands.ui;

import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.skyislands.cards.TextFit;

import javax.annotation.Nonnull;

/** Pull #35: one paragraph with a gem in front (WelcomeRow.ui), as tall as its text needs. The Welcome page and the market guide use it. */
public final class Paragraph {

    static final int SIZE = 17;

    private Paragraph() {
    }

    /** Line {@code i} of {@code list}. {@code width}: the room for the text on that page. */
    public static void add(@Nonnull UICommandBuilder cmd, @Nonnull String list, int i, @Nonnull String text, int width) {
        cmd.append(list, "Pages/SkyIslands/WelcomeRow.ui");
        String row = list + "[" + i + "]";
        cmd.set(row + " #Text.Text", text);
        Anchor a = new Anchor();
        a.setHeight(Value.of(height(text, width)));
        cmd.setObject(row + ".Anchor", a);
    }

    static int height(@Nonnull String text, int width) {
        return 62 + Math.max(0, TextFit.lines(text, SIZE, width) - 2) * 24;
    }
}
