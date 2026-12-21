package com.skyislands.protect;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.spawn.ISpawnProvider;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.portals.PortalService;
import org.joml.Vector3i;

import javax.annotation.Nonnull;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Batch 11, item 2: in the weekly survival world, nobody but admins can build or break within
 * survivalSpawnRadius blocks (social.json, default 24) of the world's spawn, so it can't be blocked.
 * The spawn is read from the world's own spawn provider (the same one the portal uses) and cached
 * per world name until the world is remade.
 */
public final class SurvivalSpawn {

    private static final Map<String, double[]> SPAWN = new ConcurrentHashMap<>();

    private SurvivalSpawn() {
    }

    static boolean denied(CommandBuffer<EntityStore> buffer, @Nonnull PlayerRef player, @Nonnull Vector3i pos) {
        World world;
        try {
            world = buffer.getExternalData().getWorld();
        } catch (RuntimeException e) {
            return false;
        }
        if (world == null || !PortalService.isPortalWorld(world.getName())) return false;
        int r = com.skyislands.social.SocialConfig.get().survivalSpawnRadius;
        if (r <= 0 || IslandProtection.isAdmin(player)) return false;
        double[] s = spawnOf(world);
        if (s == null) return false;
        double dx = pos.x + 0.5 - s[0], dz = pos.z + 0.5 - s[1];
        return dx * dx + dz * dz <= (double) r * r;
    }

    private static double[] spawnOf(World world) {
        String key = world.getName() + "#" + PortalService.weekIndex();   // a new week = a new world
        double[] cached = SPAWN.get(key);
        if (cached != null) return cached;
        try {
            ISpawnProvider sp = world.getWorldConfig().getSpawnProvider();
            Transform[] pts = sp == null ? null : sp.getSpawnPoints();
            if (pts == null || pts.length == 0 || pts[0] == null) return null;
            double[] s = {pts[0].getPosition().x, pts[0].getPosition().z};
            SPAWN.clear();
            SPAWN.put(key, s);
            return s;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
