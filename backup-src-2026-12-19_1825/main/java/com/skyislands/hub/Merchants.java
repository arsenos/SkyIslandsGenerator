package com.skyislands.hub;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import org.joml.Vector3d;

import javax.annotation.Nullable;
import java.util.logging.Level;

/**
 * Two barter merchants behind the counters of the north and south stalls (vanilla roles that open a
 * barter shop on use). Invulnerable and never saved: they are respawned whenever a player is near and
 * one is missing (e.g. after a restart or when the chunk unloaded). World thread only.
 */
final class Merchants {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    /** Stall index (0 N, 1 E, 2 S, 3 W) -> role candidates, first existing wins. */
    private static final int[] STALLS = {0, 2};
    private static final String[][] ROLES = {
            {"Klops_Merchant", "Kweebec_Merchant", "Temple_Klops_Merchant"},
            {"Kweebec_Merchant", "Klops_Merchant", "Temple_Kweebec_Merchant"},
    };
    private static final long RETRY_MS = 30_000L;

    @SuppressWarnings("unchecked")
    private final Ref<EntityStore>[] refs = new Ref[STALLS.length];
    private final String[] roles = new String[STALLS.length];
    private long nextTry;

    void ensure(World w, Store<EntityStore> store, double[] spawn) {
        boolean missing = false;
        for (Ref<EntityStore> r : refs) {
            if (r == null || !r.isValid()) missing = true;
        }
        if (!missing) return;
        long now = System.currentTimeMillis();
        if (now < nextTry) return;
        nextTry = now + RETRY_MS;
        int y0 = MarketBuilder.plazaY(w.getChunkStore(), spawn);
        if (y0 == MarketBuilder.NOT_READY) return;
        for (int i = 0; i < STALLS.length; i++) {
            if (refs[i] != null && refs[i].isValid()) continue;
            String role = pick(ROLES[i]);
            if (role == null) continue;
            double[] p = MarketBuilder.merchantSpot(spawn, y0, STALLS[i]);
            // face the plaza centre
            Rotation3f rot = Rotation3f.lookAt(Math.floor(spawn[0]) + 0.5 - p[0], 0.0, Math.floor(spawn[2]) + 0.5 - p[2]);
            refs[i] = spawn(store, role, new Vector3d(p[0], p[1], p[2]), rot);
            roles[i] = role;
            if (refs[i] != null) {
                LOG.at(Level.INFO).log("[SkyIslands] Trading island merchant " + role + " at " + (int) p[0] + ", " + (int) p[1] + ", " + (int) p[2] + " in " + w.getName());
            }
        }
    }

    @Nullable
    private static String pick(String[] candidates) {
        NPCPlugin npc = NPCPlugin.get();
        for (String r : candidates) {
            try {
                if (npc.hasRoleName(r)) return r;
            } catch (RuntimeException ignored) {
                // next
            }
        }
        return null;
    }

    @Nullable
    private static Ref<EntityStore> spawn(Store<EntityStore> store, String role, Vector3d pos, Rotation3f rot) {
        NPCPlugin npc = NPCPlugin.get();
        try {
            var pair = npc.spawnEntity(store, npc.getIndex(role), pos, rot, null,
                    (c, holder, st) -> {
                        holder.ensureComponent(Invulnerable.getComponentType());
                        holder.ensureComponent(EntityStore.REGISTRY.getNonSerializedComponentType());
                    }, null);
            if (pair == null) return null;
            Ref<EntityStore> ref = pair.first();
            if (ref == null || !ref.isValid()) return null;
            store.ensureComponent(ref, Invulnerable.getComponentType());
            store.ensureComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType());
            return ref;
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not spawn merchant " + role);
            return null;
        }
    }

    String describe() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < refs.length; i++) {
            if (i > 0) sb.append(", ");
            sb.append(roles[i] == null ? "none" : roles[i]).append(refs[i] != null && refs[i].isValid() ? " (here)" : " (missing)");
        }
        return sb.toString();
    }

    void despawn(Store<EntityStore> store) {
        for (int i = 0; i < refs.length; i++) {
            Ref<EntityStore> r = refs[i];
            refs[i] = null;
            try {
                if (r != null && r.isValid()) store.removeEntity(r, RemoveReason.REMOVE);
            } catch (RuntimeException ignored) {
                // already gone
            }
        }
    }
}
