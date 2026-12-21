package com.skyislands.command;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.portals.PortalService;

import javax.annotation.Nonnull;
import java.util.Locale;

/** /islandadmin portals &lt;status|reset|place|tp &lt;A|B&gt;&gt; - manage the weekly portals. */
public final class PortalAdminCommands {

    private PortalAdminCommands() {
    }

    public static void addToAdmin(@Nonnull AbstractCommandCollection admin, @Nonnull IslandService service) {
        admin.addSubCommand(new Portals());
    }

    static final class Portals extends AbstractCommandCollection {
        Portals() {
            super("portals", "Weekly portals: status, reset, place, tp <A|B>");
            addSubCommand(new Status());
            addSubCommand(new Reset());
            addSubCommand(new Place());
            addSubCommand(new Tp());
            addSubCommand(new Coords());
        }
    }

    static final class Coords extends CommandBase {
        Coords() {
            super("coords", "Where the hidden portal islands are (admins only)");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            var list = PortalService.active();
            if (list.isEmpty()) IslandCommand.say(ctx, "No portals yet.");
            for (var p : list) {
                IslandCommand.say(ctx, p.key() + ": " + p.gateName() + " gate at " + p.x() + ", " + p.y() + ", " + p.z()
                        + " in " + p.hostWorld() + (p.found() ? " (found by " + p.finder() + ")" : " (not found yet)")
                        + ". /islandadmin portals tp " + p.key() + " to go there.");
            }
        }
    }

    static final class Status extends CommandBase {
        Status() {
            super("status", "Show this week's portals and the next reset");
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
            super("reset", "Weekly reset now: recreate both portal worlds and place new portal islands");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            IslandCommand.say(ctx, PortalService.resetNow());
        }
    }

    static final class Place extends CommandBase {
        Place() {
            super("place", "Replace the two portal islands (the portal worlds are kept)");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            IslandCommand.say(ctx, PortalService.placeNow());
        }
    }

    static final class Tp extends AbstractPlayerCommand {
        private final RequiredArg<String> key;

        Tp() {
            super("tp", "Teleport to portal A or B's island");
            this.key = withRequiredArg("portal", "A or B", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            String k = ctx.get(key).trim().toUpperCase(Locale.ROOT);
            if (!k.equals("A") && !k.equals("B")) {
                IslandCommand.say(ctx, "Use A or B.");
                return;
            }
            IslandCommand.say(ctx, PortalService.teleportTo(player, k));
        }
    }
}
