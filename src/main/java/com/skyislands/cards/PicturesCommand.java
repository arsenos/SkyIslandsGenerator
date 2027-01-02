package com.skyislands.cards;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.social.Fr;

import javax.annotation.Nonnull;

/** Pull #60. /iadmin pictures: how many islands have their map pictures. /iadmin pictures <code>: make one island's pictures now. */
public final class PicturesCommand extends AbstractPlayerCommand {

    private final IslandService service;

    public PicturesCommand(@Nonnull IslandService service) {
        super("pictures", "The island pictures of the world map: how many there are, or make one again");
        this.service = service;
        addUsageVariant(new One());
    }

    private static void say(PlayerRef to, String english) {
        to.sendMessage(Fr.raw(to, Fr.PREFIX + english));
    }

    @Override
    protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef me, @Nonnull World world) {
        int built = 0;
        StringBuilder without = new StringBuilder();
        for (IslandPlot p : service.registry().allPlots()) {
            if (!p.built()) continue;
            built++;
            if (IslandPictures.box(p.id()) == null) without.append(without.isEmpty() ? "" : ", ").append(p.id());
        }
        say(me, without.isEmpty() ? "Every island has its picture." : "These islands have no picture yet:");
        if (!without.isEmpty()) me.sendMessage(com.hypixel.hytale.server.core.Message.raw("  " + without + "  (" + built + ")"));
    }

    private final class One extends AbstractPlayerCommand {
        private final RequiredArg<String> island = withRequiredArg("code", "The island's code", ArgTypes.STRING);

        One() {
            super("Make the pictures of one island now");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef me, @Nonnull World world) {
            String id = ctx.get(island).trim();
            if (!IslandService.isSkyWorld(world)) say(me, "Go to the sky world first.");
            else if (service.registry().findById(id).isEmpty()) say(me, "There is no island with that code.");
            else say(me, IslandPictures.draw(world, service.registry().findById(id).get(), () -> say(me, "The new pictures are ready.")) ? "Its pictures are being made. You get a message." : "It can't be drawn right now. Try again in a minute.");
        }
    }
}
