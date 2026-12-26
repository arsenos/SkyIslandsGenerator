package com.skyislands.film;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.skyislands.IslandService;
import com.skyislands.cards.Cards;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistry;
import com.skyislands.grid.Realms;
import com.skyislands.hub.Spots;
import com.skyislands.moderation.VisitGuard;
import com.skyislands.social.Fr;
import com.skyislands.social.Visits;
import com.skyislands.vote.VoteService;
import com.skyislands.worldgen.IslandShaper;
import com.skyislands.worldgen.ShaperCache;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * Pull #39: the three films. The first one a new player sees (night, four shots, lines of Sam's poem), the one of an island when somebody
 * visits it for the first time, and the one of this week's three best voted islands. Which shots: {@link FilmShots}; how they're shown: {@link Films}.
 */
public final class FilmMaker {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    static final double TOUR_SECONDS = 10;

    /** films.json: each film can be switched off. */
    static final class Settings {
        boolean firstJoinFilm = true;
        boolean islandFilm = true;
        boolean topFilm = true;
    }

    /**
     * Four pairs of lines of the poem, one per shot, in the order of the poem. Locked by Sam on Dec 26, 2026: never change a word. They stand in both
     * languages here and not in fr-ui.txt, because the French poem is a poem of its own, not a translation.
     */
    static final String[][] POEM_EN = {
            {"Close your eyes and look up high:", "an island drifting in the sky."},
            {"From misty peaks to golden shores,", "now look again. It's real. It's yours."},
            {"Beyond the clouds, beyond all strife:", "a builder's dream, roleplayed to life."},
            {"Now open your eyes. The lanterns are bright.", "Who will you be, up here, tonight?"}};
    static final String[][] POEM_FR = {
            {"Ferme les yeux. Au creux du ciel,", "une \u00eele d\u00e9rive, irr\u00e9elle."},
            {"Des pics de brume aux rives d'or,", "elle est \u00e0 toi. Regarde encore."},
            {"Par-del\u00e0 l'orage et la pluie,", "un r\u00eave de b\u00e2tisseur, o\u00f9 chaque r\u00f4le prend vie."},
            {"Au bord des nuages, un pont suspendu\u2026", "Et le vent demande : et toi, qui seras-tu ?"}};

    private static volatile IslandService service;
    private static volatile Settings settings = new Settings();

    private FilmMaker() {
    }

    static void install(@Nonnull Path dataDir, @Nonnull IslandService islands) {
        service = islands;
        Path file = dataDir.resolve("films.json");
        Gson gson = new GsonBuilder().setPrettyPrinting().create();
        try {
            if (Files.exists(file)) {
                Settings s = gson.fromJson(Files.readString(file), Settings.class);
                if (s != null) settings = s;
            } else {
                Files.createDirectories(dataDir);
                Files.writeString(file, gson.toJson(settings));
            }
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] films.json can't be read; all films are on");
        }
    }

    // ------------------------------------------------------------------ the first film

    /**
     * World thread. The film of a new player, about 20 seconds. {@code after} always happens, right away when there is no film.
     */
    public static void first(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Runnable after) {
        boolean on = false;
        try {
            on = settings.firstJoinFilm && Films.play(player, world, firstScenes(player), true, after);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The first film couldn't start");
        }
        if (!on) after.run();
    }

    private static List<Films.Scene> firstScenes(PlayerRef player) {
        String[][] poem = Fr.isFrench(player) ? POEM_FR : POEM_EN;
        IslandPlot lobby = service.registry().starter();
        double[] home = landing(Spots.Kind.LANDING, lobby);
        double from = 0.7;
        List<Films.Scene> out = new ArrayList<>();
        // 1: an island in the mist, from below its edge
        out.add(new Films.Scene(home, above(home), says("", poem[0]), "Zone1_Foggy_Light", g -> {
            FilmShots.Shot edge = FilmShots.edge(g, (int) home[0], (int) home[2], home[1], from, 5);
            return List.of(new Films.Take(edge != null ? edge : FilmShots.around(FilmShots.What.WHOLE, g, home[0], home[1], home[2], 110, 14, from, 0.5, 5), says("", poem[0])));
        }));
        // 2: over somebody's island, the best voted one that is open
        IslandPlot other = null;
        for (IslandPlot p : best(player)) if (other == null) other = p;
        if (other == null) {
            other = service.registry().allPlots().stream().filter(p -> showable(player, p)).max(java.util.Comparator.comparingInt(IslandPlot::islandWidth)).orElse(null);
        }
        IslandPlot second = other != null ? other : lobby;
        double[] there = other != null ? landing(null, other) : home;
        out.add(new Films.Scene(there, above(there), says("", poem[1]), null, g -> List.of(new Films.Take(
                FilmShots.around(FilmShots.What.WHOLE, g, there[0], there[1], there[2], Math.clamp(second.islandWidth() * 0.5, 55, 130), Math.clamp(second.islandWidth() * 0.25, 30, 60), 2.4, 0.8, 5),
                says("", poem[1])))));
        // 3 and 4: down to the lobby, then up again into the night with the title
        out.add(new Films.Scene(home, above(home), says("", poem[2]), null, g -> {
            double dx = Math.cos(from), dz = Math.sin(from);
            double[] far = {home[0] + dx * 120, home[1] + 75, home[2] + dz * 120}, close = {home[0] + dx * 24, home[1] + 13, home[2] + dz * 24};
            double[] eyes = {home[0], home[1] + 2, home[2]};
            double[] up = {home[0] + dx * 60, home[1] + 48, home[2] + dz * 60}, sky = {home[0] - dx * 160, home[1] + 95, home[2] - dz * 160};
            FilmPage.Words last = new FilmPage.Words("", poem[3][0], poem[3][1], true);
            return List.of(new Films.Take(FilmShots.fly(FilmShots.What.DOWN, g, far, close, eyes, eyes, 5), says("", poem[2])),
                    new Films.Take(FilmShots.fly(FilmShots.What.SKY, g, close, up, eyes, sky, 5.5), () -> last));
        }));
        return out;
    }

    // ------------------------------------------------------------------ the film of one island

    /** Any thread, before the visitor is sent: their Island Card then waits for the film. */
    public static void visitSoon(@Nonnull PlayerRef visitor, @Nonnull IslandPlot plot) {
        if (settings.islandFilm && !plot.isStarter()) Films.soon(visitor.getUuid());
    }

    /** World thread, right after the visitor was sent there: about 10 seconds. Without a film the Island Card just shows. */
    public static void visit(@Nonnull PlayerRef visitor, @Nonnull World world, @Nonnull IslandPlot plot) {
        try {
            double[] at = landing(null, plot);
            if (settings.islandFilm && Films.refusal(visitor, world) == null && Films.play(visitor, world, List.of(tour(visitor, plot, at, null)), false, () -> {
            })) return;
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The film of " + plot.id() + " couldn't start");
        }
        Films.notSoon(visitor.getUuid());
    }

    /** World thread. The film of the island they stand on, again. Null when it started, else why not. */
    @Nullable
    public static String again(@Nonnull PlayerRef player, @Nonnull World world, @Nullable IslandPlot under) {
        if (under == null) return "Stand on an island first, then you can watch its film.";
        String no = Films.refusal(player, world);
        if (no != null) return no;
        double[] at = landing(under.isStarter() ? Spots.Kind.LANDING : null, under);
        return Films.play(player, world, List.of(tour(player, under, at, above(at))), false, () -> {
        }) ? null : "The film can't start right now. Try again in a moment.";
    }

    private static Films.Scene tour(PlayerRef reader, IslandPlot plot, double[] at, @Nullable Vector3d seat) {
        String name = name(plot), by = by(reader, plot), motto = Cards.mottoOf(plot.id());
        return new Films.Scene(at, seat, says("", new String[]{name, by}), null, g -> {
            List<Films.Take> out = new ArrayList<>();
            int wide = 0, built = 0;
            for (FilmShots.Shot s : FilmShots.tour(g, at, plot.islandWidth(), TOUR_SECONDS, plot.id().hashCode())) {
                String[] words = switch (s.what()) {
                    case HIGHEST -> new String[]{Fr.text(reader, "The highest point"), name};
                    case BUILT -> new String[]{Fr.text(reader, built++ == 0 ? "Look what was built here" : "And there is more"), name};
                    case EDGE -> new String[]{Fr.text(reader, "Where the island ends and the sky begins"), name};
                    case LANDING -> new String[]{Fr.text(reader, "This is where you land. Enjoy your visit!"), motto == null ? name : motto};
                    default -> wide++ == 0 ? new String[]{name, by} : new String[]{Fr.text(reader, "Have a look around"), name};
                };
                out.add(new Films.Take(s, says("", words)));
            }
            return out;
        });
    }

    // ------------------------------------------------------------------ the film of the top islands

    /** World thread. This week's three best voted islands, the third first. Null when it started, else why not. */
    @Nullable
    public static String top(@Nonnull PlayerRef player, @Nonnull World world) {
        if (!settings.topFilm) return "The film of the top islands is off on this server.";
        String no = Films.refusal(player, world);
        if (no != null) return no;
        List<IslandPlot> best = best(player);
        if (best.isEmpty()) return "No votes yet this week, so there is no film. Vote for an island you like!";
        List<Films.Scene> scenes = new ArrayList<>();
        for (int i = best.size() - 1; i >= 0; i--) {
            IslandPlot plot = best.get(i);
            int place = i;
            double[] at = landing(null, plot);
            Supplier<FilmPage.Words> words = () -> {   // the votes of this very moment
                int votes = VoteService.votesFor(plot.id());
                return new FilmPage.Words(Fr.text(player, place == 0 ? "First place" : place == 1 ? "Second place" : "Third place"), name(plot),
                        by(player, plot) + "  |  " + Fr.text(player, votes + (votes == 1 ? " vote" : " votes")), false);
            };
            scenes.add(new Films.Scene(at, above(at), words, null, g -> {
                List<FilmShots.Shot> all = FilmShots.tour(g, at, plot.islandWidth(), 13, plot.id().hashCode() + 7L);
                List<Films.Take> out = new ArrayList<>();
                for (FilmShots.Shot s : all.subList(0, 2)) out.add(new Films.Take(s, words));
                return out;
            }));
        }
        return Films.play(player, world, scenes, false, () -> {
        }) ? null : "The film can't start right now. Try again in a moment.";
    }

    /** Up to three, best first: only islands this player may visit. */
    private static List<IslandPlot> best(PlayerRef player) {
        return VoteService.ranking().stream().filter(e -> e.votes() > 0).map(VoteService.Entry::plot).filter(p -> showable(player, p)).limit(3).toList();
    }

    private static boolean showable(PlayerRef player, IslandPlot p) {
        return !p.isStarter() && p.built() && !Realms.shared(p) && Realms.current(p) && !IslandRegistry.DELETING.contains(p.id()) && VisitGuard.isOpenTo(player, p);
    }

    /** World thread, for staff and tests: plans the film of the lobby on the real land and says what came out and how long it took. Shows nothing. */
    @Nonnull
    public static String measure(@Nonnull World world) {
        IslandPlot lobby = service.registry().starter();
        double[] at = landing(Spots.Kind.LANDING, lobby);
        long t = System.nanoTime();
        WorldGround g = new WorldGround(world.getChunkStore());
        List<FilmShots.Shot> shots = FilmShots.tour(g, at, lobby.islandWidth(), TOUR_SECONDS, 7);
        double tour = (System.nanoTime() - t) / 1e6;
        StringBuilder out = new StringBuilder(String.format(java.util.Locale.ROOT, "Film of the lobby: planned in %.1f ms,", tour));
        int inside = 0;
        for (FilmShots.Shot s : shots) {
            out.append(' ').append(s.what()).append(String.format(java.util.Locale.ROOT, " %.1f s", s.seconds()));
            for (FilmShots.Key k : s.keys()) if (g.top((int) Math.floor(k.x()), (int) Math.floor(k.z())) >= k.y()) inside++;
        }
        return out.append(", camera under something: ").append(inside).append(" times.").toString();
    }

    // ------------------------------------------------------------------ helpers

    private static Supplier<FilmPage.Words> says(String small, String[] two) {
        FilmPage.Words w = new FilmPage.Words(small, two[0], two[1], false);
        return () -> w;
    }

    private static String name(IslandPlot plot) {
        return plot.isStarter() ? "The Floating Isles" : Visits.labelOr(plot, plot.ownerName());
    }

    private static String by(PlayerRef reader, IslandPlot plot) {
        return plot.isStarter() ? "" : Fr.text(reader, "Island of " + plot.ownerName());
    }

    /** Where people land on this island. Never waits for the shape of a wide one. */
    static double[] landing(@Nullable Spots.Kind kind, @Nonnull IslandPlot plot) {
        double[] at = kind != null ? Spots.at(kind) : Visits.landingOf(plot);
        if (at != null) return at;
        IslandShaper shape = ShaperCache.ready(plot);
        return shape != null ? shape.spawnPoint() : new double[]{plot.centerWorldX() + 0.5, plot.topElevationY() + 2, plot.centerWorldZ() + 0.5};
    }

    /** The invisible seat: over the landing spot, out of the way of trees, low enough that the land below loads. */
    private static Vector3d above(double[] at) {
        return new Vector3d(at[0], Math.min(FilmShots.HIGHEST_CAMERA, at[1] + 45), at[2]);
    }
}
