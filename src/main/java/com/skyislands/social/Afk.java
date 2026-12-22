package com.skyislands.social;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.protect.IslandProtection;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Batch 11, item 14: after 5 minutes without moving, looking around or chatting, "AFK" shows over the
 * player's head (their nameplate becomes "[AFK] Name"); a warning at 14 minutes; at 15 minutes they
 * are disconnected with a friendly message. Staff are tagged but never disconnected. Times are in
 * social.json.
 */
public final class Afk {

    private record Seen(double x, double y, double z, long since) {
    }

    private static final Map<UUID, Seen> LAST = new ConcurrentHashMap<>();
    private static final Set<UUID> TAGGED = ConcurrentHashMap.newKeySet();
    private static final Set<UUID> WARNED = ConcurrentHashMap.newKeySet();

    private Afk() {
    }

    /** Chat or any action: the player is back. */
    public static void activity(@Nonnull PlayerRef player) {
        UUID id = player.getUuid();
        Seen s = LAST.get(id);
        if (s != null) LAST.put(id, new Seen(s.x, s.y, s.z, System.currentTimeMillis()));
        WARNED.remove(id);
        if (TAGGED.remove(id)) setNameplate(player, player.getUsername());
    }

    public static void forget(@Nonnull UUID id) {
        LAST.remove(id);
        TAGGED.remove(id);
        WARNED.remove(id);
    }

    public static boolean isAfk(@Nonnull UUID id) {
        return TAGGED.contains(id);
    }

    /** Every few seconds (scheduler thread). */
    static void tick(SocialConfig c) {
        if (!c.afkEnabled) return;
        long now = System.currentTimeMillis();
        long tagAfter = c.afkTagMinutes * 60_000L;
        long kickAfter = c.afkKickMinutes * 60_000L;
        for (PlayerRef p : Universe.get().getPlayers()) {
            UUID id = p.getUuid();
            Vector3d pos;
            try {
                pos = p.getTransform().getPosition();
            } catch (RuntimeException e) {
                continue;
            }
            Seen s = LAST.get(id);
            if (s == null || Math.abs(s.x - pos.x) > 0.3 || Math.abs(s.y - pos.y) > 0.3 || Math.abs(s.z - pos.z) > 0.3) {
                LAST.put(id, new Seen(pos.x, pos.y, pos.z, now));
                if (s != null) activity(p);
                continue;
            }
            long idle = now - s.since;
            if (idle >= tagAfter && TAGGED.add(id)) setNameplate(p, "[AFK] " + p.getUsername());
            boolean staff = IslandProtection.isAdmin(p) || p.hasPermission(com.skyislands.moderation.Moderation.MODERATOR_PERMISSION);
            if (staff || kickAfter <= 0) continue;
            if (idle >= kickAfter - 60_000L && WARNED.add(id)) Lang.say(p, "afk.soon");
            if (idle >= kickAfter) {
                forget(id);
                disconnect(p, Lang.t(p, "afk.kick", c.afkKickMinutes));
            }
        }
    }

    private static void setNameplate(PlayerRef p, String text) {
        try {
            World w = Universe.get().getWorld(p.getWorldUuid());
            if (w == null) return;
            w.execute(() -> {
                Ref<EntityStore> ref = p.getReference();
                if (ref == null || !ref.isValid()) return;
                Store<EntityStore> store = ref.getStore();
                store.putComponent(ref, Nameplate.getComponentType(), new Nameplate(text));
            });
        } catch (RuntimeException e) {
            SocialStore.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] AFK nameplate failed");
        }
    }

    /**
     * Disconnects with a reason: the connection's own disconnect if reachable (with a String or a Message),
     * else the server's kick command. Batch 13 (item 44): the kick command took the reason as extra words,
     * which this server ignores ("No reason specified"), so it now passes it as --reason="...".
     */
    private static void disconnect(PlayerRef p, String reason) {
        try {
            Method gh = p.getClass().getMethod("getPacketHandler");
            Object handler = gh.invoke(p);
            if (handler != null) {
                for (Method d : handler.getClass().getMethods()) {
                    if (!d.getName().equals("disconnect") || d.getParameterCount() != 1) continue;
                    Class<?> t = d.getParameterTypes()[0];
                    if (t == String.class) {
                        d.invoke(handler, reason);
                        return;
                    }
                    if (t == com.hypixel.hytale.server.core.Message.class) {
                        d.invoke(handler, com.hypixel.hytale.server.core.Message.raw(reason));
                        return;
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // fall back to the command
        }
        try {
            var cm = com.hypixel.hytale.server.core.command.system.CommandManager.get();
            String safe = reason.replace("\"", "'");
            cm.handleCommand(com.hypixel.hytale.server.core.console.ConsoleSender.INSTANCE,
                    "kick " + p.getUsername() + " --reason=\"" + safe + "\"");
            SocialStore.LOG.at(Level.INFO).log("[SkyIslands] AFK: " + p.getUsername() + " disconnected after being inactive (kick command).");
        } catch (Throwable t) {
            SocialStore.LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Could not disconnect AFK player " + p.getUsername());
        }
    }
}
