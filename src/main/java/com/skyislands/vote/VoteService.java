package com.skyislands.vote;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/** Weekly island beauty vote. State lives in votes.json in the plugin data folder. */
public final class VoteService {

    /** One ranked island. */
    public record Entry(IslandPlot plot, int number, int votes) {
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Object LOCK = new Object();

    private static Path file;
    private static IslandService service;
    private static ScheduledExecutorService timer;

    private static String week = currentWeek();
    /** voter uuid -> plot id */
    private static final Map<String, String> votes = new HashMap<>();
    /** Draft 19: "voter|island" that already added to an owner's total this week. */
    private static final java.util.Set<String> counted = new java.util.HashSet<>();
    /** Draft 21: who already got the thanks for voting this week. */
    private static final java.util.Set<String> thanked = new java.util.HashSet<>();
    /** Pull #62: owner uuid -> the island they entered in this week's contest. Only these can win. */
    private static final Map<String, String> entered = new HashMap<>();
    /** False in the week this rule came: votes of before it still count the old way. */
    private static boolean entering = true;
    private static String lastWeek;
    private static String lastPlotId;
    private static String lastOwner;
    private static int lastNumber;
    private static int lastVotes;
    /** Pull #38: the themes, this week's, and the one of the week that had a winner last ("" = before there were themes). */
    private static List<VoteTheme> themes = VoteTheme.DEFAULTS;
    private static VoteTheme theme = VoteTheme.DEFAULTS.getFirst();
    private static VoteTheme lastTheme;

    private VoteService() {
    }

    /** Pull #38: the theme of this week's contest. */
    @Nonnull
    public static VoteTheme theme() {
        synchronized (LOCK) {
            return theme;
        }
    }

    /** Pull #38: the theme the last winner won with, or null. */
    @Nullable
    public static VoteTheme lastTheme() {
        synchronized (LOCK) {
            return lastPlotId == null ? null : lastTheme;
        }
    }

    /** Pull #62: an owner enters an island; another one of theirs takes its place. */
    public static void enter(@Nonnull IslandPlot plot) {
        synchronized (LOCK) {
            entered.put(plot.ownerUuid(), plot.id());
            save();
        }
    }

    public static boolean entered(@Nonnull IslandPlot plot) {
        synchronized (LOCK) {
            return plot.id().equals(entered.get(plot.ownerUuid()));
        }
    }

    /** True when only entered islands can win this week. */
    public static boolean entering() {
        synchronized (LOCK) {
            return entering;
        }
    }

    /** Pull #62: who can win this week, best first. */
    public static List<Entry> contest() {
        List<Entry> all = ranking();
        synchronized (LOCK) {
            return entering ? all.stream().filter(e -> entered.containsValue(e.plot().id())).toList() : all;
        }
    }

    /** Pull #38: whole hours until the vote closes: Monday 00:00 UTC. At least 1. */
    public static long hoursLeft() {
        java.time.LocalDateTime now = java.time.LocalDateTime.now(ZoneOffset.UTC);
        java.time.LocalDateTime monday = now.toLocalDate().with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.MONDAY)).atStartOfDay();
        return Math.max(1, java.time.Duration.between(now, monday).toHours());
    }

    public static void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService islandService) {
        stop();
        service = islandService;
        file = plugin.getDataDirectory().resolve("votes.json");
        synchronized (LOCK) {
            themes = VoteTheme.load(plugin.getDataDirectory().resolve("contest-themes.json"));
            load();
        }
        checkWeek();
        timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Vote");
            t.setDaemon(true);
            return t;
        });
        timer.scheduleWithFixedDelay(() -> {
            try {
                checkWeek();
            } catch (RuntimeException e) {
                log("Weekly vote check failed: " + e);
            }
        }, 10, 10, TimeUnit.MINUTES);
    }

    public static void stop() {
        if (timer != null) {
            timer.shutdownNow();
            timer = null;
        }
    }

    public static String currentWeek() {
        LocalDate d = LocalDate.now(ZoneOffset.UTC);
        return String.format("%d-W%02d", d.get(IsoFields.WEEK_BASED_YEAR), d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
    }

    public static String week() {
        synchronized (LOCK) {
            return week;
        }
    }

    // ------------------------------------------------------------------ voting

    /** Result of a vote attempt: null on success, else a player-facing refusal. */
    @Nullable
    public static String castVote(@Nonnull String voterUuid, @Nonnull IslandPlot plot) {
        if (plot.isStarter()) {
            return "The Starter Lobby cannot be voted for.";
        }
        com.skyislands.social.SocialStore.PlayerData voter = com.skyislands.social.SocialStore.player(voterUuid);
        String no = VoteRules.no(plot.ownerUuid().equals(voterUuid), com.skyislands.protect.IslandProtection.isMember(plot, voterUuid),
                voter.visitedIslands.contains(plot.id()), voter.playedMillis);   // draft 19
        if (no != null) return no;
        boolean news;
        synchronized (LOCK) {
            votes.put(voterUuid, plot.id());
            news = counted.add(voterUuid + "|" + plot.id());   // draft 19: moving a vote to and fro adds nothing to the owner's total
            save();
        }
        if (news) com.skyislands.social.Visits.onVote(plot);   // batch 11: stats, "while you were away"
        com.skyislands.social.Checklist.tick(voterUuid, com.skyislands.social.Checklist.VOTE);
        return null;
    }

    /**
     * Draft 21: the thanks for the first vote of the week, for the one who votes: Sky Renown, and coins once they are set. Moving the vote gives nothing more. Call it
     * after {@link #castVote} said yes. The owner gets no renown and no coins for it, so friends can't make each other rich: a vote counts for the owner's rank only.
     */
    public static void thank(@Nonnull PlayerRef voter) {
        int renown = com.skyislands.market.MarketService.voteRenown();
        long coins = com.skyislands.market.MarketService.voteCoins();
        if (renown <= 0 && coins <= 0) return;
        synchronized (LOCK) {
            if (!VoteRules.thanks(voter.getUuid().toString(), votes, thanked)) return;
            save();
        }
        com.skyislands.market.MarketService.earn(voter, coins, "a vote");
        String money = com.skyislands.market.MarketService.coins(coins);
        if (renown <= 0) {
            com.skyislands.social.Notice.COIN.show(voter, "Thank you for your vote! +" + money + ".");
            return;
        }
        int total = com.skyislands.economy.Bounties.give(voter, renown);
        com.skyislands.social.Notice.BOUNTY.show(voter, coins > 0 ? "Thank you for your vote! +" + renown + " Sky Renown (total " + total + ") and " + money + "."
                : "Thank you for your vote! +" + renown + " Sky Renown (total " + total + ").");
    }

    @Nullable
    public static String votedPlotId(@Nonnull String voterUuid) {
        synchronized (LOCK) {
            return votes.get(voterUuid);
        }
    }

    public static int votesFor(@Nonnull String plotId) {
        synchronized (LOCK) {
            int n = 0;
            for (String p : votes.values()) {
                if (p.equals(plotId)) n++;
            }
            return n;
        }
    }

    /** Islands with at least one vote this week, best first. */
    public static List<Entry> ranking() {
        Map<String, Integer> tally = new HashMap<>();
        synchronized (LOCK) {
            for (String p : votes.values()) tally.merge(p, 1, Integer::sum);
        }
        List<Entry> out = new ArrayList<>();
        for (Map.Entry<String, Integer> e : tally.entrySet()) {
            service.registry().findById(e.getKey()).ifPresent(plot ->
                    out.add(new Entry(plot, numberOf(plot), e.getValue())));
        }
        out.sort(Comparator.comparingInt(Entry::votes).reversed()
                .thenComparingLong(en -> en.plot().createdAtMillis()));
        return out;
    }

    public static int numberOf(IslandPlot plot) {
        return service.registry().findAllByOwner(plot.ownerUuid()).indexOf(plot) + 1;
    }

    /** Last week's winner as a sentence, or null if there has been none. */
    @Nullable
    public static String lastWinnerText() {
        synchronized (LOCK) {
            if (lastPlotId == null) return null;
            return lastOwner + "'s island #" + Math.max(1, lastNumber) + " won " + lastWeek + " with "
                    + lastVotes + " vote" + (lastVotes == 1 ? "" : "s") + ".";
        }
    }

    // ------------------------------------------------------------------ weekly reset

    private static void checkWeek() {
        String now = currentWeek();
        boolean changed;
        synchronized (LOCK) {
            changed = !now.equals(week);
        }
        if (changed) {
            rollOver(now);
        }
    }

    /** Admin/testing: close the current week now, announce the winner and clear all votes. */
    public static void forceReset() {
        rollOver(null);
    }

    private static void rollOver(@Nullable String newWeek) {
        Entry winner = null;
        String closed;
        synchronized (LOCK) {
            closed = week;
        }
        List<Entry> ranked = contest();
        if (!ranked.isEmpty()) winner = ranked.get(0);
        synchronized (LOCK) {
            if (winner != null) {
                lastWeek = closed;
                lastPlotId = winner.plot().id();
                lastOwner = winner.plot().ownerName();
                lastNumber = winner.number();
                lastVotes = winner.votes();
                lastTheme = theme;
            }
            theme = VoteTheme.next(themesNow(), theme.en());
            entered.clear();
            entering = true;
            votes.clear();
            counted.clear();
            thanked.clear();
            week = newWeek != null ? newWeek : currentWeek();
            save();
        }
        if (winner != null) {
            broadcast("[Sky Islands] The weekly vote for " + closed + " is closed. The most beautiful island is "
                    + com.skyislands.social.Visits.labelOr(winner.plot(), winner.plot().ownerName() + "'s island #" + Math.max(1, winner.number())) + ", with "
                    + winner.votes() + " vote" + (winner.votes() == 1 ? "" : "s") + ". Voting for the new week is open: /i vote.");
            newTheme();
            try {
                Trophy.place(winner.plot());
                com.skyislands.social.Achievements.grant(winner.plot().ownerUuid(),
                        com.skyislands.social.Achievements.ISLAND_OF_THE_WEEK);   // batch 11
            } catch (RuntimeException | LinkageError e) {
                log("Could not place the vote trophy: " + e);
            }
        } else {
            log("Vote week " + closed + " closed without a winner.");
            newTheme();
        }
    }

    /** Pull #62: in a season its own themes, when they are in the list. */
    private static List<VoteTheme> themesNow() {
        com.skyislands.season.Season s = com.skyislands.season.Seasons.today();
        List<VoteTheme> its = s == null || s.themes() == null ? List.of() : themes.stream().filter(t -> s.themes().contains(t.en())).toList();
        return its.isEmpty() ? themes : its;
    }

    /** Pull #38: everyone online hears this week's theme. */
    private static void newTheme() {
        VoteTheme t = theme();
        log("Contest theme of " + week() + ": " + t.en());
        try {
            for (PlayerRef p : Universe.get().getPlayers()) {
                com.skyislands.social.Notice.TROPHY.show(p, "The theme of this week's contest: " + t.name(com.skyislands.social.Fr.isFrench(p)), "Enter your island with /i contest.");
            }
        } catch (RuntimeException e) {
            log("Could not tell the players the new theme: " + e);
        }
    }

    private static void broadcast(String text) {
        try {
            for (PlayerRef p : Universe.get().getPlayers()) {
                p.sendMessage(com.skyislands.social.Fr.raw(p, text));
            }
        } catch (RuntimeException e) {
            log("Could not broadcast vote result: " + e);
        }
    }

    // ------------------------------------------------------------------ storage

    private static void load() {
        votes.clear();
        counted.clear();
        thanked.clear();
        entered.clear();
        entering = true;
        week = currentWeek();
        lastPlotId = null;
        lastTheme = null;
        theme = themes.getFirst();
        if (file == null || !Files.exists(file)) return;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            if (root.has("week")) week = root.get("week").getAsString();
            VoteTheme saved = root.has("theme") ? GSON.fromJson(root.get("theme"), VoteTheme.class) : null;
            if (saved != null && saved.clean() != null) theme = saved.clean();
            JsonObject v = root.getAsJsonObject("votes");
            if (v != null) v.entrySet().forEach(e -> votes.put(e.getKey(), e.getValue().getAsString()));
            votes.forEach((who, island) -> counted.add(who + "|" + island));   // a file of an older version
            if (root.has("counted")) for (com.google.gson.JsonElement e : root.getAsJsonArray("counted")) counted.add(e.getAsString());
            if (root.has("thanked")) for (com.google.gson.JsonElement e : root.getAsJsonArray("thanked")) thanked.add(e.getAsString());
            entering = root.has("entered") || votes.isEmpty();
            if (root.has("entered")) root.getAsJsonObject("entered").entrySet().forEach(e -> entered.put(e.getKey(), e.getValue().getAsString()));
            JsonObject lw = root.getAsJsonObject("lastWinner");
            if (lw != null && lw.has("plotId")) {
                lastPlotId = lw.get("plotId").getAsString();
                lastWeek = lw.has("week") ? lw.get("week").getAsString() : "";
                lastOwner = lw.has("owner") ? lw.get("owner").getAsString() : "?";
                lastNumber = lw.has("number") ? lw.get("number").getAsInt() : 1;
                lastVotes = lw.has("votes") ? lw.get("votes").getAsInt() : 0;
                VoteTheme won = lw.has("theme") ? GSON.fromJson(lw.get("theme"), VoteTheme.class) : null;
                lastTheme = won == null ? null : won.clean();
            }
        } catch (IOException | RuntimeException e) {
            log("Could not read votes.json, starting fresh: " + e);
        }
    }

    /** Caller holds LOCK. */
    private static void save() {
        if (file == null) return;
        try {
            JsonObject root = new JsonObject();
            root.addProperty("week", week);
            root.add("theme", GSON.toJsonTree(theme));
            JsonObject v = new JsonObject();
            votes.forEach(v::addProperty);
            root.add("votes", v);
            root.add("counted", GSON.toJsonTree(counted));
            root.add("thanked", GSON.toJsonTree(thanked));
            if (entering) root.add("entered", GSON.toJsonTree(entered));   // without it the old rule goes on until the week ends
            if (lastPlotId != null) {
                JsonObject lw = new JsonObject();
                lw.addProperty("week", lastWeek);
                lw.addProperty("plotId", lastPlotId);
                lw.addProperty("owner", lastOwner);
                lw.addProperty("number", lastNumber);
                lw.addProperty("votes", lastVotes);
                if (lastTheme != null) lw.add("theme", GSON.toJsonTree(lastTheme));
                root.add("lastWinner", lw);
            }
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            log("Could not save votes.json: " + e);
        }
    }

    private static void log(String s) {
        HytaleLogger.getLogger().at(Level.INFO).log("[SkyIslands] " + s);
    }
}
