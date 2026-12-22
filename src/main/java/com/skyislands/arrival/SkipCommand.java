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

import javax.annotation.Nonnull;

/** /skip: off the arrival boat, straight onto the Starter Lobby plaza and the Welcome page. */
public final class SkipCommand extends AbstractPlayerCommand {

    public SkipCommand() {
        super("skip", "Skip the arrival ride");
        setPermissionGroup(GameMode.Adventure);
    }

    @Override
    protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                           @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
        ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, ArrivalService.PREFIX + ArrivalService.skip(player)));
    }
}
