package com.skyislands.command;

import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.skyislands.IslandService;
import com.skyislands.events.SkyEvents;

import javax.annotation.Nonnull;

/** /iadmin event &lt;storm|meteor|creature|list&gt; - trigger a sky event now, or show status. */
public final class EventAdminCommands {

    private EventAdminCommands() {
    }

    public static void addToAdmin(@Nonnull AbstractCommandCollection admin, @Nonnull IslandService service) {
        admin.addSubCommand(new Event());
    }

    static final class Event extends CommandBase {
        private final RequiredArg<String> what;

        Event() {
            super("event", "Trigger a sky event now (" + SkyEvents.kinds() + ") or 'list' for status");
            this.what = withRequiredArg("event", SkyEvents.kinds() + "|list", ArgTypes.STRING);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            String arg = com.skyislands.command.FrenchCommands.word(ctx.get(what)).trim();
            if (arg.equalsIgnoreCase("list")) {
                for (String line : SkyEvents.status()) {
                    IslandCommand.say(ctx, line);
                }
                return;
            }
            SkyEvents.Kind kind = SkyEvents.Kind.parse(arg);
            if (kind == null) {
                IslandCommand.say(ctx, "Unknown event '" + arg + "'. Use " + SkyEvents.kinds() + " or list.");
                return;
            }
            IslandCommand.say(ctx, SkyEvents.trigger(kind));
        }
    }
}
