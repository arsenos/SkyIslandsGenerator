package com.skyislands.protect;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistry;
import com.skyislands.grid.Realms;
import com.skyislands.grid.SkyGrid;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Who may change what. An island's claim is its whole square footprint (the 100-block tiles it was
 * placed on), grown by {@link #MARGIN_BLOCKS} on every side and then rounded out to whole 32-block
 * chunks, at every height. Inside it only the owner, trusted players and admins may build. Server
 * islands (Starter Lobby, trading island, portal islands: owner {@link IslandPlot#SYSTEM_OWNER}) are
 * admin-only. Outside every claim anyone may build (sky bridges).
 */
public final class IslandProtection {

    /** Extra protected ring around the island's footprint (edge noise, trees, a little yard). */
    public static final int MARGIN_BLOCKS = 32;
    /** Claims are rounded out to whole chunks of this size (Hytale chunks are 32 x 32 columns). */
    public static final int CHUNK_BLOCKS = 32;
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

    /**
     * The claimed block rectangle of an island, inclusive: {minX, minZ, maxX, maxZ}. Square footprint
     * (tiles) + margin, rounded out to chunk borders, so a claim always covers whole chunks.
     */
    @Nonnull
    public static int[] claimBounds(@Nonnull IslandPlot p) {
        int span = Math.max(p.footprintTiles() * SkyGrid.TILE_SIZE, p.islandWidth());
        int half = span / 2;
        int cx = p.centerWorldX(), cz = p.centerWorldZ();
        int minX = Math.floorDiv(cx - half - MARGIN_BLOCKS, CHUNK_BLOCKS) * CHUNK_BLOCKS;
        int minZ = Math.floorDiv(cz - half - MARGIN_BLOCKS, CHUNK_BLOCKS) * CHUNK_BLOCKS;
        int maxX = (Math.floorDiv(cx + half + MARGIN_BLOCKS, CHUNK_BLOCKS) + 1) * CHUNK_BLOCKS - 1;
        int maxZ = (Math.floorDiv(cz + half + MARGIN_BLOCKS, CHUNK_BLOCKS) + 1) * CHUNK_BLOCKS - 1;
        return new int[]{minX, minZ, maxX, maxZ};
    }

    /** True if the block column (x, z) lies in this island's claim. */
    public static boolean inClaim(@Nonnull IslandPlot p, int x, int z) {
        int[] b = claimBounds(p);
        return x >= b[0] && x <= b[2] && z >= b[1] && z <= b[3];
    }

    /** The island whose claim holds this block column, or null (open sky). Closest centre wins. */
    @Nullable
    public IslandPlot plotAt(int x, int z) {
        IslandPlot best = null;
        long bestD2 = Long.MAX_VALUE;
        for (IslandPlot p : registry.allPlots()) {
            if (!Realms.current(p)) continue; // islands of old, deleted sky worlds have nothing here
            if (!inClaim(p, x, z)) continue;
            long dx = x - p.centerWorldX();
            long dz = z - p.centerWorldZ();
            long d2 = dx * dx + dz * dz;
            if (d2 < bestD2) {
                best = p;
                bestD2 = d2;
            }
        }
        return best;
    }

    public static boolean isAdmin(@Nonnull PlayerRef player) {
        return player.hasPermission(ADMIN_PERMISSION) || player.hasPermission(SkyGrid.UNLIMITED_PERMISSION);
    }

    /** Owner or trusted (admins are checked separately). Server islands have no members. */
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
        String whose;
        if (plot.isStarter()) {
            whose = IslandRegistry.STARTER_ID.equals(plot.id()) || plot.ownerName().isEmpty()
                    ? "the Starter Lobby" : "the " + plot.ownerName();
        } else {
            whose = plot.ownerName().isEmpty() ? "someone else's island" : plot.ownerName() + "'s island";
        }
        player.sendMessage(Message.raw("[Sky Islands] You can't " + what + " on " + whose
                + (plot.isStarter() ? " (server island)." : ". Ask the owner to /island trust you.")));
    }

    /** Drop throttle state for a player (optional, e.g. on disconnect). */
    public void forget(@Nonnull UUID player) {
        lastMessage.remove(player);
    }
}
