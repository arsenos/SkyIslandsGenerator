package com.skyislands.command;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;

import javax.annotation.Nonnull;
import java.util.List;
import java.util.Optional;

/**
 * /island create | home | lobby | delete | copy | map | list | trust | invite | untrust | trusted | permissions
 * | kick | ban | unban | bans | log | visit | vote | top | bounties | turnin | bountytop | trade | waypoints
 *
 * <p>Registered twice: as /island and as the short alias /i (same subcommands). Every subcommand must
 * be added in the constructor below so both copies get it.
 *
 * <p>Pull #22: typed alone it opens the island menu ({@link IslandMenuPage}), so it's a player command with
 * subcommands now instead of a plain collection (which answers with its usage).
 */
public final class IslandCommand extends AbstractPlayerCommand {

    private final IslandService service;

    public IslandCommand(@Nonnull IslandService service) {
        this(service, "island", "Your floating island in the shared sky");
    }

    /** Same command under another name (used for the /i alias). Subcommand constructors must stay free of side effects. */
    public IslandCommand(@Nonnull IslandService service, @Nonnull String name, @Nonnull String description) {
        super(name, description);
        this.service = service;
        // GUESS: makes the command available to regular (Adventure mode) players, not just operators.
        setPermissionGroup(GameMode.Adventure);
        addSubCommand(new Create(service));
        addSubCommand(new Home(service));
        addSubCommand(new Lobby(service));
        addSubCommand(new Delete(service));
        addSubCommand(new Copy(service));
        addSubCommand(new MapCmd(service));
        addSubCommand(new ListCmd(service));
        // trust/invite/untrust/trusted with levels (build|containers) + the old /island permissions.
        // Replaces IslandProtectCommands.addTo(this, service): don't call both (duplicate subcommands).
        IslandTrustCommands.addTo(this, service);
        IslandModCommands.addTo(this, service);   // kick, ban, unban, bans, log
        IslandPartnerCommands.addTo(this, service); // partner requests, /island deny
        IslandSocialCommands.addTo(this, service);  // batch 11: name, setvisit, visitors, info
        com.skyislands.economy.Bounties.addTo(this);
        VoteCommands.addTo(this, service);
        // Removed on purpose: /island glider (ShrineService.addTo) and /island board|leave (RideCommands.addTo).
        // Rides are boarded physically with the grappling hook.
        com.skyislands.hub.HubService.addTo(this, service);
        // batch 13 (items 15, 21): other mods can own /rules, /lang and /unstuck, so they also live under /i,
        // where nothing clashes and /i help lists them; /i welcome replays the arrival
        addSubCommand(new com.skyislands.welcome.RulesCommand());
        addSubCommand(new com.skyislands.social.LangCommand());
        addSubCommand(new UnstuckCommand(service));
        addSubCommand(new com.skyislands.arrival.WelcomeCommand(service));
        IslandCardCommands.addTo(this, service);   // Pull #22: nothing until the cards are on
        addSubCommand(new Help());   // Pull #14 (item 6): /i help and /island help
        addSubCommand(new com.skyislands.social.PlayerCommands.LanguageChatCmd("chat"));   // /i chat, in case another mod owns /chat
        addSubCommand(new com.skyislands.social.DiscordInvite.Cmd());   // Pull #22: /i discord (EssentialsPlus's invite)
    }

    /** Pull #22: /i or /island alone. */
    @Override
    protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                           @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
        IslandMenuPage.open(service, player, ref, store, ctx.sender());
    }

    /** Pull #14 (item 6): every /i command a player can use, grouped, in the player's language. */
    static final String[] HELP_LINES = {
            "=== Island commands (/i or /island) ===",
            "Your island: /i create, /i home, /i delete, /i name, /i info, /i setvisit, /i visitors",
            "Getting around: /i lobby, /i visit, /i list, /i map, /i market, /i waypoints, /i unstuck, /i welcome",
            "Friends: /i trust (or /i invite), /i untrust, /i trusted, /i chest, /i permissions, /i border",
            "Neighbours: /i partner (see /i partner help)",
            "Keeping order: /i kick, /i ban, /i unban, /i bans, /i log",
            "Votes and bounties: /i vote, /i top, /i bounties, /i turnin, /i bountytop",
            // Pull #15 (item 19): every player command the mod registers is listed now
            "Market stalls: /market claim, /market unclaim, /market where, /market list, /market shop, /market chest, /market stock, /market price, /market unprice, /market npc, /market earnings, /market help",
            "You: /title, /achievements, /stats, /checklist",
            "Other: /i (the island menu), /i rules, /i lang, /i copy, /en, /fr and /all (pick your chat), /i chat (chats on or off), /i discord (our Discord), /ic (island chat), /report, /skip (during the arrival ride), /i help",
    };

    static final class Help extends com.hypixel.hytale.server.core.command.system.basecommands.CommandBase {
        Help() {
            super("help", "Every island command, grouped");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            // Pull #25: a page with a heading per group, where the chat used to fill up
            com.skyislands.ui.Sheet sheet = new com.skyislands.ui.Sheet("All commands").sign(com.skyislands.ui.Sheet.Sign.HELP).hint("You can write /i or /island.");
            for (int i = 1; i < HELP_LINES.length; i++) {
                String[] part = com.skyislands.social.Fr.text(ctx, HELP_LINES[i]).split(" ?: ", 2);
                if (part.length == 2) sheet.head(part[0]);
                sheet.line(part[part.length - 1]);
            }
            sheet.open(ctx);
        }
    }

    static void say(CommandContext ctx, String text) {
        ctx.sendMessage(com.skyislands.social.Tone.TEXT.raw(ctx, "[Sky Islands] " + text));
    }

    /** /island create : opens the island creator menu; its settings drive generation. */
    static final class Create extends AbstractPlayerCommand {
        private final IslandService service;

        Create(IslandService service) {
            super("create", "Open the island creator menu");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            com.skyislands.ui.IslandCreatorPage.open(service, player, ref, store, world);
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
            this.number = withOptionalArg("number", "Which of your islands (see /island list), default 1", ArgTypes.INTEGER);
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
            this.number = withRequiredArg("number", "Which of your islands (see /island list)", ArgTypes.INTEGER);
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
            String refused = com.skyislands.moderation.VisitGuard.refuseVisit(player, plot.get());
            if (refused != null) {
                ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, refused));
                return;
            }
            com.skyislands.social.Visits.go(service, player, plot.get(), plot.get().ownerName() + "'s island");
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


    /** Pending delete confirmations: player uuid -> (plot id, time asked). */
    private static final java.util.Map<String, Object[]> PENDING_DELETE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final long CONFIRM_MS = 30_000;

    /** /island delete <number> : type it twice within 30 seconds to delete one of your own islands. */
    static final class Delete extends AbstractPlayerCommand {
        private final IslandService service;

        Delete(IslandService service) {
            super("delete", "Delete one of your own islands (type it twice to confirm)");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            MultiWord.addTo(this, "Delete one of your islands by its number (see /island list)", "number", 1,
                    (ctx, store, ref, player, world, text) -> delete(ctx, player, world, MultiWord.number(text)));
        }

        /** Alone: the only island they have. With more islands a number has to be typed. */
        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            int have = service.registry().findAllByOwner(player.getUuid().toString()).size();
            delete(ctx, player, world, have == 1 ? 1 : 0);
        }

        private void delete(CommandContext ctx, PlayerRef player, World world, int n) {
            if (!IslandService.isSkyWorld(world)) {
                say(ctx, "Go to the sky world first, then delete your island from there.");
                return;
            }
            String uuid = player.getUuid().toString();
            List<IslandPlot> mine = service.registry().findAllByOwner(uuid);
            if (mine.isEmpty()) {
                say(ctx, "You don't have an island to delete.");
                return;
            }
            if (n < 1 || n > mine.size()) {
                say(ctx, "You have " + mine.size() + " island(s). Pick a number from 1 to " + mine.size() + " (see /island list).");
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
            this.code = withRequiredArg("code", "The 6-character island code (see /island list)", ArgTypes.STRING);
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
