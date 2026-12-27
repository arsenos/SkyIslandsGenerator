package com.skyislands.moderation;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.skyislands.grid.IslandPlot;
import com.skyislands.protect.IslandProtection;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Checks before a player is flown to someone else's island with /island visit (or the Visit button):
 * banned from that island, the island closed to visitors (only trusted players, any level, may come),
 * hit by another player in the last {@link #COMBAT_MS} ms (no escaping a fight), and visit spam: the same
 * island visited 3 times within a minute blocks visits there for a minute ({@link RequestLimiter}).
 * Admins skip all of it.
 *
 * <p>Call {@link #refuseVisit} right before {@code service.teleportToIsland(player, target)}; if it
 * returns a message, send that and don't teleport.
 */
public final class VisitGuard {

    public static final long COMBAT_MS = 10_000;

    private static final Map<UUID, Long> LAST_PLAYER_HIT = new ConcurrentHashMap<>();

    private VisitGuard() {
    }

    /**
     * Null if the visit may go ahead (the cooldown then starts), else the message to show the player
     * (already prefixed with "[Sky Islands] ").
     */
    @Nullable
    public static String refuseVisit(@Nonnull PlayerRef visitor, @Nonnull IslandPlot target) {
        if (IslandProtection.isAdmin(visitor) || target.isStarter()) return null;
        UUID id = visitor.getUuid();
        String uuid = id.toString();
        if (!target.ownerUuid().equals(uuid) && IslandBans.isBanned(target, uuid)) {
            String whose = target.ownerName().isEmpty() ? "that island" : target.ownerName() + "'s island";
            return ModIO.PREFIX + "You are banned from " + whose + ".";
        }
        boolean member = com.skyislands.moderation.IslandTrust.canVisitClosed(target, uuid);
        if (!member && !com.skyislands.protect.IslandFlags.get().get(target.id(),
                com.skyislands.protect.IslandFlags.Flag.VISITS_OPEN)) {
            String whose = target.ownerName().isEmpty() ? "That island" : target.ownerName() + "'s island";
            return ModIO.PREFIX + whose + " is closed to visitors right now.";
        }
        long now = System.currentTimeMillis();
        Long hit = LAST_PLAYER_HIT.get(id);
        if (hit != null && now - hit < COMBAT_MS) {
            return ModIO.PREFIX + "You can't fly away during a fight. Try again in " + secs(COMBAT_MS - (now - hit)) + ".";
        }
        if (!member) {
            long wait = RequestLimiter.check(uuid, target.ownerUuid(), "visit");
            if (wait > 0) {
                return ModIO.PREFIX + "That's a lot of visits to the same island. Please wait " + RequestLimiter.seconds(wait) + ".";
            }
        }
        return null;
    }

    /** Pull #31: true when this island lets this player in. Only asks: no waiting time starts and nothing is counted. */
    public static boolean isOpenTo(@Nonnull PlayerRef visitor, @Nonnull IslandPlot target) {
        String uuid = visitor.getUuid().toString();
        if (IslandProtection.isAdmin(visitor) || target.isStarter() || target.ownerUuid().equals(uuid)) return true;
        return !IslandBans.isBanned(target, uuid) && (IslandTrust.canVisitClosed(target, uuid)
                || com.skyislands.protect.IslandFlags.get().get(target.id(), com.skyislands.protect.IslandFlags.Flag.VISITS_OPEN));
    }

    /** Milliseconds left before this player counts as out of a fight (0 if not fighting). */
    public static long combatLeftMs(@Nonnull UUID player) {
        Long hit = LAST_PLAYER_HIT.get(player);
        if (hit == null) return 0;
        long left = COMBAT_MS - (System.currentTimeMillis() - hit);
        return Math.max(0, left);
    }

    /** Called by the damage system when another player really hurt this player. */
    static void recordPlayerHit(@Nonnull UUID victim) {
        LAST_PLAYER_HIT.put(victim, System.currentTimeMillis());
    }

    /** Drop state for a player who left (optional). */
    public static void forget(@Nonnull UUID player) {
        LAST_PLAYER_HIT.remove(player);
    }

    private static String secs(long ms) {
        long s = Math.max(1, (ms + 999) / 1000);
        return s + " second" + (s == 1 ? "" : "s");
    }
}
