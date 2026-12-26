package com.skyislands.vote;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Pull #38: which island a surprise visit goes to. Plain Java. */
public final class SurprisePick {

    private SurprisePick() {
    }

    /**
     * One of the islands that are open to the player. First choice: one they never visited. Never the island they stand on, and
     * not the last surprise again while there is another one. Null when nothing is left.
     */
    @Nullable
    public static String pick(@Nonnull List<String> open, @Nonnull Set<String> visited, @Nullable String last, @Nullable String here, @Nonnull Random by) {
        List<String> all = open.stream().filter(id -> !id.equals(here)).toList();
        List<String> other = all.stream().filter(id -> !id.equals(last)).toList();
        List<String> unseen = other.stream().filter(id -> !visited.contains(id)).toList();
        List<String> from = !unseen.isEmpty() ? unseen : !other.isEmpty() ? other : all;
        return from.isEmpty() ? null : from.get(by.nextInt(from.size()));
    }
}
