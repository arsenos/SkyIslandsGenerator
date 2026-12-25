package com.skyislands.command;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.cards.Cards;
import com.skyislands.cards.CardsPage;
import com.skyislands.grid.IslandPlot;

import javax.annotation.Nonnull;

/** Pull #22: /island character and /island card, the two card menus. Only added once cards can be shown ({@link Cards#ready}). */
final class IslandCardCommands {

    private IslandCardCommands() {
    }

    static void addTo(@Nonnull AbstractCommand island, @Nonnull IslandService service) {
        if (!Cards.ready()) return;
        island.addSubCommand(new Character(service));
        island.addSubCommand(new CardCmd(service));
        island.addSubCommand(new ShowCard());
    }

    static final class Character extends AbstractPlayerCommand {
        private final IslandService service;

        Character(IslandService service) {
            super("character", "Your Character Cards: make a character to play, or change it");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            CardsPage.openCharacters(service, player, ref, store);
        }
    }

    /** Pull #29: also the key F9 ({@code cards/CardKey}). */
    static final class ShowCard extends AbstractPlayerCommand {
        ShowCard() {
            super("showcard", "Show the card of the island you are on once more");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            Cards.showAgain(player);
        }
    }

    static final class CardCmd extends AbstractPlayerCommand {
        private final IslandService service;

        CardCmd(IslandService service) {
            super("card", "Your Island Cards: the story visitors see when they arrive");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot plot = IslandProtectCommands.targetIsland(service, ctx, player, false);
            if (plot != null) CardsPage.openIsland(service, player, ref, store, plot);
        }
    }
}
