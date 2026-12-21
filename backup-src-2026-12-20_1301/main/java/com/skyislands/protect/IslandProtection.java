package com.skyislands.protect;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistry;
import com.skyislands.grid.SkyGrid;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Who may change what. An island's protected area is a circle of radius
 * {@code islandWidth / 2 + MARGIN_BLOCKS} around its center, at every height. Inside it only the
 * owner, trusted players and admins may build; the Starter Lobby is admin-only. Outside every
 * island anyone may build (sky bridges).
 */
public final class IslandProtection {

    /** Extra protected ring around the island's nominal width (edge noise, trees, a little yard). */
    public static final int MARGIN_BLOCKS = 32;
    /** Permission that bypasses all island protection. Operators ("*") have it too. */
    public static final String ADMIN_PERMISSION = "skyislands.admin";
    private static final long MESSAGE_COOLDOWN_MS = 3000;

    private final IslandRegistry registry;
    private final Map<UUID, Long> lastMessage = new ConcurrentHashMap<>();

    public IslandProtection(@Nonnull IslandRegistry registry) {
        this.registry = registry;
    }

    @Nonnull
    public IslandRegistry registry() {
        return registry;
    }

    /** The island whose protected area holds this block column, or null (open sky). */
    @Nullable
    public IslandPlot plotAt(int x, int z) {
        IslandPlot best = null;
        long bestD2 = Long.MAX_VALUE;
        for (IslandPlot p : registry.allPlots()) {
            long r = p.islandWidth() / 2 + MARGIN_BLOCKS;
            long dx = x - p.centerWorldX();
            long dz = z - p.centerWorldZ();
            long d2 = dx * dx + dz * dz;
            if (d2 <= r * r && d2 < bestD2) {
                best = p;
                bestD2 = d2;
            }
        }
        return best;
    }

    public static boolean isAdmin(@Nonnull PlayerRef player) {
        return player.hasPermission(ADMIN_PERMISSION) || player.hasPermission(SkyGrid.UNLIMITED_PERMISSION);
    }

    /** Owner or trusted (admins are checked separately). The Starter Lobby has no members. */
    public static boolean isMember(@Nonnull IslandPlot plot, @Nonnull String uuid) {
        if (plot.isStarter()) return false;
        return plot.ownerUuid().equals(uuid) || plot.trustedPlayers().contains(uuid);
    }

    /** May this player break/place blocks and use everything inside this island's area? */
    public static boolean canBuild(@Nonnull PlayerRef player, @Nullable IslandPlot plot) {
        if (plot == null) return true;
        return isMember(plot, player.getUuid().toString()) || isAdmin(player);
    }

    /** Convenience: may this player build at the block (x, z)? */
    public boolean canBuildAt(@Nonnull PlayerRef player, int x, int z) {
        return canBuild(player, plotAt(x, z));
    }

    /** Sends "you can't do that here" at most once every 3 s per player. */
    public void deny(@Nonnull PlayerRef player, @Nonnull IslandPlot plot, @Nonnull String what) {
        long now = System.currentTimeMillis();
        Long last = lastMessage.get(player.getUuid());
        if (last != null && now - last < MESSAGE_COOLDOWN_MS) return;
        lastMessage.put(player.getUuid(), now);
        String whose = plot.isStarter() ? "the Starter Lobby"
                : (plot.ownerName().isEmpty() ? "someone else's island" : plot.ownerName() + "'s island");
        player.sendMessage(Message.raw("[Sky Islands] You can't " + what + " on " + whose
                + (plot.isStarter() ? "." : ". Ask the owner to /island trust you.")));
    }

    /** Drop throttle state for a player (optional, e.g. on disconnect). */
    public void forget(@Nonnull UUID player) {
        lastMessage.remove(player);
    }
}
