package com.skyislands.command;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.CuratedBiome;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.SkyGrid;

import javax.annotation.Nonnull;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;

/** /island create | home | visit | lobby | info */
public final class IslandCommand extends AbstractCommandCollection {

    public IslandCommand(@Nonnull IslandService service) {
        super("island", "Your floating island in the shared sky");
        // GUESS: makes the command available to regular (Adventure mode) players, not just operators.
        setPermissionGroup(GameMode.Adventure);
        addSubCommand(new Create(service));
        addSubCommand(new Home(service));
        addSubCommand(new Visit(service));
        addSubCommand(new Lobby(service));
        addSubCommand(new Info(service));
    }

    static void say(CommandContext ctx, String text) {
        ctx.sendMessage(Message.raw("[Sky Islands] " + text));
    }

    static String biomeList() {
        return Arrays.stream(CuratedBiome.values()).map(b -> b.name().toLowerCase(Locale.ROOT))
                .collect(Collectors.joining(", "));
    }

    static final class Create extends AbstractPlayerCommand {
        private final IslandService service;
        private final OptionalArg<Integer> width;
        private final OptionalArg<String> biome;

        Create(IslandService service) {
            super("create", "Create your island");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.width = withOptionalArg("width", "Width in blocks (" + SkyGrid.MIN_ISLAND_WIDTH + "-"
                    + SkyGrid.MAX_PLAYER_ISLAND_WIDTH + ", random " + SkyGrid.RANDOM_WIDTH_MIN + "-" + SkyGrid.RANDOM_WIDTH_MAX + " if left out)", ArgTypes.INTEGER);
            this.biome = withOptionalArg("biome", "One of: " + biomeList(), ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            if (!IslandService.isSkyWorld(world)) {
                say(ctx, "Islands can only be created in the sky world.");
                return;
            }
            if (!service.canCreateAnother(player)) {
                say(ctx, "You already have the maximum of " + service.limits().limitFor(player.getUuid().toString())
                        + " islands. Use /island home <number> to visit them, or ask an admin for more.");
                return;
            }
            CuratedBiome chosen = null;
            if (ctx.provided(biome)) {
                try {
                    chosen = CuratedBiome.valueOf(ctx.get(biome).trim().toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    say(ctx, "Unknown biome. Pick one of: " + biomeList());
                    return;
                }
            }
            int w = ctx.provided(width) ? ctx.get(width) : IslandService.randomWidth();
            IslandPlot plot = service.createIsland(player, world, w, chosen, true);
            say(ctx, "Claimed a " + plot.islandWidth() + "-block-wide spot at " + plot.centerWorldX() + ", " + plot.centerWorldZ()
                    + ". You'll be teleported when it's built.");
        }
    }

    static final class Home extends AbstractPlayerCommand {
        private final IslandService service;
        private final OptionalArg<Integer> number;

        Home(IslandService service) {
            super("home", "Go to one of your islands");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.number = withOptionalArg("number", "Which of your islands (see /island info), default 1", ArgTypes.INTEGER);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            List<IslandPlot> mine = service.registry().findAllByOwner(player.getUuid().toString());
            if (mine.isEmpty()) {
                say(ctx, "You don't have an island yet. Use /island create.");
                return;
            }
            int n = ctx.provided(number) ? ctx.get(number) : 1;
            if (n < 1 || n > mine.size()) {
                say(ctx, "You have " + mine.size() + " island(s). Pick a number from 1 to " + mine.size() + ".");
                return;
            }
            Optional<IslandPlot> plot = Optional.of(mine.get(n - 1));
            if (!plot.get().built()) {
                World sky = IslandService.skyWorldFor(player);
                if (sky != null) service.resumeBuildIfNeeded(sky, plot.get(), true);
                say(ctx, "Your island is still being built. You'll be taken there when it's done.");
                return;
            }
            service.teleportToIsland(player, plot.get());
        }
    }

    static final class Visit extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<String> name;

        Visit(IslandService service) {
            super("visit", "Visit another player's island");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.name = withRequiredArg("player", "The island owner's name", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            String who = ctx.get(name);
            Optional<IslandPlot> plot = service.registry().findByOwnerName(who);
            if (plot.isEmpty() || !plot.get().built()) {
                say(ctx, "No finished island found for " + who + ".");
                return;
            }
            say(ctx, "Flying you to " + plot.get().ownerName() + "'s island...");
            service.teleportToIsland(player, plot.get());
        }
    }

    static final class Lobby extends AbstractPlayerCommand {
        private final IslandService service;

        Lobby(IslandService service) {
            super("lobby", "Go back to the Starter Lobby Island");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            service.teleportToIsland(player, service.registry().starter());
        }
    }

    static final class Info extends AbstractPlayerCommand {
        private final IslandService service;

        Info(IslandService service) {
            super("info", "Show details about your island");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            List<IslandPlot> mine = service.registry().findAllByOwner(player.getUuid().toString());
            int total = (int) service.registry().allPlots().stream().filter(p -> !p.isStarter()).count();
            if (mine.isEmpty()) {
                say(ctx, "You don't have an island yet. " + total + " islands float in the sky so far.");
                return;
            }
            say(ctx, "You own " + mine.size() + " island(s). Islands in the sky: " + total + ".");
            for (int i = 0; i < mine.size(); i++) {
                IslandPlot p = mine.get(i);
                String status = p.built() ? "ready"
                        : service.builder().isQueued(p.id())
                            ? "building (queue position " + (service.builder().queuePosition(p.id()) + 1) + ")"
                            : "waiting to be built";
                say(ctx, "#" + (i + 1) + ": " + p.islandWidth() + " blocks wide, "
                        + p.primaryBiome().name().toLowerCase(Locale.ROOT) + ", centre " + p.centerWorldX() + " "
                        + p.topElevationY() + " " + p.centerWorldZ() + ", " + status + ". Go: /island home " + (i + 1));
            }
        }
    }
}
