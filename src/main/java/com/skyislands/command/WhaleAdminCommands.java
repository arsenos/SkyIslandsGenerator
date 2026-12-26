package com.skyislands.command;

import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.skyislands.IslandService;
import com.skyislands.whales.SkyWhales;

import javax.annotation.Nonnull;
import java.util.Locale;

/** /iadmin whales &lt;spawn|clear|list&gt; - manage the ambient sky whales. */
public final class WhaleAdminCommands {

    private WhaleAdminCommands() {
    }

    public static void addToAdmin(@Nonnull AbstractCommandCollection admin, @Nonnull IslandService service) {
        admin.addSubCommand(new Whales());
        admin.addSubCommand(new Speed("whalespeed", "Set sky whale cruise speed live (blocks/s, 0-30; 0 stops them)", true));
        admin.addSubCommand(new Speed("balloonspeed", "Set hot-air balloon speed live (blocks/s, 0-20; 0 stops them)", false));
    }

    static final class Speed extends CommandBase {
        private final RequiredArg<Double> value;
        private final boolean whales;

        Speed(String name, String desc, boolean whales) {
            super(name, desc);
            this.whales = whales;
            this.value = withRequiredArg("blocksPerSecond", "speed in blocks per second", ArgTypes.DOUBLE);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            double v = ctx.get(value);
            IslandCommand.say(ctx, whales ? SkyWhales.setSpeed(v) : com.skyislands.balloons.BalloonService.setSpeed(v));
        }
    }

    static final class Whales extends CommandBase {
        private final RequiredArg<String> what;

        Whales() {
            super("whales", "Sky whales: spawn (call them now), clear (remove and pause), list (status)");
            this.what = withRequiredArg("action", "spawn|clear|list", ArgTypes.STRING);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            String arg = com.skyislands.command.FrenchCommands.word(ctx.get(what)).trim().toLowerCase(Locale.ROOT);
            switch (arg) {
                case "spawn" -> IslandCommand.say(ctx, SkyWhales.spawnNow());
                case "clear" -> IslandCommand.say(ctx, SkyWhales.clearNow());
                case "list" -> {
                    for (String line : SkyWhales.status()) {
                        IslandCommand.say(ctx, line);
                    }
                }
                default -> IslandCommand.say(ctx, "Unknown action '" + arg + "'. Use spawn, clear or list.");
            }
        }
    }
}
