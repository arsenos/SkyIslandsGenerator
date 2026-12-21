package com.skyislands.balloons;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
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
 * The walkable basket of a hot-air balloon. The basket is only part of the balloon's model, which
 * has no collision for players, so invisible Barrier blocks are kept where the basket is while a
 * player is around: a floor under the basket floor and a 1-block rim ring where the (low) wicker walls are.
 * <p>
 * Same approach as the sky whale deck: blocks sit on whole positions, so the basket steps one block
 * at a time while the balloon drifts, and players standing in it are moved by the same whole-block
 * step. The balloon slows to a walking pace while a player is near (BalloonService) and its height is
 * eased so the visible basket floor sits exactly on the barrier floor's top.
 * <p>
 * Safety: a block is only placed where there is air (and no player), only our own Barrier blocks are
 * ever removed, and every placed position is written to balloon_deck_blocks.txt in the plugin data
 * folder so a crash leaves nothing behind: leftovers are cleared on the next start once their chunk loads.
 * <p>
 * Everything except {@link #init} and {@link #saveNow} runs on the owning world's thread.
 */
final class BalloonDeck {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final long SAVE_EVERY_MS = 2_000L;
    private static final long RETRY_MS = 1_000L;
    /** Barrier rim height above the floor: 1 block, matching the lowered wicker walls (model walls 6 units, were 18). */
    static final int WALL_HEIGHT = 1;

    // ---------------------------------------------------------------- persistence (all worlds)

    private static final Map<String, Set<Long>> TRACKED = new HashMap<>();
    private static final Map<String, Set<Long>> PENDING = new HashMap<>();
    private static Path file;
    private static boolean dirty;
    private static long lastSaveAt;

    /** Reads the leftovers of the previous run. Call once from BalloonService.install. */
    static synchronized void init(@Nonnull Path dataDir) {
        file = dataDir.resolve("balloon_deck_blocks.txt");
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
        if (n > 0) LOG.at(Level.INFO).log("[SkyIslands] " + n + " balloon basket block(s) left from the last run will be removed.");
    }

    /** Writes the tracked positions if they changed (at most every 2 s unless forced). */
    static synchronized void saveNow(boolean force) {
        if (file == null || !dirty) return;
        long now = System.currentTimeMillis();
        if (!force && now - lastSaveAt < SAVE_EVERY_MS) return;
        lastSaveAt = now;
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Set<Long>> e : TRACKED.entrySet()) {
            if (e.getKey().matches(".*\\s.*")) continue;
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
        synchronized (BalloonDeck.class) {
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
                PortalFrames.ensureLoaded(cs, x, y, z, x, y, z);
                continue;
            }
            if (cur == barrier && PortalFrames.setAt(cs, x, y, z, 0)) removed++;
            else if (cur == barrier) continue;
            synchronized (BalloonDeck.class) {
                Set<Long> s = PENDING.get(world.getName());
                if (s != null) s.remove(k);
            }
            track(world.getName(), k, false);
        }
        if (removed > 0) LOG.at(Level.INFO).log("[SkyIslands] Removed " + removed + " leftover balloon basket block(s) in " + world.getName());
    }

    static int barrierId() {
        try {
            return BlockPalette.invisibleId(0);
        } catch (RuntimeException | LinkageError e) {
            return 0;
        }
    }

    // ---------------------------------------------------------------- one basket

    private final Set<Long> placed = new HashSet<>();
    @Nullable private World world;
    private boolean has;
    private int ox, oy, oz, ex, ez;   // inner floor: x ox..ex, z oz..ez, floor blocks at y oy
    private long lastRetryAt;
    private boolean incomplete;

    /**
     * World thread. Keeps the basket blocks around centre cx/cz with the floor blocks at floorY (their
     * top surface is floorY + 1) and inner half width half, or with active false removes them.
     */
    void update(@Nonnull World w, @Nonnull Store<EntityStore> store, boolean active,
                double cx, double cz, int floorY, double half) {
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
        int noy = floorY;
        if (noy < 1 || noy > 316) {
            clear();
            return;
        }
        boolean moved = !has || nox != ox || nex != ex || noz != oz || nez != ez || noy != oy;
        long now = System.currentTimeMillis();
        if (!moved && !(incomplete && now - lastRetryAt >= RETRY_MS)) return;
        lastRetryAt = now;

        ChunkStore cs = w.getChunkStore();
        Set<Long> want = new HashSet<>();
        Set<Long> walls = new HashSet<>();
        for (int x = nox - 1; x <= nex + 1; x++) {
            for (int z = noz - 1; z <= nez + 1; z++) {
                want.add(key(x, noy, z));
                boolean edge = x == nox - 1 || x == nex + 1 || z == noz - 1 || z == nez + 1;
                if (!edge) continue;
                for (int h = 1; h <= WALL_HEIGHT; h++) {
                    long k = key(x, noy + h, z);
                    want.add(k);
                    walls.add(k);
                }
            }
        }
        List<Vector3d> feet = new ArrayList<>();
        for (PlayerRef p : new ArrayList<PlayerRef>(w.getPlayerRefs())) {
            Vector3d f = feet(store, p);
            if (f != null) feet.add(f);
        }
        // 1. the new blocks first, so nobody drops through the gap
        incomplete = false;
        for (long k : want) {
            if (placed.contains(k)) continue;
            int x = kx(k), y = ky(k), z = kz(k);
            if (walls.contains(k) && playerIn(feet, x, y, z)) {
                incomplete = true;   // never put a wall block into a player; try again in a second
                continue;
            }
            int cur = PortalFrames.blockAt(cs, x, y, z);
            if (cur == -1) {
                incomplete = true;
                continue;
            }
            if (cur != 0) continue;   // never overwrite anything
            track(w.getName(), k, true);
            if (PortalFrames.setAt(cs, x, y, z, barrier)) placed.add(k);
            else {
                track(w.getName(), k, false);
                incomplete = true;
            }
        }
        // 2. carry the players standing in the old basket by the same step
        if (has && (nox != ox || noz != oz || noy != oy)) {
            int dx = nox - ox, dy = noy - oy, dz = noz - oz;
            if (Math.abs(dx) <= 2 && Math.abs(dy) <= 2 && Math.abs(dz) <= 2) {
                carry(w, store, ox, oy, oz, ex, ez, dx, dy, dz);
            }
        }
        // 3. then the old blocks that are no longer part of the basket
        removeExcept(cs, want, barrier);
        has = true;
        ox = nox;
        oy = noy;
        oz = noz;
        ex = nex;
        ez = nez;
        saveNow(false);
    }

    /** True if a player (not seated through the ride service) stands in this basket. */
    boolean occupied(@Nonnull Store<EntityStore> store) {
        if (!has || world == null) return false;
        for (PlayerRef p : new ArrayList<PlayerRef>(world.getPlayerRefs())) {
            Vector3d pos = feet(store, p);
            if (pos != null && standsOn(pos, ox, oy, oz, ex, ez) && !riding(p)) return true;
        }
        return false;
    }

    /** Players (not seated through the ride service) standing in this basket. World thread. */
    List<PlayerRef> standing(@Nonnull Store<EntityStore> store) {
        List<PlayerRef> out = new ArrayList<>();
        if (!has || world == null) return out;
        for (PlayerRef p : new ArrayList<PlayerRef>(world.getPlayerRefs())) {
            Vector3d pos = feet(store, p);
            if (pos != null && standsOn(pos, ox, oy, oz, ex, ez) && !riding(p)) out.add(p);
        }
        return out;
    }

    boolean active() {
        return has;
    }

    /** World thread. Removes all of this basket's blocks (only our own Barrier blocks). */
    void clear() {
        World w = world;
        has = false;
        incomplete = false;
        if (w == null || placed.isEmpty()) return;
        int barrier = barrierId();
        try {
            removeExcept(w.getChunkStore(), Set.of(), barrier);
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not remove a balloon basket floor");
        }
        if (!placed.isEmpty()) {
            synchronized (BalloonDeck.class) {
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
            if (cur == -1) continue;
            if (cur == barrier && barrier > 0 && !PortalFrames.setAt(cs, x, y, z, 0)) continue;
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
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not carry a player in a balloon basket");
            }
        }
    }

    /** Feet inside the basket (inner floor footprint, a little slack), from the floor top to the wall top. */
    private static boolean standsOn(Vector3d pos, int ox, int oy, int oz, int ex, int ez) {
        double top = oy + 1;
        return pos.x >= ox - 0.3 && pos.x < ex + 1.3 && pos.z >= oz - 0.3 && pos.z < ez + 1.3
                && pos.y >= top - 0.5 && pos.y <= top + WALL_HEIGHT + 0.8;
    }

    /** True if a player's body (feet to head, 0.4 wide) overlaps block x, y, z. */
    private static boolean playerIn(List<Vector3d> feet, int x, int y, int z) {
        for (Vector3d f : feet) {
            if (f.x > x - 0.4 && f.x < x + 1.4 && f.z > z - 0.4 && f.z < z + 1.4 && f.y < y + 1 && f.y + 1.9 > y) return true;
        }
        return false;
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
