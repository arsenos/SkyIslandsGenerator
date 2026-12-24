package com.skyislands.eggs;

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
import java.util.List;

/** Pull #21: /islandadmin egg (list), /islandadmin egg cow, /islandadmin egg cow 5. Staff only, like all of /islandadmin. */
public final class EggCommand extends AbstractPlayerCommand {

    public EggCommand() {
        super("egg", "Make animal eggs to sell at the market: /islandadmin egg <animal> <how many>");
        addUsageVariant(new One());
        addUsageVariant(new Many());
    }

    private static void say(CommandContext ctx, String text) {
        ctx.sendMessage(Fr.raw(ctx, "[Sky Islands] " + text));
    }

    @Override
    protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                           @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
        say(ctx, "Animal eggs: " + AnimalEggs.names() + ". Example: /islandadmin egg cow 5");
        List<String> missing = AnimalEggs.missing();
        if (!missing.isEmpty()) say(ctx, "Not on this server: " + String.join(", ", missing) + ".");
    }

    static final class One extends AbstractPlayerCommand {
        private final RequiredArg<String> animal;

        One() {
            super("Make one egg of this animal");
            animal = withRequiredArg("animal", "cow, pig, sheep, chicken, goat, horse, rabbit or turkey", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            say(ctx, AnimalEggs.make(player, ctx.get(animal), 1));
        }
    }

    static final class Many extends AbstractPlayerCommand {
        private final RequiredArg<String> animal;
        private final RequiredArg<Integer> amount;

        Many() {
            super("Make several eggs of this animal");
            animal = withRequiredArg("animal", "cow, pig, sheep, chicken, goat, horse, rabbit or turkey", ArgTypes.STRING);
            amount = withRequiredArg("amount", "How many, 1 to " + AnimalEggs.MAX_STACK, ArgTypes.INTEGER);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            say(ctx, AnimalEggs.make(player, ctx.get(animal), ctx.get(amount)));
        }
    }
}
