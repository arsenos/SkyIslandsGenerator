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
 * ~40 blocks away with the chest (a non-pickup chest item entity kept under it every tick), hovers in
 * front of the player, drops it, and flies off. The chest block then appears where it landed.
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
    private static final long FLY_IN_MS = 3_500;
    private static final long HOVER_MS = 900;
    private static final long DROP_MS = 700;
    private static final long FLY_OFF_MS = 3_500;
    private static final long HARD_DEADLINE_MS = 8_000;  // from arrival: chest must exist by then
    private static final double START_DIST = 40;
    private static final double START_HEIGHT = 18;
    private static final double HOVER_HEIGHT = 6;
    private static final double CARRY_BELOW = 0.5;

    private enum Phase { WAIT, FLY_IN, HOVER, DROP, FLY_OFF, DONE }

    private final World world;
    private final IslandPlot plot;
    private final long startedAt = System.currentTimeMillis();
    private ScheduledFuture<?> task;
    private Phase phase = Phase.WAIT;
    private long phaseAt;
    private long arrivedAt;
    private int[] spot;
    private double dirX, dirZ;
    private Vector3d start, hover, leave;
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
                    double f = Math.min(1, t / (double) FLY_IN_MS);
                    double e = 1 - (1 - f) * (1 - f); // ease out
                    Vector3d p = lerp(start, hover, e);
                    p.y += Math.sin(f * Math.PI) * 2; // slight swoop
                    moveBird(store, p, hover.x - start.x, hover.z - start.z);
                    carry(store, p);
                    if (f >= 1) next(Phase.HOVER, now);
                }
                case HOVER -> {
                    Vector3d p = new Vector3d(hover.x, hover.y + Math.sin(t / 150.0) * 0.4, hover.z);
                    moveBird(store, p, dirX, dirZ);
                    carry(store, p);
                    if (t >= HOVER_MS) next(Phase.DROP, now);
                }
                case DROP -> {
                    unmountItem(store);
                    double f = Math.min(1, t / (double) DROP_MS);
                    moveBird(store, hover, dirX, dirZ);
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
                    double f = Math.min(1, t / (double) FLY_OFF_MS);
                    moveBird(store, lerp(hover, leave, f * f), leave.x - hover.x, leave.z - hover.z);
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
        if (dx * dx + dz * dz > ARRIVE_RADIUS * ARRIVE_RADIUS || Math.abs(pp.y - sp[1]) > 12) return;

        // Arrived.
        arrivedAt = now;
        dirX = 0;
        dirZ = -1;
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
        double cx = spot[0] + 0.5, cz = spot[2] + 0.5;
        hover = new Vector3d(cx, spot[1] + HOVER_HEIGHT, cz);
        // Comes in from beyond the chest (in the player's view), leaves to the side and up.
        start = new Vector3d(cx + dirX * START_DIST, spot[1] + START_HEIGHT, cz + dirZ * START_DIST);
        leave = new Vector3d(cx - dirZ * START_DIST, spot[1] + START_HEIGHT + 10, cz + dirX * START_DIST);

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

    private static Vector3d lerp(Vector3d a, Vector3d b, double f) {
        return new Vector3d(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f, a.z + (b.z - a.z) * f);
    }
}
