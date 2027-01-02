package com.skyislands.portals;

import com.google.gson.Gson;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.command.FrenchCommands;
import com.skyislands.film.Films;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistryHolder;
import com.skyislands.moderation.CommandText;
import com.skyislands.mounts.Mounts;
import com.skyislands.protect.IslandProtection;
import com.skyislands.ui.Sheet;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

/**
 * The World portal in the world (Pull #62): one on the server, put down by an admin with /iadmin worldportal. Who goes into the swirl lands in the survival world, and the
 * gate there brings them back to this portal. What stood in its place is written down first, so delete puts it back. The blocks are saved with the world; the models are
 * not: they come when a player is near.
 */
public final class WorldPortal {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final Gson GSON = new Gson();
    /** From the admin to the swirl, and from the ground to the walkway, in blocks. */
    static final int AHEAD = 54, UP = 16;
    private static final double SHOW = 180, HIDE = 220;
    /** A rider's mount goes home first; then they travel. */
    private static final long AFTER_MOUNT_MS = 1_000;

    /** The walkway's floor block under the swirl, and where it looks. {@code was}: what stood there before. */
    static final class Place {
        String world;
        int x, y, z, fx, fz;
        List<WorldPortalBlocks.Before> was;
    }

    private static final WorldPortalModels MODELS = new WorldPortalModels();
    private static final AtomicBoolean WAITS = new AtomicBoolean();
    private static final Set<UUID> GOING = ConcurrentHashMap.newKeySet(), CAME = ConcurrentHashMap.newKeySet();
    private static volatile Place place;
    private static World shownIn;
    private static Path file;
    private static boolean broken, warned;
    private static ScheduledExecutorService timer;

    private WorldPortal() {
    }

    public static synchronized void install(@Nonnull Path folder) {
        if (timer != null) return;
        file = folder.resolve("world-portal.json");
        if (Files.exists(file)) try {
            Place p = GSON.fromJson(Files.readString(file), Place.class);
            if (p == null || p.world == null || Math.abs(p.fx) + Math.abs(p.fz) != 1) throw new IOException("it is not complete");
            place = p;
        } catch (IOException | RuntimeException e) {
            broken = true;   // never written over: it knows what stood there
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] world-portal.json can't be read: the World portal stays away until it is repaired");
        }
        timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-WorldPortal");
            t.setDaemon(true);
            return t;
        });
        timer.scheduleWithFixedDelay(WorldPortal::keep, 20, 2, TimeUnit.SECONDS);
    }

    public static synchronized void stop() {
        if (timer != null) timer.shutdownNow();
        timer = null;
    }

    private static void save(Place p) throws IOException {
        Path part = file.resolveSibling(file.getFileName() + ".part");
        Files.writeString(part, GSON.toJson(p));
        Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
    }

    /** Every two seconds: the models are there while somebody is near. */
    private static void keep() {
        Place p = place;
        if (p == null || !WAITS.compareAndSet(false, true)) return;
        World w = Universe.get().getWorld(p.world);
        if (w == null || !w.isAlive()) {
            WAITS.set(false);
            return;
        }
        try {
            w.execute(() -> {
                try {
                    if (place != p) return;
                    double near = Double.MAX_VALUE;
                    for (PlayerRef q : w.getPlayerRefs()) {
                        Vector3d at = q.getTransform().getPosition();
                        near = Math.min(near, Math.hypot(at.x - p.x, at.z - p.z));
                    }
                    Store<EntityStore> store = w.getEntityStore().getStore();
                    if (shownIn == w && near > HIDE) {
                        MODELS.hide(store);
                        shownIn = null;
                    } else if (near < SHOW && (shownIn != w || !MODELS.there()) && loaded(w, p.x, p.y, p.z)) {
                        MODELS.show(store, p.x, p.y, p.z, p.fx, p.fz, false);
                        shownIn = w;
                    }
                } catch (IOException | RuntimeException | LinkageError e) {
                    if (!warned) LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The World portal can't be shown (further errors hidden)");
                    warned = true;
                } finally {
                    WAITS.set(false);
                }
            });
        } catch (RuntimeException e) {
            WAITS.set(false);   // the world is closing
        }
    }

    private static boolean loaded(World w, int x, int y, int z) {
        return PortalFrames.ensureLoaded(w.getChunkStore(), x - 56, y - 17, z - 56, x + 56, Math.min(319, y + 52), z + 56);
    }

    // ------------------------------------------------------------------ travel

    /** Somebody is in the swirl of the open gate. World thread of the portal. */
    static void into(@Nonnull PlayerRef p) {
        UUID id = p.getUuid();
        if (Films.busy(id) || PortalService.resting(id) || !GOING.add(id)) return;
        if (!Mounts.dismiss(p)) {
            go(p);
            return;
        }
        ScheduledExecutorService t = timer;
        World w = Universe.get().getWorld(p.getWorldUuid());
        if (t == null || w == null) {
            GOING.remove(id);
            return;
        }
        t.schedule(() -> {
            try {
                w.execute(() -> go(p));
            } catch (RuntimeException e) {
                GOING.remove(id);   // the world is closing
            }
        }, AFTER_MOUNT_MS, TimeUnit.MILLISECONDS);
    }

    private static void go(PlayerRef p) {
        try {
            if (p.getReference() != null && p.getReference().isValid() && PortalService.visit(p)) CAME.add(p.getUuid());
        } finally {
            GOING.remove(p.getUuid());
        }
    }

    /** The way back out of the survival world: in front of the swirl, for who came through it. Null: to the old gate. */
    @Nullable
    static PortalService.Back back(@Nonnull PlayerRef p) {
        Place at = place;
        boolean came = CAME.remove(p.getUuid());
        if (at == null || !came && !com.skyislands.hub.Spots.lobbyMoved()) return null;
        World w = Universe.get().getWorld(at.world);
        if (w == null || !w.isAlive()) return null;
        return new PortalService.Back(w, spot(at, PortalGate.BACK_Z, 1));
    }

    /** A place on the portal's middle line, this far in front of the swirl, {@code up} above the walkway's floor block, looking away from the swirl. */
    private static Transform spot(Place p, double ahead, double up) {
        return new Transform(new Vector3d(p.x + 0.5 + p.fx * ahead, p.y + up + 0.05, p.z + 0.5 + p.fz * ahead), Rotation3f.lookAt(p.fx, 0.0, p.fz));
    }

    // ------------------------------------------------------------------ building (world thread)

    private static String put(World w, int x, int y, int z, int fx, int fz, boolean anyway) throws IOException {
        if (broken) return "world-portal.json can't be read. Repair it or move it away first, so the land under the old portal isn't forgotten.";
        if (place != null) return "There is a World portal already. Delete it first.";
        if (y < 17) return "Too low here for the World portal.";
        if (y > 260) return "Too high here for the World portal.";
        if (!loaded(w, x, y, z)) return "That spot isn't loaded yet. Try again in a moment.";
        var registry = IslandRegistryHolder.get();
        if (registry != null) for (int a = -28; a <= 28; a += 14) for (int b = -28; b <= 56; b += 14) {
            IslandPlot plot = new IslandProtection(registry).plotAt(x + a * fz + b * fx, z - a * fx + b * fz);
            if (plot != null && !plot.isStarter()) return "A player's island is in the way. Pick a spot on the lobby or in the open sky.";
        }
        ChunkStore cs = w.getChunkStore();
        int[] stands = anyway ? null : WorldPortalBlocks.inTheWay(cs, x, y, z, fx, fz);
        if (stands != null) return "Something stands in the way at " + stands[0] + ", " + stands[1] + ", " + stands[2] + ". Pick a free spot, or type: /iadmin worldportal place anyway";
        Place p = new Place();
        p.world = w.getName();
        p.x = x;
        p.y = y;
        p.z = z;
        p.fx = fx;
        p.fz = fz;
        p.was = WorldPortalBlocks.before(cs, x, y, z, fx, fz);
        if (p.was == null) return "That spot isn't loaded yet. Try again in a moment.";
        save(p);   // first what stood there, then the blocks
        place = p;
        WorldPortalBlocks.build(cs, x, y, z, fx, fz);
        MODELS.show(w.getEntityStore().getStore(), x, y, z, fx, fz, false);
        shownIn = w;
        return "The World portal stands. Walk up the stairs and it opens.";
    }

    private static String delete(World w) throws IOException {
        Place p = place;
        if (p == null) return "There is no World portal.";
        if (!p.world.equals(w.getName())) return "The World portal is in another world. Go there first.";
        if (!loaded(w, p.x, p.y, p.z)) return "That spot isn't loaded yet. Try again in a moment.";
        MODELS.hide(w.getEntityStore().getStore());
        shownIn = null;
        WorldPortalBlocks.remove(w.getChunkStore(), p.x, p.y, p.z, p.fx, p.fz);
        WorldPortalBlocks.restore(w.getChunkStore(), p.was == null ? List.of() : p.was);
        Files.move(file, file.resolveSibling("world-portal-removed.json"), StandardCopyOption.REPLACE_EXISTING);
        place = null;
        WorldPortalClock.hold(null);
        return "The World portal is gone. What was there before is back.";
    }

    private static String mend(World w) throws IOException {
        Place p = place;
        if (p == null) return "There is no World portal.";
        if (!p.world.equals(w.getName())) return "The World portal is in another world. Go there first.";
        if (!loaded(w, p.x, p.y, p.z)) return "That spot isn't loaded yet. Try again in a moment.";
        int n = WorldPortalBlocks.build(w.getChunkStore(), p.x, p.y, p.z, p.fx, p.fz);
        MODELS.show(w.getEntityStore().getStore(), p.x, p.y, p.z, p.fx, p.fz, false);
        shownIn = w;
        return n == 0 ? "Every block was right already." : "Mended.";
    }

    /** /iadmin worldportal: place, delete, mend, open, close, auto, home; alone: how it is. */
    public static final class Admin extends AbstractPlayerCommand {
        public Admin() {
            super("worldportal", "The World portal: put it down, take it away, open and close it");
            CommandText.allowExtraWords(this);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef me, @Nonnull World world) {
            if (!IslandProtection.isAdmin(me)) return;
            String[] typed = CommandText.rest(ctx, getName(), 0, "").strip().split("\\s+");
            String what = FrenchCommands.word(typed[0]).toLowerCase(Locale.ROOT), more = typed.length < 2 ? "" : FrenchCommands.word(typed[1]).toLowerCase(Locale.ROOT);
            Vector3d at = new Vector3d(me.getTransform().getPosition());
            HeadRotation head = store.getComponent(ref, HeadRotation.getComponentType());
            Vector3d d = head == null ? new Vector3d(0, 0, -1) : head.getDirection();
            int dx = Math.abs(d.x) > Math.abs(d.z) ? d.x > 0 ? 1 : -1 : 0, dz = dx != 0 ? 0 : d.z > 0 ? 1 : -1;
            world.execute(() -> {
                String said;
                try {
                    said = switch (what) {
                        case "" -> "";
                        case "place" -> !IslandService.isSkyWorld(world) ? "The World portal goes in the sky world."
                                : put(world, (int) Math.floor(at.x) + dx * AHEAD, (int) Math.floor(at.y + 0.01) - 1 + UP, (int) Math.floor(at.z) + dz * AHEAD, -dx, -dz, more.equals("anyway"));
                        case "delete" -> more.equals("yes") ? delete(world) : "Sure? It puts the old land back. Type: /iadmin worldportal delete yes";
                        case "mend" -> mend(world);
                        case "open", "close", "auto" -> {
                            WorldPortalClock.hold(what.equals("auto") ? null : what.equals("open"));
                            yield what.equals("auto") ? "It opens when somebody comes." : what.equals("open") ? "It stays open until you type auto." : "It stays closed until you type auto.";
                        }
                        case "home" -> home(me);
                        default -> "Type place, delete, mend, open, close, auto or home.";
                    };
                } catch (IOException | RuntimeException | LinkageError e) {
                    LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] /iadmin worldportal " + what + " failed");
                    said = "That didn't work. Try again.";
                }
                if (!what.isEmpty()) LOG.at(Level.INFO).log("[SkyIslands] " + me.getUsername() + " used /iadmin worldportal " + what + ": " + said);
                if (said != null) show(me, said);
            });
        }

        private static String home(PlayerRef me) {
            Place p = place;
            World w = p == null ? null : Universe.get().getWorld(p.world);
            if (w == null) return "There is no World portal.";
            IslandService.teleport(me, w, new Transform(new Vector3d(p.x + 0.5 + p.fx * 51, p.y - UP + 1.05, p.z + 0.5 + p.fz * 51), Rotation3f.lookAt(-p.fx, 0.0, -p.fz)));
            return null;   // they are on their way
        }

        private static void show(PlayerRef me, String said) {
            Place p = place;
            Sheet s = new Sheet("World portal").sign(Sheet.Sign.MAP);
            if (!said.isEmpty()) s.hint(said);
            else if (p == null) s.hint("It is 55 blocks wide and 66 high. Stand on flat ground and look where you want it: the stairs begin in front of you.");
            s.fact(Sheet.Sign.CHECK, "World portal", p == null ? "Not placed" : p.x + ", " + p.y + ", " + p.z);
            if (p != null) {
                Boolean held = WorldPortalClock.held();
                s.fact(Sheet.Sign.CHECK, "Gate", held == null ? "Opens when somebody comes" : held ? "Held open" : "Held closed");
                s.go("Take me there", "iadmin worldportal home");
            }
            s.open(me);
        }
    }
}
