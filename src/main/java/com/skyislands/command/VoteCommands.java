package com.skyislands.command;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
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
import com.skyislands.grid.IslandPlot;
import com.skyislands.vote.VoteService;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.List;

/** /island visit &lt;player&gt; [number], /island vote, /island top, /iadmin voteReset. */
public final class VoteCommands {

    private VoteCommands() {
    }

    public static void addTo(@Nonnull com.hypixel.hytale.server.core.command.system.AbstractCommand island, @Nonnull IslandService service) {
        island.addSubCommand(new Visit(service));
        island.addSubCommand(new Vote(service));
        island.addSubCommand(new Top(service));
    }

    public static void addToAdmin(@Nonnull AbstractCommandCollection admin, @Nonnull IslandService service) {
        admin.addSubCommand(new VoteReset());
        admin.addSubCommand(new TrophyCmd(service));
    }

    // ------------------------------------------------------------------ visit

    static void doVisit(IslandService service, CommandContext ctx, PlayerRef player, String who, @Nullable Integer number) {
        List<IslandPlot> theirs = service.registry().allPlots().stream()
                .filter(p -> !p.isStarter() && p.ownerName().equalsIgnoreCase(who))
                .map(IslandPlot::ownerUuid).distinct()
                .findFirst()
                .map(uuid -> service.registry().findAllByOwner(uuid))
                .orElse(List.of());
        if (theirs.isEmpty()) {
            IslandCommand.say(ctx, "No island belongs to a player named " + who + ".");
            return;
        }
        IslandPlot target = null;
        if (number == null) {
            for (IslandPlot p : theirs) {
                if (p.built()) {
                    target = p;
                    break;
                }
            }
            if (target == null) {
                IslandCommand.say(ctx, theirs.get(0).ownerName() + "'s island has not been built yet.");
                return;
            }
        } else {
            if (number < 1 || number > theirs.size()) {
                IslandCommand.say(ctx, theirs.get(0).ownerName() + " has " + theirs.size()
                        + " island(s). Pick a number from 1 to " + theirs.size() + ".");
                return;
            }
            target = theirs.get(number - 1);
            if (!target.built()) {
                IslandCommand.say(ctx, "That island has not been built yet.");
                return;
            }
        }
        String refused = com.skyislands.moderation.VisitGuard.refuseVisit(player, target);
        if (refused != null) {
            player.sendMessage(com.skyislands.social.Fr.raw(player, refused));
            return;
        }
        com.skyislands.social.Visits.go(service, player, target, target.ownerName() + "'s island");
    }

    /** /island visit &lt;player&gt; */
    static final class Visit extends AbstractPlayerCommand {
        private final IslandService service;

        Visit(IslandService service) {
            super("visit", "Pick an island to visit, or type its owner's name");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            addUsageVariant(new VisitPlayer(service));
            addUsageVariant(new VisitNumber(service));
        }

        /** Pull #28: alone, the same list as /island list. */
        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            com.skyislands.ui.IslandListPage.open(service, player, ref, store);
        }
    }

    /** /island visit &lt;player&gt; */
    static final class VisitPlayer extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<String> name;

        VisitPlayer(IslandService service) {
            super("Visit another player's island");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.name = withRequiredArg("player", "The island owner's name", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            doVisit(service, ctx, player, ctx.get(name), null);
        }
    }

    /** /island visit &lt;player&gt; &lt;number&gt; */
    static final class VisitNumber extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<String> name;
        private final RequiredArg<Integer> number;

        VisitNumber(IslandService service) {
            super("Visit one of another player's islands by number");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.name = withRequiredArg("player", "The island owner's name", ArgTypes.STRING);
            this.number = withRequiredArg("number", "Which of their islands (1 = oldest)", ArgTypes.INTEGER);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            doVisit(service, ctx, player, ctx.get(name), ctx.get(number));
        }
    }

    // ------------------------------------------------------------------ vote

    /** The player island the player is standing over, or null. */
    @Nullable
    static IslandPlot plotUnder(IslandService service, PlayerRef player) {
        Vector3d pos;
        try {
            pos = player.getTransform().getPosition();
        } catch (RuntimeException e) {
            return null;
        }
        IslandPlot best = null;
        double bestDist = Double.MAX_VALUE;
        for (IslandPlot p : service.registry().allPlots()) {
            if (p.isStarter()) continue;
            double dx = pos.x - p.centerWorldX();
            double dz = pos.z - p.centerWorldZ();
            double d = Math.sqrt(dx * dx + dz * dz);
            if (d <= p.islandWidth() / 2.0 + 30 && d < bestDist) {
                best = p;
                bestDist = d;
            }
        }
        return best;
    }

    static final class Vote extends AbstractPlayerCommand {
        private final IslandService service;

        Vote(IslandService service) {
            super("vote", "Vote for the island you are standing on (one vote per week)");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot plot = plotUnder(service, player);
            if (plot == null) {
                IslandCommand.say(ctx, "Stand on another player's island to vote for it.");
                return;
            }
            String uuid = player.getUuid().toString();
            String previous = VoteService.votedPlotId(uuid);
            String refusal = VoteService.castVote(uuid, plot);
            if (refusal != null) {
                IslandCommand.say(ctx, refusal);
                return;
            }
            int n = VoteService.numberOf(plot);
            String desc = com.skyislands.social.Visits.labelOr(plot, plot.ownerName() + "'s island #" + Math.max(1, n));
            com.skyislands.social.Notice.VOTE.show(player, (previous != null && !previous.equals(plot.id()) ? "Your vote this week has moved to " : "You voted for ")
                    + desc + ".", "It now has " + VoteService.votesFor(plot.id()) + " vote(s). Week " + VoteService.week() + ".");
            com.skyislands.util.Bursts.on(player, com.skyislands.util.Bursts.GOLD);
        }
    }

    // ------------------------------------------------------------------ top

    static final class Top extends AbstractPlayerCommand {
        private final IslandService service;

        Top(IslandService service) {
            super("top", "Show this week's most admired islands");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            com.skyislands.ui.Sheet sheet = new com.skyislands.ui.Sheet("Top islands").sign(com.skyislands.ui.Sheet.Sign.STAR)
                    .hint("Most admired islands, week " + VoteService.week() + ":").go("Vote for this island", "island vote");
            List<VoteService.Entry> ranked = VoteService.ranking();
            if (ranked.isEmpty()) sheet.empty(com.skyislands.ui.Sheet.Sign.STAR, "No votes yet this week. Be the first: stand on an island you like and press Vote.");
            for (int i = 0; i < Math.min(10, ranked.size()); i++) {
                VoteService.Entry e = ranked.get(i);
                String owner = e.plot().ownerName();   // Pull #31: with the owner's picture and a Visit key
                sheet.person(e.plot().ownerUuid(), (i + 1) + ". " + com.skyislands.social.Visits.labelOr(e.plot(), owner + ", island #" + Math.max(1, e.number())),
                        "Owner: " + owner, e.votes() + (e.votes() == 1 ? " vote" : " votes"));
                if (com.skyislands.moderation.VisitGuard.isOpenTo(player, e.plot())) {
                    sheet.key("Visit", com.skyislands.ui.Sheet.Color.PURPLE, "island visit " + owner + " " + Math.max(1, e.number()));
                }
            }
            sheet.head("You");
            String uuid = player.getUuid().toString();
            String votedId = VoteService.votedPlotId(uuid);
            if (votedId == null) {
                sheet.line(com.skyislands.ui.Sheet.Gem.OFF, "You have not voted this week.", "");
            } else {
                String text = service.registry().findById(votedId)
                        .map(p -> com.skyislands.social.Visits.labelOr(p, p.ownerName() + "'s island #" + Math.max(1, VoteService.numberOf(p))))
                        .orElse("an island that no longer exists");
                sheet.line("Your vote this week: " + text + ".");
            }
            StringBuilder withVotes = new StringBuilder();
            for (IslandPlot mine : service.registry().findAllByOwner(uuid)) {
                int v = VoteService.votesFor(mine.id());
                if (v > 0) {
                    if (withVotes.length() > 0) withVotes.append(", ");
                    withVotes.append("#").append(Math.max(1, VoteService.numberOf(mine))).append(": ").append(v);
                }
            }
            sheet.line(withVotes.length() == 0
                    ? "Your islands: no votes yet this week."
                    : "Your islands' votes: " + withVotes + ".");
            String last = VoteService.lastWinnerText();
            if (last != null) {
                sheet.head("Last week").line(com.skyislands.ui.Sheet.Gem.GOLD, "Last winner: " + last, "");
            }
            sheet.open(ctx);
        }
    }

    // ------------------------------------------------------------------ admin

    /** /iadmin voteReset */
    static final class VoteReset extends CommandBase {
        VoteReset() {
            super("voteReset", "Close the current vote week now, announce the winner and clear all votes");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            VoteService.forceReset();
            IslandCommand.say(ctx, "The weekly vote has been closed and reset.");
        }
    }

    /** /iadmin trophy &lt;islandId&gt;: place a vote trophy now (testing / repairs). */
    static final class TrophyCmd extends com.hypixel.hytale.server.core.command.system.basecommands.CommandBase {
        private final IslandService service;
        private final RequiredArg<String> id;

        TrophyCmd(IslandService service) {
            super("trophy", "Place a vote-winner trophy on an island: <islandId>");
            this.service = service;
            this.id = withRequiredArg("islandId", "island id", ArgTypes.STRING);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            IslandPlot p = service.registry().findById(ctx.get(id)).orElse(null);
            if (p == null) {
                IslandCommand.say(ctx, "No island with that id.");
                return;
            }
            com.skyislands.vote.Trophy.place(p);
            IslandCommand.say(ctx, "Placing a trophy on " + p.id() + " (see the log).");
        }
    }
}
