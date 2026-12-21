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
        com.skyislands.ui.IslandCreatorPage.open(service, player, ref, store, world);
    }
}
