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

    /** Pull #31: the heights a card can have (Pull #36: a fifth, for a card with every line filled in). Pull #32: one frame per look, whose plain middle stretches to them. */
    static final int[] HEIGHTS = {300, 370, 450, 540, 600};
    static final int ISLAND_WIDTH = 520, CHARACTER_WIDTH = 440, PLATE_WIDTH = 420;

    /** How a card is laid out: its height, the story's place, and whether the story is in small letters. */
    record Plan(int step, int storyLeft, int storyWidth, int storyHeight, int rolesTop, int rolesHeight, boolean tiny) {
        int height() {
            return HEIGHTS[step];
        }
    }

    static boolean pictured(@Nonnull CardStore.Card c, boolean island) {
        return !island || Cards.pictures() && c.picture != null;
    }

    /** The first height everything fits in. Only when even the tallest is too small, the story gets small letters. */
    static Plan plan(@Nonnull PlayerRef reader, @Nonnull CardStore.Card c, boolean island) {
        return island ? plan(line(c, 1), four(reader, c), plate(reader, c).isEmpty() ? 0 : 1, true, pictured(c, true))
                : plan(line(c, 3), "", (line(c, 1).isEmpty() ? 0 : 1) + (line(c, 2).isEmpty() ? 0 : 1), false, true);
    }

    /** {@code low}: how many badges or lines stand at the bottom. */
    static Plan plan(@Nonnull String story, @Nonnull String roles, int low, boolean island, boolean pictured) {
        int left = island ? pictured ? 230 : 24 : 160, width = island ? pictured ? 266 : 472 : 252;
        int top = island ? 86 : 80, picture = pictured ? island ? 146 : 120 : 0;
        int rolesHeight = roles.isEmpty() ? 0 : TextFit.height(roles, 13, width) + 4;
        int below = 8 + (island ? low * 38 : low * 34) + 22;
        Plan last = null;
        for (int size : new int[]{14, 11}) {
            int storyHeight = TextFit.height(story, size, width) + 4;
            for (int i = 0; i < HEIGHTS.length; i++) {
                last = new Plan(i, left, width, storyHeight, top + storyHeight + (story.isEmpty() ? 0 : 8), rolesHeight, size == 11);
                if (top + Math.max(picture, storyHeight + (rolesHeight == 0 ? 0 : rolesHeight + 8)) + below <= HEIGHTS[i]) return last;
            }
        }
        return last;
    }

    /** Pull #36: the four lines an owner may fill in, the empty ones left out. */
    static final String[] FOUR = {"Things to do", "Rumor", "House rules", "Who lives here"};

    static String four(PlayerRef reader, CardStore.Card c) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < FOUR.length; i++) {
            String l = named(reader, FOUR[i], c, CardStore.FOUR + i);
            if (!l.isEmpty()) out.append(out.isEmpty() ? "" : "\n").append(l);
        }
        return out.toString();
    }

    /** Pull #36: the words on the plate at the bottom of an Island Card: the motto between quotes, the mood's word on an old card, or "". */
    @Nonnull
    static String plate(@Nullable PlayerRef reader, @Nonnull CardStore.Card c) {
        String motto = c.motto();
        if (motto == null) return mood(c) == CardLook.Mood.NONE ? "" : Fr.text(reader, mood(c).label);
        return motto.isEmpty() ? "" : quoted(motto, Fr.isFrench(reader));
    }

    static String quoted(String words, boolean french) {
        return french ? "\u00ab\u00a0" + words + "\u00a0\u00bb" : '"' + words + '"';
    }

    /**
     * The plate in the color of this look. Pull #44: the 13 plates stand in the .ui file and only one shows. Never send a {@code PatchStyle} with
     * {@code setHorizontalBorder}: Hytale's server writes that name wrong ("HorizonzalBorder"), and the player's game disconnects.
     */
    public static void plateLook(@Nonnull UICommandBuilder cmd, @Nonnull String at, @Nonnull CardLook.Mood look) {
        for (CardLook.Mood m : CardLook.Mood.values()) cmd.set(at + "#Plate" + m.name() + ".Visible", m == look);
    }

    /** Puts the empty card in this group of a menu; {@code at} is then the group's name with a space. */
    static void place(@Nonnull UICommandBuilder cmd, @Nonnull String group, boolean island) {
        cmd.append(group, file(island));
        cmd.setObject(group + (island ? " #CardRoot" : " #CharRoot") + ".Anchor",
                island ? box(0, 8, ISLAND_WIDTH, HEIGHTS[HEIGHTS.length - 1]) : box(40, 8, CHARACTER_WIDTH, HEIGHTS[3]));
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
        Plan plan = plan(reader, card, island);
        int low = plan.height() - 22;
        String look = island ? mood(card).name() : frame(card).name();
        String color = String.format("#%06X", island ? mood(card).color : frame(card).color);
        cmd.setObject(at + (island ? "#CardRoot" : "#CharRoot") + ".Anchor", root(at, island, plan.height()));
        if (island) {
            cmd.set(at + "#Big.Visible", true);
            cmd.setObject(at + "#Big.Anchor", box(0, 0, ISLAND_WIDTH, plan.height()));
        }
        String file = (island ? "CardBig_" : "CharFrame_") + look + ".png";
        if (CardHuds.has(file)) {
            cmd.set(at + (island ? "#BigFrame" : "#CharFrame") + ".Background", "Pages/SkyIslands/" + file);
            cmd.set(at + "#Full" + look + ".Visible", true);
        }
        else CardHuds.edge(cmd, at + (island ? "#BigEdge" : "#CharEdge"), color);
        cmd.set(at + (island ? "#BigTitle" : "#CharName") + ".Text", line(card, 0));
        cmd.set(at + (island ? "#BigTitle" : "#CharName") + ".Style.TextColor", color);
        String story = at + (plan.tiny() ? "#StoryTiny" : "#Story");
        cmd.set(story + ".Text", line(card, island ? 1 : 3));
        cmd.set(story + ".Visible", true);
        cmd.setObject(story + ".Anchor", box(plan.storyLeft(), island ? 86 : 80, plan.storyWidth(), plan.storyHeight()));
        if (island) {
            cmd.set(at + "#Roles.Text", four(reader, card));
            cmd.setObject(at + "#Roles.Anchor", box(plan.storyLeft(), plan.rolesTop(), plan.storyWidth(), Math.max(1, plan.rolesHeight())));
            String plate = plate(reader, card);
            if (!plate.isEmpty()) {
                cmd.set(at + "#BadgeText.Text", plate);
                plateLook(cmd, at, mood(card));
                cmd.setObject(at + "#Badge.Anchor", box((ISLAND_WIDTH - PLATE_WIDTH) / 2, low - 34, PLATE_WIDTH, 34));
            }
        } else {
            String[] labels = {"From", "Role"};
            for (int k = 0; k < 2; k++) {   // the homeland at the very bottom, the role above it
                String text = named(reader, labels[k], card, 2 - k), row = at + (k == 0 ? "#Home" : "#Role");
                if (text.isEmpty()) continue;
                low -= 34;
                cmd.set(row + "Text.Text", text);
                cmd.set(row + ".Visible", true);
                cmd.setObject(row + ".Anchor", box(26, low, 388, 30));
            }
        }
    }

    /** On the screen the island's card stands left and a character's right; in a menu both have their own spot. */
    private static Anchor root(String at, boolean island, int height) {
        if (!at.isEmpty()) return island ? box(0, 8, ISLAND_WIDTH, height) : box(40, 8, CHARACTER_WIDTH, height);
        if (island) return box(16, 16, ISLAND_WIDTH, height);
        Anchor a = new Anchor();
        a.setRight(Value.of(16));
        a.setTop(Value.of(16));
        a.setWidth(Value.of(CHARACTER_WIDTH));
        a.setHeight(Value.of(height));
        return a;
    }

    /** Everything on the full-size card. The picture of this name; null = it isn't there yet (the plain figure, or the house). */
    static void fill(@Nonnull UICommandBuilder cmd, @Nonnull PlayerRef reader, @Nonnull String at, @Nonnull CardStore.Card card,
                     boolean island, @Nullable String picture) {
        cmd.set(at + "#Words.Visible", true);
        cmd.set(at + "#Pictured.Visible", pictured(card, island));
        if (island) cmd.set(at + "#Badge.Visible", !plate(reader, card).isEmpty());
        else cmd.set(at + "#CharNobody.Visible", picture == null);
        if (picture != null) cmd.set(at + (island ? "#CardPicture" : "#CharPicture") + ".Background", picture);
    }

    /** The card at this part of its size: below 1 only its frame shows, at 1 the caller fills the rest. */
    static void size(@Nonnull UICommandBuilder cmd, @Nonnull PlayerRef reader, @Nonnull String at, @Nonnull CardStore.Card card, boolean island, double part) {
        int w = island ? ISLAND_WIDTH : CHARACTER_WIDTH, h = plan(reader, card, island).height();
        cmd.setObject(at + (island ? "#BigFrame" : "#CharFrame") + ".Anchor", box(0, 0, (int) Math.round(w * part), (int) Math.round(h * part)));
        // a frame smaller than its own borders can't be drawn by them, so while it grows the plain picture shows
        cmd.set(at + (island ? "#BigFrame" : "#CharFrame") + ".Visible", part < 1);
        cmd.set(at + (island ? "#BigFull" : "#CharFull") + ".Visible", part >= 1);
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
