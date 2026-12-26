package com.skyislands.film;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.social.Chat;
import com.skyislands.social.Notice;

import javax.annotation.Nonnull;

/** Pull #39: /i tour (the film of the island you stand on) and /i topfilm (Pull #40: the trailer, the same film a new player gets). */
public final class FilmCommands {

    private FilmCommands() {
    }

    public static final class Tour extends AbstractPlayerCommand {
        public Tour(@Nonnull IslandService service) {
            super("tour", "Watch the film of the island you stand on");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            String no = FilmMaker.again(player, world, Chat.islandUnder(player));
            if (no != null) Notice.VISITOR.show(player, no);
        }
    }

    public static final class Top extends AbstractPlayerCommand {
        public Top() {
            super("topfilm", "Watch the film of The Floating Isles again, with this week's top islands");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            String no = FilmMaker.top(player, world);
            if (no != null) Notice.VISITOR.show(player, no);
        }
    }
}
