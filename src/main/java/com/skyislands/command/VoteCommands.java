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
        island.addSubCommand(new Contest(service));
        island.addSubCommand(new Surprise(service));
        island.addSubCommand(new com.skyislands.film.FilmCommands.Tour(service));   // Pull #39
        island.addSubCommand(new com.skyislands.film.FilmCommands.Top());
        island.addSubCommand(new com.skyislands.social.GuestBookPage.Command());
        island.addSubCommand(new com.skyislands.music.MusicPage.Command());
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
            VoteService.thank(player);   // draft 21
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
                    .hint("This week's theme: " + VoteService.theme().name(com.skyislands.social.Fr.isFrench(player))).act("Vote for this island", "island vote");
            sheet.go("Watch the film", "island topfilm");   // Pull #40: the trailer, votes or not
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

    /** Pull #38: /island contest: this week's theme, who is ahead, and who won last. */
    static final class Contest extends AbstractPlayerCommand {
        private final IslandService service;

        Contest(IslandService service) {
            super("contest", "This week's contest: the theme and who is ahead");
            setPermissionGroup(GameMode.Adventure);
            com.skyislands.moderation.CommandText.allowExtraWords(this);
            this.service = service;
        }

        /** Pull #62: the island they stand on when it's theirs, else their first one. Null when they have none that stands. */
        @Nullable
        private IslandPlot mine(PlayerRef player) {
            String me = player.getUuid().toString();
            IslandPlot under = plotUnder(service, player);
            if (under != null && under.built() && under.ownerUuid().equals(me)) return under;
            for (IslandPlot p : service.registry().findAllByOwner(me)) if (p.built() && !p.isStarter()) return p;
            return null;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            boolean fr = com.skyislands.social.Fr.isFrench(player);
            com.skyislands.vote.VoteTheme theme = VoteService.theme();
            long hours = VoteService.hoursLeft(), days = hours / 24;
            com.skyislands.ui.Sheet sheet = new com.skyislands.ui.Sheet("Weekly contest").sign(com.skyislands.ui.Sheet.Sign.TROPHY)
                    .hint("A new theme every week. Enter your island, and vote for the one that shows it best.").go("Islands to visit", "island list");
            IslandPlot mine = mine(player);
            if (mine != null && com.skyislands.command.FrenchCommands.word(com.skyislands.moderation.CommandText.rest(ctx, getName(), 0, "").strip()).equalsIgnoreCase("enter")) {
                VoteService.enter(mine);
                com.skyislands.util.Bursts.on(player, com.skyislands.util.Bursts.GOLD);
            }
            if (!VoteService.entering()) sheet.line(com.skyislands.ui.Sheet.Gem.TEAL, "This week every island can win. From next week on, you enter yours here.", "");
            else if (mine == null) sheet.line(com.skyislands.ui.Sheet.Gem.OFF, "Make an island first, then you can enter it.", "");
            else if (VoteService.entered(mine)) sheet.line(com.skyislands.ui.Sheet.Gem.TEAL, "Your island is in this week's contest. Good luck!", "");
            else {
                sheet.line(com.skyislands.ui.Sheet.Gem.OFF, "Your island is not in the contest yet.", "");
                sheet.act("Enter my island", "island contest enter");
            }
            sheet.head("This week's theme").line(com.skyislands.ui.Sheet.Gem.GOLD, theme.name(fr),
                    days >= 2 ? "ends in " + days + " days" : hours == 1 ? "ends in 1 hour" : "ends in " + hours + " hours");
            if (!theme.about(fr).isEmpty()) sheet.line(theme.about(fr));
            sheet.head("Ahead right now");
            List<VoteService.Entry> ranked = VoteService.contest();
            if (ranked.isEmpty()) sheet.line(com.skyislands.ui.Sheet.Gem.OFF, "No island in the contest has a vote yet.", "");
            for (int i = 0; i < Math.min(3, ranked.size()); i++) {
                VoteService.Entry e = ranked.get(i);
                String owner = e.plot().ownerName();
                sheet.person(e.plot().ownerUuid(), (i + 1) + ". " + com.skyislands.social.Visits.labelOr(e.plot(), owner + ", island #" + Math.max(1, e.number())),
                        "Owner: " + owner, e.votes() + (e.votes() == 1 ? " vote" : " votes"));
                if (com.skyislands.moderation.VisitGuard.isOpenTo(player, e.plot())) {
                    sheet.key("Visit", com.skyislands.ui.Sheet.Color.PURPLE, "island visit " + owner + " " + Math.max(1, e.number()));
                }
            }
            String last = VoteService.lastWinnerText();
            if (last != null) {
                sheet.head("Last winner").line(com.skyislands.ui.Sheet.Gem.GOLD, last, "");
                com.skyislands.vote.VoteTheme won = VoteService.lastTheme();
                if (won != null) sheet.line("Its theme: " + won.name(fr));
            }
            sheet.open(ctx);
        }
    }

    /** Pull #38: /island surprise: a trip to an island of somebody else, one the player hasn't seen yet when there is one. */
    static final class Surprise extends AbstractPlayerCommand {
        /** The island each player got last, so the next one is another one. */
        private static final java.util.Map<java.util.UUID, String> LAST = new java.util.concurrent.ConcurrentHashMap<>();
        private final IslandService service;

        Surprise(IslandService service) {
            super("surprise", "Visit an island picked by chance");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            String me = player.getUuid().toString();
            IslandPlot under = plotUnder(service, player);
            List<IslandPlot> open = service.registry().allPlots().stream()
                    .filter(p -> !p.isStarter() && p.built() && !p.ownerUuid().equals(me) && !com.skyislands.grid.IslandRegistry.DELETING.contains(p.id())
                            && !com.skyislands.grid.Realms.shared(p) && com.skyislands.grid.Realms.current(p) && com.skyislands.moderation.VisitGuard.isOpenTo(player, p)).toList();
            String id = com.skyislands.vote.SurprisePick.pick(open.stream().map(IslandPlot::id).toList(),
                    java.util.Set.copyOf(com.skyislands.social.SocialStore.player(me).visitedIslands), LAST.get(player.getUuid()), under == null ? null : under.id(), new java.util.Random());
            IslandPlot to = open.stream().filter(p -> p.id().equals(id)).findFirst().orElse(null);
            if (to == null) {
                com.skyislands.social.Notice.VISITOR.show(player, "There is no other island to visit right now. Try again later.");
                return;
            }
            String refused = com.skyislands.moderation.VisitGuard.refuseVisit(player, to);
            if (refused != null) {
                player.sendMessage(com.skyislands.social.Fr.raw(player, refused));
                return;
            }
            LAST.put(player.getUuid(), to.id());
            com.skyislands.social.Visits.go(service, player, to, to.ownerName() + "'s island #" + Math.max(1, VoteService.numberOf(to)));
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
