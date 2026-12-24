package com.skyislands.protect;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.world.World;

import javax.annotation.Nonnull;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Pull #21: Hytale has its own PvP switch for each world ("IsPvpEnabled" in the world's config.json), and it is off unless
 * someone turns it on. While it is off nobody can fight anywhere, whatever an island allows. The mod turns it on for the
 * island world; from there {@link ProtectionSystems} decides: only on islands whose owner turned PvP on, never in the
 * Starter Lobby, at the market or in the open sky. Other worlds are left alone.
 *
 * <p>The setter is looked up by name (its exact name isn't confirmed from the server files), so a different server version
 * can't stop the mod from loading. If it isn't found, the log says what to change by hand.
 */
public final class WorldPvp {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final Set<String> DONE = ConcurrentHashMap.newKeySet();

    private WorldPvp() {
    }

    public static void turnOn(@Nonnull World world) {
        if (!DONE.add(world.getName())) return;
        Object cfg = world.getWorldConfig();
        try {
            if (Boolean.TRUE.equals(read(cfg))) return;   // someone turned it on already
            boolean set = false;
            for (String name : new String[]{"setPvpEnabled", "setIsPvpEnabled", "setPvPEnabled"}) {
                try {
                    Method m = cfg.getClass().getMethod(name, boolean.class);
                    m.invoke(cfg, true);
                    set = true;
                    break;
                } catch (NoSuchMethodException ignored) {
                    // the next name
                }
            }
            for (String name : new String[]{"isPvpEnabled", "pvpEnabled"}) {
                if (set) break;
                try {
                    Field f = cfg.getClass().getDeclaredField(name);
                    f.setAccessible(true);
                    f.setBoolean(cfg, true);
                    set = true;
                } catch (NoSuchFieldException ignored) {
                    // the next name
                }
            }
            if (!set) {
                byHand(world, null);
                return;
            }
            world.getWorldConfig().markChanged();
            LOG.at(Level.INFO).log("[SkyIslands] PvP switch turned on for " + world.getName()
                    + ". Players can still only fight on islands whose owner turned PvP on.");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            byHand(world, e);
        }
    }

    private static Object read(Object cfg) {
        try {
            return cfg.getClass().getMethod("isPvpEnabled").invoke(cfg);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static void byHand(World world, Throwable e) {
        LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not turn on the PvP switch of " + world.getName()
                + ". Set \"IsPvpEnabled\" to true in that world's config.json, or PvP won't work on any island.");
    }
}
