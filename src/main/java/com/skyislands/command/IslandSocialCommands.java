package com.skyislands.command;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.protect.IslandProtection;
import com.skyislands.social.Lang;
import com.skyislands.social.Visits;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import java.util.List;
import java.util.Locale;

/**
 * Batch 11 island commands:
 * /island name &lt;name|clear&gt;   - name your island (shown in lists, maps, rides, votes)
 * /island setvisit [clear]     - visitors arrive where you stand (clear: island spawn again)
 * /island visitors             - who visited your island and when (last 50)
 * /island info                 - the info card of the island you stand on (or your own)
 */
public final class IslandSocialCommands {

    private IslandSocialCommands() {
    }

    public static void addTo(@Nonnull AbstractCommand island, @Nonnull IslandService service) {
        island.addSubCommand(new Name(service));
        island.addSubCommand(new SetVisit(service));
        island.addSubCommand(new Visitors(service));
        island.addSubCommand(new Info(service));
    }

    static final class Name extends AbstractPlayerCommand {
        private final IslandService service;

        Name(IslandService service) {
            super("name", "Name your island: /island name <name> (spaces are fine), or /island name clear");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            // batch 13 (item 26): "/i name First Island Test" works, no --name= needed
            MultiWord.addTo(this, "Name your island (spaces are fine; clear removes the name)", "name", 8,
                    (ctx, store, ref, player, world, text) -> setName(service, ctx, player, text));
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot plot = IslandProtectCommands.targetIsland(service, ctx, player, false);
            if (plot == null) return;
            // Pull #22, item 1: alone, /island name opens the "Name and arrival" tab (the name box)
            IslandSettingsPage.open(service, player, ref, store, plot, IslandSettingsPage.Tab.NAME);
        }

        private static void setName(IslandService service, CommandContext ctx, PlayerRef player, String text) {
            IslandPlot plot = IslandProtectCommands.targetIsland(service, ctx, player, false);
            if (plot == null) return;
            if (FrenchCommands.word(text).equals("clear") || text.equalsIgnoreCase("none")) {
                Visits.setName(plot, null);
                Lang.say(player, "name.cleared");
                return;
            }
            text = Visits.withoutQuotes(text);   // Pull #22: "My island" and My island are the same name
            int n = text.codePointCount(0, text.length());
            if (n > Visits.NAME_MAX) {
                Lang.say(player, "name.long", n, Visits.NAME_MAX);
                return;
            }
            if (!Visits.nameAllowed(text)) {
                Lang.say(player, "name.bad");
                return;
            }
            Visits.setName(plot, text);
            Lang.say(player, "name.set", Visits.nameOf(plot));
        }
    }

    static final class SetVisit extends AbstractPlayerCommand {
        private final IslandService service;
        private final OptionalArg<String> clear;

        SetVisit(IslandService service) {
            super("setvisit", "Visitors to your island arrive where you stand (clear = island spawn)");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.clear = withOptionalArg("clear", "clear: back to the island spawn", ArgTypes.STRING);
            // batch 13: "/i setvisit clear" works without --clear
            MultiWord.addTo(this, "Visitors arrive at the island spawn again: /island setvisit clear", "clear", 1,
                    (ctx, store, ref, player, world, text) -> {
                        IslandPlot plot = IslandProtectCommands.targetIsland(service, ctx, player, false);
                        if (plot == null) return;
                        Visits.setLanding(plot, null);
                        Lang.say(player, "visit.landing.reset", IslandProtectCommands.label(service, plot));
                    });
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot plot = IslandProtectCommands.targetIsland(service, ctx, player, false);
            if (plot == null) return;
            String label = IslandProtectCommands.label(service, plot);
            if (ctx.provided(clear)) {
                Visits.setLanding(plot, null);
                Lang.say(player, "visit.landing.reset", label);
                return;
            }
            Vector3d pos;
            try {
                pos = player.getTransform().getPosition();
            } catch (RuntimeException e) {
                return;
            }
            if (!IslandService.isSkyWorld(world) || !IslandProtection.inClaim(plot, (int) Math.floor(pos.x), (int) Math.floor(pos.z))) {
                Lang.say(player, "visit.landing.outside");
                return;
            }
            Visits.setLanding(plot, new double[]{pos.x, pos.y + 0.1, pos.z});
            Lang.say(player, "visit.landing.set", label);
        }
    }

    static final class Visitors extends AbstractPlayerCommand {
        private final IslandService service;

        Visitors(IslandService service) {
            super("visitors", "Who visited your island and when");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot plot = IslandProtectCommands.targetIsland(service, ctx, player, false);
            if (plot == null) return;
            String label = IslandProtectCommands.label(service, plot);
            List<String> rows = Visits.log(plot, 15);
            if (rows.isEmpty()) {
                Lang.say(player, "visit.log.none", label);
                return;
            }
            com.skyislands.ui.Sheet sheet = new com.skyislands.ui.Sheet("Who visited").sign(com.skyislands.ui.Sheet.Sign.VISITOR).hint(Lang.t(player, "visit.log.head", label));
            for (String r : rows) {
                String[] part = r.split("  ", 2);   // when, then who
                sheet.line(com.skyislands.ui.Sheet.Gem.TEAL, part[part.length - 1], part.length == 2 ? part[0] : "");
            }
            sheet.open(player);
        }
    }

    static final class Info extends AbstractPlayerCommand {
        private final IslandService service;

        Info(IslandService service) {
            super("info", "The info card of the island you're on (or your own)");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot plot = null;
            try {
                Vector3d pos = player.getTransform().getPosition();
                if (IslandService.isSkyWorld(world)) {
                    plot = new IslandProtection(service.registry()).plotAt((int) Math.floor(pos.x), (int) Math.floor(pos.z));
                }
            } catch (RuntimeException ignored) {
                // no position
            }
            if (plot == null) plot = service.registry().findByOwner(player.getUuid().toString()).orElse(null);
            if (plot == null) {
                IslandCommand.say(ctx, Lang.FR.equals(Lang.of(player)) ? "Tu n'es sur aucune île." : "You're not on an island.");
                return;
            }
            String fallback = plot.isStarter() ? "the Starter Lobby" : IslandProtectCommands.label(service, plot);
            List<String> lines = Visits.infoCard(player, plot, fallback);
            com.skyislands.ui.Sheet sheet = new com.skyislands.ui.Sheet("Island info").sign(com.skyislands.ui.Sheet.Sign.HOME).head(lines.get(0));
            for (String line : lines.subList(1, lines.size())) sheet.pair(line);
            sheet.open(player);
        }
    }
}
