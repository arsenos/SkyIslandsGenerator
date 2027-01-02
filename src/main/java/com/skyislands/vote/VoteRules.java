package com.skyislands.vote;

/**
 * Draft 19 (Sam, jobs 81, 85 and 87): who may vote for an island. Visit it first. Nobody votes for an island they own or build on. A new player plays half an
 * hour first. Plain Java. The answers are what the player reads.
 */
final class VoteRules {

    static final int MINUTES = 30;

    private VoteRules() {
    }

    /** Draft 21: true once a week, for somebody whose vote stands. It marks them, so the next call says no. */
    static boolean thanks(String voter, java.util.Map<String, String> votes, java.util.Set<String> thanked) {
        return votes.containsKey(voter) && thanked.add(voter);
    }

    /** Null when the vote counts. */
    static String no(boolean owner, boolean builder, boolean visited, long playedMillis) {
        if (owner) return "You cannot vote for your own island.";
        if (builder) return "You build on this island, so you cannot vote for it.";
        if (!visited) return "Visit this island first, then you can vote for it.";
        long left = MINUTES - playedMillis / 60_000;
        return left > 0 ? "You can vote after " + MINUTES + " minutes of play. Minutes left: " + left : null;
    }
}
