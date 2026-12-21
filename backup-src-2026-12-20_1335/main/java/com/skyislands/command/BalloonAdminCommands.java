package com.skyislands.command;

import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.skyislands.IslandService;
import com.skyislands.balloons.BalloonService;

import javax.annotation.Nonnull;
import java.util.Locale;

/** /islandadmin balloons &lt;spawn|test|clear|list&gt; - launch, test-spawn in front of you, remove or list the hot-air balloons. */
public final class BalloonAdminCommands {

    private BalloonAdminCommands() {
    }

    public static void addToAdmin(@Nonnull AbstractCommandCollection admin, @Nonnull IslandService service) {
        admin.addSubCommand(new Balloons());
    }

    static final class Balloons extends CommandBase {
        private final RequiredArg<String> what;

        Balloons() {
            super("balloons", "Hot-air balloons: spawn (relaunch now), test (one 70 blocks in front of you), clear (remove and pause) or list");
            this.what = withRequiredArg("action", "spawn|test|clear|list", ArgTypes.STRING);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            String arg = ctx.get(what).trim().toLowerCase(Locale.ROOT);
            switch (arg) {
                case "spawn" -> IslandCommand.say(ctx, BalloonService.spawnNow());
                case "test" -> IslandCommand.say(ctx, ctx.isPlayer()
                        ? BalloonService.spawnTest(ctx.sender().getUuid())
                        : "Run this in game, as a player.");
                case "clear" -> IslandCommand.say(ctx, BalloonService.clearNow());
                case "list" -> {
                    for (String line : BalloonService.status()) {
                        IslandCommand.say(ctx, line);
                    }
                }
                default -> IslandCommand.say(ctx, "Unknown action '" + arg + "'. Use spawn, test, clear or list.");
            }
        }
    }
}
