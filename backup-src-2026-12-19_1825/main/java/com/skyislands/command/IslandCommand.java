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
        addSubCommand(new Lobby(service));
        addSubCommand(new Info(service));
        addSubCommand(new Creator(service));
        addSubCommand(new Delete(service));
        addSubCommand(new Copy(service));
        addSubCommand(new MapCmd(service));
        addSubCommand(new ListCmd(service));
        IslandProtectCommands.addTo(this, service);
        VoteCommands.addTo(this, service);
        com.skyislands.lore.ShrineService.addTo(this, service);
        RideCommands.addTo(this, service);
        com.skyislands.hub.HubService.addTo(this, service);
    }

    static void say(CommandContext ctx, String text) {
        ctx.sendMessage(Message.raw("[Sky Islands] " + text));
    }

    static String biomeList() {
        return Arrays.stream(CuratedBiome.values()).map(b -> b.name().toLowerCase(Locale.ROOT))
                .collect(Collectors.joining(", "));
    }

    /** Shared body of /island create and its "plain number" variants. */
    static void doCreate(IslandService service, CommandContext ctx, PlayerRef player, World world,
                         Integer widthOrNull, String biomeOrNull) {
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
        if (biomeOrNull != null) {
            try {
                chosen = CuratedBiome.valueOf(biomeOrNull.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                say(ctx, "Unknown biome. Pick one of: " + biomeList());
                return;
            }
        }
        int w = widthOrNull != null ? widthOrNull : IslandService.randomWidth();
        int max = IslandService.maxWidthFor(player);
        if (widthOrNull != null && widthOrNull > max) {
            say(ctx, "Max width is " + max + " for now, so you get " + max + ".");
        }
        IslandPlot plot = service.createIsland(player, world, w, chosen, true);
        say(ctx, "Claimed a " + plot.islandWidth() + "-block-wide spot at " + plot.centerWorldX() + ", " + plot.centerWorldZ()
                + ". You'll be teleported when it's built.");
        say(ctx, "Island code: " + com.skyislands.grid.IslandCodes.of(plot));
    }

    static String widthHelp() {
        return "Width in blocks (" + SkyGrid.MIN_ISLAND_WIDTH + "-" + SkyGrid.MAX_PLAYER_ISLAND_WIDTH
                + ", random " + SkyGrid.RANDOM_WIDTH_MIN + "-" + SkyGrid.RANDOM_WIDTH_MAX + " if left out)";
    }

    /** /island create  (also accepts --width= and --biome=) */
    static final class Create extends AbstractPlayerCommand {
        private final IslandService service;
        private final OptionalArg<Integer> width;
        private final OptionalArg<String> biome;

        Create(IslandService service) {
            super("create", "Open the island creator menu (or give a width for a quick random island)");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.width = withOptionalArg("width", widthHelp(), ArgTypes.INTEGER);
            this.biome = withOptionalArg("biome", "One of: " + biomeList(), ArgTypes.STRING);
            addUsageVariant(new CreateWidth(service));
            addUsageVariant(new CreateWidthBiome(service));
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            if (!ctx.provided(width) && !ctx.provided(biome)) {
                // No arguments: open the creator menu; its settings drive generation.
                com.skyislands.ui.IslandCreatorPage.open(service, player, ref, store, world);
                return;
            }
            doCreate(service, ctx, player, world,
                    ctx.provided(width) ? ctx.get(width) : null,
                    ctx.provided(biome) ? ctx.get(biome) : null);
        }
    }

    /** /island create <width> */
    static final class CreateWidth extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<Integer> width;

        CreateWidth(IslandService service) {
            super("Create your island with a chosen width");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.width = withRequiredArg("width", widthHelp(), ArgTypes.INTEGER);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            doCreate(service, ctx, player, world, ctx.get(width), null);
        }
    }

    /** /island create <width> <biome> */
    static final class CreateWidthBiome extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<Integer> width;
        private final RequiredArg<String> biome;

        CreateWidthBiome(IslandService service) {
            super("Create your island with a chosen width and biome");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.width = withRequiredArg("width", widthHelp(), ArgTypes.INTEGER);
            this.biome = withRequiredArg("biome", "One of: " + biomeList(), ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            doCreate(service, ctx, player, world, ctx.get(width), ctx.get(biome));
        }
    }

    static void doHome(IslandService service, CommandContext ctx, PlayerRef player, int n) {
        List<IslandPlot> mine = service.registry().findAllByOwner(player.getUuid().toString());
        if (mine.isEmpty()) {
            say(ctx, "You don't have an island yet. Use /island create.");
            return;
        }
        if (n < 1 || n > mine.size()) {
            say(ctx, "You have " + mine.size() + " island(s). Pick a number from 1 to " + mine.size() + ".");
            return;
        }
        IslandPlot plot = mine.get(n - 1);
        if (!plot.built()) {
            World sky = IslandService.skyWorldFor(player);
            if (sky != null) service.resumeBuildIfNeeded(sky, plot, true);
            say(ctx, "Your island is still being built. You'll be taken there when it's done.");
            return;
        }
        service.teleportToIsland(player, plot);
    }

    /** /island home  (goes to island 1) */
    static final class Home extends AbstractPlayerCommand {
        private final IslandService service;
        private final OptionalArg<Integer> number;

        Home(IslandService service) {
            super("home", "Go to one of your islands");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.number = withOptionalArg("number", "Which of your islands (see /island info), default 1", ArgTypes.INTEGER);
            addUsageVariant(new HomeNumber(service));
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            doHome(service, ctx, player, ctx.provided(number) ? ctx.get(number) : 1);
        }
    }

    /** /island home <number> */
    static final class HomeNumber extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<Integer> number;

        HomeNumber(IslandService service) {
            super("Go to one of your islands by number");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.number = withRequiredArg("number", "Which of your islands (see /island info)", ArgTypes.INTEGER);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            doHome(service, ctx, player, ctx.get(number));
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

    /** /island map : browse the sky and pick a spot for a new island. */
    /** /island list : every island, with Visit and Vote buttons. */
    static final class ListCmd extends AbstractPlayerCommand {
        private final IslandService service;

        ListCmd(IslandService service) {
            super("list", "Browse every island: visit them and vote for your favourite");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            com.skyislands.ui.IslandListPage.open(service, player, ref, store);
        }
    }

    static final class MapCmd extends AbstractPlayerCommand {
        private final IslandService service;

        MapCmd(IslandService service) {
            super("map", "Open the sky map and pick a spot for a new island");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            com.skyislands.ui.IslandMapPage.openBrowse(service, player, ref, store, world);
        }
    }

    /** /island creator : opens the island creator menu. */
    static final class Creator extends AbstractPlayerCommand {
        private final IslandService service;

        Creator(IslandService service) {
            super("creator", "Open the island creator menu");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            com.skyislands.ui.IslandCreatorPage.open(service, player, ref, store, world);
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
                        + p.topElevationY() + " " + p.centerWorldZ() + ", " + status + ", code "
                        + com.skyislands.grid.IslandCodes.of(p) + ". Go: /island home " + (i + 1));
            }
        }
    }

    /** Pending delete confirmations: player uuid -> (plot id, time asked). */
    private static final java.util.Map<String, Object[]> PENDING_DELETE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final long CONFIRM_MS = 30_000;

    /** /island delete <number> : type it twice within 30 seconds to delete one of your own islands. */
    static final class Delete extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<Integer> number;

        Delete(IslandService service) {
            super("delete", "Delete one of your own islands (type it twice to confirm)");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.number = withRequiredArg("number", "Which of your islands (see /island info)", ArgTypes.INTEGER);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            if (!IslandService.isSkyWorld(world)) {
                say(ctx, "Go to the sky world first, then delete your island from there.");
                return;
            }
            String uuid = player.getUuid().toString();
            List<IslandPlot> mine = service.registry().findAllByOwner(uuid);
            int n = ctx.get(number);
            if (mine.isEmpty()) {
                say(ctx, "You don't have an island to delete.");
                return;
            }
            if (n < 1 || n > mine.size()) {
                say(ctx, "You have " + mine.size() + " island(s). Pick a number from 1 to " + mine.size() + " (see /island info).");
                return;
            }
            IslandPlot plot = mine.get(n - 1);
            Object[] pending = PENDING_DELETE.get(uuid);
            long now = System.currentTimeMillis();
            if (pending == null || !plot.id().equals(pending[0]) || now - (Long) pending[1] > CONFIRM_MS) {
                PENDING_DELETE.put(uuid, new Object[]{plot.id(), now});
                say(ctx, "This deletes island #" + n + " (" + plot.islandWidth() + " blocks wide, code "
                        + com.skyislands.grid.IslandCodes.of(plot) + ") and everything built on it. It can't be undone."
                        + " Type /island delete " + n + " again within 30 seconds to confirm.");
                return;
            }
            PENDING_DELETE.remove(uuid);
            try {
                service.deleteIsland(player, world, plot);
            } catch (IllegalArgumentException e) {
                say(ctx, "You can only delete your own island.");
                return;
            }
            say(ctx, "Deleting island #" + n + ". When it's gone, use /island create to make a new one.");
        }
    }

    /** /island copy <code> : opens the creator with that island's exact settings and seed. */
    static final class Copy extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<String> code;

        Copy(IslandService service) {
            super("copy", "Open the creator with a copy of another island (by its code)");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.code = withRequiredArg("code", "The 6-character island code (see /island info)", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot source = com.skyislands.grid.IslandCodes.find(service.registry(), ctx.get(code));
            if (source == null) {
                say(ctx, "No island has the code " + ctx.get(code) + ".");
                return;
            }
            com.skyislands.ui.IslandCreatorPage.open(service, player, ref, store, world, source);
        }
    }
}
