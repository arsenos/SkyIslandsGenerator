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
 * Who may change what. An island's claim is a square around its real centre: half its width plus
 * {@link #CLAIM_MARGIN} blocks on every side (the most its edge noise and trees reach), at every
 * height, with no rounding. Inside it only the owner, trusted players and admins may build. Server
 * islands (Starter Lobby, trading island, portal islands: owner {@link IslandPlot#SYSTEM_OWNER}) are
 * admin-only. Just outside a player island's claim is a no-build ring (see {@link ProtectionConfig});
 * beyond that anyone may build (sky bridges).
 */
public final class IslandProtection {

    /** Protected blocks past half the island's width on every side (= how far edge noise / trees reach). */
    public static final int CLAIM_MARGIN = SkyGrid.EDGE_MARGIN;
    /** Default no-build ring outside player claims (the live value is ProtectionConfig.noBuildRing; 0 = off). */
    public static final int NO_BUILD_RING = ProtectionConfig.NO_BUILD_RING;
    /** Extra ring around the footprint for the old chunk-rounded box ({@link #chunkClaimBounds}). */
    public static final int MARGIN_BLOCKS = 32;
    /** The old box is rounded out to whole chunks of this size (Hytale chunks are 32 x 32 columns). */
    public static final int CHUNK_BLOCKS = 32;
    /** Permission that bypasses all island protection. Operators ("*") have it too. */
    public static final String ADMIN_PERMISSION = "skyislands.admin";
    private static final long MESSAGE_COOLDOWN_MS = 3000;

    /**
     * A second opinion on block changes, used by the market for its stalls. Return null for "no
     * opinion" (normal island rules apply), TRUE to allow, FALSE to refuse. Admins are always allowed
     * and never asked. Called on the world thread for every block break / damage / place / use.
     */
    public interface BuildRule {
        /** null = no opinion */
        @Nullable Boolean canBuild(PlayerRef player, int x, int y, int z);
    }

    /** Set by the market (stalls on the market island); null = no market rule. */
    public static volatile BuildRule MARKET_RULE = null;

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
     * The protected block square of an island, inclusive: {minX, minZ, maxX, maxZ}. Island centre
     * +- (width / 2 + {@link #CLAIM_MARGIN}), all heights, no chunk rounding. The map draws this exact
     * square as the island's protected area.
     */
    @Nonnull
    public static int[] claimBounds(@Nonnull IslandPlot p) {
        int half = Math.max(0, p.islandWidth()) / 2 + CLAIM_MARGIN;
        int cx = p.centerWorldX(), cz = p.centerWorldZ();
        return new int[]{cx - half, cz - half, cx + half, cz + half};
    }

    /** How many blocks the claim reaches past half the island's width. */
    public static int claimMargin() {
        return CLAIM_MARGIN;
    }

    /**
     * The old, bigger box: square footprint (tiles) + {@link #MARGIN_BLOCKS}, rounded out to whole
     * chunks, inclusive {minX, minZ, maxX, maxZ}. Only used to keep mobs off server islands.
     */
    @Nonnull
    public static int[] chunkClaimBounds(@Nonnull IslandPlot p) {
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

    /**
     * Every player island whose no-build ring holds this column: outside its claim but within the
     * ring size of it. Server islands have no ring. Empty when the ring is off.
     */
    @Nonnull
    public java.util.List<IslandPlot> ringPlotsAt(int x, int z) {
        int ring = ProtectionConfig.get().noBuildRing();
        if (ring <= 0) return java.util.List.of();
        java.util.List<IslandPlot> out = new java.util.ArrayList<>(1);
        for (IslandPlot p : registry.allPlots()) {
            if (p.isStarter() || !Realms.current(p)) continue;
            int[] b = claimBounds(p);
            if (x < b[0] - ring || x > b[2] + ring || z < b[1] - ring || z > b[3] + ring) continue;
            if (x >= b[0] && x <= b[2] && z >= b[1] && z <= b[3]) continue; // inside the claim itself
            out.add(p);
        }
        return out;
    }

    /** The closest player island whose no-build ring holds this column, or null. */
    @Nullable
    public IslandPlot ringPlotAt(int x, int z) {
        IslandPlot best = null;
        long bestD2 = Long.MAX_VALUE;
        for (IslandPlot p : ringPlotsAt(x, z)) {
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

    /**
     * The market's answer for this block, or null when it has no opinion (no rule set, or the player
     * is an admin, who is always allowed). A rule that throws counts as no opinion.
     */
    @Nullable
    public static Boolean marketDecision(@Nonnull PlayerRef player, int x, int y, int z) {
        BuildRule rule = MARKET_RULE;
        if (rule == null || isAdmin(player)) return null;
        try {
            return rule.canBuild(player, x, y, z);
        } catch (RuntimeException e) {
            return null;
        }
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

    /** "the Starter Lobby", "the Trading Island", "Sam's island" or "someone else's island". */
    @Nonnull
    public static String whose(@Nonnull IslandPlot plot) {
        if (plot.isStarter()) {
            return IslandRegistry.STARTER_ID.equals(plot.id()) || plot.ownerName().isEmpty()
                    ? "the Starter Lobby" : "the " + plot.ownerName();
        }
        return plot.ownerName().isEmpty() ? "someone else's island" : plot.ownerName() + "'s island";
    }

    /** "This is Sam's island" / "This is the Starter Lobby (server island)". */
    @Nonnull
    public static String protectedAreaText(@Nonnull IslandPlot plot) {
        return "This is " + whose(plot) + (plot.isStarter() ? " (server island)" : "");
    }

    /**
     * Sends "This is Sam's island: you can't break blocks here." at most once every 3 s per player.
     * {@code what} is the action, e.g. "break blocks".
     */
    public void deny(@Nonnull PlayerRef player, @Nonnull IslandPlot plot, @Nonnull String what) {
        tell(player, protectedAreaText(plot) + ": you can't " + what + " here."
                + (plot.isStarter() ? "" : " Ask the owner to /island trust you."));
    }

    /** Sends one "[Sky Islands] " line, sharing deny()'s 3-second throttle. */
    public void tell(@Nonnull PlayerRef player, @Nonnull String text) {
        long now = System.currentTimeMillis();
        Long last = lastMessage.get(player.getUuid());
        if (last != null && now - last < MESSAGE_COOLDOWN_MS) return;
        lastMessage.put(player.getUuid(), now);
        player.sendMessage(Message.raw("[Sky Islands] " + text));
    }

    /** Drop throttle state for a player (optional, e.g. on disconnect). */
    public void forget(@Nonnull UUID player) {
        lastMessage.remove(player);
    }
}
