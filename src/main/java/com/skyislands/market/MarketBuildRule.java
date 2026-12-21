package com.skyislands.market;

import com.hypixel.hytale.server.core.universe.PlayerRef;

import javax.annotation.Nullable;

/**
 * Same shape as IslandProtection.BuildRule (added by another batch-10 change). MarketService.install()
 * wraps an instance of this in a java.lang.reflect.Proxy for that interface and puts it in
 * IslandProtection.MARKET_RULE, so this package compiles whether or not that field exists yet.
 */
@FunctionalInterface
public interface MarketBuildRule {
    /** TRUE: allow (stall owner in their stall). FALSE: deny (anyone else in any stall). null: not a stall, normal rules. */
    @Nullable
    Boolean canBuild(PlayerRef player, int x, int y, int z);
}
