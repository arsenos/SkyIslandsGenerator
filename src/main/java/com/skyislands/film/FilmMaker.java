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
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * The films. Pull #39: the one of an island when somebody visits it for the first time. Pull #40: the trailer, with its own sound, for a new
 * player and for the key "Watch the film" on Top islands: the lobby, the market and this week's best voted islands, live. Which shots:
 * {@link FilmShots} and {@link TrailerPlan}; how they're shown: {@link Films} and {@link Trailer}.
 */
public final class FilmMaker {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    static final double TOUR_SECONDS = 10;

    /** films.json: each film can be switched off. */
    static final class Settings {
        boolean firstJoinFilm = true;
        boolean islandFilm = true;
        boolean topFilm = true;
        /** Milliseconds between asking the game for the trailer's sound and hearing it. More = the picture starts later. Read again at every showing. */
        int soundStartsAfterMs = 150;
    }

    /**
     * The trailer's sound and its subtitles, per language. New ones from the TRAILER thread: put the .ogg over the one in Common/Music/SkyIslands and the
     * .srt over the one in resources/film, same names. The poem in them is locked by Sam (Dec 26, 2026): never change a word. The French one is a poem of
     * its own, not a translation, so it isn't in fr-ui.txt.
     */
    static final String WORDS_EN = "/film/EN_Trailer_Narrator_Cinema_1.srt", WORDS_FR = "/film/FR_Trailer_Narrator_Cinema_1.srt";
    static final String SOUND_EN = "SkyIslands_Trailer_EN", SOUND_FR = "SkyIslands_Trailer_FR";

    private static volatile IslandService service;
    private static Path file;
    private static volatile Settings settings = new Settings();

    private FilmMaker() {
    }

    static void install(@Nonnull Path dataDir, @Nonnull IslandService islands) {
        service = islands;
        file = dataDir.resolve("films.json");
        read();
    }

    /** At the start, and before every trailer, so an admin can tune it without a restart. A file from before Pull #40 gets the new line. */
    private static void read() {
        Gson gson = new GsonBuilder().setPrettyPrinting().create();
        try {
            String text = Files.exists(file) ? Files.readString(file) : "";
            Settings s = text.isBlank() ? new Settings() : gson.fromJson(text, Settings.class);
            if (s != null) settings = s;
            if (!text.contains("soundStartsAfterMs")) {
                Files.createDirectories(file.getParent());
                Files.writeString(file, gson.toJson(settings));
            }
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] films.json can't be read; the films play with what they had before");
        }
    }

    // ------------------------------------------------------------------ the trailer

    /** World thread. The trailer for a new player, a good minute. {@code after} always happens, right away when there is no film. */
    public static void first(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Runnable after) {
        boolean on = false;
        try {
            read();
            on = settings.firstJoinFilm && Films.play(player, world, trailer(player, world), after);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The trailer couldn't start");
        }
        if (!on) after.run();
    }

    /** World thread. The same film again, from the key on Top islands. Null when it started, else why not. */
    @Nullable
    public static String top(@Nonnull PlayerRef player, @Nonnull World world) {
        read();
        if (!settings.topFilm) return "The film is off on this server.";
        String no = Films.refusal(player, world);
        if (no != null) return no;
        return Films.play(player, world, trailer(player, world), () -> {
        }) ? null : "The film can't start right now. Try again in a moment.";
    }

    /** {@code player} null: for a rehearsal in the console. */
    private static Trailer trailer(@Nullable PlayerRef player, World world) {
        IslandPlot starter = Spots.lobby();   // Pull #58: the island it is on now
        Trailer.Place lobby = new Trailer.Place(starter.id(), landing(Spots.Kind.LANDING, starter), starter.islandWidth(), 40);
        Spots.Spot moved = Spots.get(Spots.Kind.MARKET);
        double[] stalls = moved != null && !moved.world().equals(world.getName()) ? null : Spots.at(Spots.Kind.MARKET);
        Trailer.Place market = stalls == null ? lobby : new Trailer.Place("market", stalls, 110, 160);

        // this week's best voted ones; without any vote the widest open ones, without a place
        List<IslandPlot> voted = VoteService.ranking().stream().filter(e -> e.votes() > 0).map(VoteService.Entry::plot).filter(p -> showable(player, p))
                .limit(TrailerPlan.ISLANDS).toList();
        List<IslandPlot> shown = !voted.isEmpty() ? voted : service.registry().allPlots().stream().filter(p -> showable(player, p))
                .sorted(Comparator.comparingInt(IslandPlot::islandWidth).reversed()).limit(TrailerPlan.ISLANDS).toList();
        List<Trailer.Place> islands = shown.stream().map(p -> new Trailer.Place(p.id(), landing(null, p), p.islandWidth(), p.id().hashCode())).toList();

        Trailer.Place[] places = new Trailer.Place[TrailerPlan.CUTS.size()];
        List<Supplier<FilmPage.Sign>> signs = new ArrayList<>();
        for (int i = 0; i < places.length; i++) {
            TrailerPlan.Cut c = TrailerPlan.CUTS.get(i);
            int rank = c.where() < 0 ? -1 : TrailerPlan.rank(c.where(), islands.size());
            places[i] = c.where() == TrailerPlan.MARKET ? market : rank >= 0 ? islands.get(rank) : c.where() >= 0 && c.where() % 2 == 1 ? market : lobby;
            signs.add(!c.sign() || rank < 0 || player == null ? null
                    : sign(player, shown.get(rank), !voted.isEmpty() && TrailerPlan.placed(c.where(), islands.size()) ? rank : -1, !voted.isEmpty()));
        }
        boolean fr = player != null && Fr.isFrench(player);
        return new Trailer(places, signs, TrailerPlan.subtitles(words(fr ? WORDS_FR : WORDS_EN)), fr ? SOUND_FR : SOUND_EN, Math.clamp(settings.soundStartsAfterMs, 0, 3_000),
                player == null ? "" : Fr.text(player, "The film starts in a moment"));
    }

    /** Asked for when the island comes on the screen, so the votes are the ones of that moment. */
    private static Supplier<FilmPage.Sign> sign(PlayerRef player, IslandPlot plot, int rank, boolean votes) {
        return () -> {
            int n = VoteService.votesFor(plot.id());
            String by = by(player, plot);
            return new FilmPage.Sign(rank < 0 ? "" : Fr.text(player, PLACES[rank]), name(plot), votes ? by + "  |  " + Fr.text(player, n + (n == 1 ? " vote" : " votes")) : by);
        };
    }

    private static final String[] PLACES = {"First place", "Second place", "Third place", "Fourth place", "Fifth place", "Sixth place"};

    private static String words(String file) {
        try (java.io.InputStream in = FilmMaker.class.getResourceAsStream(file)) {
            if (in != null) return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The trailer's subtitles can't be read");
        }
        return "";
    }

    /** World thread, for staff and tests: loads and plans the whole trailer without a player and says what came out. Shows nothing. */
    public static void rehearse(@Nonnull World world, @Nonnull java.util.function.Consumer<String> say) {
        rehearse(world, trailer(null, world), new long[TrailerPlan.CUTS.size()], System.currentTimeMillis(), say);
    }

    private static void rehearse(World world, Trailer t, long[] nanos, long since, java.util.function.Consumer<String> say) {
        boolean done = t.rehearse(world, nanos), late = System.currentTimeMillis() - since > 60_000;
        if (!done && !late) {
            java.util.concurrent.CompletableFuture.delayedExecutor(50, java.util.concurrent.TimeUnit.MILLISECONDS).execute(() -> world.execute(() -> rehearse(world, t, nanos, since, say)));
            return;
        }
        t.release();
        say.accept(t.measured(nanos) + " all in " + (System.currentTimeMillis() - since) + " ms. The game knows the sounds: "
                + com.skyislands.music.IslandMusic.known(SOUND_EN) + ", " + com.skyislands.music.IslandMusic.known(SOUND_FR) + ".");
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
            if (settings.islandFilm && Films.refusal(visitor, world) == null && Films.play(visitor, world, List.of(tour(visitor, plot, at, null)), () -> {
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
        double[] at = landing(Spots.isOn(Spots.Kind.LOBBY, under) ? Spots.Kind.LOBBY : Spots.isOn(Spots.Kind.MARKET, under) ? Spots.Kind.MARKET : null, under);
        return Films.play(player, world, List.of(tour(player, under, at, above(at))), () -> {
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

    // ------------------------------------------------------------------ helpers

    private static boolean showable(@Nullable PlayerRef player, IslandPlot p) {
        return !p.isStarter() && p.built() && !Realms.shared(p) && Realms.current(p) && !IslandRegistry.DELETING.contains(p.id()) && (player == null || VisitGuard.isOpenTo(player, p));
    }

    /** World thread, for staff and tests: plans the film of the lobby on the real land and says what came out and how long it took. Shows nothing. */
    @Nonnull
    public static String measure(@Nonnull World world) {
        IslandPlot lobby = Spots.lobby();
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

    private static Supplier<FilmPage.Words> says(String small, String[] two) {
        FilmPage.Words w = new FilmPage.Words(small, two[0], two[1]);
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
    static Vector3d above(double[] at) {
        return new Vector3d(at[0], Math.min(FilmShots.HIGHEST_CAMERA, at[1] + 130), at[2]);
    }
}
