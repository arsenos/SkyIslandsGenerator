package com.skyislands.command;

import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.skyislands.IslandService;
import com.skyislands.grid.SkyGrid;

import javax.annotation.Nonnull;
import java.io.IOException;

/**
 * Admin-only commands. No permission group is set, so only operators (or players given this
 * command's permission) can run them.
 *
 * /islandadmin limit <player> [number]  - show or set how many islands a player may own
 *                                         (number -1 resets to the default)
 */
public final class IslandAdminCommand extends AbstractCommandCollection {

    public IslandAdminCommand(@Nonnull IslandService service) {
        super("islandadmin", "Sky Islands admin tools");
        addSubCommand(new Limit(service));
        VoteCommands.addToAdmin(this, service);
        TierAdminCommands.addToAdmin(this, service);
        com.skyislands.lore.ShrineService.addToAdmin(this, service);
        EventAdminCommands.addToAdmin(this, service);
        WhaleAdminCommands.addToAdmin(this, service);
        PortalAdminCommands.addToAdmin(this, service);
        LightAdminCommands.addToAdmin(this, service);
        BalloonAdminCommands.addToAdmin(this, service);
        com.skyislands.hub.HubService.addToAdmin(this, service);
        com.skyislands.moderation.ModerationCommands.addToAdmin(this);
        com.skyislands.economy.Bounties.addToAdmin(this);
    }

    static final class Limit extends CommandBase {
        private final IslandService service;
        private final RequiredArg<PlayerRef> player;
        private final OptionalArg<Integer> number;

        Limit(IslandService service) {
            super("limit", "Show or set how many islands a player may own");
            this.service = service;
            this.player = withRequiredArg("player", "An online player", ArgTypes.PLAYER_REF);
            this.number = withOptionalArg("number", "New island limit (-1 = back to default "
                    + SkyGrid.MAX_ISLANDS_PER_PLAYER + ")", ArgTypes.INTEGER);
            addUsageVariant(new LimitSet(service));
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            LimitHolder.run(service, ctx, ctx.get(player), ctx.provided(number) ? ctx.get(number) : null);
        }
    }

    /** /islandadmin limit <player> <number> */
    static final class LimitSet extends CommandBase {
        private final IslandService service;
        private final RequiredArg<PlayerRef> player;
        private final RequiredArg<Integer> number;

        LimitSet(IslandService service) {
            super("Set how many islands a player may own (-1 = default)");
            this.service = service;
            this.player = withRequiredArg("player", "An online player", ArgTypes.PLAYER_REF);
            this.number = withRequiredArg("number", "New island limit (-1 = back to default)", ArgTypes.INTEGER);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            LimitHolder.run(service, ctx, ctx.get(player), ctx.get(number));
        }
    }

    static final class LimitHolder {
        static void run(IslandService service, CommandContext ctx, PlayerRef target, Integer valueOrNull) {
            String uuid = target.getUuid().toString();
            int owned = service.registry().findAllByOwner(uuid).size();
            if (valueOrNull == null) {
                IslandCommand.say(ctx, target.getUsername() + " owns " + owned + " island(s); limit "
                        + service.limits().limitFor(uuid)
                        + (service.limits().hasCustomLimit(uuid) ? " (custom)." : " (default)."));
                return;
            }
            int value = valueOrNull;
            try {
                service.limits().setLimit(uuid, value);
            } catch (IOException e) {
                IslandCommand.say(ctx, "Could not save the new limit: " + e.getMessage());
                return;
            }
            int now = service.limits().limitFor(uuid);
            IslandCommand.say(ctx, target.getUsername() + " can now own up to " + now + " island(s) (owns " + owned + ").");
            target.sendMessage(com.hypixel.hytale.server.core.Message.raw(
                    "[Sky Islands] You can now own up to " + now + " islands. Use /island create to make another."));
        }
    }
}
