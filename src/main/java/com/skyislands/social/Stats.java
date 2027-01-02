package com.skyislands.social;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.NameMatching;

import javax.annotation.Nonnull;
import java.util.logging.Level;

/** Batch 11, item 22: the counters behind /stats and the achievements, fed from the game's events. */
public final class Stats {

    private Stats() {
    }

    /** Block placed (protection system, world thread). Achievements are checked every 100 blocks. */
    public static void placed(@Nonnull PlayerRef player) {
        SocialStore.PlayerData d = SocialStore.player(player.getUuid().toString());
        d.blocksPlaced++;
        com.skyislands.progress.Founders.acted(player.getUuid());
        if (d.blocksPlaced % 100 == 0) {
            Achievements.check(player);
            SocialStore.savePlayers();
        }
    }

    public static void broken(@Nonnull PlayerRef player) {
        SocialStore.player(player.getUuid().toString()).blocksBroken++;
        com.skyislands.progress.Founders.acted(player.getUuid());
    }

    /** First to beat a survival boss (BossLoot gives the killer's name). */
    public static void bossBeaten(@Nonnull String killerName) {
        try {
            PlayerRef p = Universe.get().getPlayerByUsername(killerName, NameMatching.EXACT_IGNORE_CASE);
            if (p == null) return;
            SocialStore.player(p.getUuid().toString()).bossesBeaten++;
            SocialStore.savePlayers();
            Achievements.check(p);
        } catch (RuntimeException e) {
            SocialStore.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Boss stat failed");
        }
    }

    /** A market sale paid out to this seller (online or not). */
    public static void marketSale(@Nonnull String sellerUuid) {
        SocialStore.player(sellerUuid).marketSales++;
        SocialStore.savePlayers();
        PlayerRef p = com.skyislands.IslandService.onlinePlayer(sellerUuid);
        if (p != null) Achievements.check(p);
    }
}
