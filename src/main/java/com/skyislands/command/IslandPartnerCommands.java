package com.skyislands.command;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.moderation.RequestLimiter;
import com.skyislands.protect.Partners;

import javax.annotation.Nonnull;
import java.util.List;

/**
 * /island partner &lt;player&gt;            send a partner request to a neighbour's owner
 * /island partner accept [player]     accept a request (the newest one, or from that player)
 * /island partner end &lt;player&gt;        end a partnership (builds in the strip stay, admin-only after)
 * /island partner list                your partners
 * /island partner deny [player]       decline incoming requests (all, or from that player) - batch 13: was /island deny
 * <p>
 * Requests are limited by {@link RequestLimiter}: 3 of the same to the same person within a minute and
 * that sender's next ones to them are dropped for a minute.
 */
public final class IslandPartnerCommands {

    private IslandPartnerCommands() {
    }

    public static void addTo(@Nonnull AbstractCommand island, @Nonnull IslandService service) {
        island.addSubCommand(new Partner(service));
        // batch 13 (item 31): /island deny is now /island partner deny
    }

    static void say(CommandContext ctx, String text) {
        IslandCommand.say(ctx, text);
    }

    /**
     * /island partner (alone): opens the Partners tab (Pull #22, item 1). With one word or two, a usage variant
     * ({@link PartnerOne}, {@link PartnerTwo}), so every command still works as before.
     */
    static final class Partner extends AbstractPlayerCommand {
        private final IslandService service;

        Partner(IslandService service) {
            super("partner", "Share the sky between your island and a neighbour's: partner (alone opens the Partners tab) | <player> | accept [player] | deny [player] | end <player> | list");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            addUsageVariant(new PartnerOne(service));
            addUsageVariant(new PartnerTwo(service));
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot plot = IslandProtectCommands.targetIsland(service, ctx, player, false);
            if (plot != null) IslandSettingsPage.open(service, player, ref, store, plot, IslandSettingsPage.Tab.PARTNERS);
        }
    }

    /** /island partner <player|accept|end|list|deny|help> */
    static final class PartnerOne extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<String> first;

        PartnerOne(IslandService service) {
            super("Ask a neighbour to partner up, or accept, deny, end, list or help");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.first = withRequiredArg("player", "A neighbour's name, or accept, deny, end, list", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            String a = ctx.get(first).trim();
            switch (a.toLowerCase(java.util.Locale.ROOT)) {
                case "accept" -> accept(service, ctx, player, null);
                case "list" -> list(service, ctx, player);
                case "deny" -> deny(ctx, player, null);
                case "help" -> {
                    say(ctx, "/i partner <player>: ask a neighbour to share the gap between your islands");
                    say(ctx, "/i partner accept [player], /i partner deny [player]: answer a request");
                    say(ctx, "/i partner end <player>: end a partnership (either of you can)");
                    say(ctx, "/i partner list: your partners and requests");
                }
                case "end" -> say(ctx, "Use /island partner end <player>.");
                default -> request(service, ctx, player, a);
            }
        }
    }

    /** /island partner <accept|end> <player> */
    static final class PartnerTwo extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<String> action;
        private final RequiredArg<String> name;

        PartnerTwo(IslandService service) {
            super("Accept a request from a player, or end a partnership with them");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.action = withRequiredArg("action", "accept, deny or end", ArgTypes.STRING);
            this.name = withRequiredArg("player", "The other owner's name", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            String a = ctx.get(action).trim().toLowerCase(java.util.Locale.ROOT);
            if (a.equals("accept")) accept(service, ctx, player, ctx.get(name).trim());
            else if (a.equals("end")) end(service, ctx, player, ctx.get(name).trim());
            else if (a.equals("deny")) deny(ctx, player, ctx.get(name).trim());
            else say(ctx, "Use /island partner accept <player>, /island partner deny <player> or /island partner end <player>.");
        }
    }

    /** /island deny [player] */
    static final class Deny extends AbstractPlayerCommand {
        private final IslandService service;

        Deny(IslandService service) {
            super("deny", "Decline incoming requests (partner requests); add a name to decline only theirs");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            addUsageVariant(new DenyOne());
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            deny(ctx, player, null);
        }
    }

    static final class DenyOne extends AbstractPlayerCommand {
        private final RequiredArg<String> name;

        DenyOne() {
            super("Decline requests from one player");
            setPermissionGroup(GameMode.Adventure);
            this.name = withRequiredArg("player", "Who sent the request", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            deny(ctx, player, ctx.get(name).trim());
        }
    }

    // ------------------------------------------------------------------ actions

    private static void request(IslandService service, CommandContext ctx, PlayerRef player, String name) {
        List<IslandPlot> mine = service.registry().findAllByOwner(player.getUuid().toString());
        if (mine.isEmpty()) {
            say(ctx, "You need an island first.");
            return;
        }
        PlayerRef target = IslandProtectCommands.onlineByName(name);
        if (target == null) {
            say(ctx, "No online player called " + name + ". They need to be online to get your request.");
            return;
        }
        if (target.getUuid().equals(player.getUuid())) {
            say(ctx, "That's you.");
            return;
        }
        List<IslandPlot> theirs = service.registry().findAllByOwner(target.getUuid().toString());
        IslandPlot best = null, bestMine = null;
        long bestD = Long.MAX_VALUE;
        for (IslandPlot m : mine) {
            for (IslandPlot t : theirs) {
                if (Partners.strip(m, t) == null) continue;
                long dx = m.centerWorldX() - t.centerWorldX(), dz = m.centerWorldZ() - t.centerWorldZ();
                long d = dx * dx + dz * dz;
                if (d < bestD) {
                    bestD = d;
                    best = t;
                    bestMine = m;
                }
            }
        }
        if (best == null) {
            say(ctx, target.getUsername() + "'s island isn't a direct neighbour of yours (the islands must face each other "
                    + "side by side, at most " + Partners.MAX_GAP + " blocks apart, with nothing in between).");
            return;
        }
        if (Partners.arePartners(bestMine.id(), best.id())) {
            say(ctx, "You're already partners with " + target.getUsername() + ".");
            return;
        }
        long wait = RequestLimiter.check(player.getUuid().toString(), target.getUuid().toString(), "partner");
        if (wait > 0) {
            say(ctx, "You've sent " + target.getUsername() + " several requests. Please wait " + RequestLimiter.seconds(wait) + ".");
            return; // dropped: the target isn't told
        }
        Partners.putRequest(target.getUuid(), new Partners.Request(player.getUuid(), player.getUsername(), bestMine.id(),
                best.id(), System.currentTimeMillis() + Partners.REQUEST_MS));
        say(ctx, "Partner request sent to " + target.getUsername() + ". It lasts 2 minutes.");
        target.sendMessage(com.skyislands.social.Fr.raw(target, "[Sky Islands] " + player.getUsername() + " wants to partner up: you'd both be able "
                + "to build in the sky between your islands. /island partner accept " + player.getUsername()
                + " or /island partner deny " + player.getUsername()));
    }

    private static void accept(IslandService service, CommandContext ctx, PlayerRef player, String fromName) {
        Partners.Request r = Partners.takeRequest(player.getUuid(), fromName);
        if (r == null) {
            say(ctx, fromName == null ? "You have no partner requests." : "No partner request from " + fromName + ".");
            return;
        }
        IslandPlot a = service.registry().findById(r.fromIsland()).orElse(null);
        IslandPlot b = service.registry().findById(r.toIsland()).orElse(null);
        if (a == null || b == null || !b.ownerUuid().equals(player.getUuid().toString()) || Partners.strip(a, b) == null) {
            say(ctx, "That request no longer works (an island changed). Ask " + r.fromName() + " to send it again.");
            return;
        }
        Partners.add(a.id(), b.id());
        int[] s = Partners.strip(a, b);
        String where = "x " + s[0] + " to " + s[2] + ", z " + s[1] + " to " + s[3];
        say(ctx, "You and " + r.fromName() + " are now partners. You both can build in the sky between your islands (" + where + ").");
        PlayerRef from = com.hypixel.hytale.server.core.universe.Universe.get().getPlayer(r.from());
        if (from != null) {
            from.sendMessage(com.skyislands.social.Fr.raw(from, "[Sky Islands] " + player.getUsername() + " accepted. You can both build in the sky "
                    + "between your islands (" + where + ")."));
        }
    }

    private static void end(IslandService service, CommandContext ctx, PlayerRef player, String name) {
        for (IslandPlot m : service.registry().findAllByOwner(player.getUuid().toString())) {
            for (String other : Partners.partnersOf(m.id())) {
                IslandPlot o = service.registry().findById(other).orElse(null);
                if (o != null && o.ownerName().equalsIgnoreCase(name)) {
                    Partners.remove(m.id(), other);
                    say(ctx, "Partnership with " + o.ownerName() + " ended. What's built between your islands stays, "
                            + "but only admins can change it now.");
                    PlayerRef p = com.hypixel.hytale.server.core.universe.Universe.get()
                            .getPlayer(java.util.UUID.fromString(o.ownerUuid()));
                    if (p != null) p.sendMessage(com.skyislands.social.Fr.raw(p, "[Sky Islands] " + player.getUsername() + " ended your island partnership."));
                    return;
                }
            }
        }
        say(ctx, "You aren't partners with " + name + ". See /island partner list.");
    }

    private static void list(IslandService service, CommandContext ctx, PlayerRef player) {
        StringBuilder sb = new StringBuilder();
        for (IslandPlot m : service.registry().findAllByOwner(player.getUuid().toString())) {
            for (String other : Partners.partnersOf(m.id())) {
                IslandPlot o = service.registry().findById(other).orElse(null);
                if (o == null) continue;
                if (!sb.isEmpty()) sb.append(", ");
                sb.append(o.ownerName().isEmpty() ? other : o.ownerName());
            }
        }
        say(ctx, sb.isEmpty() ? "You have no island partners. /island partner <neighbour> sends a request."
                : "Your partners: " + sb + ".");
        List<Partners.Request> in = Partners.requestsTo(player.getUuid());
        if (!in.isEmpty()) {
            say(ctx, "Waiting for your answer: " + String.join(", ", in.stream().map(Partners.Request::fromName).toList())
                    + " (/island partner accept <player> or /island partner deny <player>).");
        }
    }

    private static void deny(CommandContext ctx, PlayerRef player, String fromName) {
        int n = 0;
        while (true) {
            Partners.Request r = Partners.takeRequest(player.getUuid(), fromName);
            if (r == null) break;
            n++;
            PlayerRef from = com.hypixel.hytale.server.core.universe.Universe.get().getPlayer(r.from());
            if (from != null) from.sendMessage(com.skyislands.social.Fr.raw(from, "[Sky Islands] " + player.getUsername() + " declined your partner request."));
        }
        say(ctx, n == 0 ? (fromName == null ? "You have no requests to decline." : "No request from " + fromName + ".")
                : "Declined " + n + " request" + (n == 1 ? "" : "s") + ".");
    }
}
