package com.skyislands.progress;

import java.util.List;
import java.util.Set;

/** Two small rules, plain Java: a login run that forgives a missed day, and a contest only entered islands can win. */
public final class FairRules {

    /** {@code forgivenOn}: the day number a missed day was last forgiven on, or a very small number. */
    public record Run(int days, long forgivenOn) {
    }

    public static final int FORGIVE_EVERY = 7, VOTE_AFTER_MINUTES = 30;

    public record Entry(String island, int votes, long madeAt) {
    }

    private FairRules() {
    }

    public static Run login(Run run, long lastDay, long today) {
        long gap = today - lastDay;
        if (lastDay < 0 || gap < 0) return new Run(1, run.forgivenOn);
        if (gap == 0) return run;
        if (gap == 1) return new Run(run.days + 1, run.forgivenOn);
        if (gap == 2 && today - run.forgivenOn >= FORGIVE_EVERY) return new Run(run.days + 1, today);
        return new Run(1, run.forgivenOn);
    }

    /** Minutes of play a player still needs before the vote counts; 0 = may vote. */
    public static int minutesToVote(long playedMillis) {
        return (int) Math.max(0, VOTE_AFTER_MINUTES - playedMillis / 60_000);
    }

    /** The winner: entered, most votes, at least one; the older island on a tie. Null when there is none. */
    public static String winner(List<Entry> all, Set<String> entered) {
        Entry best = null;
        for (Entry e : all) {
            if (e.votes < 1 || !entered.contains(e.island)) continue;
            if (best == null || e.votes > best.votes || e.votes == best.votes && e.madeAt < best.madeAt) best = e;
        }
        return best == null ? null : best.island;
    }
}
