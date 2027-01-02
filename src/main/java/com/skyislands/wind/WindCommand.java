package com.skyislands.wind;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.social.Fr;

import javax.annotation.Nonnull;

/** Pull #60: /iadmin wind: the wind where you are. /iadmin wind 110: how fast the corridors carry. */
public final class WindCommand extends AbstractPlayerCommand {

    public WindCommand() {
        super("wind", "The wind where you are: height, direction and speed");
        addUsageVariant(new Speed());
    }

    @Override
    protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
        world.execute(() -> say(ctx, WindService.tell(player, world)));
    }

    private static void say(CommandContext ctx, String text) {
        ctx.sendMessage(Fr.raw(ctx, "[Sky Islands] " + text));
    }

    private static final class Speed extends AbstractPlayerCommand {
        private final RequiredArg<Integer> blocks;

        Speed() {
            super("How fast the wind corridors carry");
            blocks = withRequiredArg("speed", "Blocks a second, 20 to 300", ArgTypes.INTEGER);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            int n = ctx.get(blocks);
            if (n < 20 || n > 300) {
                say(ctx, "Pick a speed from 20 to 300.");
                return;
            }
            WindService.speed(n);
            say(ctx, "The wind corridors carry up to " + n + " blocks a second now.");
        }
    }
}
