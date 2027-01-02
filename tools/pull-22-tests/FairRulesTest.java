package com.skyislands.progress;

import java.util.List;
import java.util.Set;

public class FairRulesTest {
    static int ok, bad;
    static void is(String what, Object got, Object want) { if (java.util.Objects.equals(got, want)) ok++; else { bad++; System.out.println("FAIL " + what + ": got " + got + ", want " + want); } }
    static RankRules.Player p(int h, int isl, int ren, int t, boolean s) { return new RankRules.Player(h * 3_600_000L, isl, ren, t, s); }
    public static void main(String[] a) {
        is("new", RankRules.rank(p(0, 0, 0, 0, false), 0), 0);
        is("hours alone do nothing", RankRules.rank(p(500, 50, 5000, 9, false), 0), 0);
        is("steps", RankRules.rank(p(0, 0, 0, 0, true), 0), 1);
        is("4 hours", RankRules.rank(p(4, 3, 0, 0, true), 0), 1);
        is("gear hand", RankRules.rank(p(5, 3, 0, 0, true), 0), 2);
        is("2 islands", RankRules.rank(p(5, 2, 0, 0, true), 0), 1);
        is("skyfarer", RankRules.rank(p(12, 4, 0, 0, true), 0), 3);
        is("storm rider", RankRules.rank(p(25, 7, 0, 0, true), 0), 4);
        is("bellringer", RankRules.rank(p(40, 9, 0, 0, true), 0), 5);
        is("clockmaker", RankRules.rank(p(60, 10, 10, 2, true), 0), 6);
        is("hours alone are not enough at the top", RankRules.rank(p(900, 10, 10, 9, true), 0), 6);
        is("legend", RankRules.rank(p(85, 10, 20, 3, true), 0), 7);
        is("84 hours", RankRules.rank(p(84, 10, 20, 3, true), 0), 6);
        is("clockmaster", RankRules.rank(p(120, 12, 30, 4, true), 0), 8);
        is("3 titles are not enough for clockmaster", RankRules.rank(p(120, 12, 30, 3, true), 0), 7);
        is("29 fame", RankRules.rank(p(120, 12, 29, 5, true), 0), 7);
        is("chronarch", RankRules.rank(p(175, 15, 45, 5, true), 0), 9);
        is("titles 2, 3, 4, 5 at the top", RankRules.ALL.subList(6, 10).stream().map(RankRules.Rank::titles).toList().equals(java.util.List.of(2, 3, 4, 5)), true);
        is("fame: 12 islands and 18 votes", RankRules.fame(12, 18), 30);
        is("fame: no votes", RankRules.fame(10, 0), 10);
        is("ten ranks, hours never go down", RankRules.ALL.size() == 10 && java.util.stream.IntStream.range(1, 10).allMatch(i -> RankRules.ALL.get(i).hours() >= RankRules.ALL.get(i - 1).hours() && RankRules.ALL.get(i).fame() >= RankRules.ALL.get(i - 1).fame()), true);
        is("no skipping", RankRules.rank(p(175, 6, 45, 7, true), 0), 3);
        is("never down", RankRules.rank(p(0, 0, 0, 0, true), 3), 3);
        is("bad saved number", RankRules.rank(p(0, 0, 0, 0, false), 99), 9);
        List<String> o = List.of("starter", "tier2", "tier3", "tier4");
        is("earned", RankRules.tier(2, "starter", o), "tier2");
        is("admin higher", RankRules.tier(2, "tier4", o), "tier4");
        is("admin lower", RankRules.tier(7, "tier2", o), "tier4");
        is("unknown level", RankRules.tier(0, "gone", o), "starter");
        for (RankRules.Rank r : RankRules.ALL) is(r.id() + " level exists", o.contains(r.tier()), true);
        FairRules.Run r = new FairRules.Run(3, -999);
        is("same day", FairRules.login(r, 10, 10), r);
        is("next day", FairRules.login(r, 10, 11).days(), 4);
        FairRules.Run f = FairRules.login(r, 10, 12);
        is("forgiven", f, new FairRules.Run(4, 12));
        is("second within 7", FairRules.login(f, 12, 14).days(), 1);
        is("again after 7", FairRules.login(new FairRules.Run(9, 12), 17, 19).days(), 10);
        is("two days missed", FairRules.login(r, 10, 13).days(), 1);
        is("first ever", FairRules.login(new FairRules.Run(0, -999), -1, 500).days(), 1);
        is("clock went back", FairRules.login(r, 10, 9).days(), 1);
        is("vote 0", FairRules.minutesToVote(0), 30);
        is("vote 12", FairRules.minutesToVote(12 * 60_000), 18);
        is("vote 30", FairRules.minutesToVote(30 * 60_000), 0);
        var e = List.of(new FairRules.Entry("a", 9, 1), new FairRules.Entry("b", 4, 5), new FairRules.Entry("c", 4, 3), new FairRules.Entry("d", 0, 0));
        is("entered only", FairRules.winner(e, Set.of("b")), "b");
        is("tie", FairRules.winner(e, Set.of("b", "c")), "c");
        is("none entered", FairRules.winner(e, Set.of()), null);
        is("no votes", FairRules.winner(e, Set.of("d")), null);
        System.out.println(ok + " checks pass, " + bad + " fail");
        if (bad > 0) System.exit(1);
    }
}
