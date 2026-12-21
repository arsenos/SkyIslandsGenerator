package com.skyislands.command;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.SkyGrid;

import javax.annotation.Nonnull;

/**
 * Old /createisland command, kept as a shortcut for "/island create" with default settings.
 * It no longer runs "worldgen reload --clear" (that command deletes every saved chunk).
 */
public class CreateIslandCommand extends AbstractPlayerCommand {

    private final IslandService service;

    public CreateIslandCommand(@Nonnull IslandService service) {
        super("createisland", "Shortcut for /island create");
        setPermissionGroup(GameMode.Adventure);
        this.service = service;
    }

    @Override
    protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                           @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
        if (!IslandService.isSkyWorld(world)) {
            IslandCommand.say(ctx, "Islands can only be created in the sky world.");
            return;
        }
        if (!service.canCreateAnother(player)) {
            IslandCommand.say(ctx, "You already have the maximum of " + service.limits().limitFor(player.getUuid().toString()) + " islands.");
            return;
        }
        IslandPlot plot = service.createIsland(player, world, SkyGrid.DEFAULT_ISLAND_WIDTH, null, true);
        IslandCommand.say(ctx, "Claimed a spot at " + plot.centerWorldX() + ", " + plot.centerWorldZ()
                + ". You'll be teleported when it's built.");
    }
}
