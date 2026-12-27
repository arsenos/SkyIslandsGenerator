package com.skyislands.film;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.entity.player.ChunkTracker;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.music.IslandMusic;
import com.skyislands.portals.PortalFrames;
import com.skyislands.util.KeepLoaded;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Pull #40: one showing of the trailer for one player: the lobby, the market and this week's six best voted islands as they are right now,
 * cut on the beat of its sound ({@link TrailerPlan}). {@link Films} calls {@link #step} every tick and does the rest (page, seat, way back).
 *
 * <p>The picture follows the clock, never the other way around. So that a cut has its land in time, the server already holds the land of
 * the next places and plans their cameras while the ones before are on the screen; at the cut only the sending is left. Land that still
 * comes late leaves the screen black a little longer, and the camera then starts in the middle of its path.
 *
 * <p>World thread, but for {@link #release}.
 */
final class Trailer {

    /** One place: where people land there, how wide it is, and a number of its own for the camera's angle. */
    record Place(@Nonnull String id, @Nonnull double[] at, double width, int luck) {
    }

    /** The land the server holds around a place, in blocks. The camera stays within it. */
    private static final int HOLD = 160, UP = 64;
    /** Places ahead of the one on the screen that are made ready, and sections asked for in one tick. */
    private static final int AHEAD = 3, PER_TICK = 60;
    /** Seconds a cut stays black at most, when its land comes late. */
    private static final double LATE = 1.3;
    private static final long CAMERA_MS = 160, STEP_MS = 70;
    /** Before the first picture: at least this long (the game's own music fades), at most that long. */
    private static final long BEFORE_MS = 1_200, WAIT_MS = 8_000;
    /** Land for who watches is sent faster than usual, per second. */
    private static final int SECTIONS = 1_200;
    private static final String SILENCE = "SkyIslands_Silence";

    /** The land of one place, from the first time it's needed soon until it isn't any more. */
    private static final class Land {
        final Object owner = new Object();
        int asked;
        boolean ready;
        WorldGround ground;
    }

    private final Place[] places;   // one per cut
    private final List<Supplier<FilmPage.Sign>> signs;   // one per cut, null = no sign
    private final List<TrailerPlan.Line> lines;
    private final String sound;
    private final long lead;
    private final FilmPage.Words wait;
    private final FilmShots.Shot[] shots = new FilmShots.Shot[TrailerPlan.CUTS.size()];
    private final int[][][] needs = new int[shots.length][][];
    private final Map<String, Land> lands = new HashMap<>();
    private World world;
    private int cut = -1, usual;
    private long zero, rolled, opened;
    private boolean begun, home, over;
    private FilmPage.Sign sign;
    /** How long each cut stayed black, for the log. */
    private final long[] black = new long[shots.length];

    /** {@code lead}: milliseconds between asking for the sound and hearing it. {@code wait}: the words when the start takes long. */
    Trailer(@Nonnull Place[] places, @Nonnull List<Supplier<FilmPage.Sign>> signs, @Nonnull List<TrailerPlan.Line> lines, @Nonnull String sound, long lead, @Nonnull String wait) {
        this.places = places;
        this.signs = signs;
        this.lines = lines;
        this.sound = sound;
        this.lead = lead;
        this.wait = new FilmPage.Words("", wait, "");
    }

    void step(Films.Film f, PlayerRef p, Ref<EntityStore> ref, Store<EntityStore> store, long now) {
        if (zero == 0) {
            before(f, p, ref, store, now);
            return;
        }
        double t = (now - zero) / 1000.0;
        if (t >= TrailerPlan.END) {
            Films.homeward(f, p, ref, store, now);
            return;
        }
        int i = TrailerPlan.cutAt(t);
        if (i < 0) {   // the last screen covers everything: on their way back meanwhile
            if (!home) {
                home = true;
                Films.weather(f, p, ref, store, null);
                Films.sit(f, p, store, ref, null, now);
                release();
                report(p);
            }
            Films.show(f, p, FilmPage.BLACK, new FilmPage.Words("", "", "", null, true));
            return;
        }
        TrailerPlan.Cut c = TrailerPlan.CUTS.get(i);
        double late = t - c.at();
        if (i != cut) {
            boolean far = cut < 0 || !places[i].id().equals(places[cut].id());
            cut = i;
            rolled = opened = 0;
            sign = null;
            Films.show(f, p, FilmPage.BLACK, words(t));
            if (far) Films.sit(f, p, store, ref, seat(i), now);
            Films.sky(f, p, store, c.hour());
            Films.weather(f, p, ref, store, c.weather());
        }
        Films.hold(f, p, ref, store, now);
        prepare(i);
        if (rolled == 0 && (shots[i] != null || late > LATE)) {
            if (shots[i] == null) plan(i);
            Films.camera(p, FilmShots.after(shots[i], late));
            rolled = now;
        }
        if (opened == 0 && rolled > 0 && now - rolled >= CAMERA_MS && (late > LATE || there(store, ref, i))) {
            opened = now;
            black[i] = now - zero - (long) (c.at() * 1000);
            sign = signs.get(i) == null ? null : signs.get(i).get();
        }
        long close = (long) ((c.until() - t) * 1000) / STEP_MS;
        int dark = opened == 0 ? FilmPage.BLACK : (int) Math.max(0, FilmPage.BLACK - 1 - Math.min((now - opened) / STEP_MS, close));
        Films.show(f, p, dark, words(t));
    }

    /** In the black: the lobby's land, the first camera, and the game's music fading away. Then sound and picture start together. */
    private void before(Films.Film f, PlayerRef p, Ref<EntityStore> ref, Store<EntityStore> store, long now) {
        long in = now - f.since;
        if (!begun) {
            begun = true;
            world = f.world;
            IslandMusic.film(p, f.world, SILENCE);
            ChunkTracker tracker = store.getComponent(ref, ChunkTracker.getComponentType());
            if (tracker != null) {
                usual = tracker.getMaxSectionsPerSecond();
                tracker.setMaxSectionsPerSecond(Math.max(usual, SECTIONS));
            }
            Films.sit(f, p, store, ref, seat(0), now);
        }
        Films.hold(f, p, ref, store, now);
        prepare(0);
        boolean ready = shots[0] != null && there(store, ref, 0);
        Films.show(f, p, FilmPage.BLACK, in > 1_500 && !ready ? wait : FilmPage.Words.NONE);
        if (in < BEFORE_MS || !ready && in < WAIT_MS) return;
        if (shots[0] == null) plan(0);
        IslandMusic.film(p, f.world, sound);
        zero = now + lead;
    }

    private FilmPage.Words words(double t) {
        TrailerPlan.Line l = TrailerPlan.lineAt(lines, t);
        return new FilmPage.Words("", l == null ? "" : l.one(), l == null ? "" : l.two(), sign, false);
    }

    // ------------------------------------------------------------------ the land

    /** Holds the land of this place and the next ones, lets go of what isn't needed soon, and plans one camera per tick. */
    private void prepare(int from) {
        List<String> soon = new ArrayList<>();
        for (int i = from; i < places.length && soon.size() <= AHEAD; i++) if (!soon.contains(places[i].id())) soon.add(places[i].id());
        for (String id : new HashSet<>(lands.keySet())) if (!soon.contains(id)) KeepLoaded.release(lands.remove(id).owner);
        for (String id : soon) {   // one place after the other, the nearest first
            Place at = null;
            for (int i = from; at == null; i++) if (places[i].id().equals(id)) at = places[i];
            if (!load(world, at, lands.computeIfAbsent(id, k -> new Land()))) break;
        }
        for (int i = from; i < places.length; i++) {
            Land l = lands.get(places[i].id());
            if (shots[i] != null || l == null || !l.ready) continue;
            plan(i);
            return;
        }
    }

    /** True once the land of a place is there. */
    private static boolean load(World world, Place at, Land l) {
        if (l.ready) return true;
        int side = HOLD * 2 / 32 + 1, high = UP * 2 / 32 + 1, all = side * side * high;
        for (int n = 0; n < PER_TICK && l.asked < all; n++, l.asked++) {
            int dx = l.asked / high % side, dz = l.asked / high / side, dy = l.asked % high;
            KeepLoaded.also(l.owner, world, (int) at.at()[0] - HOLD + dx * 32, (int) at.at()[1] - UP + dy * 32, (int) at.at()[2] - HOLD + dz * 32);
        }
        if (l.asked < all) return false;
        l.asked++;
        if ((l.asked - all) % 4 != 1) return false;   // looking costs something too: every fourth tick
        int x = (int) at.at()[0], y = (int) at.at()[1], z = (int) at.at()[2];
        l.ready = PortalFrames.ensureLoaded(world.getChunkStore(), x - HOLD, y - UP, z - HOLD, x + HOLD, y + UP, z + HOLD);
        if (l.ready) l.ground = new WorldGround(world.getChunkStore());
        return l.ready;
    }

    private void plan(int i) {
        Place at = places[i];
        Land l = lands.get(at.id());
        FilmShots.Ground g = l != null && l.ready ? l.ground : new WorldGround(world.getChunkStore());
        shots[i] = TrailerPlan.shot(TrailerPlan.CUTS.get(i), g, at.at(), at.width(), side(at, i));
        needs[i] = needs(g, shots[i], at);
    }

    private static double side(Place at, int cut) {
        return Math.floorMod(at.luck(), 360) * Math.PI / 180 + cut * 2.4;
    }

    /** The sections with the ground around what a shot looks at: these have to be with the player before the black goes. */
    private static int[][] needs(FilmShots.Ground g, FilmShots.Shot shot, Place at) {
        FilmShots.Key k = shot.keys().get(shot.keys().size() / 2);
        boolean sky = shot.what() == FilmShots.What.SKY;
        double x = sky ? at.at()[0] : k.lookX(), z = sky ? at.at()[2] : k.lookZ();
        List<int[]> out = new ArrayList<>();
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            int bx = (int) Math.floor(x) + dx * 32, bz = (int) Math.floor(z) + dz * 32, top = g.top(bx, bz);
            if (top != FilmShots.Ground.NONE) out.add(new int[]{bx >> 5, top >> 5, bz >> 5});
        }
        return out.toArray(new int[0][]);
    }

    private boolean there(Store<EntityStore> store, Ref<EntityStore> ref, int i) {
        if (!Films.near(store, ref, places[i].at())) return false;
        ChunkTracker t = store.getComponent(ref, ChunkTracker.getComponentType());
        if (t == null) return true;
        int sent = 0;
        for (int[] n : needs[i]) if (t.isLoaded(n[0], n[1], n[2])) sent++;
        return sent >= needs[i].length * 0.9;
    }

    /** The invisible seat, over the landing spot, where no camera of this place sees the player (Pull #56). */
    private Vector3d seat(int from) {
        double[] at = places[from].at();
        List<FilmShots.Shot> here = new ArrayList<>();
        for (int i = from; i < places.length && places[i].id().equals(places[from].id()); i++) {
            if (shots[i] == null) return FilmMaker.above(at);   // not planned yet: high enough for nearly all of them
            here.add(shots[i]);
        }
        return new Vector3d(at[0], at[1] + FilmShots.unseen(here, at[0], at[1], at[2]), at[2]);
    }

    // ------------------------------------------------------------------ the end

    boolean sentHome() {
        return home;
    }

    /** The sound, the land and the speed as they were. Also on Skip, and when something else moves the player. */
    void stop(PlayerRef p, Ref<EntityStore> ref, Store<EntityStore> store) {
        release();
        if (over) return;
        over = true;
        IslandMusic.film(p, store.getExternalData().getWorld(), null);
        ChunkTracker t = store.getComponent(ref, ChunkTracker.getComponentType());
        if (t != null && usual > 0) t.setMaxSectionsPerSecond(usual);
    }

    void release() {
        for (Land l : lands.values()) KeepLoaded.release(l.owner);
        lands.clear();
    }

    private void report(PlayerRef p) {
        long most = 0;
        for (long b : black) most = Math.max(most, b);
        com.hypixel.hytale.logger.HytaleLogger.getLogger().at(java.util.logging.Level.INFO).log("[SkyIslands] The trailer played for " + p.getUsername() + "; black at each cut, in ms: "
                + java.util.Arrays.toString(black) + ", the longest " + most);
    }

    // ------------------------------------------------------------------ for staff and tests

    /** World thread. Loads and plans everything without a player; true when done or out of tries. Then {@link #measured} says what came out. */
    boolean rehearse(World w, long[] nanos) {
        world = w;
        for (int i = 0; i < places.length; i++) {
            if (shots[i] != null) continue;
            Land l = lands.computeIfAbsent(places[i].id(), k -> new Land());
            if (!load(w, places[i], l)) return false;
            long t = System.nanoTime();
            plan(i);
            nanos[i] = System.nanoTime() - t;
            Set<String> later = new HashSet<>();
            for (int k = i + 1; k < places.length; k++) later.add(places[k].id());
            for (int k = 0; k < shots[i].keys().size(); k++) {
                FilmShots.Key key = shots[i].keys().get(k);
                if (l.ground.top((int) Math.floor(key.x()), (int) Math.floor(key.z())) >= key.y()) black[i]++;
            }
            if (!later.contains(places[i].id())) KeepLoaded.release(lands.remove(places[i].id()).owner);
            return i == places.length - 1;
        }
        return true;
    }

    @Nullable
    String measured(long[] nanos) {
        StringBuilder out = new StringBuilder("Trailer:");
        for (int i = 0; i < shots.length; i++) {
            out.append(String.format(java.util.Locale.ROOT, " %.1f s %s %s %s", TrailerPlan.CUTS.get(i).at(), TrailerPlan.CUTS.get(i).move(), places[i].id(),
                    shots[i] == null ? "NO LAND" : shots[i].what() + String.format(java.util.Locale.ROOT, " %.1f ms, %d of land to send, under something %d;", nanos[i] / 1e6, needs[i].length, black[i])));
        }
        return out.toString();
    }
}
