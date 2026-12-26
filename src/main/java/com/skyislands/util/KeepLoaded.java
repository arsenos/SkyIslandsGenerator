package com.skyislands.util;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;

import javax.annotation.Nonnull;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps the chunk sections under moving sky entities (whales, balloons, clouds) loaded and ticking.
 *
 * Why: the engine stops ticking and unloads every section outside all players' view spheres
 * (SectionUnloadingSystem). An entity in such a section is unloaded with it, and our entities are
 * NonSerialized, so they simply vanished and were spawned again when the player came closer:
 * the "whales flicker as I move around" bug. A section with keep-loaded set is left alone.
 *
 * All calls on the world thread. Sections are ref-counted across owners.
 */
public final class KeepLoaded {

    private static final int GENERATE = 0;

    private static final class Held {
        final World world;
        final Set<Long> keys = new HashSet<>();
        Held(World world) { this.world = world; }
    }

    private static final Map<Object, Held> OWNERS = new ConcurrentHashMap<>();
    /** world name + section key -> count / section ref */
    private static final Map<String, Integer> COUNT = new HashMap<>();
    private static final Map<String, Ref<ChunkStore>> REFS = new HashMap<>();
    private static final Set<String> LOADING = new HashSet<>();

    private KeepLoaded() {
    }

    private static long key(int bx, int by, int bz) {
        long cx = bx >> 5, cy = by >> 5, cz = bz >> 5;
        return ((cx & 0xFFFFFFL) << 32) | ((cz & 0xFFFFFFL) << 8) | (cy & 0xFFL);
    }

    /**
     * Holds the section at (x, y, z) and the one at (x + aheadX, y, z + aheadZ) for owner; releases
     * the owner's other sections.
     */
    public static synchronized void hold(@Nonnull Object owner, @Nonnull World world, double x, double y, double z,
                            double aheadX, double aheadZ) {
        int by = (int) Math.clamp(Math.floor(y), 0, 319);
        int[][] pts = {
                {(int) Math.floor(x), by, (int) Math.floor(z)},
                {(int) Math.floor(x + aheadX), by, (int) Math.floor(z + aheadZ)},
        };
        Held h = OWNERS.computeIfAbsent(owner, o -> new Held(world));
        Set<Long> want = new HashSet<>();
        Map<Long, int[]> at = new HashMap<>();
        for (int[] p : pts) {
            long k = key(p[0], p[1], p[2]);
            want.add(k);
            at.putIfAbsent(k, p);
        }
        for (Long k : new HashSet<>(h.keys)) {
            if (!want.contains(k)) {
                h.keys.remove(k);
                dec(h.world, k);
            }
        }
        for (Long k : want) {
            if (h.keys.add(k)) {
                int[] p = at.get(k);
                inc(world, k, p[0], p[1], p[2]);
            }
        }
    }

    /** Pull #40: holds this section too, beside what the owner holds already; {@link #release} lets go of all of them. */
    public static synchronized void also(@Nonnull Object owner, @Nonnull World world, int bx, int by, int bz) {
        int y = Math.clamp(by, 0, 319);
        long k = key(bx, y, bz);
        if (OWNERS.computeIfAbsent(owner, o -> new Held(world)).keys.add(k)) inc(world, k, bx, y, bz);
    }

    public static synchronized void release(@Nonnull Object owner) {
        Held h = OWNERS.remove(owner);
        if (h == null) return;
        for (Long k : h.keys) dec(h.world, k);
        h.keys.clear();
    }

    private static void inc(World world, long k, int bx, int by, int bz) {
        String id = world.getName() + ":" + k;
        int n = COUNT.merge(id, 1, Integer::sum);
        if (n > 1 || LOADING.contains(id)) return;
        LOADING.add(id);
        try {
            world.getChunkStore().getChunkSectionReferenceAtBlockAsync(bx, by, bz, GENERATE)
                    .whenComplete((ref, err) -> world.execute(() -> { synchronized (KeepLoaded.class) {
                        LOADING.remove(id);
                        if (ref == null || !ref.isValid()) return;
                        if (COUNT.getOrDefault(id, 0) <= 0) return;   // released while loading
                        ChunkSection sec = world.getChunkStore().getStore().getComponent(ref, ChunkSection.getComponentType());
                        if (sec == null) return;
                        sec.addKeepLoaded();
                        REFS.put(id, ref);
                    } }));
        } catch (RuntimeException e) {
            LOADING.remove(id);
        }
    }

    private static void dec(World world, long k) {
        String id = world.getName() + ":" + k;
        Integer n = COUNT.get(id);
        if (n == null) return;
        if (n > 1) {
            COUNT.put(id, n - 1);
            return;
        }
        COUNT.remove(id);
        Ref<ChunkStore> ref = REFS.remove(id);
        if (ref == null || !ref.isValid()) return;
        try {
            ChunkSection sec = world.getChunkStore().getStore().getComponent(ref, ChunkSection.getComponentType());
            if (sec != null) sec.removeKeepLoaded();
        } catch (RuntimeException ignored) {
            // section already gone
        }
    }

    /** Releases everything (plugin shutdown). */
    public static synchronized void releaseAll() {
        for (Object o : new HashSet<>(OWNERS.keySet())) release(o);
    }
}
