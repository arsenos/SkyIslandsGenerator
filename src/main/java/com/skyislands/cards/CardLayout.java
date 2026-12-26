package com.skyislands.cards;

import javax.annotation.Nonnull;

/** Pull #31: the numbers of a card for tools/clockwork/PagePreviews: height, step, story left, width and height, roles top and height. */
public final class CardLayout {
    private CardLayout() {
    }

    @Nonnull
    public static int[] of(@Nonnull String story, @Nonnull String roles, int low, boolean island, boolean pictured) {
        CardArt.Plan p = CardArt.plan(story, roles, low, island, pictured);
        return new int[]{p.height(), p.step(), p.storyLeft(), p.storyWidth(), p.storyHeight(), p.rolesTop(), p.rolesHeight()};
    }
}
