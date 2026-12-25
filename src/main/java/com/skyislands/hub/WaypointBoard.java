package com.skyislands.hub;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.entity.Frozen;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import org.joml.Vector3d;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/**
 * Floating text lines in front of the lobby's waypoint board. Each line is a frozen, invulnerable,
 * never-saved NPC (Empty_Role, a mannequin shrunk to 1%) carrying a Nameplate with the text.
 * World thread only.
 */
final class WaypointBoard {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    static final String ROLE = "Empty_Role";
    private static final float SCALE = 0.01f;
    private static final double TOP = 4.7;
    private static final double SPACING = 0.32;
    private static final long RETRY_MS = 30_000L;

    private final List<Ref<EntityStore>> refs = new ArrayList<>();
    private final List<String> shown = new ArrayList<>();
    private long nextSpawnTry;
    private boolean warned;

    void update(Store<EntityStore> store, int[] pos, List<String> lines) {
        if (lines.isEmpty()) return;
        boolean allValid = refs.size() == lines.size();
        for (Ref<EntityStore> r : refs) {
            if (r == null || !r.isValid()) {
                allValid = false;
                break;
            }
        }
        if (!allValid) {
            long now = System.currentTimeMillis();
            if (now < nextSpawnTry) return;
            nextSpawnTry = now + RETRY_MS;
            despawn(store);
            for (int i = 0; i < lines.size(); i++) {
                Ref<EntityStore> r = spawnLine(store, pos, i, lines.get(i));
                if (r == null) {
                    despawn(store);
                    return;
                }
                refs.add(r);
                shown.add(lines.get(i));
            }
            return;
        }
        for (int i = 0; i < lines.size(); i++) {
            String text = lines.get(i);
            if (text.equals(shown.get(i))) continue;
            try {
                store.putComponent(refs.get(i), Nameplate.getComponentType(), com.skyislands.util.Names.line(text));
                shown.set(i, text);
            } catch (RuntimeException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not update a waypoint line");
            }
        }
    }

    @Nullable
    private Ref<EntityStore> spawnLine(Store<EntityStore> store, int[] pos, int i, String text) {
        NPCPlugin npc = NPCPlugin.get();
        if (!npc.hasRoleName(ROLE)) {
            if (!warned) LOG.at(Level.WARNING).log("[SkyIslands] Waypoint board: role " + ROLE + " missing; only /island waypoints works.");
            warned = true;
            return null;
        }
        // in front of the board (north side, facing the spawn)
        Vector3d where = new Vector3d(pos[0] + 0.5, pos[1] + TOP - i * SPACING, pos[2] - 0.6);
        Rotation3f rot = Rotation3f.lookAt(0.0, 0.0, -1.0);
        try {
            var pair = npc.spawnEntity(store, npc.getIndex(ROLE), where, rot, null,
                    (c, holder, st) -> {
                        holder.ensureComponent(Frozen.getComponentType());
                        holder.ensureComponent(Invulnerable.getComponentType());
                        holder.ensureComponent(EntityStore.REGISTRY.getNonSerializedComponentType());
                        holder.putComponent(EntityScaleComponent.getComponentType(), new EntityScaleComponent(SCALE));
                        holder.putComponent(Nameplate.getComponentType(), com.skyislands.util.Names.line(text));
                    }, null);
            if (pair == null) return null;
            Ref<EntityStore> ref = pair.first();
            if (ref == null || !ref.isValid()) return null;
            store.ensureComponent(ref, Frozen.getComponentType());
            store.ensureComponent(ref, Invulnerable.getComponentType());
            store.ensureComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType());
            store.putComponent(ref, EntityScaleComponent.getComponentType(), new EntityScaleComponent(SCALE));
            store.putComponent(ref, Nameplate.getComponentType(), com.skyislands.util.Names.line(text));
            return ref;
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not spawn a waypoint line");
            return null;
        }
    }

    void despawn(Store<EntityStore> store) {
        for (Ref<EntityStore> r : refs) {
            try {
                if (r != null && r.isValid()) store.removeEntity(r, RemoveReason.REMOVE);
            } catch (RuntimeException ignored) {
                // already gone
            }
        }
        refs.clear();
        shown.clear();
    }
}
