package com.skyislands.portals;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.music.IslandMusic;
import com.skyislands.music.PortalHearing;
import com.skyislands.util.Bursts;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

/**
 * The heart of the World portal (Pull #60, Sam: "i want to hear it tic!"). One tick a second, sixteen different ones in a row, and everything follows it: the isles that
 * pulse while the gate is closed, the portal's song, and the gate that opens when somebody walks up ({@link PortalGate}: how; {@link PortalHearing}: where). Every player
 * gets the sounds for themselves, in the chord of the song they hear. The gate closes when nobody is near any more.
 */
final class WorldPortalClock {

    private enum Gate {CLOSED, OPENING, OPEN, CLOSING}

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "SkyIslands-PortalClock");
        t.setDaemon(true);
        return t;
    });
    private static final long BEAT_MS = 33, SECOND = 1_000_000_000L;
    /** Players are looked for every so many beats: four times a second. */
    private static final int LOOK = 8;
    /** Nobody near for this long: it closes. */
    private static final long ALONE = 2 * SECOND;
    /** The files of a landing begin half a second early, for the isle can be heard coming. The others begin like the clock's. */
    private static final double EARLY = 0.44;

    private static Store<EntityStore> store;
    private static WorldPortalModels models;
    private static ScheduledFuture<?> ticking;
    private static final AtomicBoolean WAITS = new AtomicBoolean();
    private static final Map<UUID, Here> HEAR = new HashMap<>();
    /** When the clock started, and when somebody was last near (nanoTime). Ticks since the start. */
    private static long start, seen, ticks;
    private static int beats;
    private static Gate gate = Gate.CLOSED;
    /** When the gate began to open or close, and on which tick. */
    private static long since, sinceTick;
    /** The tick on which the locks open, or -1. */
    private static long locks = -1;
    private static boolean wanted;
    /** Since which tick somebody stands where it opens: the song gets three ticks to come in with the spin. */
    private static long wantedTick;
    private static boolean unlocking;
    /** How far the opening has come: in its sounds, and in its sparks. */
    private static int cue, landed;
    private static boolean warned;
    /** An admin holds it open (true) or closed (false); null: it decides by itself. */
    private static volatile Boolean held;
    /** Where each player was at the last look, in the plan: nobody flies through the swirl between two looks. */
    private static final Map<UUID, double[]> WAS = new HashMap<>();

    /** {@code song}: the tick on which the portal's song started for them, or -1. */
    private record Here(PlayerRef player, int zone, double blocks, long song) {
    }

    private WorldPortalClock() {
    }

    static void hold(Boolean open) {
        held = open;
    }

    static Boolean held() {
        return held;
    }

    /** World thread. */
    static synchronized void at(@Nonnull Store<EntityStore> s, @Nonnull WorldPortalModels m, boolean open) {
        if (ticking != null) ticking.cancel(false);
        store = s;
        models = m;
        gate = open ? Gate.OPEN : Gate.CLOSED;
        start = seen = System.nanoTime();
        ticks = 0;
        locks = -1;
        wanted = false;
        World w = s.getExternalData().getWorld();
        WAITS.set(false);
        ticking = TIMER.scheduleAtFixedRate(() -> {
            if (!WAITS.compareAndSet(false, true)) return;   // the world is busy: never two in a row
            try {
                w.execute(() -> {
                    WAITS.set(false);
                    beat(s, m, w);
                });
            } catch (RuntimeException e) {
                WAITS.set(false);   // the world is closing
            }
        }, BEAT_MS, BEAT_MS, TimeUnit.MILLISECONDS);
    }

    /** World thread. */
    static synchronized void gone(@Nonnull Store<EntityStore> s) {
        if (store != s) return;
        if (ticking != null) ticking.cancel(false);
        ticking = null;
        store = null;
        models = null;
        for (Here h : HEAR.values()) IslandMusic.nearPortal(h.player(), s.getExternalData().getWorld(), PortalHearing.AWAY, 100);
        HEAR.clear();
        WAS.clear();
    }

    private static synchronized void beat(Store<EntityStore> s, WorldPortalModels m, World w) {
        if (store != s || models != m) return;   // taken away while this was waiting
        try {
            long now = System.nanoTime();
            boolean look = beats++ % LOOK == 0;
            if (look) look(w, now);
            long second = (now - start) / SECOND;
            if (second != ticks) {
                ticks = second;
                tick(s, w);
            }
            move(s, w, now);
            List<WorldPortalModels.Visitor> where = new ArrayList<>();
            for (Here h : HEAR.values()) where.add(new WorldPortalModels.Visitor(h.player().getTransform().getPosition(), com.skyislands.social.Fr.isFrench(h.player())));
            m.goblins(s, where, look, now);
        } catch (RuntimeException | LinkageError e) {
            if (!warned) LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The World portal's clock failed (further errors hidden)");
            warned = true;
        }
    }

    /** Who is near, and where. */
    private static void look(World w, long now) {
        Map<UUID, Here> here = new HashMap<>();
        boolean holds = false, opens = false, unlocks = false, way = gate == Gate.OPEN || gate == Gate.OPENING && (now - since) / (double) SECOND > PortalGate.SPIN;
        Map<UUID, double[]> are = new HashMap<>();
        List<PlayerRef> through = new ArrayList<>();
        for (PlayerRef p : new ArrayList<>(w.getPlayerRefs())) {
            Here h = HEAR.get(p.getUuid());
            if (h != null && h.player() != p) h = null;
            double[] at = models.plan(p.getTransform().getPosition());
            double blocks = Math.hypot(at[0], at[2]);
            are.put(p.getUuid(), at);
            if (way && PortalGate.through(WAS.get(p.getUuid()), at)) through.add(p);
            holds |= PortalHearing.holds(blocks, at[1]);
            int zone = PortalHearing.zone(h == null ? PortalHearing.AWAY : h.zone(), blocks, at[1]);
            if (zone != PortalHearing.AWAY || h != null) IslandMusic.nearPortal(p, w, zone, PortalHearing.left(zone, blocks));
            if (zone == PortalHearing.AWAY) continue;
            here.put(p.getUuid(), new Here(p, zone, blocks, h == null || !IslandMusic.hearsPortal(p) ? -1 : h.song()));
            opens |= PortalHearing.opens(blocks, at[1]);
            unlocks |= PortalHearing.unlocks(blocks, at[1]);
        }
        for (Here h : HEAR.values()) {   // who left the world
            Here still = here.get(h.player().getUuid());
            if ((still == null || still.player() != h.player()) && !w.getPlayerRefs().contains(h.player())) IslandMusic.nearPortal(h.player(), w, PortalHearing.AWAY, 100);
        }
        HEAR.clear();
        HEAR.putAll(here);
        WAS.clear();
        WAS.putAll(are);
        Boolean hold = held;
        if (hold != null) {
            holds = opens = hold;
            unlocks &= hold;
        }
        for (PlayerRef p : through) WorldPortal.into(p);
        if (holds) seen = now;
        if (!unlocks) locks = -1;
        unlocking = unlocks;
        if (gate != Gate.CLOSED) wanted = false;
        else if (opens && !wanted) {
            wanted = true;
            wantedTick = ticks;
        }
    }

    private static void tick(Store<EntityStore> s, World w) {
        int tick = (int) (ticks % PortalHearing.TICKS);
        String number = (tick < 9 ? "0" : "") + (tick + 1);
        int isle = gate == Gate.CLOSED ? PortalHearing.isle(tick) : 0, hum = PortalHearing.hum(ticks);
        for (Here h : new ArrayList<>(HEAR.values())) {
            if (h.zone() == PortalHearing.SONG && IslandMusic.portalSong(h.player(), w)) {
                HEAR.put(h.player().getUuid(), new Here(h.player(), h.zone(), h.blocks(), ticks));
            }
            boolean song = IslandMusic.hidesClock(h.player());
            if (hum >= 0) play(s, h, "SkyIslands_Gate_Hum_" + (song ? "Low_" : "") + hum, PortalHearing.heard(h.blocks()));   // softer under the song
            if (song) continue;
            play(s, h, "SkyIslands_Clock_" + number, PortalHearing.heard(h.blocks()));
            if (isle > 0) play(s, h, "SkyIslands_Isle_" + number, PortalHearing.heard(h.blocks()));
        }
        if (gate != Gate.CLOSED) return;
        if (wanted && (ticks - wantedTick >= 3 || HEAR.values().stream().anyMatch(h -> h.song() >= 0))) {   // on the song's first beat
            gate = Gate.OPENING;
            models.fanfare(s, System.nanoTime());
            sinceTick = ticks;
            since = start + ticks * SECOND;
            cue = landed = 0;
            locks = -1;
            wanted = false;
        } else if (locks < 0 && unlocking) {
            locks = ticks;
            for (Here h : HEAR.values()) play(s, h, "SkyIslands_Gate_Locks", 6);
        }
    }

    private static void move(Store<EntityStore> s, World w, long now) {
        double t = (now - since) / (double) SECOND;
        switch (gate) {
            case CLOSED -> {
                double lock = locks < 0 ? -1 : (now - start - locks * SECOND) / (double) SECOND;
                if (lock >= 0 && lock < 2.7) for (int i = 0; i < PortalGate.ISLES.size(); i++) models.move(s, i, PortalGate.closed(i, lock));
            }
            case OPENING -> {
                sounds(s, t);
                sparks(w, t);
                for (int i = 0; i < PortalGate.ISLES.size(); i++) {
                    if (t < PortalGate.landing(i) + 0.8) models.move(s, i, PortalGate.opening(i, t));
                    if (t < PortalGate.landing(i) + 2) models.build(s, i, t);
                }
                if (t < PortalGate.DONE) return;
                for (int i = 0; i < PortalGate.ISLES.size(); i++) {
                    models.move(s, i, PortalGate.open(i));
                    models.build(s, i, t);
                }
                gate = Gate.OPEN;
            }
            case OPEN -> {
                if (now - seen < ALONE) return;
                gate = Gate.CLOSING;
                since = now;
                for (PlayerRef p : new ArrayList<>(w.getPlayerRefs())) {   // for who just left
                    double[] at = models.plan(p.getTransform().getPosition());
                    double blocks = Math.hypot(at[0], at[2]), far = PortalHearing.closing(blocks);
                    if (far > 0) play(s, new Here(p, PortalHearing.AWAY, blocks, -1), "SkyIslands_Gate_Close", far);
                }
                for (int i = 0; i < PortalGate.ISLES.size(); i++) {
                    models.clear(s, i);
                    burst(w, Bursts.GOLD, PortalGate.open(i), 2);
                }
            }
            case CLOSING -> {
                for (int i = 0; i < PortalGate.ISLES.size(); i++) models.move(s, i, t < PortalGate.CLOSING ? PortalGate.closing(i, t) : PortalGate.closed(i, -1));
                if (t >= PortalGate.CLOSING) {
                    gate = Gate.CLOSED;
                    locks = 0;   // who is still on the landing heard it close: no locks before they come back
                }
            }
        }
    }

    /** The sounds of the opening that are due, for every player in the chord that their song has on that second. */
    private static void sounds(Store<EntityStore> s, double t) {
        for (; cue < 10; cue++) {
            int second = cue == 0 ? 0 : cue == 1 ? 4 : cue < 9 ? 3 + cue : 12;
            if (t < (cue > 1 && cue < 9 ? second - EARLY : second)) return;
            for (Here h : HEAR.values()) {
                int chord = PortalHearing.chord(h.song() < 0 ? -1 : sinceTick + second - h.song());
                play(s, h, "SkyIslands_Gate_" + (cue == 0 ? "Spin" : cue == 1 ? "Burst_" + chord : cue < 9 ? "Land_" + chord + "_" + (cue - 2) % 3 : "Stand_" + chord), h.zone() == PortalHearing.SONG ? 6 : 14);
            }
        }
    }

    private static void sparks(World w, double t) {
        for (; landed < 20; landed++) {   // 12 while it spins, the burst, and one for each isle that lands
            double when = landed < 12 ? landed / 3.0 : landed == 12 ? PortalGate.SPIN : PortalGate.landing(landed - 13);
            if (t < when) return;
            if (landed < 12) {
                for (int k = 0; k < 2; k++) burst(w, k == 0 ? Bursts.PURPLE : Bursts.GOLD, PortalGate.opening((landed * 3 + k * 4) % 7, t), 1.2f);
            } else if (landed == 12) {
                double[] middle = {PortalGate.MIDDLE_X, PortalGate.MIDDLE_Y, 2};
                burst(w, Bursts.PURPLE, middle, 5);
                burst(w, Bursts.GOLD, middle, 4);
                burst(w, Bursts.FIREWORK, middle, 2);
                PortalLight.shine(models, HEAR.values().stream().map(Here::player).toList());
            } else {
                burst(w, Bursts.GOLD, PortalGate.open(landed - 13), 2.5f);
            }
        }
    }

    private static void burst(World w, String what, double[] plan, float scale) {
        Vector3d at = models.world(plan[0], plan[1], plan[2]);
        Bursts.at(w, what, at.x, at.y, at.z, scale);
    }

    /** From the swirl, but never further away than this, in blocks: the stairs are longer than a sound reaches. */
    private static void play(Store<EntityStore> s, Here h, String sound, double far) {
        int index = SoundEvent.getAssetMap().getIndexOrDefault(sound, -1);
        Ref<EntityStore> ref = h.player().getReference();
        if (index < 0 || ref == null || !ref.isValid()) return;
        Vector3d ear = new Vector3d(h.player().getTransform().getPosition()).add(0, 1.6, 0), way = models.world(PortalGate.MIDDLE_X, 3, 0).sub(ear);
        double d = way.length();
        if (d > 0.1) ear.add(way.mul(Math.min(d, far) / d));
        SoundUtil.playSoundEvent3dToPlayer(ref, index, SoundCategory.SFX, ear.x, ear.y, ear.z, s);
    }
}
