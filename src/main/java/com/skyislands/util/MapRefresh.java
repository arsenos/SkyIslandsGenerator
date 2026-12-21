package com.skyislands.util;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.world.World;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/**
 * Asks the server's in-game world map (M) to redraw after an island is built. The map draws an area
 * once and keeps the picture; islands are built block by block afterwards, so without this the map
 * can show the empty sky or old terrain there.
 *
 * <p>The world map's Java API isn't available to this project at build time, so everything is looked
 * up at runtime: if the server has no matching method, nothing happens (logged once), and
 * {@code /islandadmin mapinfo} lists what the server does have, so the right call can be added.
 */
public final class MapRefresh {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    /** Method names on the world map manager that drop its cached pictures, tried in this order. */
    private static final String[] CLEAR_METHODS = {"clearImages", "clearImageCache", "clearCache"};
    private static volatile boolean warned;

    private MapRefresh() {
    }

    /** World thread. Drops the world map's cached pictures so built islands show up. True if a call worked. */
    public static boolean afterBuild(@Nonnull World world) {
        Object manager = manager(world);
        if (manager == null) {
            warnOnce("[SkyIslands] In-game map: this server version has no world map manager the plugin can find; "
                    + "new islands may show late on the map. Run /islandadmin mapinfo and send the output to the mod author.");
            return false;
        }
        for (String name : CLEAR_METHODS) {
            Method m = noArg(manager, name);
            if (m == null) continue;
            try {
                m.invoke(manager);
                LOG.at(Level.INFO).log("[SkyIslands] In-game map: called " + manager.getClass().getSimpleName() + "." + name
                        + "() so the new island is redrawn.");
                return true;
            } catch (ReflectiveOperationException | RuntimeException e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] In-game map: " + name + "() failed");
            }
        }
        warnOnce("[SkyIslands] In-game map: no known 'redraw' method on " + manager.getClass().getName()
                + "; new islands may show late on the map. Run /islandadmin mapinfo and send the output to the mod author.");
        return false;
    }

    /** Lines describing the world map manager and its no-argument methods (for /islandadmin mapinfo). */
    @Nonnull
    public static List<String> describe(@Nonnull World world) {
        List<String> out = new ArrayList<>();
        List<String> getters = new ArrayList<>();
        for (Method m : world.getClass().getMethods()) {
            if (m.getParameterCount() == 0 && m.getName().toLowerCase(java.util.Locale.ROOT).contains("map")) {
                getters.add(m.getName() + "() -> " + m.getReturnType().getSimpleName());
            }
        }
        out.add("World map getters on " + world.getClass().getSimpleName() + ": " + (getters.isEmpty() ? "none" : String.join(", ", getters)));
        Object manager = manager(world);
        if (manager == null) {
            out.add("No world map manager found.");
            return out;
        }
        List<String> methods = new ArrayList<>();
        for (Method m : manager.getClass().getMethods()) {
            if (m.getDeclaringClass() == Object.class) continue;
            StringBuilder sig = new StringBuilder(m.getName()).append('(');
            Class<?>[] p = m.getParameterTypes();
            for (int i = 0; i < p.length; i++) sig.append(i > 0 ? ", " : "").append(p[i].getSimpleName());
            methods.add(sig.append(')').toString());
        }
        methods.sort(null);
        out.add("Manager " + manager.getClass().getName() + " methods: " + String.join(", ", methods));
        return out;
    }

    @Nullable
    private static Object manager(World world) {
        for (Method m : world.getClass().getMethods()) {
            if (m.getParameterCount() != 0) continue;
            String n = m.getName();
            if (!n.equals("getWorldMapManager") && !n.equals("getWorldMap") && !n.equals("getMapManager")) continue;
            try {
                m.trySetAccessible();
                Object r = m.invoke(world);
                if (r != null) return r;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // try the next one
            }
        }
        return null;
    }

    @Nullable
    private static Method noArg(Object target, String name) {
        for (Method m : target.getClass().getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == 0) {
                m.trySetAccessible();
                return m;
            }
        }
        return null;
    }

    private static void warnOnce(String text) {
        if (warned) return;
        warned = true;
        LOG.at(Level.WARNING).log(text);
    }
}
