package com.skyislands.social;

import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.protect.IslandProtection;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Batch 11, items 1, 13, 15, 16, 20: visiting without asking (the owner gets a note), the visitor
 * log with a "while you were away" line at login, the owner's landing spot for visitors, island
 * names shown everywhere, and the island info card.
 */
public final class Visits {

    static final int LOG_SIZE = 50;
    public static final int NAME_MAX = 24;
    private static final Pattern NAME_OK = Pattern.compile("[\\p{L}\\p{N} '\\-]{2," + NAME_MAX + "}");
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.ROOT)
            .withZone(ZoneId.systemDefault());
    /** The French months as they are written short. */
    private static final String[] MONTHS = {"janv.", "févr.", "mars", "avr.", "mai", "juin", "juill.", "août", "sept.", "oct.", "nov.", "déc."};
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)
            .withZone(ZoneId.systemDefault());

    private Visits() {
    }

    // ------------------------------------------------------------------ names

    /** The island's own name, or null if it has none. */
    @Nullable
    public static String nameOf(@Nullable IslandPlot plot) {
        if (plot == null) return null;
        SocialStore.IslandData d = SocialStore.islandIfKnown(plot.id());
        return d == null || d.name.isBlank() ? null : d.name;
    }

    /** The island's name if it has one, else the given label (e.g. "Sam's island #2"). */
    @Nonnull
    public static String labelOr(@Nullable IslandPlot plot, @Nonnull String fallback) {
        String n = nameOf(plot);
        return n == null ? fallback : n;
    }

    /** True if the name is allowed: 2 to 24 letters, numbers, spaces, ' or -, and no filtered word. */
    /** Pull #22: a typed name without the quotes some players put around it; ' stays inside a name (L'Auberge). */
    @Nonnull
    public static String withoutQuotes(@Nonnull String name) {
        String n = name.replace('\u2019', '\'').replaceAll("[\"\u201c\u201d\u201e\u00ab\u00bb`]", " ").replaceAll("\\s+", " ").strip();
        while (n.length() > 1 && n.startsWith("'") && n.endsWith("'")) n = n.substring(1, n.length() - 1).strip();
        return n;
    }

    public static boolean nameAllowed(@Nonnull String name) {
        String n = name.strip();
        if (!NAME_OK.matcher(n).matches()) return false;
        try {
            return com.skyislands.moderation.ChatFilter.filter(n).equals(n);
        } catch (RuntimeException e) {
            return true;
        }
    }

    public static void setName(@Nonnull IslandPlot plot, @Nullable String name) {
        SocialStore.IslandData d = SocialStore.island(plot.id());
        d.name = name == null ? "" : name.strip().replaceAll("\\s+", " ");
        SocialStore.saveIslands();
    }

    // ------------------------------------------------------------------ visiting

    /**
     * Sends the visitor to the island (its landing spot if the owner set one), notes the visit and
     * tells the owner. Call after VisitGuard has said yes. Any thread.
     */
    public static void go(@Nonnull IslandService service, @Nonnull PlayerRef visitor, @Nonnull IslandPlot plot,
                          @Nonnull String fallbackLabel) {
        String label = labelOr(plot, fallbackLabel);
        Lang.say(visitor, "visit.flying", label);
        double[] at = landingOf(plot);
        World world = at == null ? null : IslandService.skyWorldFor(visitor);
        // Pull #39: the first time on this island the camera flies around it, then the Island Card shows
        String me = visitor.getUuid().toString();
        boolean film = !plot.isStarter() && !IslandProtection.isMember(plot, me) && !SocialStore.player(me).visitedIslands.contains(plot.id());
        if (film) com.skyislands.film.FilmMaker.visitSoon(visitor, plot);
        if (at != null && world != null) {
            IslandService.teleport(visitor, world, new Transform(at[0], at[1], at[2]));
        } else {
            service.teleportToIsland(visitor, plot);
        }
        record(service, visitor, plot, label);
        World here = film ? IslandService.skyWorldFor(visitor) : null;
        if (here != null) here.execute(() -> com.skyislands.film.FilmMaker.visit(visitor, here, plot));
    }

    private static void record(IslandService service, PlayerRef visitor, IslandPlot plot, String label) {
        String uuid = visitor.getUuid().toString();
        if (plot.isStarter() || IslandProtection.isMember(plot, uuid)) return;
        long now = System.currentTimeMillis();
        SocialStore.IslandData d = SocialStore.island(plot.id());
        synchronized (d) {
            d.visitors.add(0, now + "|" + uuid + "|" + visitor.getUsername());
            while (d.visitors.size() > LOG_SIZE) d.visitors.remove(d.visitors.size() - 1);
        }
        SocialStore.saveIslands();
        // visitor's stats
        SocialStore.PlayerData v = SocialStore.player(uuid);
        if (v.visitedIslands.add(plot.id())) {
            v.islandsVisited = v.visitedIslands.size();
            Achievements.check(visitor);
        }
        Checklist.tick(visitor, Checklist.VISIT);
        SocialStore.savePlayers();
        showCardOnArrival(visitor, plot, label);
        // owner: a note now, or the "while you were away" line later
        SocialStore.PlayerData o = SocialStore.player(plot.ownerUuid());
        o.visitsReceived++;
        PlayerRef owner = IslandService.onlinePlayer(plot.ownerUuid());
        if (owner != null) {
            Notice.VISITOR.show(owner, Lang.t(owner, "visit.notice", visitor.getUsername(), label));
        } else {
            o.awayVisits++;
        }
        SocialStore.savePlayers();
    }

    /** A vote for an island: counts for its owner's stats and the "while you were away" line. */
    public static void onVote(@Nonnull IslandPlot plot) {
        if (plot.isStarter()) return;
        SocialStore.PlayerData o = SocialStore.player(plot.ownerUuid());
        o.votesReceived++;
        if (IslandService.onlinePlayer(plot.ownerUuid()) == null) o.awayVotes++;
        SocialStore.savePlayers();
    }

    /** At login: the "while you were away" line, then reset it. */
    public static void awaySummary(@Nonnull PlayerRef player) {
        SocialStore.PlayerData d = SocialStore.playerIfKnown(player.getUuid().toString());
        if (d == null || (d.awayVisits == 0 && d.awayVotes == 0)) return;
        Lang.say(player, "visit.away", d.awayVisits, d.awayVotes);
        d.awayVisits = 0;
        d.awayVotes = 0;
        SocialStore.savePlayers();
    }

    /** Pull #31: "Dec 21", or "21 déc." for a French reader. */
    @Nonnull
    public static String day(long millis, boolean french) {
        var d = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault());
        return french ? (d.getDayOfMonth() == 1 ? "1er" : String.valueOf(d.getDayOfMonth())) + " " + MONTHS[d.getMonthValue() - 1]
                : DateTimeFormatter.ofPattern("MMM d", Locale.ROOT).format(d);
    }

    /** Pull #31: one visit: when, who (uuid) and their name. */
    public record Visit(long time, @Nonnull String uuid, @Nonnull String name) {
    }

    /** The visits, newest first (at most max). */
    @Nonnull
    public static List<Visit> visits(@Nonnull IslandPlot plot, int max) {
        List<Visit> out = new ArrayList<>();
        SocialStore.IslandData d = SocialStore.islandIfKnown(plot.id());
        if (d == null) return out;
        synchronized (d) {
            for (String row : d.visitors) {
                String[] p = row.split("\\|", 3);
                if (out.size() >= max) break;
                try {
                    if (p.length == 3) out.add(new Visit(Long.parseLong(p[0]), p[1], p[2]));
                } catch (NumberFormatException ignored) {
                    // skip a damaged line
                }
            }
        }
        return out;
    }

    /** Pull #31: "just now", "5 minutes ago", "4 days ago". */
    @Nonnull
    public static String ago(long time) {
        long min = Math.max(0, System.currentTimeMillis() - time) / 60_000L;
        if (min < 1) return "just now";
        long n = min < 60 ? min : min < 1440 ? min / 60 : min / 1440;
        return n + (min < 60 ? " minute" : min < 1440 ? " hour" : " day") + (n == 1 ? "" : "s") + " ago";
    }

    /** Pull #31: the facts of the island page, in the reader's language: a picture, a label and a value. */
    @Nonnull
    public static List<Object[]> facts(@Nonnull PlayerRef reader, @Nonnull IslandPlot plot) {
        List<Object[]> out = new ArrayList<>();
        boolean fr = Fr.isFrench(reader);
        if (!plot.isStarter()) out.add(new Object[]{com.skyislands.ui.Sheet.Sign.VISITOR, "Owner", plot.ownerName().isEmpty() ? "?" : plot.ownerName()});
        out.add(new Object[]{com.skyislands.ui.Sheet.Sign.MAP, "Size", plot.islandWidth() + (fr ? " blocs" : " blocks")});
        if (plot.createdAtMillis() > 0) out.add(new Object[]{com.skyislands.ui.Sheet.Sign.LOG, "Made on", day(plot.createdAtMillis(), fr)
                + " " + Instant.ofEpochMilli(plot.createdAtMillis()).atZone(ZoneId.systemDefault()).getYear()});
        out.add(new Object[]{com.skyislands.ui.Sheet.Sign.STAR, "Votes this week", String.valueOf(com.skyislands.vote.VoteService.votesFor(plot.id()))});
        boolean open = com.skyislands.protect.IslandFlags.get().get(plot.id(), com.skyislands.protect.IslandFlags.Flag.VISITS_OPEN);
        out.add(new Object[]{com.skyislands.ui.Sheet.Sign.CHECK, "Visitors", Fr.text(reader, open ? "Welcome" : "Trusted players only")});
        return out;
    }

    /** The visitor log lines, newest first (at most max). */
    @Nonnull
    public static List<String> log(@Nonnull IslandPlot plot, int max) {
        List<String> out = new ArrayList<>();
        SocialStore.IslandData d = SocialStore.islandIfKnown(plot.id());
        if (d == null) return out;
        synchronized (d) {
            for (String row : d.visitors) {
                if (out.size() >= max) break;
                String[] p = row.split("\\|", 3);
                if (p.length < 3) continue;
                try {
                    out.add(WHEN.format(Instant.ofEpochMilli(Long.parseLong(p[0]))) + "  " + p[2]);
                } catch (NumberFormatException ignored) {
                    // skip a damaged line
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ landing spot

    @Nullable
    public static double[] landingOf(@Nonnull IslandPlot plot) {
        SocialStore.IslandData d = SocialStore.islandIfKnown(plot.id());
        if (d == null || d.landing == null || d.landing.length < 3) return null;
        // ignore a spot that is no longer inside the claim (island resized or remade)
        if (!IslandProtection.inClaim(plot, (int) Math.floor(d.landing[0]), (int) Math.floor(d.landing[2]))) return null;
        return d.landing;
    }

    public static void setLanding(@Nonnull IslandPlot plot, @Nullable double[] at) {
        SocialStore.island(plot.id()).landing = at;
        SocialStore.saveIslands();
    }

    // ------------------------------------------------------------------ info card

    /**
     * The info card as lines in the reader's language. The island's code is shown to its owner only (Pull #17);
     * everyone else is told to ask the owner.
     */
    @Nonnull
    public static List<String> infoCard(@Nonnull PlayerRef reader, @Nonnull IslandPlot plot, @Nonnull String fallbackLabel) {
        List<String> out = new ArrayList<>();
        out.add(Lang.t(reader, "info.head", labelOr(plot, fallbackLabel)));
        if (!plot.isStarter()) out.add(Lang.t(reader, "info.owner", plot.ownerName().isEmpty() ? "?" : plot.ownerName()));
        out.add(Lang.t(reader, "info.size", plot.islandWidth()));
        if (plot.createdAtMillis() > 0) out.add(Lang.t(reader, "info.created", DAY.format(Instant.ofEpochMilli(plot.createdAtMillis()))));
        out.add(Lang.t(reader, "info.preset", preset(reader, plot)));
        try {
            out.add(Lang.t(reader, "info.votes", com.skyislands.vote.VoteService.votesFor(plot.id())));
        } catch (RuntimeException ignored) {
            // votes not loaded
        }
        boolean open = com.skyislands.protect.IslandFlags.get().get(plot.id(), com.skyislands.protect.IslandFlags.Flag.VISITS_OPEN);
        out.add(Lang.t(reader, open ? "info.visitors.open" : "info.visitors.closed"));
        if (!plot.isStarter()) {
            boolean own = plot.ownerUuid().equals(reader.getUuid().toString());
            out.add(own ? Lang.t(reader, "info.code.own", com.skyislands.grid.IslandCodes.of(plot)) : Lang.t(reader, "info.code"));
        }
        return out;
    }

    static String preset(PlayerRef reader, IslandPlot plot) {
        return String.join(", ", styleParts(reader, plot));
    }

    /** Pull #33: the style with a line for the shape, one for the land and one for the water, so nothing is cut off. */
    @Nonnull
    public static String styleLines(@Nonnull PlayerRef reader, @Nonnull IslandPlot plot) {
        List<String> p = styleParts(reader, plot);
        String out = p.get(0) + "\n" + p.get(1);   // Pull #34: short and sweet, each on its own line
        return p.size() < 3 ? out : out + "\n" + String.join(", ", p.subList(2, p.size()));
    }

    /** The shape, the land, then every kind of water, in the reader's language. */
    private static List<String> styleParts(PlayerRef reader, IslandPlot plot) {
        List<String> parts = new ArrayList<>();
        parts.add(pretty(plot.shapePreset().name()));
        String biomes = com.skyislands.social.Fr.text(reader, pretty(plot.primaryBiome().name()));
        if (plot.secondaryBiome() != null && plot.secondaryBiome() != plot.primaryBiome()) {
            biomes += " + " + com.skyislands.social.Fr.text(reader, pretty(plot.secondaryBiome().name()));
        }
        parts.add(biomes);
        com.skyislands.grid.IslandSettings s = plot.settings();
        if (s != null && plot.terrainMillis() >= com.skyislands.grid.SkyGrid.TERRAIN_V19_SINCE_MILLIS) {
            s = s.normalized();   // Pull #19: an island can have several kinds of water
            if (s.riverCount() > 0) parts.add("Rivers");
            if (s.lakeCount() > 0) parts.add("Lakes");
            if (s.pondCount() > 0) parts.add("Ponds");
            if (s.seaAmount() > 0) parts.add("Sea");
        } else if (!"NONE".equals(plot.hydrologyMode().name())) {
            parts.add(switch (plot.hydrologyMode()) {
                case SMALL_PONDS -> "Ponds";
                case CENTRAL_LAGOON_LAKE -> "Lake";
                case HALF_OCEAN_EDGE -> "Sea";
                default -> "River";
            });
        }
        parts.replaceAll(p -> com.skyislands.social.Fr.text(reader, p));
        return parts;
    }

    static String pretty(String enumName) {
        String s = enumName.toLowerCase(Locale.ROOT).replace('_', ' ');
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /** Sends the card when a visitor arrives on an island (not their own). */
    public static void showCardOnArrival(@Nonnull PlayerRef reader, @Nonnull IslandPlot plot, @Nonnull String fallbackLabel) {
        for (String line : infoCard(reader, plot, fallbackLabel)) {
            reader.sendMessage(com.skyislands.social.Fr.raw(reader, "  " + line).color(Tone.HELP.hex));
        }
    }
}
