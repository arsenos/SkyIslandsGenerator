package com.skyislands.command;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.portals.PortalService;

import javax.annotation.Nonnull;

/** /iadmin portals &lt;status|reset|place|tp|coords&gt; - manage the weekly survival portal on the Starter Lobby. */
public final class PortalAdminCommands {

    private PortalAdminCommands() {
    }

    public static void addToAdmin(@Nonnull AbstractCommandCollection admin, @Nonnull IslandService service) {
        admin.addSubCommand(new Portals());
    }

    static final class Portals extends AbstractCommandCollection {
        Portals() {
            super("portals", "Weekly survival portal: status, reset, place, tp, coords");
            addSubCommand(new Status());
            addSubCommand(new Reset());
            addSubCommand(new Place());
            addSubCommand(new Tp());
            addSubCommand(new Coords());
        }
    }

    static final class Coords extends CommandBase {
        Coords() {
            super("coords", "Where the survival gate and its return gate are");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            var list = PortalService.active();
            if (list.isEmpty()) IslandCommand.say(ctx, "The survival portal is not set up yet.");
            for (var p : list) {
                IslandCommand.say(ctx, p.gateName() + " on the Starter Lobby at " + p.x() + ", " + p.y() + ", " + p.z()
                        + " in " + p.hostWorld() + ", leads to " + p.survivalWorld()
                        + (p.found() ? " (first in this week: " + p.finder() + ")" : " (nobody in yet this week)")
                        + ". /iadmin portals tp to go there.");
            }
        }
    }

    static final class Status extends CommandBase {
        Status() {
            super("status", "Show the survival portal, its world and the next reset");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            for (String line : PortalService.status()) {
                IslandCommand.say(ctx, line);
            }
        }
    }

    static final class Reset extends CommandBase {
        Reset() {
            super("reset", "Weekly reset now: everyone in the survival world back to the lobby, world recreated");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            IslandCommand.say(ctx, PortalService.resetNow());
        }
    }

    static final class Place extends CommandBase {
        Place() {
            super("place", "Rebuild the survival gate on the Starter Lobby (the world is kept)");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            IslandCommand.say(ctx, PortalService.placeNow());
            com.skyislands.hub.Spots.warnOldLobby(ctx);
        }
    }

    static final class Tp extends AbstractPlayerCommand {
        Tp() {
            super("tp", "Teleport to the survival gate on the Starter Lobby");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandCommand.say(ctx, PortalService.teleportTo(player));
        }
    }
}
