package com.skyislands.command;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.skyislands.IslandService;
import com.skyislands.grid.SkyGrid;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import java.io.IOException;

/**
 * Admin-only commands. No permission group is set, so only operators (or players given this
 * command's permission) can run them.
 *
 * /iadmin limit <player> [number]  - show or set how many islands a player may own
 *                                         (number -1 resets to the default)
 * /iadmin chestoffset [down back]  - show or set where the pterodactyl holds the starter chest
 * /iadmin testdelivery             - a pterodactyl brings you a test chest (no chest is placed)
 * /iadmin pterohold                - freeze the test pterodactyl in the air, or show a still one in
 *                                         front of you; run again to release / remove it
 */
public final class IslandAdminCommand extends AbstractCommandCollection {

    /** Pull #29: the name before 0.21.0. It still works, and the permissions keep it, so nobody's rights change. */
    private static final String OLD_NAME = "islandadmin";

    @Override
    protected String generatePermissionNode() {
        return OLD_NAME;
    }

    private static volatile IslandAdminCommand now;

    /** Pull #62: the permission of every /iadmin command, for the admin rank. Null before the command is registered. */
    @javax.annotation.Nullable
    public static String allOfIt() {
        IslandAdminCommand c = now;
        String node = c == null ? null : c.getPermission();
        return node == null || node.isBlank() ? null : node;
    }

    public IslandAdminCommand(@Nonnull IslandService service) {
        super("iadmin", "Sky Islands admin tools");
        now = this;
        addAliases(OLD_NAME);
        addSubCommand(new Limit(service));
        addSubCommand(new MapInfo());
        addSubCommand(new com.skyislands.cards.PicturesCommand(service));
        addSubCommand(new ChestOffset());
        addSubCommand(new TestDelivery(service));
        addSubCommand(new ChestFrame());
        addSubCommand(new ParticleTest());
        addSubCommand(new AmbientTest());
        addSubCommand(new ChestDebug());
        addSubCommand(new PteroHold());
        addSubCommand(new PteroFreeze());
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
        addSubCommand(new com.skyislands.arrival.ArrivalAdminCommand());
        addSubCommand(new com.skyislands.social.ChatAdminCommand());   // Pull #51
        addSubCommand(com.skyislands.market.MarketCommand.adminCommand());
        addSubCommand(new com.skyislands.eggs.EggCommand());   // Pull #21
        addSubCommand(new UnstuckCommand.Admin(service));
        addSubCommand(new com.skyislands.social.Ranks.RankCmd());
        addSubCommand(new com.skyislands.wind.WindCommand());   // Pull #60
        addSubCommand(new com.skyislands.lobby.LobbyPieces.Command());   // Pull #60
        addSubCommand(new com.skyislands.progress.Founders.Admin());   // draft 18
        addSubCommand(new com.skyislands.season.Seasons.Admin());   // Pull #62
        addSubCommand(new com.skyislands.progress.Donators.Admin());
        addSubCommand(new com.skyislands.ghosts.WildGhosts.Admin());
        addSubCommand(new com.skyislands.lobby.LobbyClock.Admin());
        addSubCommand(new com.skyislands.portals.WorldPortal.Admin());   // Pull #62
        addSubCommand(new com.skyislands.music.OurSongsPage.Command());   // Pull #43
        com.skyislands.lobby.BoardCommands.addToAdmin(this);          // batch 12: board, landing
        com.skyislands.market.StallSetup.addToAdmin(this);            // batch 12: stall
    }

    /** /iadmin mapinfo : what the server's in-game map offers (to wire the map redraw after builds). */
    static final class MapInfo extends CommandBase {
        MapInfo() {
            super("mapinfo", "Show the in-game map's server methods (for fixing islands that show late on the map)");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            com.hypixel.hytale.server.core.universe.world.World w = IslandService.currentSkyWorld();
            if (w == null) {
                IslandCommand.say(ctx, "The sky world isn't loaded.");
                return;
            }
            for (String line : com.skyislands.util.MapRefresh.describe(w)) {
                IslandCommand.say(ctx, line);
                com.hypixel.hytale.logger.HytaleLogger.getLogger().at(java.util.logging.Level.INFO).log("[SkyIslands] mapinfo: " + line);
            }
            IslandCommand.say(ctx, "Also written to the server log. Copy it from there.");
        }
    }

    /** /iadmin chestoffset [down back] : where the delivery pterodactyl holds the chest, live (not saved). */
    static final class ChestOffset extends CommandBase {
        ChestOffset() {
            super("chestoffset", "Show where the pterodactyl holds the starter chest (below, behind, to its right)");
            addUsageVariant(new ChestOffsetSet());
            addUsageVariant(new ChestOffsetSet3());
            addUsageVariant(new ChestOffsetStep());   // Pull #14 (item 18): reset, up, down, left, right, forward, back
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            double[] o = com.skyislands.protect.ChestDelivery.carryOffset();
            IslandCommand.say(ctx, "Chest is held " + o[0] + " blocks below, " + o[1] + " blocks behind and " + o[2]
                    + " blocks to the right of the pterodactyl (defaults " + com.skyislands.protect.ChestDelivery.DEFAULT_CARRY_DOWN
                    + ", " + com.skyislands.protect.ChestDelivery.DEFAULT_CARRY_BACK + ", " + com.skyislands.protect.ChestDelivery.DEFAULT_CARRY_SIDE
                    + "). Move it with /iadmin chestoffset up|down|left|right|forward|back, put it back with "
                    + "/iadmin chestoffset reset, or set it with /iadmin chestoffset <down> <back> <right> (negative = above, in front, left), "
                    + "then check it with /iadmin pterohold or /iadmin testdelivery.");
        }
    }

    /**
     * Pull #14 (item 18): /iadmin chestoffset reset (back to the default) or one step of 0.25 block:
     * up, down, left, right, forward, back. Sam's numbers made it worse with no way back.
     */
    static final class ChestOffsetStep extends CommandBase {
        private static final double STEP = 0.25;
        private final RequiredArg<String> what;

        ChestOffsetStep() {
            super("Reset the chest spot, or move it one step: reset | up | down | left | right | forward | back");
            this.what = withRequiredArg("what", "reset, up, down, left, right, forward or back", ArgTypes.STRING);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            double[] o = com.skyislands.protect.ChestDelivery.carryOffset();
            double down = o[0], back = o[1], side = o[2];
            switch (com.skyislands.command.FrenchCommands.word(ctx.get(what)).strip().toLowerCase(java.util.Locale.ROOT)) {
                case "reset" -> {
                    down = com.skyislands.protect.ChestDelivery.DEFAULT_CARRY_DOWN;
                    back = com.skyislands.protect.ChestDelivery.DEFAULT_CARRY_BACK;
                    side = com.skyislands.protect.ChestDelivery.DEFAULT_CARRY_SIDE;
                }
                case "up" -> down -= STEP;
                case "down" -> down += STEP;
                case "left" -> side -= STEP;
                case "right" -> side += STEP;
                case "forward", "front" -> back -= STEP;
                case "back", "backward" -> back += STEP;
                default -> {
                    IslandCommand.say(ctx, "Use reset, up, down, left, right, forward or back.");
                    return;
                }
            }
            com.skyislands.protect.ChestDelivery.setCarryOffset(round(down), round(back), round(side));
            told(ctx);
        }

        private static double round(double v) {
            return Math.round(v * 100.0) / 100.0;
        }
    }

    /** /iadmin chestoffset <down> <back> */
    static final class ChestOffsetSet extends CommandBase {
        private final RequiredArg<Double> down;
        private final RequiredArg<Double> back;

        ChestOffsetSet() {
            super("Set where the pterodactyl holds the chest (blocks below, blocks behind; negative = above / in front)");
            this.down = withRequiredArg("down", "blocks below the bird, negative = above (default -0.55)", ArgTypes.DOUBLE);
            this.back = withRequiredArg("back", "blocks behind the bird (default 0.85)", ArgTypes.DOUBLE);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            double side = com.skyislands.protect.ChestDelivery.carryOffset()[2];
            com.skyislands.protect.ChestDelivery.setCarryOffset(ctx.get(down), ctx.get(back), side);
            told(ctx);
        }
    }

    static void told(CommandContext ctx) {
        double[] o = com.skyislands.protect.ChestDelivery.carryOffset();
        IslandCommand.say(ctx, "Chest will be held " + o[0] + " below, " + o[1] + " behind and " + o[2]
                + " to the right. A frozen or held pterodactyl updates right away. Saved, so it stays after a restart.");
    }

    /** Batch 13 (item 14): /iadmin chestoffset <down> <back> <right> */
    static final class ChestOffsetSet3 extends CommandBase {
        private final RequiredArg<Double> down;
        private final RequiredArg<Double> back;
        private final RequiredArg<Double> side;

        ChestOffsetSet3() {
            super("Set where the pterodactyl holds the chest: below, behind, to its right (negative = above, in front, left)");
            this.down = withRequiredArg("down", "blocks below the bird, negative = above", ArgTypes.DOUBLE);
            this.back = withRequiredArg("back", "blocks behind the bird, negative = in front", ArgTypes.DOUBLE);
            this.side = withRequiredArg("right", "blocks to the bird's right, negative = left", ArgTypes.DOUBLE);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            com.skyislands.protect.ChestDelivery.setCarryOffset(ctx.get(down), ctx.get(back), ctx.get(side));
            told(ctx);
        }
    }

    /** Batch 13: /iadmin particle <name> plays a particle system next to you (to find what shows). */
    static final class ParticleTest extends AbstractPlayerCommand {
        private final RequiredArg<String> name;

        ParticleTest() {
            super("particle", "Play a particle system next to you, e.g. Snow_Light or SkyIslands_Sparkle");
            this.name = withRequiredArg("name", "particle system id", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            String n = ctx.get(name).trim();
            String err = com.skyislands.social.SocialService.testParticle(player, n);
            IslandCommand.say(ctx, err != null ? err : "Playing " + n + " two blocks east of you.");
        }
    }

    /** Pull #39: /iadmin ambienttest: how much of a tick the leaves and butterflies take, for 40 pretend players in the lobby. Works in the console. */
    static final class AmbientTest extends CommandBase {
        AmbientTest() {
            super("ambienttest", "Measure how long the leaves, the butterflies and a film take");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            IslandCommand.say(ctx, com.skyislands.music.IslandMusic.rehearse());
            double[] at = com.skyislands.hub.Spots.at(com.skyislands.hub.Spots.Kind.LANDING);
            for (World w : com.hypixel.hytale.server.core.universe.Universe.get().getWorlds().values()) {
                if (!IslandService.isSkyWorld(w) || at == null) continue;
                w.execute(() -> {
                    List<Object> held = new ArrayList<>();
                    for (int dx = -160; dx <= 160; dx += 32) for (int dz = -160; dz <= 160; dz += 32) for (int dy = -64; dy <= 64; dy += 32) {
                        Object owner = new Object();
                        held.add(owner);
                        com.skyislands.util.KeepLoaded.hold(owner, w, at[0] + dx, at[1] + dy, at[2] + dz, 0, 0);
                    }
                    measure(ctx, w, at, held, 25);
                });
            }
        }

        /** World thread: once the land is there, else again in a second. */
        private static void measure(CommandContext ctx, World w, double[] at, List<Object> held, int tries) {
            int x = (int) at[0], y = (int) at[1], z = (int) at[2];
            if (!com.skyislands.portals.PortalFrames.ensureLoaded(w.getChunkStore(), x - 150, y - 60, z - 150, x + 150, y + 60, z + 150) && tries > 0) {
                java.util.concurrent.CompletableFuture.delayedExecutor(1, java.util.concurrent.TimeUnit.SECONDS).execute(() -> w.execute(() -> measure(ctx, w, at, held, tries - 1)));
                return;
            }
            try {
                for (String said : tries == 0 ? List.of("The land around the lobby did not load.")
                        : List.of(com.skyislands.ambient.DayLife.measure(w, 40, x, y, z), com.skyislands.film.FilmMaker.measure(w))) {
                    com.hypixel.hytale.logger.HytaleLogger.getLogger().at(java.util.logging.Level.INFO).log("[SkyIslands] " + said);
                    IslandCommand.say(ctx, said);
                }
            } finally {
                for (Object o : held) com.skyislands.util.KeepLoaded.release(o);
            }
            com.skyislands.film.FilmMaker.rehearse(w, said -> {   // Pull #40
                com.hypixel.hytale.logger.HytaleLogger.getLogger().at(java.util.logging.Level.INFO).log("[SkyIslands] " + said);
                IslandCommand.say(ctx, said);
            });
        }
    }

    /** /iadmin chestframe <world|local|none> : how the carried chest's offset is applied (testing). */
    static final class ChestFrame extends CommandBase {
        private final RequiredArg<String> mode;

        ChestFrame() {
            super("chestframe", "How the pterodactyl's chest offset is applied: world (default), local or none");
            this.mode = withRequiredArg("mode", "world|local|none", ArgTypes.STRING);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            String v = com.skyislands.command.FrenchCommands.word(ctx.get(mode)).trim().toUpperCase(java.util.Locale.ROOT);
            try {
                com.skyislands.protect.ChestDelivery.setFrame(com.skyislands.protect.ChestDelivery.Frame.valueOf(v));
            } catch (IllegalArgumentException e) {
                IslandCommand.say(ctx, "Use world, local or none.");
                return;
            }
            IslandCommand.say(ctx, "Chest offset mode is now " + v.toLowerCase(java.util.Locale.ROOT)
                    + " (until restart). Try it with /iadmin testdelivery.");
        }
    }

    /** /iadmin pterofreeze : the delivery bird's own AI off (default) or on, from the next delivery. */
    static final class PteroFreeze extends CommandBase {
        PteroFreeze() {
            super("pterofreeze", "Switch the delivery pterodactyl's own AI off (default) or on, to compare how it holds the chest");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            boolean off = com.skyislands.protect.ChestDelivery.toggleFreezeAi();
            IslandCommand.say(ctx, off ? "Pterodactyl AI off from the next delivery (the default)."
                    : "Pterodactyl AI on from the next delivery (how it was before Pull #17).");
        }
    }

    /** /iadmin chestdebug : prints the bird's heading, rotation and the chest offset during deliveries. */
    static final class ChestDebug extends CommandBase {
        ChestDebug() {
            super("chestdebug", "Toggle chat lines with the pterodactyl's heading and the chest offset during deliveries");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            if (!ctx.isPlayer()) {
                IslandCommand.say(ctx, "Run this in game, as a player.");
                return;
            }
            boolean on = com.skyislands.protect.ChestDelivery.toggleDebug(ctx.sender().getUuid());
            IslandCommand.say(ctx, on ? "Chest debug on: deliveries print two lines a second to you and the server log."
                    : "Chest debug off.");
        }
    }

    /** The player who ran the command and the world they are in (null pair parts if unknown). */
    private static Object[] callerAndWorld(CommandContext ctx) {
        if (!ctx.isPlayer()) {
            IslandCommand.say(ctx, "Run this in game, as a player.");
            return null;
        }
        PlayerRef player = com.hypixel.hytale.server.core.universe.Universe.get().getPlayer(ctx.sender().getUuid());
        if (player == null) {
            IslandCommand.say(ctx, "Couldn't find you on the server.");
            return null;
        }
        com.hypixel.hytale.server.core.universe.world.World w = null;
        try {
            java.util.UUID wid = player.getWorldUuid();
            if (wid != null) w = com.hypixel.hytale.server.core.universe.Universe.get().getWorld(wid);
        } catch (RuntimeException | LinkageError ignored) {
            // fall back to the sky world
        }
        if (w == null) w = IslandService.currentSkyWorld();
        if (w == null) {
            IslandCommand.say(ctx, "Couldn't find the world you're in.");
            return null;
        }
        return new Object[]{player, w};
    }

    /** /iadmin testdelivery : a pterodactyl brings the caller a test chest where they stand (none is placed). */
    static final class TestDelivery extends CommandBase {
        TestDelivery(IslandService service) {
            super("testdelivery", "A pterodactyl flies a test chest to where you stand (no chest is placed)");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            Object[] pw = callerAndWorld(ctx);
            if (pw == null) return;
            IslandCommand.say(ctx, com.skyislands.protect.ChestDelivery.startTest(
                    (com.hypixel.hytale.server.core.universe.world.World) pw[1], (PlayerRef) pw[0]));
        }
    }

    /** /iadmin pterohold : freeze the test pterodactyl, or show a still one in front of you; again to undo. */
    static final class PteroHold extends CommandBase {
        PteroHold() {
            super("pterohold", "Freeze the test pterodactyl in the air (or show a still one in front of you); run again to release");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            Object[] pw = callerAndWorld(ctx);
            if (pw == null) return;
            IslandCommand.say(ctx, com.skyislands.protect.ChestDelivery.toggleHold(
                    (com.hypixel.hytale.server.core.universe.world.World) pw[1], (PlayerRef) pw[0]));
        }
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

    /** /iadmin limit <player> <number> */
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
            target.sendMessage(com.skyislands.social.Fr.raw(target,
                    "[Sky Islands] You can now own up to " + now + " islands. Use /i create to make another."));
        }
    }
}
