package com.skyislands.prompts;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;

/** Pull #45: which key hints a player sees, from what they are doing. Plain Java ({@code PromptsTest}). */
public final class PromptPlan {

    /** From the top of the column to the bottom, as in ActionPromptsHud.ui: {@code #Row} + the name there. */
    public enum Hint {
        GLIDER("Glider", "Open the glider"), STEP_OFF("Off", "Step off"), CARD("Card", "See their card"), SWIM("Swim", "Swim up"),
        TESTS("Tests", "Testing Checklist"), MAKE("Make", "Make your island"), MENU("Menu", "Menu"), INVENTORY("Bag", "Inventory"), MAP("Map", "Map"), CHAT("Chat", "Chat");

        final String row, english;

        Hint(String row, String english) {
            this.row = row;
            this.english = english;
        }
    }

    /**
     * What a player is doing.
     *
     * @param glider   falling, with a glider in the hand
     * @param riding   seated on one of our balloons or whales
     * @param person   looking at a player who has a Character Card
     * @param water    swimming
     * @param gameList the game's own list has more to say now (turning a block, diving with the glider, getting off a horse): it stays, with
     *                 its own Inventory and Map, and ours goes above it
     * @param weapon   something with abilities in the hand: the game draws them in the same corner
     */
    public record Doing(boolean glider, boolean riding, boolean person, boolean water, boolean gameList, boolean weapon, boolean admin, boolean hasIsland) {
    }

    /** From the bottom of the screen: alone, above the game's list, above the game's abilities. */
    static final int LOW = 44, ABOVE_LIST = 236, ABOVE_WEAPON = 190;

    private PromptPlan() {
    }

    @Nonnull
    public static List<Hint> of(@Nonnull Doing d) {
        if (d.glider) return List.of(Hint.GLIDER);   // no time to read more
        List<Hint> l = new ArrayList<>();
        if (d.riding) l.add(Hint.STEP_OFF);
        else if (d.person) l.add(Hint.CARD);
        else if (d.water) l.add(Hint.SWIM);
        else if (d.admin) l.add(Hint.TESTS);
        boolean busy = d.riding || !d.person && d.water;
        l.add(d.hasIsland ? Hint.MENU : Hint.MAKE);
        if (!busy && !d.gameList) l.add(Hint.INVENTORY);
        if (!d.gameList && (busy || !d.person)) l.add(Hint.MAP);
        if (!busy) l.add(Hint.CHAT);
        return List.copyOf(l);
    }

    static int bottom(@Nonnull Doing d) {
        return d.gameList ? ABOVE_LIST : d.weapon ? ABOVE_WEAPON : LOW;
    }

    /** A change shows once it was seen twice in a row: a jump or a glance does not make the column blink. */
    public static final class Steady<T> {
        private T shown, next;

        public T see(@Nonnull T now) {
            if (shown == null || now.equals(next)) shown = now;
            next = now;
            return shown;
        }
    }
}
