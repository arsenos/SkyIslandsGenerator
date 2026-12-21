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
 * banned from that island, hit by another player in the last {@link #COMBAT_MS} ms (no escaping a
 * fight), and a {@link #COOLDOWN_MS} cooldown between visits. Admins skip all three.
 *
 * <p>Call {@link #refuseVisit} right before {@code service.teleportToIsland(player, target)}; if it
 * returns a message, send that and don't teleport.
 */
public final class VisitGuard {

    public static final long COOLDOWN_MS = 30_000;
    public static final long COMBAT_MS = 10_000;

    private static final Map<UUID, Long> LAST_VISIT = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_PLAYER_HIT = new ConcurrentHashMap<>();

    private VisitGuard() {
    }

    /**
     * Null if the visit may go ahead (the cooldown then starts), else the message to show the player
     * (already prefixed with "[Sky Islands] ").
     */
    @Nullable
    public static String refuseVisit(@Nonnull PlayerRef visitor, @Nonnull IslandPlot target) {
        if (IslandProtection.isAdmin(visitor)) return null;
        UUID id = visitor.getUuid();
        String uuid = id.toString();
        if (!target.ownerUuid().equals(uuid) && IslandBans.isBanned(target, uuid)) {
            String whose = target.ownerName().isEmpty() ? "that island" : target.ownerName() + "'s island";
            return ModIO.PREFIX + "You are banned from " + whose + ".";
        }
        long now = System.currentTimeMillis();
        Long hit = LAST_PLAYER_HIT.get(id);
        if (hit != null && now - hit < COMBAT_MS) {
            return ModIO.PREFIX + "You can't fly away during a fight. Try again in " + secs(COMBAT_MS - (now - hit)) + ".";
        }
        Long last = LAST_VISIT.get(id);
        if (last != null && now - last < COOLDOWN_MS) {
            return ModIO.PREFIX + "Please wait " + secs(COOLDOWN_MS - (now - last)) + " before visiting another island.";
        }
        LAST_VISIT.put(id, now);
        return null;
    }

    /** Called by the damage system when another player really hurt this player. */
    static void recordPlayerHit(@Nonnull UUID victim) {
        LAST_PLAYER_HIT.put(victim, System.currentTimeMillis());
    }

    /** Drop state for a player who left (optional). */
    public static void forget(@Nonnull UUID player) {
        LAST_VISIT.remove(player);
        LAST_PLAYER_HIT.remove(player);
    }

    private static String secs(long ms) {
        long s = Math.max(1, (ms + 999) / 1000);
        return s + " second" + (s == 1 ? "" : "s");
    }
}
