package com.skyislands.util;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.entity.Frozen;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.logging.Level;

/**
 * Pull #17: every pterodactyl the mod makes (chest delivery, the "great creature" sky event) comes from here.
 *
 * Why: they used to be spawned as ordinary creatures. The event one was never removed at all, and a delivery bird that
 * flew into a part of the sky the server had put to sleep was stored there and came back later on its own, circling
 * forever (whales had the same problem). Now each one is never written to the world save, has an end time, and
 * {@link #sweep} removes any pterodactyl in the island world that isn't on the list.
 */
public final class SkyBirds {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    public static final String ROLE = "Pterodactyl";

    /** Birds that may be in the sky now, and until when (epoch ms). */
    private static final Map<Ref<EntityStore>, Long> TRACKED = new ConcurrentHashMap<>();

    private SkyBirds() {
    }

    /**
     * Spawns one tracked bird. World thread.
     *
     * @param frozen true = its own AI never runs (the caller moves it), false = it flies by itself
     * @param maxMs  removed after this long at the latest
     */
    @Nullable
    public static Ref<EntityStore> spawn(@Nonnull Store<EntityStore> store, @Nonnull String role, @Nonnull Vector3d at,
                                         @Nonnull Rotation3f rot, boolean frozen, long maxMs) {
        NPCPlugin npc = NPCPlugin.get();
        if (!npc.hasRoleName(role)) return null;
        // On the entity BEFORE it is added: a spawn the engine puts off still comes out unsaved.
        var pair = npc.spawnEntity(store, npc.getIndex(role), new Vector3d(at), rot, null,
                (n, holder, st) -> {
                    if (frozen) holder.ensureComponent(Frozen.getComponentType());
                    holder.ensureComponent(Invulnerable.getComponentType());
                    holder.ensureComponent(EntityStore.REGISTRY.getNonSerializedComponentType());
                }, null);
        if (pair == null) return null;
        Ref<EntityStore> ref = pair.first();
        if (ref == null || !ref.isValid()) return null;
        if (frozen) store.ensureComponent(ref, Frozen.getComponentType());
        store.ensureComponent(ref, Invulnerable.getComponentType());
        store.ensureComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType());
        TRACKED.put(ref, System.currentTimeMillis() + maxMs);
        return ref;
    }

    /** Removes a bird now. World thread. */
    public static void remove(@Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> ref) {
        if (ref == null) return;
        TRACKED.remove(ref);
        if (ref.isValid()) store.removeEntity(ref, RemoveReason.REMOVE);
    }

    /** Removes every pterodactyl in this island world that is past its time or that nobody is flying. World thread. */
    public static void sweep(@Nonnull World world) {
        long now = System.currentTimeMillis();
        TRACKED.entrySet().removeIf(e -> !e.getKey().isValid());
        int[] removed = {0};
        BiConsumer<ArchetypeChunk<EntityStore>, CommandBuffer<EntityStore>> visit = (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                NPCComponent npc = chunk.getComponent(i, NPCComponent.getComponentType());
                if (npc == null) continue;
                Ref<EntityStore> ref = chunk.getReferenceTo(i);
                if (ref == null) continue;
                Long until = TRACKED.get(ref);
                if (until == null ? !ROLE.equals(npc.getRoleName()) : now < until) continue;
                TRACKED.remove(ref);
                buffer.removeEntity(ref, RemoveReason.REMOVE);
                removed[0]++;
            }
        };
        try {
            world.getEntityStore().getStore().forEachChunk(NPCComponent.getComponentType(), visit);
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Pterodactyl sweep failed");
        }
        if (removed[0] > 0) {
            LOG.at(Level.INFO).log("[SkyIslands] Removed " + removed[0] + " pterodactyl(s) left in the sky in " + world.getName());
        }
    }
}
