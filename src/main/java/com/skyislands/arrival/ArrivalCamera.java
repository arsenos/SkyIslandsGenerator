package com.skyislands.arrival;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.PlayerRef;

import javax.annotation.Nonnull;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Third-person camera for the arrival ride (Pull #21).
 *
 * <p>It sends the game's own "set server camera" message, as a public modding guide describes it: a custom view, first
 * person off, a few blocks behind the player; the same message with no settings gives the player their own camera back.
 * The names come from that guide and are not confirmed against the server jar, so everything is looked up by name: if one
 * is missing, nothing changes, the ride shows the "press your camera view key" hint as before, and the log says why.
 */
public final class ArrivalCamera {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final String PROTOCOL = "com.hypixel.hytale.protocol.";
    /** Blocks between the camera and the player: far enough to see the boat, near enough to see yourself. */
    private static final float DISTANCE = 12f;

    private static final Set<UUID> SWITCHED = ConcurrentHashMap.newKeySet();
    private static volatile boolean warned;

    private ArrivalCamera() {
    }

    /**
     * Puts the player's camera behind them for the ride.
     *
     * @return true if the camera was switched (then the ride skips the "press the camera key" hint)
     */
    public static boolean tryThirdPerson(@Nonnull PlayerRef player) {
        try {
            Class<?> settingsClass = Class.forName(PROTOCOL + "ServerCameraSettings");
            Object settings = settingsClass.getConstructor().newInstance();
            set(settings, "distance", DISTANCE, true);
            set(settings, "isFirstPerson", false, true);
            set(settings, "positionLerpSpeed", 0.2f, false);
            send(player, true, settingsClass, settings);
            SWITCHED.add(player.getUuid());
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (!warned) {
                warned = true;
                LOG.at(Level.INFO).log("[SkyIslands] Arrival: the camera couldn't be switched to third person on this server version ("
                        + e + "); players see the camera key hint instead.");
            }
            return false;
        }
    }

    /** Gives the player their own camera back. Does nothing when it wasn't switched. */
    public static void restore(@Nonnull PlayerRef player) {
        if (!SWITCHED.remove(player.getUuid())) return;
        try {
            send(player, false, Class.forName(PROTOCOL + "ServerCameraSettings"), null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Arrival: could not give " + player.getUsername() + " their camera back");
        }
    }

    /** SetServerCamera(ClientCameraView.Custom, locked, settings) */
    private static void send(PlayerRef player, boolean locked, Class<?> settingsClass, Object settings) throws ReflectiveOperationException {
        Class<?> viewClass = Class.forName(PROTOCOL + "ClientCameraView");
        Object custom = null;
        for (Object v : viewClass.getEnumConstants()) if (v.toString().equalsIgnoreCase("Custom")) custom = v;
        if (custom == null) throw new NoSuchFieldException("ClientCameraView.Custom");
        Constructor<?> make = Class.forName(PROTOCOL + "packets.camera.SetServerCamera").getConstructor(viewClass, boolean.class, settingsClass);
        Object packet = make.newInstance(custom, locked, settings);
        Object handler = player.getPacketHandler();
        for (Method m : handler.getClass().getMethods()) {
            if (!m.getName().equals("writeNoCache") || m.getParameterCount() != 1 || !m.getParameterTypes()[0].isInstance(packet)) continue;
            m.trySetAccessible();
            m.invoke(handler, packet);
            return;
        }
        throw new NoSuchMethodException("writeNoCache(" + packet.getClass().getSimpleName() + ")");
    }

    private static void set(Object o, String field, Object value, boolean needed) throws ReflectiveOperationException {
        try {
            Field f = o.getClass().getField(field);
            f.set(o, value);
        } catch (NoSuchFieldException | IllegalArgumentException e) {
            if (needed) throw new NoSuchFieldException("ServerCameraSettings." + field);
        }
    }
}
