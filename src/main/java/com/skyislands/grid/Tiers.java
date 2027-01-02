package com.skyislands.grid;

import com.hypixel.hytale.server.core.universe.PlayerRef;

import javax.annotation.Nonnull;
import java.util.List;

/**
 * Rank tiers that decide a player's maximum island width and island count. Loaded from
 * config.json by {@link SkyConfig}. A player's tier is the last tier in the list whose permission
 * node "skyislands.tier.&lt;name&gt;" they hold, otherwise the first tier ("starter", called "default" before batch 11).
 */
public final class Tiers {

    public static final String PERMISSION_PREFIX = "skyislands.tier.";

    /** {@code maxStalls}: Pull #36, how many market stalls this rank may rent. */
    public record Tier(String name, int maxWidth, int maxIslands, int maxStalls) {
        public String permission() {
            return PERMISSION_PREFIX + name;
        }
    }

    private static volatile List<Tier> tiers = List.of(
            new Tier("starter", 800, 1, 1),
            new Tier("tier2", 1000, 4, 2),
            new Tier("tier3", 1200, 5, 3),
            new Tier("tier4", 1400, 8, 4));

    private Tiers() {}

    public static List<Tier> all() {
        return tiers;
    }

    static void set(@Nonnull List<Tier> list) {
        tiers = List.copyOf(list);
    }

    /** The default tier (first in the list). */
    public static Tier defaultTier() {
        return tiers.get(0);
    }

    /** The tier with this name (case-insensitive), or null. */
    public static Tier byName(@Nonnull String name) {
        for (Tier t : tiers) {
            if (t.name().equalsIgnoreCase(name)) {
                return t;
            }
        }
        return null;
    }

    /** The level that counts for this player: the one they were given, or the one their rank opens when that is higher (Pull #62). */
    @Nonnull
    public static Tier tierFor(@Nonnull PlayerRef player) {
        return com.skyislands.progress.SkyRanks.level(player, given(player));
    }

    /** The highest tier the player holds the permission for, else the default tier. */
    @Nonnull
    private static Tier given(@Nonnull PlayerRef player) {
        List<Tier> list = tiers;
        for (int i = list.size() - 1; i >= 1; i--) {
            if (player.hasPermission(list.get(i).permission())) {
                return list.get(i);
            }
        }
        return list.get(0);
    }
}
