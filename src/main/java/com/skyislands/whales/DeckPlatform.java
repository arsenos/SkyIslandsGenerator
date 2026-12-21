package com.skyislands.whales;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.modules.splitvelocity.VelocityConfig;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.portals.PortalFrames;
import com.skyislands.ride.RideService;
import com.skyislands.worldgen.BlockPalette;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

/**
 * The walkable floor of a sky whale's rope-hung deck. The deck itself is only part of the whale's
 * model (an attachment), which has no collision for players, so an invisible solid floor of real
 * Barrier blocks is kept under the visible deck while a player is around.
 * <p>
 * Blocks can only sit on whole block positions, so the floor steps one block at a time while the
 * whale glides; its footprint rounds outwards so it always covers the whole visible deck. Players
 * standing on it are carried smoothly: every tick the deck's velocity is set on their client
 * (Velocity instruction, no resistance), so the client glides them along with the deck and they can
 * still walk around on it. Only a vertical floor step is a teleport. (Fallback "teleport" mode,
 * whales.json deckCarry: players are moved by each whole-block step instead.)
 * <p>
 * Safety: a block is only placed where there is air, only our own Barrier blocks are ever removed,
 * and every placed position is written to whale_deck_blocks.txt in the plugin data folder so a
 * crash leaves nothing behind: leftovers are cleared on the next start once their chunk loads.
 * <p>
 * Everything except {@link #init}, {@link #saveNow} runs on the owning world's thread.
 */
final class DeckPlatform {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final long SAVE_EVERY_MS = 2_000L;
    private static final long RETRY_MS = 1_000L;

    // ---------------------------------------------------------------- persistence (all worlds)

    /** world name -> every barrier position we placed and have not removed yet (incl. leftovers). */
    private static final Map<String, Set<Long>> TRACKED = new HashMap<>();
    /** world name -> leftovers from an earlier run, still to be removed. */
    private static final Map<String, Set<Long>> PENDING = new HashMap<>();
    private static Path file;
    private static boolean dirty;
    private static long lastSaveAt;

    /** Reads the leftovers of the previous run. Call once from SkyWhales.install. */
    static synchronized void init(@Nonnull Path dataDir) {
        file = dataDir.resolve("whale_deck_blocks.txt");
        TRACKED.clear();
        PENDING.clear();
        int n = 0;
        try {
            if (Files.exists(file)) {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    String[] p = line.trim().split("\\s+");
                    if (p.length != 4) continue;
                    try {
                        long k = key(Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]));
                        PENDING.computeIfAbsent(p[0], w -> new HashSet<>()).add(k);
                        TRACKED.computeIfAbsent(p[0], w -> new HashSet<>()).add(k);
                        n++;
                    } catch (NumberFormatException ignored) {
                        // skip a bad line
                    }
                }
            }
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read " + file);
        }
        if (n > 0) LOG.at(Level.INFO).log("[SkyIslands] " + n + " sky whale deck block(s) left from the last run will be removed.");
    }

    /** Writes the tracked positions if they changed (at most every 2 s unless forced). */
    static synchronized void saveNow(boolean force) {
        if (file == null || !dirty) return;
        long now = System.currentTimeMillis();
        if (!force && now - lastSaveAt < SAVE_EVERY_MS) return;
        lastSaveAt = now;
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Set<Long>> e : TRACKED.entrySet()) {
            if (e.getKey().matches(".*\\s.*")) continue;   // world names never have spaces; be safe
            for (long k : e.getValue()) {
                sb.append(e.getKey()).append(' ').append(kx(k)).append(' ').append(ky(k)).append(' ').append(kz(k)).append('\n');
            }
        }
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, sb.toString(), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            dirty = false;
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not write " + file);
        }
    }

    private static synchronized void track(String world, long k, boolean add) {
        Set<Long> s = TRACKED.computeIfAbsent(world, w -> new HashSet<>());
        if (add ? s.add(k) : s.remove(k)) dirty = true;
    }

    /** World thread. Removes leftovers of an earlier run in this world whose chunks are loaded. */
    static void cleanupLeftovers(@Nonnull World world) {
        List<Long> todo;
        synchronized (DeckPlatform.class) {
            Set<Long> s = PENDING.get(world.getName());
            if (s == null || s.isEmpty()) return;
            todo = new ArrayList<>(s);
        }
        int barrier = barrierId();
        if (barrier <= 0) return;
        ChunkStore cs = world.getChunkStore();
        int removed = 0;
        for (long k : todo) {
            int x = kx(k), y = ky(k), z = kz(k);
            int cur = PortalFrames.blockAt(cs, x, y, z);
            if (cur == -1) {
                PortalFrames.ensureLoaded(cs, x, y, z, x, y, z);   // ask for it; retried on the next sweep
                continue;
            }
            if (cur == barrier && PortalFrames.setAt(cs, x, y, z, 0)) removed++;
            else if (cur == barrier) continue;   // try again later
            synchronized (DeckPlatform.class) {
                Set<Long> s = PENDING.get(world.getName());
                if (s != null) s.remove(k);
            }
            track(world.getName(), k, false);
        }
        if (removed > 0) LOG.at(Level.INFO).log("[SkyIslands] Removed " + removed + " leftover sky whale deck block(s) in " + world.getName());
    }

    static int barrierId() {
        try {
            return BlockPalette.invisibleId(0);
        } catch (RuntimeException | LinkageError e) {
            return 0;
        }
    }

    // ---------------------------------------------------------------- one deck

    /**
     * Velocity config for the deck carry: no ground/air resistance, so between two of our updates
     * (every 50 ms) the client keeps moving the player at exactly the deck's speed. Built lazily so a
     * missing class never breaks the floor itself.
     */
    @Nullable private static VelocityConfig carryConfig;

    @Nullable
    private static VelocityConfig carryConfig() {
        VelocityConfig c = carryConfig;
        if (c == null) {
            try {
                c = new VelocityConfig();
                c.setGroundResistance(1.0f);
                c.setGroundResistanceMax(1.0f);
                c.setAirResistance(1.0f);
                c.setAirResistanceMax(1.0f);
                carryConfig = c;
            } catch (RuntimeException | LinkageError e) {
                return null;
            }
        }
        return c;
    }

    private final Set<Long> placed = new HashSet<>();
    /** Players this deck currently carries by velocity, with the last velocity sent (x, z). */
    private final Map<PlayerRef, double[]> carried = new HashMap<>();
    @Nullable private World world;
    private boolean has;
    private int ox, oy, oz, ex, ez;   // footprint: x ox..ex, z oz..ez, floor blocks at y oy
    private long lastRetryAt;
    private boolean incomplete;

    /** Teleport-step carry (old behaviour), kept for callers that do not pass a velocity. */
    void update(@Nonnull World w, @Nonnull Store<EntityStore> store, boolean active,
                double cx, double deckTop, double cz, double half) {
        update(w, store, active, cx, deckTop, cz, half, 0.0, 0.0, false);
    }

    /**
     * World thread. Keeps the floor under the deck (centre cx/cz, top surface deckTop, half width
     * half) or, with active false, removes it.
     * <p>
     * With velocityCarry, players standing on the deck get the deck's horizontal velocity (vx, vz,
     * blocks/s) set on their client every call, so the client glides them along continuously with the
     * deck (no teleports, no 1-block jumps); only a vertical step of the floor is still a teleport.
     * The floor always covers the whole visible deck (its footprint rounds outwards), so a player
     * moving with the deck never reaches a gap. Without velocityCarry players are teleported by each
     * whole-block step of the floor.
     */
    void update(@Nonnull World w, @Nonnull Store<EntityStore> store, boolean active,
                double cx, double deckTop, double cz, double half,
                double vx, double vz, boolean velocityCarry) {
        if (!active) {
            clear();
            return;
        }
        int barrier = barrierId();
        if (barrier <= 0) return;
        if (world != null && world != w) clear();
        world = w;
        int nox = (int) Math.floor(cx - half), nex = (int) Math.floor(cx + half - 1e-6);
        int noz = (int) Math.floor(cz - half), nez = (int) Math.floor(cz + half - 1e-6);
        int noy = (int) Math.round(deckTop) - 1;
        if (noy < 1 || noy > 318) {
            clear();
            return;
        }
        boolean moved = !has || nox != ox || nex != ex || noz != oz || nez != ez || noy != oy;
        long now = System.currentTimeMillis();
        if (!moved && !(incomplete && now - lastRetryAt >= RETRY_MS)) {
            if (velocityCarry) carryByVelocity(store, vx, vz);
            else releaseCarried(store);
            return;
        }
        lastRetryAt = now;

        ChunkStore cs = w.getChunkStore();
        Set<Long> want = new HashSet<>();
        for (int x = nox; x <= nex; x++) {
            for (int z = noz; z <= nez; z++) want.add(key(x, noy, z));
        }
        // 1. the new floor first, so nobody drops through the gap
        incomplete = false;
        for (long k : want) {
            if (placed.contains(k)) continue;
            int x = kx(k), y = ky(k), z = kz(k);
            int cur = PortalFrames.blockAt(cs, x, y, z);
            if (cur == -1) {
                incomplete = true;   // section not loaded yet
                continue;
            }
            if (cur != 0) continue;   // never overwrite anything (island blocks, another deck)
            // record before placing: a crash right after leaves a tracked position, never an untracked block
            track(w.getName(), k, true);
            if (PortalFrames.setAt(cs, x, y, z, barrier)) placed.add(k);
            else {
                track(w.getName(), k, false);
                incomplete = true;
            }
        }
        // 2. carry the players standing on the old floor by the same step (with velocity carry the
        //    client already glides them horizontally: only a vertical step is a teleport)
        if (has && (nox != ox || noz != oz || noy != oy)) {
            int dx = nox - ox, dy = noy - oy, dz = noz - oz;
            if (velocityCarry) {
                dx = 0;
                dz = 0;
            }
            if ((dx != 0 || dy != 0 || dz != 0) && Math.abs(dx) <= 2 && Math.abs(dy) <= 2 && Math.abs(dz) <= 2) {
                carry(w, store, ox, oy, oz, ex, ez, dx, dy, dz);
            }
        }
        // 3. then the old floor that is no longer under the deck
        removeExcept(cs, want, barrier);
        has = true;
        ox = nox;
        oy = noy;
        oz = noz;
        ex = nex;
        ez = nez;
        if (velocityCarry) carryByVelocity(store, vx, vz);
        else releaseCarried(store);
        saveNow(false);
    }

    /**
     * Sets the deck's velocity on every player standing on it (not seated), and lets go of players
     * who stepped off: they keep the deck's momentum, which then fades like a normal push.
     */
    private void carryByVelocity(Store<EntityStore> store, double vx, double vz) {
        // a stopped deck (speed 0) needs no carry: leave the players' own movement alone
        if (!has || world == null || Math.hypot(vx, vz) < 0.05) {
            releaseCarried(store);
            return;
        }
        Set<PlayerRef> on = new HashSet<>();
        for (PlayerRef p : new ArrayList<PlayerRef>(world.getPlayerRefs())) {
            try {
                if (riding(p)) continue;
                Vector3d pos = feet(store, p);
                if (pos == null || !standsOn(pos, ox, oy, oz, ex, ez)) continue;
                Ref<EntityStore> ref = p.getReference();
                Velocity vel = store.getComponent(ref, Velocity.getComponentType());
                if (vel == null) continue;
                vel.addInstruction(new Vector3d(vx, 0.0, vz), carryConfig(), ChangeVelocityType.Set);
                carried.put(p, new double[]{vx, vz});
                on.add(p);
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not carry a player on a whale deck");
            }
        }
        for (Map.Entry<PlayerRef, double[]> e : new ArrayList<>(carried.entrySet())) {
            if (on.contains(e.getKey())) continue;
            carried.remove(e.getKey());
            letGo(store, e.getKey(), e.getValue());
        }
    }

    /** Lets go of every player carried by velocity (deck removed or carry turned off). */
    private void releaseCarried(@Nullable Store<EntityStore> store) {
        if (carried.isEmpty()) return;
        for (Map.Entry<PlayerRef, double[]> e : new ArrayList<>(carried.entrySet())) letGo(store, e.getKey(), e.getValue());
        carried.clear();
    }

    /** Hands the carry velocity back to the default (resisted) config, so it fades out naturally. */
    private static void letGo(@Nullable Store<EntityStore> store, PlayerRef p, double[] v) {
        try {
            Ref<EntityStore> ref = p.getReference();
            if (ref == null || !ref.isValid()) return;
            Store<EntityStore> st = store != null && ref.getStore() == store ? store : ref.getStore();
            Velocity vel = st.getComponent(ref, Velocity.getComponentType());
            if (vel != null) vel.addInstruction(new Vector3d(v[0], 0.0, v[1]), null, ChangeVelocityType.Set);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not release a player from a whale deck");
        }
    }

    /** Players (not seated through the ride service) standing on this floor. World thread. */
    List<PlayerRef> standing(@Nonnull Store<EntityStore> store) {
        List<PlayerRef> out = new ArrayList<>();
        if (!has || world == null) return out;
        for (PlayerRef p : new ArrayList<PlayerRef>(world.getPlayerRefs())) {
            Vector3d pos = feet(store, p);
            if (pos != null && standsOn(pos, ox, oy, oz, ex, ez) && !riding(p)) out.add(p);
        }
        return out;
    }

    /** True if a player (not seated through /island board) stands on this floor. */
    boolean occupied(@Nonnull Store<EntityStore> store) {
        if (!has || world == null) return false;
        for (PlayerRef p : new ArrayList<PlayerRef>(world.getPlayerRefs())) {
            Vector3d pos = feet(store, p);
            if (pos != null && standsOn(pos, ox, oy, oz, ex, ez) && !riding(p)) return true;
        }
        return false;
    }

    /** World thread. Removes all of this deck's blocks (only our own Barrier blocks). */
    void clear() {
        releaseCarried(null);
        World w = world;
        has = false;
        incomplete = false;
        if (w == null || placed.isEmpty()) return;
        int barrier = barrierId();
        try {
            removeExcept(w.getChunkStore(), Set.of(), barrier);
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not remove a sky whale deck floor");
        }
        if (!placed.isEmpty()) {
            // section unloaded: hand them to the leftover cleanup
            synchronized (DeckPlatform.class) {
                PENDING.computeIfAbsent(w.getName(), n -> new HashSet<>()).addAll(placed);
            }
            placed.clear();
        }
        saveNow(true);
    }

    private void removeExcept(ChunkStore cs, Set<Long> keep, int barrier) {
        for (long k : new ArrayList<>(placed)) {
            if (keep.contains(k)) continue;
            int x = kx(k), y = ky(k), z = kz(k);
            int cur = PortalFrames.blockAt(cs, x, y, z);
            if (cur == -1) continue;   // not loaded: stays tracked
            if (cur == barrier && barrier > 0 && !PortalFrames.setAt(cs, x, y, z, 0)) continue;
            // gone (or replaced by something else, which we leave alone)
            placed.remove(k);
            if (world != null) track(world.getName(), k, false);
        }
    }

    private static void carry(World w, Store<EntityStore> store, int ox, int oy, int oz, int ex, int ez,
                              int dx, int dy, int dz) {
        for (PlayerRef p : new ArrayList<PlayerRef>(w.getPlayerRefs())) {
            try {
                Ref<EntityStore> ref = p.getReference();
                if (ref == null || !ref.isValid() || ref.getStore() != store || riding(p)) continue;
                Vector3d pos = feet(store, p);
                if (pos == null || !standsOn(pos, ox, oy, oz, ex, ez)) continue;
                TransformComponent tc = store.getComponent(ref, TransformComponent.getComponentType());
                HeadRotation head = store.getComponent(ref, HeadRotation.getComponentType());
                Rotation3f body = tc != null && tc.getRotation() != null ? tc.getRotation() : new Rotation3f();
                Rotation3f look = head != null && head.getRotation() != null ? head.getRotation() : body;
                Vector3d to = new Vector3d(pos).add(dx, dy, dz);
                store.putComponent(ref, Teleport.getComponentType(),
                        Teleport.createExact(to, body, look).withoutVelocityReset());
            } catch (RuntimeException e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not carry a player on a whale deck");
            }
        }
    }

    /** Feet on (or just above) the floor's top surface, inside its footprint. */
    private static boolean standsOn(Vector3d pos, int ox, int oy, int oz, int ex, int ez) {
        double top = oy + 1;
        return pos.x >= ox - 0.3 && pos.x < ex + 1.3 && pos.z >= oz - 0.3 && pos.z < ez + 1.3
                && pos.y >= top - 0.5 && pos.y <= top + 1.6;
    }

    @Nullable
    private static Vector3d feet(Store<EntityStore> store, PlayerRef p) {
        try {
            Ref<EntityStore> ref = p.getReference();
            if (ref == null || !ref.isValid() || ref.getStore() != store) return null;
            TransformComponent tc = store.getComponent(ref, TransformComponent.getComponentType());
            return tc == null ? null : tc.getPosition();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean riding(PlayerRef p) {
        try {
            return RideService.isRiding(p);
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- position keys

    private static long key(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    private static int kx(long k) {
        return (int) (k >> 38) << 6 >> 6;
    }

    private static int kz(long k) {
        return (int) ((k >> 12) & 0x3FFFFFF) << 6 >> 6;
    }

    private static int ky(long k) {
        return (int) (k & 0xFFF);
    }
}
