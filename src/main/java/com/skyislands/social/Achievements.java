package com.skyislands.social;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Batch 11, item 12: a starter set of achievements, each giving a title. Players show up to 2 titles
 * in front of their name in chat (/title). Easy to extend: add a line to {@link #ALL}.
 */
public final class Achievements {

    public record Achievement(String id, String nameEn, String nameFr, String titleEn, String titleFr,
                              String howEn, String howFr, Predicate<SocialStore.PlayerData> earned) {
        public String name(String lang) {
            return Lang.FR.equals(lang) ? nameFr : nameEn;
        }

        public String title(String lang) {
            return Lang.FR.equals(lang) ? titleFr : titleEn;
        }

        public String how(String lang) {
            return Lang.FR.equals(lang) ? howFr : howEn;
        }
    }

    /** Achievements given by an event, not a stat (checked by {@link #grant}). */
    public static final String FIRST_FLIGHT = "first_flight";
    public static final String GOOD_NEIGHBOUR = "good_neighbour";
    public static final String ISLAND_OF_THE_WEEK = "island_of_the_week";

    public static final Map<String, Achievement> ALL = new LinkedHashMap<>();

    private static void add(Achievement a) {
        ALL.put(a.id(), a);
    }

    static {
        add(new Achievement(FIRST_FLIGHT, "First Flight", "Premier envol", "Islander", "Insulaire",
                "Summon your first island", "Fais apparaître ta première île", d -> false));
        add(new Achievement("sky_builder", "Sky Builder", "Bâtisseur céleste", "Sky Builder", "Bâtisseur",
                "Place 1,000 blocks", "Pose 1 000 blocs", d -> d.blocksPlaced >= 1000));
        add(new Achievement("master_builder", "Master Builder", "Maître bâtisseur", "Master Builder", "Maître bâtisseur",
                "Place 10,000 blocks", "Pose 10 000 blocs", d -> d.blocksPlaced >= 10_000));
        add(new Achievement("explorer", "Explorer", "Explorateur", "Explorer", "Explorateur",
                "Visit 10 different islands", "Visite 10 îles différentes", d -> d.islandsVisited >= 10));
        add(new Achievement(GOOD_NEIGHBOUR, "Good Neighbour", "Bon voisin", "Good Neighbour", "Bon voisin",
                "Become allies with a neighbour", "Deviens allié avec un voisin", d -> false));
        add(new Achievement("portal_raider", "Portal Raider", "Pilleur de portail", "Raider", "Pilleur",
                "Be first to beat a survival boss", "Sois le premier à battre un boss de survie", d -> d.bossesBeaten >= 1));
        add(new Achievement(ISLAND_OF_THE_WEEK, "Island of the Week", "Île de la semaine", "Champion", "Champion",
                "Win the weekly island vote", "Gagne le vote de l'île de la semaine", d -> false));
        add(new Achievement("merchant", "Merchant", "Marchand", "Merchant", "Marchand",
                "Make your first market sale", "Fais ta première vente au marché", d -> d.marketSales >= 1));
        add(new Achievement("regular", "Regular", "Habitué", "Regular", "Habitué",
                "Log in 7 days in a row", "Connecte-toi 7 jours de suite", d -> d.streak >= 7));
        add(new Achievement("popular", "Popular", "Populaire", "Star", "Vedette",
                "Get 25 visits on your islands", "Reçois 25 visites sur tes îles", d -> d.visitsReceived >= 25));
        add(new Achievement("ghost_friend", "Ghost Friend", "Ami des fantômes", "Ghost Friend", "Ami des fantômes",
                "Meet all three wild ghosts at night", "Rencontre les trois fantômes, la nuit", d -> d.ghostsMet != null && d.ghostsMet.size() >= 3));
    }

    private Achievements() {
    }

    /** Checks the stat-based achievements for this online player and announces new ones. */
    public static void check(@Nonnull PlayerRef player) {
        SocialStore.PlayerData d = SocialStore.player(player.getUuid().toString());
        for (Achievement a : ALL.values()) {
            if (!d.achievements.contains(a.id()) && a.earned().test(d)) unlock(player, d, a);
        }
    }

    /** Gives an event achievement (FIRST_FLIGHT, ...) to a player, online or not (announced if online). */
    public static void grant(@Nonnull String uuid, @Nonnull String id) {
        Achievement a = ALL.get(id);
        if (a == null) return;
        SocialStore.PlayerData d = SocialStore.player(uuid);
        if (d.achievements.contains(id)) return;
        PlayerRef p = com.skyislands.IslandService.onlinePlayer(uuid);
        if (p != null) {
            unlock(p, d, a);
        } else {
            d.achievements.add(id);
            SocialStore.savePlayers();
        }
    }

    private static void unlock(PlayerRef player, SocialStore.PlayerData d, Achievement a) {
        d.achievements.add(a.id());
        if (d.shownTitles.size() < 2 && !d.shownTitles.contains(a.id())) d.shownTitles.add(a.id());
        SocialStore.savePlayers();
        String lang = Lang.of(player);
        String[] got = Lang.text(lang, "ach.got", a.name(lang), a.title(lang)).split("(?<=!) ", 2);   // "unlocked: X!", "New title: ..."
        Notice.TROPHY.show(player, got[0], got.length == 2 ? got[1] : "");
        com.skyislands.util.Bursts.on(player, com.skyislands.util.Bursts.GOLD);
        try {
            for (PlayerRef other : Universe.get().getPlayers()) {
                if (other.getUuid().equals(player.getUuid())) continue;
                String l = Lang.of(other);
                other.sendMessage(com.skyislands.social.Fr.raw(other, SocialStore.PREFIX + Lang.text(l, "ach.broadcast", player.getUsername(), a.name(l)))
                        .color(Tone.TEXT.hex));
            }
        } catch (RuntimeException ignored) {
            // nobody else online
        }
    }

    /** "[Sky Builder] [Raider] " for chat, in the reader-independent English/French of the speaker. */
    @Nonnull
    public static String chatPrefix(@Nonnull PlayerRef player) {
        return chatPrefix(player, Lang.of(player));
    }

    /** Batch 13 (item 9): the player's shown titles in the reader's language. */
    public static String chatPrefix(@Nonnull PlayerRef player, @Nonnull String lang) {
        SocialStore.PlayerData d = SocialStore.playerIfKnown(player.getUuid().toString());
        if (d == null || d.shownTitles.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (String id : d.shownTitles) {
            Achievement a = ALL.get(id);
            if (a != null && d.achievements.contains(id)) sb.append('[').append(a.title(lang)).append("] ");
        }
        return sb.toString();
    }

    /** The player's earned achievements whose title matches the text (either language), or null. */
    @Nullable
    public static Achievement byTitle(@Nonnull SocialStore.PlayerData d, @Nonnull String text) {
        String t = text.strip();
        for (String id : d.achievements) {
            Achievement a = ALL.get(id);
            if (a == null) continue;
            if (a.titleEn().equalsIgnoreCase(t) || a.titleFr().equalsIgnoreCase(t) || a.id().equalsIgnoreCase(t)) return a;
        }
        return null;
    }

    @Nonnull
    public static List<String> earnedTitles(@Nonnull SocialStore.PlayerData d, @Nonnull String lang) {
        List<String> out = new ArrayList<>();
        for (String id : d.achievements) {
            Achievement a = ALL.get(id);
            if (a != null) out.add(a.title(lang));
        }
        return out;
    }
}
