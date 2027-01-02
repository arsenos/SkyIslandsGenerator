package com.skyislands.mounts;

import com.hypixel.hytale.component.Archetype;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.ClientCameraView;
import com.hypixel.hytale.protocol.ServerCameraSettings;
import com.hypixel.hytale.protocol.packets.camera.SetServerCamera;
import com.hypixel.hytale.server.core.event.events.ecs.InventoryActiveSlotRequestEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import javax.annotation.Nonnull;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The camera of a rider: behind the mount, as far as they turned the wheel the last time on that mount. The mouse looks all around; a mount
 * that stands still does not turn along, so a player can look at it from every side.
 *
 * <p>The game has no wheel in its list of keys. It turns the hotbar, and asks the server first: during a ride that question is the zoom.
 */
final class MountCamera {

    private static final Map<UUID, Integer> LEVEL = new ConcurrentHashMap<>();

    private MountCamera() {
    }

    static boolean on(UUID player) {
        return LEVEL.containsKey(player);
    }

    static void show(PlayerRef p, int level) {
        Integer before = LEVEL.put(p.getUuid(), MountZoom.clamp(level));
        if (before != null && before == MountZoom.clamp(level)) return;
        ServerCameraSettings s = new ServerCameraSettings();
        s.distance = (float) MountZoom.LEVELS[MountZoom.clamp(level)];
        s.isFirstPerson = false;
        s.positionLerpSpeed = 0.2f;
        p.getPacketHandler().writeNoCache(new SetServerCamera(ClientCameraView.Custom, true, s));
    }

    /** One step closer (-1) or further (1). The new level, or -1 when they are not riding. */
    static int step(PlayerRef p, int by) {
        Integer now = LEVEL.get(p.getUuid());
        if (now == null) return -1;
        int level = MountZoom.clamp(now + by);
        show(p, level);
        return level;
    }

    /** Their own view comes back. Nothing when it was never changed. */
    static void restore(@Nonnull UUID id, PlayerRef p) {
        if (LEVEL.remove(id) == null || p == null) return;
        p.getPacketHandler().writeNoCache(new SetServerCamera(ClientCameraView.Custom, false, null));
    }

    /** The wheel. Stopped here, the game puts the hotbar back by itself. */
    static final class Wheel extends EntityEventSystem<EntityStore, InventoryActiveSlotRequestEvent> {
        Wheel() {
            super(InventoryActiveSlotRequestEvent.class);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return Archetype.empty();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull InventoryActiveSlotRequestEvent e) {
            if (e.isCancelled() || !e.isClientRequest()) return;
            PlayerRef p = chunk.getComponent(index, PlayerRef.getComponentType());
            if (p == null || !on(p.getUuid())) return;
            int by = MountZoom.wheel(e.getPreviousSlot(), e.getNewSlot());
            if (by == 0) return;
            e.setCancelled(true);
            Mounts.zoom(p, by);
        }
    }
}
