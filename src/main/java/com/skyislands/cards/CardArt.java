package com.skyislands.cards;

import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.skyislands.social.Fr;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.DoubleConsumer;

/**
 * Pull #29: draws a whole Island Card or Character Card, on the screen and in the card menus alike. {@code at} is what the
 * card stands in: "" on the screen, "#CardSpot " (with the space) in a menu.
 *
 * <p>Hytale's menus can't zoom, so a card opens by growing in a few quick steps from its top left corner: first only its
 * frame, bigger each time, then the text.
 */
final class CardArt {

    /** The sizes before the full one, and the time between two. Together about a quarter of a second. */
    static final double[] STEPS = {0.2, 0.45, 0.7, 0.9};
    static final long STEP_MS = 60;

    private CardArt() {
    }

    static String file(boolean island) {
        return island ? "Pages/SkyIslands/CardHud.ui" : "Pages/SkyIslands/CharacterHud.ui";
    }

    /** Puts the empty card in this group of a menu; {@code at} is then the group's name with a space. */
    static void place(@Nonnull UICommandBuilder cmd, @Nonnull String group, boolean island) {
        cmd.append(group, file(island));
        cmd.setObject(group + (island ? " #CardRoot" : " #CharRoot") + ".Anchor", island ? box(0, 8, 420, 220) : box(80, 8, 250, 276));
    }

    private static CardLook.Mood mood(CardStore.Card c) {
        return c.mood == null ? CardLook.Mood.NONE : c.mood;
    }

    private static CardLook.Frame frame(CardStore.Card c) {
        return c.frame == null ? CardLook.Frame.GOLDEN : c.frame;
    }

    private static String line(CardStore.Card c, int i) {
        return i < c.lines.length && c.lines[i] != null ? c.lines[i] : "";
    }

    private static String named(PlayerRef reader, String label, CardStore.Card c, int i) {
        return line(c, i).isEmpty() ? "" : Fr.text(reader, label) + ": " + line(c, i);
    }

    /** The frame, the title and the text, without a picture yet. The .ui file is already there. */
    static void draw(@Nonnull UICommandBuilder cmd, @Nonnull PlayerRef reader, @Nonnull String at, @Nonnull CardStore.Card card, boolean island) {
        if (island) {
            CardLook.Mood mood = mood(card);
            String color = String.format("#%06X", mood.color);
            cmd.set(at + "#Big.Visible", true);
            CardHuds.border(cmd, at + "#Big" + mood.name(), at + "#BigEdge", "CardBig_" + mood.name() + ".png", color);
            cmd.set(at + "#BigTitle.Text", line(card, 0));
            cmd.set(at + "#BigTitle.Style.TextColor", color);
            for (String label : new String[]{"#PlainMood", "#PicMood"}) {
                cmd.set(at + label + ".Text", mood == CardLook.Mood.NONE ? "" : Fr.text(reader, mood.label));
                cmd.set(at + label + ".Style.TextColor", color);
            }
        } else {
            CardLook.Frame frame = frame(card);
            String color = String.format("#%06X", frame.color);
            CardHuds.border(cmd, at + "#Frame" + frame.name(), at + "#CharEdge", "CharFrame_" + frame.name() + ".png", color);
            cmd.set(at + "#CharName.Text", line(card, 0));
            cmd.set(at + "#CharName.Style.TextColor", color);
        }
        fill(cmd, reader, at, card, island, null);
    }

    /** The text beside the picture of this name; null = without one (a character then has the plain figure). */
    static void fill(@Nonnull UICommandBuilder cmd, @Nonnull PlayerRef reader, @Nonnull String at, @Nonnull CardStore.Card card,
                     boolean island, @Nullable String picture) {
        if (island) {
            String roles = named(reader, "Roles wanted", card, 2);
            cmd.set(at + "#Plain.Visible", picture == null);
            cmd.set(at + "#Pictured.Visible", picture != null);
            if (picture == null) {
                CardHuds.text(cmd, at + "#PlainStory", line(card, 1), 12, 9, 376, 70);
                CardHuds.text(cmd, at + "#PlainRoles", roles, 12, 9, 376, 35);
            } else {
                cmd.set(at + "#CardPicture.Background", picture);
                CardHuds.text(cmd, at + "#PicStory", line(card, 1), 11, 9, 270, 92);
                CardHuds.text(cmd, at + "#PicRoles", roles, 11, 9, 270, 31);
            }
            return;
        }
        boolean plain = picture == null && !Cards.pictures();
        cmd.set(at + "#Plain.Visible", plain);
        cmd.set(at + "#Pictured.Visible", !plain);
        String box = at + (plain ? "#Plain" : "#Pic");
        cmd.set(box + "Role.Text", named(reader, "Role", card, 1));
        cmd.set(box + "Home.Text", named(reader, "From", card, 2));
        if (plain) {
            CardHuds.text(cmd, at + "#PlainStory", line(card, 3), 11, 8, 194, 118);
        } else {
            cmd.set(at + "#CharNobody.Visible", picture == null);
            if (picture != null) cmd.set(at + "#CharPicture.Background", picture);
            CardHuds.text(cmd, at + "#PicStory", line(card, 3), 10, 8, 194, 87);
        }
    }

    /** The card at this part of its size. Below 1 only its frame shows; at 1 its title too, and the caller fills the rest again. */
    static void size(@Nonnull UICommandBuilder cmd, @Nonnull String at, @Nonnull CardStore.Card card, boolean island, double part) {
        int w = island ? 420 : 250, h = island ? 220 : 276;
        cmd.setObject(at + (island ? "#Big" + mood(card).name() : "#Frame" + frame(card).name()) + ".Anchor",
                box(0, 0, (int) Math.round(w * part), (int) Math.round(h * part)));
        cmd.set(at + (island ? "#BigTitle" : "#CharName") + ".Visible", part >= 1);
        if (part < 1) {
            cmd.set(at + "#Plain.Visible", false);
            cmd.set(at + "#Pictured.Visible", false);
        }
    }

    static Anchor box(int left, int top, int width, int height) {
        Anchor a = new Anchor();
        a.setLeft(Value.of(left));
        a.setTop(Value.of(top));
        a.setWidth(Value.of(width));
        a.setHeight(Value.of(height));
        return a;
    }

    /** The steps after the first one, each from a background thread; the last is always 1. */
    static void grow(@Nonnull DoubleConsumer step) {
        for (int i = 1; i <= STEPS.length; i++) {
            double part = i == STEPS.length ? 1 : STEPS[i];
            CompletableFuture.delayedExecutor(i * STEP_MS, TimeUnit.MILLISECONDS).execute(() -> step.accept(part));
        }
    }
}
