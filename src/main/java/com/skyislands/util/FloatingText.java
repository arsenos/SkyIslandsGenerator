package com.skyislands.util;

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
 * Lines of floating text stacked downward from a top point (the trick the lobby's waypoint board uses):
 * each line is a frozen, invulnerable, never-saved NPC (Empty_Role, shrunk to 1%) carrying a Nameplate.
 * Used by the batch 12 lobby boards, the top islands board and the market rent signs. World thread only.
 */
public final class FloatingText {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    public static final String ROLE = "Empty_Role";
    private static final float SCALE = 0.01f;
    private static final long RETRY_MS = 30_000L;
    private static volatile boolean warned;

    private final List<Ref<EntityStore>> refs = new ArrayList<>();
    private final List<String> shown = new ArrayList<>();
    private double[] shownAt;
    private long failedAt;

    /**
     * Shows these lines with the first one at (x, topY, z), each next one {@code spacing} lower, facing
     * (fx, fz). Respawns everything when the count or the spot changed or a line went missing, else only
     * renames lines whose text changed.
     */
    public void update(Store<EntityStore> store, double x, double topY, double z, double fx, double fz,
                       double spacing, List<String> lines) {
        if (lines.isEmpty()) {
            despawn(store);
            return;
        }
        double[] at = {x, topY, z, spacing};
        boolean allValid = refs.size() == lines.size() && java.util.Arrays.equals(at, shownAt);
        if (allValid) {
            for (Ref<EntityStore> r : refs) {
                if (r == null || !r.isValid()) {
                    allValid = false;
                    break;
                }
            }
        }
        if (!allValid) {
            long now = System.currentTimeMillis();
            if (failedAt > 0 && now - failedAt < RETRY_MS) return;
            despawn(store);
            Rotation3f rot = Rotation3f.lookAt(fx, 0.0, fz);
            for (int i = 0; i < lines.size(); i++) {
                Ref<EntityStore> r = spawnLine(store, new Vector3d(x, topY - i * spacing, z), rot, lines.get(i));
                if (r == null) {
                    despawn(store);
                    failedAt = now;   // wait RETRY_MS before trying again
                    return;
                }
                refs.add(r);
                shown.add(lines.get(i));
            }
            shownAt = at;
            failedAt = 0;
            return;
        }
        for (int i = 0; i < lines.size(); i++) {
            String text = lines.get(i);
            if (text.equals(shown.get(i))) continue;
            try {
                store.putComponent(refs.get(i), Nameplate.getComponentType(), new Nameplate(text));
                shown.set(i, text);
            } catch (RuntimeException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not update a floating text line");
            }
        }
    }

    @Nullable
    private static Ref<EntityStore> spawnLine(Store<EntityStore> store, Vector3d where, Rotation3f rot, String text) {
        NPCPlugin npc = NPCPlugin.get();
        if (!npc.hasRoleName(ROLE)) {
            if (!warned) LOG.at(Level.WARNING).log("[SkyIslands] Floating text: role " + ROLE + " missing; boards show no text.");
            warned = true;
            return null;
        }
        // an empty nameplate may not render at all: keep blank lines as a single space
        String shownText = text.isEmpty() ? " " : text;
        try {
            var pair = npc.spawnEntity(store, npc.getIndex(ROLE), where, rot, null,
                    (c, holder, st) -> {
                        holder.ensureComponent(Frozen.getComponentType());
                        holder.ensureComponent(Invulnerable.getComponentType());
                        holder.ensureComponent(EntityStore.REGISTRY.getNonSerializedComponentType());
                        holder.putComponent(EntityScaleComponent.getComponentType(), new EntityScaleComponent(SCALE));
                        holder.putComponent(Nameplate.getComponentType(), new Nameplate(shownText));
                    }, null);
            if (pair == null) return null;
            Ref<EntityStore> ref = pair.first();
            if (ref == null || !ref.isValid()) return null;
            store.ensureComponent(ref, Frozen.getComponentType());
            store.ensureComponent(ref, Invulnerable.getComponentType());
            store.ensureComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType());
            store.putComponent(ref, EntityScaleComponent.getComponentType(), new EntityScaleComponent(SCALE));
            store.putComponent(ref, Nameplate.getComponentType(), new Nameplate(shownText));
            return ref;
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not spawn a floating text line");
            return null;
        }
    }

    public void despawn(Store<EntityStore> store) {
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

    /** Splits text into lines of at most {@code width} characters on spaces ("" stays one blank line). */
    public static List<String> wrap(String text, int width) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isBlank()) {
            out.add("");
            return out;
        }
        StringBuilder line = new StringBuilder();
        for (String word : text.strip().split("\\s+")) {
            if (line.length() > 0 && line.length() + 1 + word.length() > width) {
                out.add(line.toString());
                line.setLength(0);
            }
            if (line.length() > 0) line.append(' ');
            line.append(word);
        }
        if (line.length() > 0) out.add(line.toString());
        return out;
    }
}
