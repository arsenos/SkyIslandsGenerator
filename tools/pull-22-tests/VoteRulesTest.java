package com.skyislands.vote;

/** Draft 19: visit first, no vote for an island you own or build on, and 30 minutes of play. */
public class VoteRulesTest {
    static int failures;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        long m = 60_000;
        check("a visitor with half an hour: yes", VoteRules.no(false, false, true, 30 * m) == null);
        check("29 minutes: no, and it says one is left", VoteRules.no(false, false, true, 30 * m - 1).endsWith("Minutes left: 1"));
        check("never there: visit first", VoteRules.no(false, false, false, 900 * m).startsWith("Visit this island first"));
        check("the owner: never", VoteRules.no(true, true, true, 900 * m).contains("your own island"));
        check("a builder of the island: never", VoteRules.no(false, true, true, 900 * m).startsWith("You build on this island"));
        var votes = new java.util.HashMap<String, String>();
        var thanked = new java.util.HashSet<String>();
        check("no vote, no thanks", !VoteRules.thanks("a", votes, thanked));
        votes.put("a", "one");
        check("the first vote of the week: thanks", VoteRules.thanks("a", votes, thanked));
        votes.put("a", "two");
        check("moving the vote: no more thanks", !VoteRules.thanks("a", votes, thanked));
        votes.put("b", "one");
        check("somebody else: thanks", VoteRules.thanks("b", votes, thanked));
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
