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
import com.hypixel.hytale.server.core.Message;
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
import com.skyislands.grid.IslandPlot;
import com.skyislands.worldgen.ShaperCache;
import org.joml.Vector3d;
import org.joml.Vector3f;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Starter chest delivery: once the owner stands on their new island, a pterodactyl flies in from
 * ~80 blocks out (high, from the open-sky side the player faces) with the chest (a non-pickup chest
 * item entity held in its claws every tick), following a path planned against world blocks (straight
 * if clear, else another direction, else climbing over obstacles), hovers in clear air in front of the
 * player, drops it, and flies off sideways and up until it is a speck ~320 blocks away (pulled in to
 * loaded chunks). The chest block then appears where it landed.
 * Any failure places the chest directly; the chest is always placed at most ~12 s after arrival.
 * All state is touched on the world thread only.
 */
public final class ChestDelivery {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();

    private static final String ROLE = com.skyislands.util.SkyBirds.ROLE;
    /** A bird can never outlive this, whatever happens to its delivery (a held test bird stays up to 5 minutes). */
    private static final long BIRD_MAX_MS = 360_000;
    /**
     * Pull #17: the bird's own AI is switched off while it carries the chest, like the whales and balloons. Before, the
     * AI kept turning and tilting it between our own moves, so the chest never sat the same way twice.
     * /islandadmin pterofreeze switches it, in case the wings stop flapping without the AI.
     */
    private static volatile boolean freezeAi = true;
    /** Faster than the world tick so every world tick sees a fresh, wall-clock-exact path point. */
    private static final long TICK_MS = 15;
    /** Attach the carried chest to the bird as a passenger, so the client glues it to the bird. */
    private static final boolean MOUNT_CHEST = true;
    /** Plot ids with a delivery in progress (one per island). */
    private static final Set<String> ACTIVE = ConcurrentHashMap.newKeySet();
    private static final double ARRIVE_RADIUS = 24;      // player counts as "on the island" within this of spawn
    /** A player this far above the plaza (flight mode) still counts as arrived. */
    private static final double FLYING_ABOVE = 64;
    private static final long WAIT_FOR_PLAYER_MS = 180_000; // then place directly
    private static final long SETTLE_MS = 1_200;          // player must stay on the island this long first
    /** Fly-in directions stay within this of the player's view direction (never from the side/back). */
    private static final double[] FRONT_ANGLES_DEG = {0, 12, -12, 24, -24, 35, -35};
    /** Extra climb tried, in front, before cruising over obstacles. */
    private static final double[] START_CLIMB = {0, 14, 28, 42};
    /** Approach pace multiplier over batch 7 (16 blocks/s, 3.5-6.5 s). Scales FLY_SPEED and the fly-in time limits. */
    private static final double SPEED_FACTOR = 1.5;
    private static final double FLY_SPEED = 16 * SPEED_FACTOR;                  // 24 blocks/s average along the fly-in path
    private static final long MIN_FLY_MS = Math.round(3_500 / SPEED_FACTOR);   // 2 333 ms
    private static final long MAX_FLY_MS = Math.round(6_500 / SPEED_FACTOR);   // 4 333 ms
    private static final long HOVER_MS = 900;
    private static final long DROP_MS = 700;
    /** From arrival: chest must exist by then (fly-in max 4.3 s + hover 0.9 s + drop 0.7 s = 5.9 s normally). */
    private static final long HARD_DEADLINE_MS = 12_000;
    private static final double START_DIST = 80;         // first appears this far out (shortened if unloaded)
    private static final double MIN_START_DIST = 40;
    private static final double START_HEIGHT = 24;       // above the hover point
    /** First leg of the departure (batch 7's whole departure): planned around obstacles, climbing over them. */
    private static final double LEAVE_NEAR_DIST = 70;
    private static final double LEAVE_NEAR_HEIGHT = 30;
    /** Then straight on, climbing, out to here (horizontal from the hover point), so it shrinks to a speck. */
    private static final double LEAVE_DIST = 320;
    private static final double LEAVE_HEIGHT = 90;       // above the hover point at LEAVE_DIST
    /** Extra height tried for the far leg if something is in the way. */
    private static final double[] LEAVE_EXTRA_CLIMB = {0, 25, 50};
    /** Departure: accelerates for LEAVE_ACCEL_MS, then cruises at LEAVE_SPEED (raised if needed to keep under MAX_LEAVE_MS). */
    private static final double LEAVE_SPEED = 48;        // blocks/s (batch 7 reached ~32 at the end of its 70 blocks)
    private static final long LEAVE_ACCEL_MS = 2_500;
    private static final long MAX_LEAVE_MS = 15_000;
    /** Keep the bird below the world top (chunk sections end at y 319). */
    private static final double MAX_FLY_Y = 315;
    private static final double HOVER_HEIGHT = 6;

    // ---- where the carried chest sits relative to the bird's position (its origin) ----
    // Batch 9c: worked out from the pterodactyl's own model and flight animations (Sam sent them).
    // In the Fly / Fly_Glide poses the pelvis tilts 45 degrees and both feet sit about 62-72 model
    // units above the origin and 53 units BEHIND it (the head points to model +Z); at 64 units a block
    // that is ~1.05 up and ~0.83 back. The chest item draws from its base and is ~0.5 tall, so it goes
    // ~0.55 above the origin, 0.85 back, with its lid between the feet.
    // Batches 7-9b: the mount offset turned out to stay in WORLD axes (it does not turn with the bird):
    // batch 9's -Z ended up "in front" for a bird flying north and 9b's +Z beside a bird flying east.
    // So the offset is now worked out from the bird's heading and refreshed whenever the bird turns.
    /** Default drop of the chest below the bird's origin, in blocks (negative = above it). */
    // Pull #14 (item 18): lower, so the chest hangs under the bird (Sam saw it held against the bird's chest at -0.55)
    public static final double DEFAULT_CARRY_DOWN = 0.5;
    /** Default shift of the chest behind the bird's origin, along its heading, in blocks. */
    // batch 13 (item 14): no shift along the heading by default, so the chest hangs right under the bird
    // (Sam saw it off to the side with the old 0.85)
    public static final double DEFAULT_CARRY_BACK = 0.0;
    public static final double DEFAULT_CARRY_SIDE = 0.0;
    private static volatile double carryDown = DEFAULT_CARRY_DOWN;
    private static volatile double carryBack = DEFAULT_CARRY_BACK;
    /** Batch 13: blocks to the bird's right (negative = left). */
    private static volatile double carrySide = DEFAULT_CARRY_SIDE;
    private static volatile boolean offsetLoaded;
    /**
     * How the mount offset is given: WORLD = heading-relative offset turned into world axes and refreshed
     * when the bird turns (default, matches what Sam saw), LOCAL = fixed in the bird's own axes (model -Z =
     * back), NONE = no mount, the chest's position is only set every tick. /islandadmin chestframe switches.
     */
    public enum Frame { WORLD, LOCAL, NONE }
    private static volatile Frame frame = Frame.WORLD;
    /** Re-send the mount offset when the bird's heading changes by more than this (radians). */
    private static final double REMOUNT_TURN = Math.toRadians(4);
    /** /islandadmin chestdebug: player (uuid) who gets a line about the carry twice a second, or null. */
    private static volatile UUID debugTo;

    /**
     * Pterodactyl model node to hang the chest from. null = the bird's origin. The legs end in
     * L-Foot / R-Foot, but a node's own frame would also need its own offsets, so it stays unset.
     */
    private static final String CHEST_ANCHOR_NODE = null;

    /** Bird body clearance probes (dx, dy, dz) around its position; dy -1 keeps room under the bird. */
    private static final double[][] BODY = {
            {0, 0, 0}, {0, 1, 0}, {0, -1, 0}, {1.5, 0, 0}, {-1.5, 0, 0}, {0, 0, 1.5}, {0, 0, -1.5}
    };

    private enum Phase { WAIT, FLY_IN, HOVER, DROP, FLY_OFF, HOLD, DONE }

    /** A held pterodactyl (/islandadmin pterohold) is removed after this long. */
    private static final long HOLD_MAX_MS = 300_000;
    /** Held pterodactyl: this far in front of the player, origin this high above their feet. */
    private static final double HOLD_DIST = 5;
    private static final double HOLD_UP = 2.5;
    /** The newest test delivery or held pterodactyl (one at a time on the server). */
    private static volatile ChestDelivery currentTest;

    private final World world;
    private final IslandPlot plot;
    private final long startedAt = System.currentTimeMillis();
    private ScheduledFuture<?> task;
    private volatile Phase phase = Phase.WAIT;
    private long phaseAt;
    private long arrivedAt;
    private long seenAt;
    private int[] spot;
    private double dirX, dirZ;
    private Vector3d start, hover;
    private Path inPath, outPath;
    private long flyInMs, flyOffMs;
    private double leaveSpeed; // blocks per ms
    private double[] hoverFace = {0, 1};
    private Ref<EntityStore> bird;
    private Ref<EntityStore> item;
    private boolean chestDone;
    /** Test run (/islandadmin testdelivery, pterohold): flies and drops the chest item, but places no chest block. */
    private final boolean test;
    /** Test runs: the admin who asked (gets chat messages at each step). null for real deliveries. */
    private final UUID tester;
    /** Test runs: /islandadmin pterohold asked to freeze (true) or release (false) the bird. */
    private volatile boolean freezeWanted;
    /** When the freeze started (0 = not frozen). World thread. */
    private long frozenAt;
    /** /islandadmin pterohold on a held bird: remove it. */
    private volatile boolean stopWanted;
    /** Last place and heading the bird was put at (for freezing it there). */
    private Vector3d lastBirdPos;
    private double[] lastFace = {0, 1};
    /** Held bird (Phase.HOLD): where it stays and which way it faces. */
    private Vector3d holdPos;
    private double[] holdFace = {1, 0};
    /** Carry offset the chest was last mounted with (re-mounted when /islandadmin chestoffset changes it). */
    private double mountedDown = Double.NaN, mountedBack = Double.NaN, mountedSide = Double.NaN;

    private ChestDelivery(World world, IslandPlot plot, UUID tester) {
        this.world = world;
        this.plot = plot;
        this.test = tester != null;
        this.tester = tester;
    }

    private String id() {
        return plot != null ? plot.id() : "test " + tester;
    }

    private String activeKey() {
        return test ? "test#" + tester : plot.id();
    }

    /** Chat line to the admin running a test (also logged). Never throws. */
    private void tell(String text) {
        if (!test) return;
        LOG.at(Level.INFO).log("[SkyIslands] Test delivery (" + tester + "): " + text);
        try {
            PlayerRef p = Universe.get().getPlayer(tester);
            if (p != null) p.sendMessage(com.skyislands.social.Fr.raw(p, "[Sky Islands] " + text));
        } catch (RuntimeException | LinkageError ignored) {
            // chat is best effort
        }
    }

    /**
     * /islandadmin testdelivery: one delivery to the admin wherever they stand in this world, on any
     * island or none, without placing a chest block (the dropped chest item just disappears). For
     * tuning the carry offset. Each step is reported in the admin's chat.
     */
    public static String startTest(@Nonnull World world, @Nonnull PlayerRef player) {
        UUID uuid = player.getUuid();
        String key = "test#" + uuid;
        if (!ACTIVE.add(key)) {
            return "Your test pterodactyl is still out. Run /islandadmin pterohold to freeze or remove it.";
        }
        ChestDelivery d = new ChestDelivery(world, null, uuid);
        currentTest = d;
        try {
            d.task = HytaleServer.get().getTaskScheduler().scheduleAtFixedRate(d::post, TICK_MS, TICK_MS,
                    TimeUnit.MILLISECONDS);
        } catch (RuntimeException | LinkageError e) {
            ACTIVE.remove(key);
            if (currentTest == d) currentTest = null;
            return "Could not start a test delivery: " + e;
        }
        double[] o = carryOffset();
        return "Test delivery starting (chest " + o[0] + " below, " + o[1] + " behind the bird). "
                + "It flies in from the way you're looking in about 2 seconds. Run /islandadmin pterohold to freeze it in the air.";
    }

    /**
     * /islandadmin pterohold. If your test delivery is flying: freezes it where it is (run again to let
     * it carry on). If a held pterodactyl is there: removes it. Otherwise: a pterodactyl appears 5 blocks
     * in front of you, side-on, holding the chest still, until you run the command again (or 5 minutes).
     * While it is frozen or held, /islandadmin chestoffset moves the chest right away.
     */
    public static String toggleHold(@Nonnull World world, @Nonnull PlayerRef player) {
        ChestDelivery c = currentTest;
        if (c != null && c.phase != Phase.DONE && ACTIVE.contains(c.activeKey())) {
            if (c.phase == Phase.HOLD) {
                c.stopWanted = true;
                return "Removing the held pterodactyl.";
            }
            if (c.phase == Phase.WAIT) {
                return "The test pterodactyl hasn't appeared yet. Run /islandadmin pterohold again once you see it.";
            }
            if (c.freezeWanted) {
                c.freezeWanted = false;
                return "Released. The test delivery carries on.";
            }
            c.freezeWanted = true;
            double[] o = carryOffset();
            return "Frozen in place (chest " + o[0] + " below, " + o[1] + " behind). Change it with "
                    + "/islandadmin chestoffset <down> <back> and the chest moves right away. "
                    + "Run /islandadmin pterohold again to let it carry on.";
        }
        UUID uuid = player.getUuid();
        String key = "test#" + uuid;
        if (!ACTIVE.add(key)) return "Your test pterodactyl is still out; wait a moment and try again.";
        ChestDelivery d = new ChestDelivery(world, null, uuid);
        d.phase = Phase.HOLD;
        currentTest = d;
        try {
            world.execute(() -> {
                try {
                    if (!d.spawnHeld()) {
                        d.finish();
                        return;
                    }
                    d.task = HytaleServer.get().getTaskScheduler().scheduleAtFixedRate(d::post, TICK_MS, TICK_MS,
                            TimeUnit.MILLISECONDS);
                } catch (RuntimeException | LinkageError e) {
                    d.tell("Could not show the pterodactyl: " + e);
                    d.finish();
                }
            });
        } catch (RuntimeException e) {
            ACTIVE.remove(key);
            if (currentTest == d) currentTest = null;
            return "Could not show the pterodactyl: " + e;
        }
        return "A pterodactyl is appearing 5 blocks in front of you, holding the chest still. "
                + "Change the spot with /islandadmin chestoffset <down> <back>; run /islandadmin pterohold again to remove it.";
    }

    /** Spawns the held bird in front of the tester, side-on. World thread. False (after telling them) on failure. */
    private boolean spawnHeld() {
        PlayerRef owner = Universe.get().getPlayer(tester);
        Store<EntityStore> store = world.getEntityStore().getStore();
        Ref<EntityStore> pref = owner == null ? null : owner.getReference();
        if (pref == null || !pref.isValid() || pref.getStore() != store) {
            tell("You need to be in this world to see the pterodactyl.");
            return false;
        }
        TransformComponent tc = store.getComponent(pref, TransformComponent.getComponentType());
        if (tc == null) {
            tell("Couldn't find where you are.");
            return false;
        }
        Vector3d pp = new Vector3d(tc.getPosition());
        double[] look = lookDirection(store, pref);
        holdPos = new Vector3d(pp.x + look[0] * HOLD_DIST, pp.y + HOLD_UP, pp.z + look[1] * HOLD_DIST);
        // Side-on (facing to your left), so "back" shows as left/right and "down" as up/down.
        holdFace = new double[]{look[1], -look[0]};
        bird = spawnBird(store, holdPos, holdFace[0], holdFace[1]);
        if (bird == null) {
            tell("The server couldn't spawn a " + ROLE + ". Check the server log for errors.");
            return false;
        }
        moveBird(store, holdPos, holdFace[0], holdFace[1]);
        spawnCarriedItem(store, holdPos, holdFace[0], holdFace[1]);
        if (item == null) tell("The pterodactyl is there, but the chest item couldn't be made (see the server log).");
        phaseAt = System.currentTimeMillis();
        return true;
    }

    /** The delivery bird: never saved with the world, swept away if it is ever left behind. World thread. */
    @Nullable
    private static Ref<EntityStore> spawnBird(Store<EntityStore> store, Vector3d at, double fx, double fz) {
        Rotation3f rot = fx * fx + fz * fz > 1e-6 ? Rotation3f.lookAt(fx, 0, fz) : new Rotation3f();
        return com.skyislands.util.SkyBirds.spawn(store, ROLE, at, rot, freezeAi, BIRD_MAX_MS);
    }

    /** /islandadmin pterofreeze: returns true if the bird's own AI is now off (the default). */
    public static boolean toggleFreezeAi() {
        freezeAi = !freezeAi;
        return freezeAi;
    }

    /** Horizontal direction the player looks (unit), or (0, -1). */
    private static double[] lookDirection(Store<EntityStore> store, Ref<EntityStore> pref) {
        try {
            HeadRotation hr = store.getComponent(pref, HeadRotation.getComponentType());
            if (hr != null) {
                Vector3d d = hr.getDirection();
                if (d != null && d.x * d.x + d.z * d.z > 1e-4) {
                    double l = Math.sqrt(d.x * d.x + d.z * d.z);
                    return new double[]{d.x / l, d.z / l};
                }
            }
        } catch (RuntimeException | LinkageError ignored) {
            // fall back below
        }
        return new double[]{0, -1};
    }

    /** Call instead of StarterChest.place when an island finishes building. Any thread. */
    public static void start(@Nonnull World world, @Nonnull IslandPlot plot) {
        if (!StarterChest.needsChest(plot)) return;
        if (!ACTIVE.add(plot.id())) return; // already on its way
        ChestDelivery d = new ChestDelivery(world, plot, null);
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
            if (phase == Phase.HOLD) {
                Store<EntityStore> hs = world.getEntityStore().getStore();
                if (stopWanted || now - phaseAt > HOLD_MAX_MS || bird == null || !bird.isValid()) {
                    tell(stopWanted ? "Held pterodactyl removed." : "Held pterodactyl removed (time's up or it vanished).");
                    finish();
                    return;
                }
                moveBird(hs, holdPos, holdFace[0], holdFace[1]);
                carry(hs, holdPos, holdFace[0], holdFace[1]);
                followHeading(hs, holdFace[0], holdFace[1], now);
                return;
            }
            if (freezeWanted || frozenAt != 0) {
                if (frozen(now)) return;
            }
            if (!chestDone && now - arrivedAt > HARD_DEADLINE_MS) {
                LOG.at(Level.INFO).log("[SkyIslands] Chest delivery for " + id() + " overran; placing chest");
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
                    carry(store, p, h[0], h[1]);
                    followHeading(store, h[0], h[1], now);
                    if (f >= 1) next(Phase.HOVER, now);
                }
                case HOVER -> {
                    Vector3d p = new Vector3d(hover.x, hover.y + Math.sin(t / 150.0) * 0.4, hover.z);
                    moveBird(store, p, hoverFace[0], hoverFace[1]);
                    carry(store, p, hoverFace[0], hoverFace[1]);
                    followHeading(store, hoverFace[0], hoverFace[1], now);
                    if (t >= HOVER_MS) next(Phase.DROP, now);
                }
                case DROP -> {
                    unmountItem(store);
                    double f = Math.min(1, t / (double) DROP_MS);
                    moveBird(store, hover, hoverFace[0], hoverFace[1]);
                    // falls from the claws (as carried at the hover point) onto the spot
                    Vector3d from = carryPos(hover, hoverFace[0], hoverFace[1]);
                    double gx = spot[0] + 0.5, gy = spot[1] + 0.1, gz = spot[2] + 0.5;
                    double ff = f * f;
                    setPos(store, item, new Vector3d(from.x + (gx - from.x) * f, from.y + (gy - from.y) * ff,
                            from.z + (gz - from.z) * f));
                    if (f >= 1) {
                        removeItem(store);
                        placeChest();
                        next(Phase.FLY_OFF, now);
                    }
                }
                case FLY_OFF -> {
                    double s = leaveDistance(t); // accelerate, then cruise
                    double[] h = outPath.heading(s, dirX, dirZ);
                    moveBird(store, outPath.at(s), h[0], h[1]);
                    if (t >= flyOffMs || s >= outPath.length) {
                        tell("Test delivery done.");
                        finish();
                    }
                }
                default -> {
                }
            }
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Chest delivery failed for " + id()
                    + "; placing chest directly");
            tell("The test delivery hit an error: " + e + " (full error in the server log).");
            placeChest();
            finish();
        }
    }

    /**
     * Test runs: keeps the bird (and the chest, while carried) where it was when pterohold froze it.
     * On release, shifts the timeline by the frozen time so the flight carries on from there.
     * True while frozen.
     */
    private boolean frozen(long now) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        if (freezeWanted) {
            if (frozenAt == 0) {
                frozenAt = now;
                LOG.at(Level.INFO).log("[SkyIslands] Test delivery frozen in phase " + phase + " at " + lastBirdPos);
            }
            if (now - frozenAt > HOLD_MAX_MS) {
                tell("The frozen pterodactyl was removed after 5 minutes.");
                finish();
                return true;
            }
            if (lastBirdPos != null) {
                moveBird(store, lastBirdPos, lastFace[0], lastFace[1]);
                if (phase == Phase.FLY_IN || phase == Phase.HOVER) {
                    carry(store, lastBirdPos, lastFace[0], lastFace[1]);
                    followHeading(store, lastFace[0], lastFace[1], now);
                }
            }
            return true;
        }
        long held = now - frozenAt;
        frozenAt = 0;
        phaseAt += held;
        arrivedAt += held;
        return false;
    }

    private void waitForPlayer(long now) {
        if (!test && !StarterChest.needsChest(plot)) {
            finish();
            return;
        }
        if (now - startedAt > (test ? 10_000 : WAIT_FOR_PLAYER_MS)) {
            if (test) {
                tell("Test delivery cancelled: couldn't find you in this world. Run it again where you stand.");
                finish();
                return;
            }
            LOG.at(Level.INFO).log("[SkyIslands] Owner of " + plot.id() + " didn't arrive; placing starter chest");
            placeChest();
            finish();
            return;
        }
        PlayerRef owner;
        try {
            owner = Universe.get().getPlayer(test ? tester : UUID.fromString(plot.ownerUuid()));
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
        if (!test) {
            double[] sp = ShaperCache.get(plot).spawnPoint();
            double dx = pp.x - sp[0], dz = pp.z - sp[2];
            // Up to FLYING_ABOVE blocks above the plaza still counts (a player in flight mode hovers there).
            double up = pp.y - sp[1];
            if (dx * dx + dz * dz > ARRIVE_RADIUS * ARRIVE_RADIUS || up < -12 || up > FLYING_ABOVE) {
                seenAt = 0;
                return;
            }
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
        double[] open = test ? new double[]{0, -1} : StarterChest.openViewDirection(plot);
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
        if (test) {
            // Batch 9 looked for ground on the admin's first island only; standing anywhere else, the bird
            // went to that island's spawn, out of sight. A test now uses whatever is in front of you.
            spot = testSpot(pp);
        } else {
            spot = StarterChest.findSpotNear(world, plot, pp.x, pp.y, pp.z, dirX, dirZ);
        }
        if (spot == null) {
            double[] sp = ShaperCache.get(plot).spawnPoint();
            // Flying above the ground: look for ground under the player, down to the plaza height.
            for (double gy = pp.y - 8; spot == null && gy >= sp[1] - 8; gy -= 8) {
                spot = StarterChest.findSpotNear(world, plot, pp.x, gy, pp.z, dirX, dirZ);
            }
            if (spot == null) spot = StarterChest.findSpotNear(world, plot, sp[0], sp[1], sp[2], dirX, dirZ);
        }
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
        planLeaveTiming();

        double[] h0 = inPath.heading(0, -dirX, -dirZ);
        com.skyislands.clouds.CloudService.ensureTicking(world, start.x, start.y, start.z);
        bird = spawnBird(store, start, h0[0], h0[1]);
        if (bird == null) {
            LOG.at(Level.INFO).log("[SkyIslands] Could not spawn " + ROLE + " for chest delivery; placing directly");
            tell("The server couldn't spawn a " + ROLE + ". Check the server log for errors.");
            placeChest();
            finish();
            return;
        }
        spawnCarriedItem(store, start, h0[0], h0[1]);
        next(Phase.FLY_IN, now);
        LOG.at(Level.INFO).log("[SkyIslands] Starter chest delivery for " + id() + " to "
                + spot[0] + "," + spot[1] + "," + spot[2]);
        tell("Pterodactyl coming in from " + Math.round(start.distance(pp)) + " blocks away, in front of you."
                + (item == null ? " (The chest item couldn't be made; see the server log.)" : ""));
    }

    /** The visible "carried" chest: a chest item entity nobody can pick up. Optional. */
    private void spawnCarriedItem(Store<EntityStore> store, Vector3d birdPos, double fx, double fz) {
        try {
            String name = StarterChest.chestBlockName();
            var items = Item.getAssetMap();
            if (name == null || items == null || items.getAsset(name) == null) return;
            Vector3d p = carryPos(birdPos, fx, fz);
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
            mountItem(store, fx, fz);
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
    private double mountFx = 0, mountFz = 1;
    private long lastDebugAt;

    private void mountItem(Store<EntityStore> store, double fx, double fz) {
        if (!MOUNT_CHEST || frame == Frame.NONE) return;
        if (item == null || !item.isValid() || bird == null || !bird.isValid()) return;
        try {
            var type = MountedComponent.getComponentType();
            if (type == null) return;
            // remove first, as RideService does when it boards, so a re-send is a clean new mount
            if (mounted) store.tryRemoveComponent(item, type);
            store.putComponent(item, type, MountedComponent.forEntity(bird, 1, CHEST_ANCHOR_NODE,
                    mountOffset(fx, fz), MovementControllerType.Passenger));
            mountedDown = carryDown;
            mountedBack = carryBack;
            mountedSide = carrySide;
            mounted = true;
            mountFx = fx;
            mountFz = fz;
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.INFO).log("[SkyIslands] Chest delivery: could not attach chest to bird (" + e + ")");
            mounted = false;
        }
    }

    /** The mount offset for a bird heading (fx, fz), in the axes the current frame setting uses. */
    private static Vector3f mountOffset(double fx, double fz) {
        double l = Math.sqrt(fx * fx + fz * fz);
        if (l < 1e-6) {
            fx = 0;
            fz = 1;
            l = 1;
        }
        loadOffset();
        if (frame == Frame.LOCAL) return new Vector3f((float) carrySide, (float) -carryDown, (float) -carryBack);
        double rx = -fz / l, rz = fx / l;   // the bird's right, from its heading
        return new Vector3f((float) (-fx / l * carryBack + rx * carrySide), (float) -carryDown,
                (float) (-fz / l * carryBack + rz * carrySide));
    }

    /** WORLD frame: re-sends the offset when the bird has turned; plus the debug line if asked for. */
    private void followHeading(Store<EntityStore> store, double fx, double fz, long now) {
        if (mounted && frame == Frame.WORLD) {
            double turn = Math.abs(Math.atan2(fx * mountFz - fz * mountFx, fx * mountFx + fz * mountFz));
            if (turn > REMOUNT_TURN) mountItem(store, fx, fz);
        }
        UUID to = debugTo;
        if (to != null && now - lastDebugAt >= 500) {
            lastDebugAt = now;
            debugLine(store, to, fx, fz);
        }
    }

    private void debugLine(Store<EntityStore> store, UUID to, double fx, double fz) {
        try {
            Vector3d bp = posOf(store, bird), ip = posOf(store, item);
            Vector3f off = mountOffset(fx, fz);
            String rot = "?";
            TransformComponent tc = bird != null && bird.isValid()
                    ? store.getComponent(bird, TransformComponent.getComponentType()) : null;
            if (tc != null && tc.getRotation() != null) rot = String.valueOf(tc.getRotation());
            String line = String.format(java.util.Locale.ROOT,
                    "[Sky Islands] chest: heading %.0f deg (x %.2f, z %.2f), bird rotation %s, frame %s, mount offset "
                            + "(%.2f, %.2f, %.2f)%s, chest minus bird (%s)",
                    Math.toDegrees(Math.atan2(fx, fz)), fx, fz, rot, frame, off.x, off.y, off.z,
                    mounted ? "" : " not mounted",
                    bp == null || ip == null ? "?" : String.format(java.util.Locale.ROOT, "%.2f, %.2f, %.2f",
                            ip.x - bp.x, ip.y - bp.y, ip.z - bp.z));
            LOG.at(Level.INFO).log(line);
            PlayerRef pr = Universe.get().getPlayer(to);
            if (pr != null) pr.sendMessage(com.skyislands.social.Fr.raw(pr, line));
        } catch (RuntimeException | LinkageError ignored) {
            // debug only
        }
    }

    @Nullable
    private static Vector3d posOf(Store<EntityStore> store, @Nullable Ref<EntityStore> ref) {
        if (ref == null || !ref.isValid()) return null;
        TransformComponent tc = store.getComponent(ref, TransformComponent.getComponentType());
        return tc == null || tc.getPosition() == null ? null : new Vector3d(tc.getPosition());
    }

    /** /islandadmin chestframe */
    public static Frame frame() {
        return frame;
    }

    public static void setFrame(@Nonnull Frame f) {
        frame = f;
    }

    /** /islandadmin chestdebug: toggles the carry debug lines for this player; returns true if now on. */
    public static boolean toggleDebug(@Nonnull UUID player) {
        if (player.equals(debugTo)) {
            debugTo = null;
            return false;
        }
        debugTo = player;
        return true;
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
        // the engine stores an entity away when it enters a sleeping part of the sky: wake that part first
        com.skyislands.clouds.CloudService.ensureTicking(world, p.x, p.y, p.z);
        tc.setPosition(p);
        keepFlying(store);
        lastBirdPos = new Vector3d(p);
        if (fx * fx + fz * fz > 1e-6) lastFace = new double[]{fx, fz};
        try {
            Velocity v = store.getComponent(bird, Velocity.getComponentType());
            if (v != null) v.setZero(); // the bird's own AI must not drift it between our updates
        } catch (RuntimeException | LinkageError ignored) {
            // cosmetic
        }
        if (fx * fx + fz * fz > 1e-6) {
            try {
                tc.setRotation(Rotation3f.lookAt(fx, 0, fz));
            } catch (RuntimeException ignored) {
                // rotation is cosmetic
            }
        }
    }

    /** With its AI off nothing else tells the game that the bird is in the air, which is what makes it flap. */
    private void keepFlying(Store<EntityStore> store) {
        if (!freezeAi) return;
        try {
            var msc = store.getComponent(bird, com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent.getComponentType());
            var ms = msc == null ? null : msc.getMovementStates();
            if (ms != null) {
                ms.flying = true;
                ms.onGround = false;
            }
        } catch (RuntimeException | LinkageError ignored) {
            // cosmetic
        }
    }

    private void carry(Store<EntityStore> store, Vector3d birdPos, double fx, double fz) {
        // /islandadmin chestoffset changed the offset since the chest was attached: attach it again.
        if (mounted && (carryDown != mountedDown || carryBack != mountedBack || carrySide != mountedSide)) mountItem(store, fx, fz);
        setPos(store, item, carryPos(birdPos, fx, fz));
    }

    /** Where the carried chest item goes for a bird at birdPos heading (fx, fz): under it, a bit behind. */
    private static Vector3d carryPos(Vector3d birdPos, double fx, double fz) {
        double l = Math.sqrt(fx * fx + fz * fz);
        loadOffset();
        double back = carryBack, side = carrySide, ox = 0, oz = 0;
        if ((back != 0 || side != 0) && l > 1e-6) {
            ox = -fx / l * back + (-fz / l) * side;
            oz = -fz / l * back + (fx / l) * side;
        }
        return new Vector3d(birdPos.x + ox, birdPos.y - carryDown, birdPos.z + oz);
    }

    /** Current carry offset (down, back, side) in blocks. */
    public static double[] carryOffset() {
        loadOffset();
        return new double[]{carryDown, carryBack, carrySide};
    }

    /** Sets the carry offset (batch 13: saved in chest-offset.txt, so it survives a restart). */
    public static void setCarryOffset(double down, double back, double side) {
        loadOffset();
        carryDown = Math.clamp(down, -4.0, 4.0);
        carryBack = Math.clamp(back, -4.0, 4.0);
        carrySide = Math.clamp(side, -4.0, 4.0);
        java.nio.file.Path f = offsetFile();
        if (f == null) return;
        try {
            java.nio.file.Files.writeString(f, carryDown + " " + carryBack + " " + carrySide + "\n");
        } catch (java.io.IOException | RuntimeException e) {
            LOG.at(Level.WARNING).log("[SkyIslands] Could not save chest-offset.txt: " + e);
        }
    }

    @javax.annotation.Nullable
    private static java.nio.file.Path offsetFile() {
        java.nio.file.Path d = ProtectionConfig.dir;
        return d == null ? null : d.resolve("chest-offset.txt");
    }

    private static void loadOffset() {
        if (offsetLoaded) return;
        java.nio.file.Path f = offsetFile();
        if (f == null) return;
        offsetLoaded = true;
        try {
            if (!java.nio.file.Files.exists(f)) return;
            String[] p = java.nio.file.Files.readString(f).trim().split("\\s+");
            carryDown = Double.parseDouble(p[0]);
            carryBack = Double.parseDouble(p[1]);
            if (p.length > 2) carrySide = Double.parseDouble(p[2]);
        } catch (java.io.IOException | RuntimeException e) {
            LOG.at(Level.WARNING).log("[SkyIslands] Could not read chest-offset.txt: " + e);
        }
    }

    /**
     * Departure timing: speeds up from hover to leaveSpeed over LEAVE_ACCEL_MS, then cruises. The
     * cruise speed is raised if the whole path would otherwise take longer than MAX_LEAVE_MS.
     */
    private void planLeaveTiming() {
        double len = outPath.length;
        double ta = LEAVE_ACCEL_MS;
        double v = LEAVE_SPEED / 1000.0;
        if (len / v + ta / 2 > MAX_LEAVE_MS) v = len / (MAX_LEAVE_MS - ta / 2);
        leaveSpeed = v;
        double tEnd = len >= v * ta / 2 ? len / v + ta / 2 : Math.sqrt(2 * len * ta / v);
        flyOffMs = Math.max(MIN_FLY_MS, (long) Math.ceil(tEnd));
    }

    /** Distance along outPath after tMs of departure. */
    private double leaveDistance(double tMs) {
        double ta = LEAVE_ACCEL_MS;
        double s = tMs < ta ? leaveSpeed * tMs * tMs / (2 * ta) : leaveSpeed * (tMs - ta / 2);
        return Math.min(outPath.length, s);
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
        if (test) return; // test runs place no chest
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
            com.skyislands.util.SkyBirds.remove(store, bird);
        } catch (RuntimeException ignored) {
            // world shutting down
        }
        bird = null;
        cancel();
    }

    private void cancel() {
        ScheduledFuture<?> t = task;
        if (t != null) t.cancel(false);
        ACTIVE.remove(activeKey());
        if (currentTest == this) currentTest = null;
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
     * Test runs: ground 3 to 5 blocks in front of the player (any island, any block), else a spot in
     * the air 4 blocks ahead at their feet (the test chest is never placed, so it may fall into air).
     */
    private int[] testSpot(Vector3d pp) {
        int feet = (int) Math.floor(pp.y);
        for (int dist = 3; dist <= 5; dist++) {
            int x = (int) Math.floor(pp.x + dirX * dist);
            int z = (int) Math.floor(pp.z + dirZ * dist);
            for (int y = feet + 3; y >= feet - 6; y--) {
                if (solid(x + 0.5, y, z + 0.5) && !solid(x + 0.5, y + 1, z + 0.5) && !solid(x + 0.5, y + 2, z + 0.5)) {
                    return new int[]{x, y + 1, z};
                }
            }
        }
        return new int[]{(int) Math.floor(pp.x + dirX * 4), feet, (int) Math.floor(pp.z + dirZ * 4)};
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

    /** A point out along d from hover, as far as dist but pulled in until its chunk is loaded. */
    private Vector3d farPoint(double[] d, double dist, double height) {
        Vector3d p = loadedPoint(d, dist, height, MIN_START_DIST);
        if (p != null) return p;
        double y = Math.min(hover.y + height, MAX_FLY_Y);
        return new Vector3d(hover.x + d[0] * MIN_START_DIST, y, hover.z + d[1] * MIN_START_DIST);
    }

    /** Furthest point out along d (from dist down to minDist, 10-block steps) whose chunk is loaded, or null. */
    private Vector3d loadedPoint(double[] d, double dist, double height, double minDist) {
        double y = Math.min(hover.y + height, MAX_FLY_Y);
        for (double r = dist; r >= minDist; r -= 10) {
            Vector3d p = new Vector3d(hover.x + d[0] * r, y, hover.z + d[1] * r);
            if (StarterChest.blockIdAt(world, (int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z)) >= 0) {
                return p;
            }
        }
        return null;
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

    /**
     * Leave path: up and away to the side (falling back to other directions), climbing over anything,
     * for the first LEAVE_NEAR_DIST blocks; then straight on in the same direction, climbing, out to
     * LEAVE_DIST (pulled in to loaded chunks, higher if something is in the way). If no clear far leg
     * exists it ends after the near leg, as batch 7 did.
     */
    private Path planOut() {
        Path near = planOutNear();
        Vector3d e = near.pts[near.pts.length - 1];
        double dx = e.x - hover.x, dz = e.z - hover.z;
        double l = Math.sqrt(dx * dx + dz * dz);
        if (l < 1) return near;
        double[] d = {dx / l, dz / l};
        for (double climb : LEAVE_EXTRA_CLIMB) {
            Vector3d far = loadedPoint(d, LEAVE_DIST, Math.max(LEAVE_HEIGHT + climb, e.y - hover.y), l + 20);
            if (far == null) break; // nothing loaded further out: end at the near leg
            if (segmentClear(e, far)) return near.extended(far);
        }
        return near;
    }

    private Path planOutNear() {
        double[][] dirs = fan(-dirZ, dirX);
        for (double[] d : dirs) {
            Vector3d e = farPoint(d, LEAVE_NEAR_DIST, LEAVE_NEAR_HEIGHT);
            if (pathClear(hover, e)) return new Path(hover, e);
        }
        for (double[] d : dirs) {
            Vector3d e = farPoint(d, LEAVE_NEAR_DIST, LEAVE_NEAR_HEIGHT);
            Path p = cruise(e, hover).reversed();
            if (pathClear(p.pts)) return p;
        }
        return cruise(farPoint(dirs[0], LEAVE_NEAR_DIST, LEAVE_NEAR_HEIGHT), hover).reversed();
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

        Path extended(Vector3d end) {
            Vector3d[] r = java.util.Arrays.copyOf(pts, pts.length + 1);
            r[pts.length] = end;
            return new Path(r);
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
