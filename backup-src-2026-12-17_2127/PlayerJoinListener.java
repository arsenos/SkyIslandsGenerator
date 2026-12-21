package com.skyislands;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.SkyGrid;

import javax.annotation.Nonnull;
import java.util.Optional;

/** Gives every new player their own island the first time they enter the sky world. */
public final class PlayerJoinListener {

    private final IslandService service;

    public PlayerJoinListener(@Nonnull IslandService service) {
        this.service = service;
    }

    public void onPlayerReady(@Nonnull PlayerReadyEvent event) {
        PlayerRef player = event.getPlayer().getPlayerRef();
        if (player == null) {
            return;
        }
        World world = Universe.get().getWorld(player.getWorldUuid());
        if (!IslandService.isSkyWorld(world)) {
            return;
        }
        String uuid = player.getUuid().toString();
        Optional<IslandPlot> existing = service.registry().findByOwner(uuid);
        if (existing.isEmpty()) {
            player.sendMessage(Message.raw("[Sky Islands] Welcome! Your own floating island is being built "
                    + "out in the sky. You'll be taken there when it's ready."));
            service.createIsland(player, world, SkyGrid.DEFAULT_ISLAND_WIDTH, null, true);
            return;
        }
        IslandPlot plot = existing.get();
        if (!plot.ownerName().equals(player.getUsername())) {
            service.registry().replace(plot.withOwnerName(player.getUsername()));
        }
        service.resumeBuildIfNeeded(world, plot, false);
    }
}
