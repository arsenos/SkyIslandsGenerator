package com.skyislands.progress;

import java.util.List;

/**
 * Ranks that are earned by playing, never bought. Plain Java. Draft 20: the ten ranks Samuel locked on January 1, 2027. Hours decide; the last three also ask for
 * fame, so hours alone are not enough. {@code tier} is the name of the level in config.json that the rank opens.
 */
public final class RankRules {

    public record Rank(String id, String en, String fr, int hours, int islands, int fame, int titles, String tier) {
    }

    /** What the server already counts for a player. Nothing about money or donations is in here, on purpose. */
    public record Player(long playedMillis, int islandsVisited, int fame, int titles, boolean firstSteps) {
    }

    /** The fame numbers are a proposal: nobody approved them yet. */
    public static final List<Rank> ALL = List.of(
            new Rank("windborn", "Windborn", "Né du vent", 0, 0, 0, 0, "starter"),
            new Rank("lantern_lighter", "Lantern Lighter", "Allumeur de lanternes", 0, 0, 0, 0, "starter"),
            new Rank("gear_hand", "Gear Hand", "Mécano", 5, 3, 0, 0, "tier2"),
            new Rank("skyfarer", "Skyfarer", "Voyageur du ciel", 12, 4, 0, 0, "tier2"),
            new Rank("storm_rider", "Storm Rider", "Cavalier des tempêtes", 25, 7, 0, 0, "tier3"),
            new Rank("bellringer", "Bellringer", "Sonneur de cloches", 40, 9, 0, 0, "tier3"),
            new Rank("clockmaker", "Clockmaker", "Horloger", 60, 10, 0, 2, "tier3"),
            new Rank("sky_legend", "Sky Legend", "Légende du ciel", 85, 10, 20, 3, "tier4"),
            new Rank("clockmaster", "Clockmaster", "Maître horloger", 120, 10, 30, 4, "tier4"),
            new Rank("chronarch", "Chronarch", "Chronarque", 175, 10, 45, 5, "tier4"));

    /**
     * Fame: every island visited counts once (the market and the survival world once each, in all), and every vote their own islands got counts once. A vote only
     * comes from somebody who visited first, and never from the people who build there (vote/VoteRules), so nobody makes fame alone.
     */
    public static int fame(int islandsVisited, int votesReceived) {
        return Math.max(0, islandsVisited) + Math.max(0, votesReceived);
    }

    private RankRules() {
    }

    /** The place in {@link #ALL}; never lower than {@code before}, the highest this player ever had. Each rank needs the one under it. */
    public static int rank(Player p, int before) {
        int r = 0;
        while (r + 1 < ALL.size() && reached(p, r + 1)) r++;
        return Math.max(r, Math.clamp(before, 0, ALL.size() - 1));
    }

    private static boolean reached(Player p, int i) {
        Rank r = ALL.get(i);
        return p.firstSteps && p.playedMillis >= r.hours * 3_600_000L && p.islandsVisited >= r.islands && p.fame >= r.fame && p.titles >= r.titles;
    }

    /** The level a player gets: the earned one, or the one an admin gave when that is higher. {@code order}: the levels, lowest first. */
    public static String tier(int rank, String given, List<String> order) {
        String earned = ALL.get(Math.clamp(rank, 0, ALL.size() - 1)).tier;
        return order.indexOf(given) > order.indexOf(earned) ? given : earned;
    }
}
