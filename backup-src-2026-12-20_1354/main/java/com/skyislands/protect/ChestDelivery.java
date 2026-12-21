package com.skyislands.protect;

import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.MovementControllerType;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemPhysicsComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.skyislands.grid.IslandPlot;
import com.skyislands.worldgen.ShaperCache;
import org.joml.Vector3d;
import org.joml.Vector3f;

import javax.annotation.Nonnull;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Starter chest delivery: once the owner stands on their new island, a pterodactyl flies in from
 * ~80 blocks out (high, from the open-sky side the player faces) with the chest (a non-pickup chest
 * item entity kept under it every tick), following a path planned against world blocks (straight if
 * clear, else another direction, else climbing over obstacles), hovers in clear air in front of the
 * player, drops it, and flies off the same way. The chest block then appears where it landed.
 * Any failure places the chest directly; the chest is always placed at most ~8 s after arrival.
 * All state is touched on the world thread only.
 */
public final class ChestDelivery {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();

    private static final String ROLE = "Pterodactyl";
    /** Faster than the world tick so every world tick sees a fresh, wall-clock-exact path point. */
    private static final long TICK_MS = 15;
    /** Attach the carried chest to the bird as a passenger, so the client glues it to the bird. */
    private static final boolean MOUNT_CHEST = true;
    /** Plot ids with a delivery in progress (one per island). */
    private static final Set<String> ACTIVE = ConcurrentHashMap.newKeySet();
    private static final double ARRIVE_RADIUS = 24;      // player counts as "on the island" within this of spawn
    private static final long WAIT_FOR_PLAYER_MS = 180_000; // then place directly
    private static final long SETTLE_MS = 1_200;          // player must stay on the island this long first
    /** Fly-in directions stay within this of the player's view direction (never from the side/back). */
    private static final double[] FRONT_ANGLES_DEG = {0, 12, -12, 24, -24, 35, -35};
    /** Extra climb tried, in front, before cruising over obstacles. */
    private static final double[] START_CLIMB = {0, 14, 28, 42};
    private static final double FLY_SPEED = 16;          // blocks/s average along the planned path
    private static final long MIN_FLY_MS = 3_500;
    private static final long MAX_FLY_MS = 6_500;
    private static final long HOVER_MS = 900;
    private static final long DROP_MS = 700;
    private static final long HARD_DEADLINE_MS = 12_000; // from arrival: chest must exist by then
    private static final double START_DIST = 80;         // first appears this far out (shortened if unloaded)
    private static final double MIN_START_DIST = 40;
    private static final double START_HEIGHT = 24;       // above the hover point
    private static final double LEAVE_DIST = 70;
    private static final double LEAVE_HEIGHT = 30;
    private static final double HOVER_HEIGHT = 6;
    private static final double CARRY_BELOW = 0.8;
    /** Bird body clearance probes (dx, dy, dz) around its position; dy -1 covers the carried chest. */
    private static final double[][] BODY = {
            {0, 0, 0}, {0, 1, 0}, {0, -1, 0}, {1.5, 0, 0}, {-1.5, 0, 0}, {0, 0, 1.5}, {0, 0, -1.5}
    };

    private enum Phase { WAIT, FLY_IN, HOVER, DROP, FLY_OFF, DONE }

    private final World world;
    private final IslandPlot plot;
    private final long startedAt = System.currentTimeMillis();
    private ScheduledFuture<?> task;
    private Phase phase = Phase.WAIT;
    private long phaseAt;
    private long arrivedAt;
    private long seenAt;
    private int[] spot;
    private double dirX, dirZ;
    private Vector3d start, hover;
    private Path inPath, outPath;
    private long flyInMs, flyOffMs;
    private double[] hoverFace = {0, 1};
    private Ref<EntityStore> bird;
    private Ref<EntityStore> item;
    private boolean chestDone;

    private ChestDelivery(World world, IslandPlot plot) {
        this.world = world;
        this.plot = plot;
    }

    /** Call instead of StarterChest.place when an island finishes building. Any thread. */
    public static void start(@Nonnull World world, @Nonnull IslandPlot plot) {
        if (!StarterChest.needsChest(plot)) return;
        if (!ACTIVE.add(plot.id())) return; // already on its way
        ChestDelivery d = new ChestDelivery(world, plot);
        try {
            d.task = HytaleServer.get().getTaskScheduler().scheduleAtFixedRate(d::post, TICK_MS, TICK_MS,
                    TimeUnit.MILLISECONDS);
        } catch (RuntimeException | LinkageError e) {
            ACTIVE.remove(plot.id());
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Chest delivery could not start; placing directly");
            world.execute(() -> StarterChest.place(world, plot));
        }
    }

    /**
     * Call when the owner joins (e.g. PlayerReadyEvent, after resumeBuildIfNeeded). If the island is
     * built but never got its starter chest (server restarted mid-delivery), starts the delivery again.
     * Unbuilt islands are skipped: their build completion calls start(). Any thread; never throws.
     */
    public static void resumeIfPending(@Nonnull World world, @Nonnull IslandPlot plot) {
        try {
            if (plot.built() && StarterChest.needsChest(plot)) {
                LOG.at(Level.INFO).log("[SkyIslands] Resuming starter chest delivery for " + plot.id());
                start(world, plot);
            }
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not resume chest delivery for " + plot.id());
        }
    }

    private void post() {
        try {
            world.execute(this::step);
        } catch (RuntimeException e) {
            cancel(); // world gone
        }
    }

    private void step() {
        if (phase == Phase.DONE) return;
        long now = System.currentTimeMillis();
        try {
            if (phase == Phase.WAIT) {
                waitForPlayer(now);
                return;
            }
            if (!chestDone && now - arrivedAt > HARD_DEADLINE_MS) {
                LOG.at(Level.INFO).log("[SkyIslands] Chest delivery for " + plot.id() + " overran; placing chest");
                placeChest();
            }
            Store<EntityStore> store = world.getEntityStore().getStore();
            long t = now - phaseAt;
            switch (phase) {
                case FLY_IN -> {
                    double f = Math.min(1, t / (double) flyInMs);
                    double s = inPath.length * Math.sin(f * Math.PI / 2); // ease out
                    Vector3d p = inPath.at(s);
                    double[] h = inPath.heading(s, dirX, dirZ);
                    moveBird(store, p, h[0], h[1]);
                    carry(store, p);
                    if (f >= 1) next(Phase.HOVER, now);
                }
                case HOVER -> {
                    Vector3d p = new Vector3d(hover.x, hover.y + Math.sin(t / 150.0) * 0.4, hover.z);
                    moveBird(store, p, hoverFace[0], hoverFace[1]);
                    carry(store, p);
                    if (t >= HOVER_MS) next(Phase.DROP, now);
                }
                case DROP -> {
                    unmountItem(store);
                    double f = Math.min(1, t / (double) DROP_MS);
                    moveBird(store, hover, hoverFace[0], hoverFace[1]);
                    double topY = hover.y - CARRY_BELOW;
                    double groundY = spot[1] + 0.1;
                    setPos(store, item, new Vector3d(spot[0] + 0.5, topY + (groundY - topY) * f * f, spot[2] + 0.5));
                    if (f >= 1) {
                        removeItem(store);
                        placeChest();
                        next(Phase.FLY_OFF, now);
                    }
                }
                case FLY_OFF -> {
                    double f = Math.min(1, t / (double) flyOffMs);
                    double s = outPath.length * f * f; // ease in
                    double[] h = outPath.heading(s, dirX, dirZ);
                    moveBird(store, outPath.at(s), h[0], h[1]);
                    if (f >= 1) finish();
                }
                default -> {
                }
            }
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Chest delivery failed for " + plot.id()
                    + "; placing chest directly");
            placeChest();
            finish();
        }
    }

    private void waitForPlayer(long now) {
        if (!StarterChest.needsChest(plot)) {
            finish();
            return;
        }
        if (now - startedAt > WAIT_FOR_PLAYER_MS) {
            LOG.at(Level.INFO).log("[SkyIslands] Owner of " + plot.id() + " didn't arrive; placing starter chest");
            placeChest();
            finish();
            return;
        }
        PlayerRef owner;
        try {
            owner = Universe.get().getPlayer(UUID.fromString(plot.ownerUuid()));
        } catch (IllegalArgumentException e) {
            owner = null;
        }
        if (owner == null) return;
        Ref<EntityStore> pref = owner.getReference();
        Store<EntityStore> store = world.getEntityStore().getStore();
        if (pref == null || !pref.isValid() || pref.getStore() != store) return;
        TransformComponent tc = store.getComponent(pref, TransformComponent.getComponentType());
        if (tc == null) return;
        Vector3d pp = new Vector3d(tc.getPosition());
        double[] sp = ShaperCache.get(plot).spawnPoint();
        double dx = pp.x - sp[0], dz = pp.z - sp[2];
        if (dx * dx + dz * dz > ARRIVE_RADIUS * ARRIVE_RADIUS || Math.abs(pp.y - sp[1]) > 12) {
            seenAt = 0;
            return;
        }
        // Let the spawn teleport (position + view yaw) settle on the client before reading where the
        // player looks, so the bird really comes from in front of them.
        if (seenAt == 0) {
            seenAt = now;
            return;
        }
        if (now - seenAt < SETTLE_MS) return;

        // Arrived.
        arrivedAt = now;
        double[] open = StarterChest.openViewDirection(plot);
        dirX = open[0];
        dirZ = open[1];
        HeadRotation hr = store.getComponent(pref, HeadRotation.getComponentType());
        if (hr != null) {
            Vector3d d = hr.getDirection();
            if (d != null && d.x * d.x + d.z * d.z > 1e-4) {
                double l = Math.sqrt(d.x * d.x + d.z * d.z);
                dirX = d.x / l;
                dirZ = d.z / l;
            }
        }
        spot = StarterChest.findSpotNear(world, plot, pp.x, pp.y, pp.z, dirX, dirZ);
        if (spot == null) {
            placeChest(); // falls back to the spot near spawn
            finish();
            return;
        }
        hover = pickHover();
        // Comes in from far out in the player's view (open sky side), avoiding blocks; leaves sideways and up.
        inPath = planIn();
        start = inPath.pts[0];
        hoverFace = inPath.heading(inPath.length, -dirX, -dirZ); // keeps facing the way it flew in (toward the player)
        outPath = planOut();
        flyInMs = Math.clamp((long) (inPath.length / FLY_SPEED * 1000), MIN_FLY_MS, MAX_FLY_MS);
        flyOffMs = Math.clamp((long) (outPath.length / FLY_SPEED * 1000), MIN_FLY_MS, MAX_FLY_MS);

        var pair = NPCPlugin.get().spawnNPC(store, ROLE, null, start, Rotation3f.ZERO);
        if (pair == null || pair.first() == null || !pair.first().isValid()) {
            LOG.at(Level.INFO).log("[SkyIslands] Could not spawn " + ROLE + " for chest delivery; placing directly");
            placeChest();
            finish();
            return;
        }
        bird = pair.first();
        spawnCarriedItem(store);
        next(Phase.FLY_IN, now);
        LOG.at(Level.INFO).log("[SkyIslands] Starter chest delivery for " + plot.id() + " to "
                + spot[0] + "," + spot[1] + "," + spot[2]);
    }

    /** The visible "carried" chest: a chest item entity nobody can pick up. Optional. */
    private void spawnCarriedItem(Store<EntityStore> store) {
        try {
            String name = StarterChest.chestBlockName();
            var items = Item.getAssetMap();
            if (name == null || items == null || items.getAsset(name) == null) return;
            Vector3d p = new Vector3d(start.x, start.y - CARRY_BELOW, start.z);
            Holder<EntityStore> h = ItemComponent.generateItemDrop(store, new ItemStack(name, 1), p,
                    Rotation3f.ZERO, 0f, 0f, 0f);
            if (h == null) return;
            h.putComponent(PreventPickup.getComponentType(), PreventPickup.INSTANCE);
            ItemComponent ic = h.getComponent(ItemComponent.getComponentType());
            if (ic != null) ic.setPickupDelay(9999f);
            // No item physics: gravity between our position updates made the chest sag and snap back.
            try {
                h.tryRemoveComponent(ItemPhysicsComponent.getComponentType());
                Velocity v = h.getComponent(Velocity.getComponentType());
                if (v != null) v.setZero();
            } catch (RuntimeException | LinkageError ignored) {
                // cosmetic
            }
            item = store.addEntity(h, AddReason.SPAWN);
            mountItem(store);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.INFO).log("[SkyIslands] Chest delivery: no carried chest item (" + e + ")");
            item = null;
        }
    }

    private boolean mounted;

    /**
     * Makes the chest a passenger of the bird (MountedComponent): the client then renders it attached
     * under the bird every frame instead of interpolating two separately-sent positions. We keep
     * setting its server position too, so it is correct even if the client ignores the mount.
     */
    private void mountItem(Store<EntityStore> store) {
        if (!MOUNT_CHEST || item == null || !item.isValid() || bird == null || !bird.isValid()) return;
        try {
            var type = MountedComponent.getComponentType();
            if (type == null) return;
            store.putComponent(item, type, MountedComponent.forEntity(bird, 1, null,
                    new Vector3f(0f, (float) -CARRY_BELOW, 0f), MovementControllerType.Passenger));
            mounted = true;
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.INFO).log("[SkyIslands] Chest delivery: could not attach chest to bird (" + e + ")");
            mounted = false;
        }
    }

    private void unmountItem(Store<EntityStore> store) {
        if (!mounted) return;
        mounted = false;
        try {
            if (item != null && item.isValid()) store.tryRemoveComponent(item, MountedComponent.getComponentType());
        } catch (RuntimeException | LinkageError ignored) {
            // removing the entity later detaches it anyway
        }
    }

    private void moveBird(Store<EntityStore> store, Vector3d p, double fx, double fz) {
        if (bird == null || !bird.isValid()) return;
        TransformComponent tc = store.getComponent(bird, TransformComponent.getComponentType());
        if (tc == null) return;
        tc.setPosition(p);
        if (fx * fx + fz * fz > 1e-6) {
            try {
                tc.setRotation(Rotation3f.lookAt(fx, 0, fz));
            } catch (RuntimeException ignored) {
                // rotation is cosmetic
            }
        }
    }

    private void carry(Store<EntityStore> store, Vector3d birdPos) {
        setPos(store, item, new Vector3d(birdPos.x, birdPos.y - CARRY_BELOW, birdPos.z));
    }

    private static void setPos(Store<EntityStore> store, Ref<EntityStore> ref, Vector3d p) {
        if (ref == null || !ref.isValid()) return;
        TransformComponent tc = store.getComponent(ref, TransformComponent.getComponentType());
        if (tc != null) tc.setPosition(p);
        try {
            Velocity v = store.getComponent(ref, Velocity.getComponentType());
            if (v != null) v.setZero(); // nothing may drift it between our updates
        } catch (RuntimeException | LinkageError ignored) {
            // cosmetic
        }
    }

    private void next(Phase p, long now) {
        phase = p;
        phaseAt = now;
    }

    /** Places the chest once: at the delivery spot if there is one, else near spawn. Never throws. */
    private void placeChest() {
        if (chestDone) return;
        chestDone = true;
        try {
            boolean ok = spot != null && StarterChest.placeAt(world, plot, spot);
            if (!ok) StarterChest.place(world, plot);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Starter chest placement failed for " + plot.id());
            try {
                StarterChest.place(world, plot);
            } catch (RuntimeException | LinkageError ignored) {
                // logged above
            }
        }
    }

    private void removeItem(Store<EntityStore> store) {
        try {
            if (item != null && item.isValid()) store.removeEntity(item, RemoveReason.REMOVE);
        } catch (RuntimeException ignored) {
            // already gone
        }
        item = null;
    }

    private void finish() {
        phase = Phase.DONE;
        try {
            Store<EntityStore> store = world.getEntityStore().getStore();
            removeItem(store);
            if (bird != null && bird.isValid()) store.removeEntity(bird, RemoveReason.REMOVE);
        } catch (RuntimeException ignored) {
            // world shutting down
        }
        bird = null;
        cancel();
    }

    private void cancel() {
        ScheduledFuture<?> t = task;
        if (t != null) t.cancel(false);
        ACTIVE.remove(plot.id());
    }

    // ---------------------------------------------------------------- path planning (world thread)

    /** True if (x, y, z) is a solid block. Unloaded sections count as open air (they are far out in the sky). */
    private boolean solid(double x, double y, double z) {
        return StarterChest.blockIdAt(world, (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z)) > 0;
    }

    /** True if the bird's body (and the carried chest under it) fits at p. */
    private boolean bodyClear(Vector3d p) {
        for (double[] o : BODY) {
            if (solid(p.x + o[0], p.y + o[1], p.z + o[2])) return false;
        }
        return true;
    }

    /** Look-ahead along a straight segment, every 0.75 blocks. */
    private boolean segmentClear(Vector3d a, Vector3d b) {
        double len = a.distance(b);
        int n = Math.max(1, (int) Math.ceil(len / 0.75));
        for (int i = 0; i <= n; i++) {
            if (!bodyClear(lerp(a, b, i / (double) n))) return false;
        }
        return true;
    }

    private boolean pathClear(Vector3d... pts) {
        for (int i = 0; i + 1 < pts.length; i++) {
            if (!segmentClear(pts[i], pts[i + 1])) return false;
        }
        return true;
    }

    /**
     * Hover point above the chest spot in clear air: the drop column from the spot up must be free
     * (the chest falls straight down), and the bird's body must fit. Lowers under an overhang, never
     * below 3 blocks above the spot.
     */
    private Vector3d pickHover() {
        double cx = spot[0] + 0.5, cz = spot[2] + 0.5;
        double top = spot[1] + HOVER_HEIGHT;
        for (int y = spot[1] + 1; y <= spot[1] + HOVER_HEIGHT + 1; y++) {
            if (solid(cx, y, cz)) {
                top = Math.max(spot[1] + 3, y - 1.5);
                break;
            }
        }
        for (double y = top; y >= spot[1] + 3; y -= 0.5) {
            Vector3d p = new Vector3d(cx, y, cz);
            if (bodyClear(p)) return p;
        }
        return new Vector3d(cx, top, cz);
    }

    /** Candidate horizontal directions: (fx, fz) first, then alternating ±22.5° steps around it. */
    private static double[][] fan(double fx, double fz) {
        double base = Math.atan2(fx, fz);
        double[][] out = new double[16][];
        out[0] = new double[]{Math.sin(base), Math.cos(base)};
        int k = 1;
        for (int step = 1; step <= 8 && k < 16; step++) {
            for (int sign : new int[]{1, -1}) {
                if (k >= 16) break;
                if (step == 8 && sign < 0) continue;
                double a = base + sign * step * Math.PI / 8;
                out[k++] = new double[]{Math.sin(a), Math.cos(a)};
            }
        }
        return out;
    }

    /** Horizontal directions within ±35° of (fx, fz), straight ahead first. */
    private static double[][] frontFan(double fx, double fz) {
        double base = Math.atan2(fx, fz);
        double[][] out = new double[FRONT_ANGLES_DEG.length][];
        for (int i = 0; i < out.length; i++) {
            double a = base + Math.toRadians(FRONT_ANGLES_DEG[i]);
            out[i] = new double[]{Math.sin(a), Math.cos(a)};
        }
        return out;
    }

    /** A point out along d from hover, as far as START_DIST but pulled in until its chunk is loaded. */
    private Vector3d farPoint(double[] d, double dist, double height) {
        for (double r = dist; r >= MIN_START_DIST; r -= 10) {
            Vector3d p = new Vector3d(hover.x + d[0] * r, hover.y + height, hover.z + d[1] * r);
            if (StarterChest.blockIdAt(world, (int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z)) >= 0) {
                return p;
            }
        }
        return new Vector3d(hover.x + d[0] * MIN_START_DIST, hover.y + height, hover.z + d[1] * MIN_START_DIST);
    }

    /** Highest solid block (+1) in the corridor between a and b (horizontal), scanning y in [lo, hi]. */
    private double obstacleTop(Vector3d a, Vector3d b, int lo, int hi) {
        double dx = b.x - a.x, dz = b.z - a.z;
        double len = Math.max(1e-6, Math.sqrt(dx * dx + dz * dz));
        double sx = -dz / len, sz = dx / len;
        double best = lo;
        int n = (int) Math.ceil(len);
        for (int i = 0; i <= n; i++) {
            double f = i / (double) n;
            for (double lat = -1.5; lat <= 1.5; lat += 1.5) {
                double x = a.x + dx * f + sx * lat, z = a.z + dz * f + sz * lat;
                for (int y = hi; y > best; y--) {
                    if (solid(x, y, z)) {
                        best = y + 1;
                        break;
                    }
                }
            }
        }
        return best;
    }

    /**
     * Fly-in path: a straight descent from far out in the player's view if it is clear; otherwise the
     * clear direction nearest to it; otherwise cruise in above the highest obstacle, then drop down
     * vertically onto the hover point.
     */
    private Path planIn() {
        double[][] dirs = frontFan(dirX, dirZ);
        // Prefer climbing higher straight in front over turning; never leave the ±35° front cone.
        for (double climb : START_CLIMB) {
            for (double[] d : dirs) {
                Vector3d s = farPoint(d, START_DIST, START_HEIGHT + climb);
                if (pathClear(s, hover)) return new Path(s, hover);
            }
        }
        for (double[] d : dirs) {
            Vector3d s = farPoint(d, START_DIST, START_HEIGHT);
            Path p = cruise(s, hover);
            if (pathClear(p.pts)) return p;
        }
        return cruise(farPoint(dirs[0], START_DIST, START_HEIGHT), hover);
    }

    /** Leave path: up and away to the side (falling back to other directions), climbing over anything. */
    private Path planOut() {
        double[][] dirs = fan(-dirZ, dirX);
        for (double[] d : dirs) {
            Vector3d e = farPoint(d, LEAVE_DIST, LEAVE_HEIGHT);
            if (pathClear(hover, e)) return new Path(hover, e);
        }
        for (double[] d : dirs) {
            Vector3d e = farPoint(d, LEAVE_DIST, LEAVE_HEIGHT);
            Path p = cruise(e, hover).reversed();
            if (pathClear(p.pts)) return p;
        }
        return cruise(farPoint(dirs[0], LEAVE_DIST, LEAVE_HEIGHT), hover).reversed();
    }

    /** far -> (far at cruise height) -> above hover at cruise height -> hover. */
    private Path cruise(Vector3d far, Vector3d near) {
        int lo = (int) Math.floor(near.y);
        double top = obstacleTop(far, near, lo, lo + 70);
        double cy = Math.max(Math.max(far.y, near.y + 4), top + 4);
        Vector3d a = new Vector3d(far.x, cy, far.z);
        Vector3d b = new Vector3d(near.x, cy, near.z);
        return far.y >= cy - 0.01 ? new Path(a, b, near) : new Path(far, a, b, near);
    }

    /** A polyline walked by arc length. */
    private static final class Path {
        final Vector3d[] pts;
        final double[] cum;
        final double length;

        Path(Vector3d... pts) {
            this.pts = pts;
            this.cum = new double[pts.length];
            for (int i = 1; i < pts.length; i++) cum[i] = cum[i - 1] + pts[i - 1].distance(pts[i]);
            this.length = Math.max(1e-6, cum[pts.length - 1]);
        }

        Path reversed() {
            Vector3d[] r = new Vector3d[pts.length];
            for (int i = 0; i < pts.length; i++) r[i] = pts[pts.length - 1 - i];
            return new Path(r);
        }

        private int seg(double s) {
            for (int i = 1; i < pts.length; i++) if (s <= cum[i]) return i;
            return pts.length - 1;
        }

        Vector3d at(double s) {
            s = Math.clamp(s, 0, length);
            int i = seg(s);
            double segLen = cum[i] - cum[i - 1];
            double f = segLen < 1e-9 ? 1 : (s - cum[i - 1]) / segLen;
            return lerp(pts[i - 1], pts[i], f);
        }

        /** Horizontal travel direction at s; keeps (fx, fz) on vertical segments. */
        double[] heading(double s, double fx, double fz) {
            int i = seg(Math.clamp(s, 0, length));
            double dx = pts[i].x - pts[i - 1].x, dz = pts[i].z - pts[i - 1].z;
            if (dx * dx + dz * dz < 1e-4) {
                // vertical leg: face along the next/previous horizontal leg
                for (int j = 1; j < pts.length; j++) {
                    double ex = pts[j].x - pts[j - 1].x, ez = pts[j].z - pts[j - 1].z;
                    if (ex * ex + ez * ez > 1e-4) return new double[]{ex, ez};
                }
                return new double[]{fx, fz};
            }
            return new double[]{dx, dz};
        }
    }

    private static Vector3d lerp(Vector3d a, Vector3d b, double f) {
        return new Vector3d(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f, a.z + (b.z - a.z) * f);
    }
}
