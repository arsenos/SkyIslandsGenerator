package com.skyislands.arrival;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;

import javax.annotation.Nonnull;

/** /welcome: everything a new player gets, again: the language menu, the film, the boat ride and the Welcome page. */
public final class WelcomeCommand extends AbstractPlayerCommand {

    private final IslandService service;

    public WelcomeCommand(@Nonnull IslandService service) {
        super("welcome", "Replay the arrival and the welcome page");
        setPermissionGroup(GameMode.Adventure);
        this.service = service;
    }

    @Override
    protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                           @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
        if (!IslandService.isSkyWorld(world)) {
            WelcomePage.open(service, player);
            return;
        }
        String no = ArrivalService.begin(player, world, true);
        if (!no.isEmpty()) ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, ArrivalService.PREFIX + no));
    }
}
