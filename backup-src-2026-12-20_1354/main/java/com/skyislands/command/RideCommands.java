package com.skyislands.command;

import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.skyislands.IslandService;

import javax.annotation.Nonnull;

/**
 * Formerly /island board and /island leave. Riding by command was removed (Sam, 2026-12-20): players
 * reach whales and balloons physically (grappling hook) and stand on the whale's deck.
 * Kept only so an old {@code RideCommands.addTo(this, service)} call still compiles; it registers nothing.
 * Remove that call from IslandCommand and then this file can be deleted.
 */
@Deprecated
public final class RideCommands {

    private RideCommands() {
    }

    /** No-op: registers no sub-commands any more. */
    @Deprecated
    public static void addTo(@Nonnull AbstractCommandCollection island, @Nonnull IslandService service) {
        // intentionally empty
    }
}
