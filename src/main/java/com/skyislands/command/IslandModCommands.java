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
import com.skyislands.moderation.GriefLog;
import com.skyislands.moderation.IslandBans;
import com.skyislands.moderation.IslandTrust;
import com.skyislands.moderation.Reports;
import com.skyislands.protect.IslandFlags;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Island owners' moderation tools (batch 10):
 *
 * /island kick &lt;player&gt;    - send a visitor on your island to the Starter Lobby
 * /island ban &lt;player&gt;     - kick them and keep them off your island (and out of /island visit)
 * /island unban &lt;player&gt;
 * /island bans
 * /island log [page]       - who broke or placed what on your island (last 7 days)
 *
 * Each acts on the island you stand on if you own it (admins: any island they stand on), otherwise
 * your island #1. Staff (moderators, admins) can't be kicked or banned by players.
 */
public final class IslandModCommands {

    private static final int LOG_PAGE = 10;

    private IslandModCommands() {
    }

    public static void addTo(@Nonnull AbstractCommand island, @Nonnull IslandService service) {
        island.addSubCommand(new Kick(service));
        island.addSubCommand(new Ban(service));
        island.addSubCommand(new Unban(service));
        island.addSubCommand(new Bans(service));
        island.addSubCommand(new Log(service));
    }

    /** UUID for a name: online player, a name seen in the grief log or trusted list, or a UUID. */
    @Nullable
    static String resolve(IslandPlot plot, String name) {
        PlayerRef online = IslandProtectCommands.onlineByName(name);
        if (online != null) return online.getUuid().toString();
        String u = IslandFlags.get().findTrustedUuidByName(plot.id(), name);
        if (u == null) u = IslandTrust.findContainersUuidByName(plot.id(), name);
        if (u == null) u = GriefLog.uuidByName(name);
        if (u == null) {
            try {
                u = UUID.fromString(name).toString();
            } catch (IllegalArgumentException ignored) {
                // not a UUID
            }
        }
        return u;
    }

    // Pull #28: the typed commands and the Visitors tab of the island settings share these. Each returns what to say.

    /** World thread. Sends a visitor off the island. */
    @Nonnull
    static String kick(IslandService service, IslandPlot plot, PlayerRef by, PlayerRef target) {
        String where = IslandProtectCommands.label(service, plot);
        if (target.getUuid().equals(by.getUuid()) || target.getUuid().toString().equals(plot.ownerUuid())) return "You can't kick the island's owner.";
        if (Reports.isStaff(target)) return target.getUsername() + " is staff and can't be kicked. Use /report if there's a problem.";
        if (!IslandBans.isInside(target, plot)) return target.getUsername() + " isn't on " + where + ".";
        IslandBans.sendToLobby(target, by.getUsername() + " sent you off " + where + ".");
        return target.getUsername() + " was sent to the Starter Lobby.";
    }

    /** World thread. Keeps a player off the island; {@code name} is used when they aren't online. */
    @Nonnull
    static String ban(IslandService service, IslandPlot plot, PlayerRef by, String uuid, String name) {
        String where = IslandProtectCommands.label(service, plot);
        if (uuid.equals(by.getUuid().toString()) || uuid.equals(plot.ownerUuid())) return "You can't ban the island's owner.";
        PlayerRef online = IslandService.onlinePlayer(uuid);
        if (online != null && Reports.isStaff(online)) return online.getUsername() + " is staff and can't be banned. Use /report if there's a problem.";
        String shown = online != null ? online.getUsername() : name;
        if (IslandBans.isBanned(plot, uuid)) return shown + " is already banned from " + where + ".";
        // A banned player loses any trust on this island.
        boolean hadTrust = false;
        if (plot.trustedPlayers().contains(uuid)) {
            Set<String> trusted = new HashSet<>(plot.trustedPlayers());
            trusted.remove(uuid);
            service.registry().replace(plot.withTrusted(trusted));
            IslandFlags.get().forgetTrustedName(plot.id(), uuid);
            hadTrust = true;
        }
        hadTrust |= IslandTrust.removeContainers(plot.id(), uuid);
        IslandBans.ban(plot.id(), uuid, shown);
        if (online != null) {
            if (IslandBans.isInside(online, plot)) {
                IslandBans.sendToLobby(online, "You are banned from " + where + ".");
            } else {
                online.sendMessage(com.skyislands.social.Fr.raw(online, "[Sky Islands] You are banned from " + where + "."));
            }
        }
        return shown + " is banned from " + where + (hadTrust ? " (and no longer trusted)." : ".") + " Undo with /island unban " + shown + ".";
    }

    /** /island kick <player> */
    static final class Kick extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<String> name;

        Kick(IslandService service) {
            super("kick", "Send a visitor on your island to the Starter Lobby");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.name = withRequiredArg("player", "Name of a player on your island", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot plot = IslandProtectCommands.targetIsland(service, ctx, player, false);
            if (plot == null) return;
            PlayerRef target = IslandProtectCommands.onlineByName(ctx.get(name));
            if (target == null) {
                IslandCommand.say(ctx, "No online player called " + ctx.get(name) + ".");
                return;
            }
            IslandCommand.say(ctx, kick(service, plot, player, target));
        }
    }

    /** /island ban <player> */
    static final class Ban extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<String> name;

        Ban(IslandService service) {
            super("ban", "Keep a player off your island (they can't visit or stay)");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.name = withRequiredArg("player", "Player name (online, or a UUID)", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot plot = IslandProtectCommands.targetIsland(service, ctx, player, false);
            if (plot == null) return;
            IslandPlot fresh = service.registry().findById(plot.id()).orElse(plot);
            String arg = ctx.get(name).trim();
            String tUuid = resolve(fresh, arg);
            if (tUuid == null) {
                IslandCommand.say(ctx, "No player called " + arg + " found. They need to be online (or give their UUID).");
                return;
            }
            IslandCommand.say(ctx, ban(service, fresh, player, tUuid, arg));
        }
    }

    /** /island unban <player> */
    static final class Unban extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<String> name;

        Unban(IslandService service) {
            super("unban", "Let a banned player visit your island again");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.name = withRequiredArg("player", "Player name (see /island bans) or UUID", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot plot = IslandProtectCommands.targetIsland(service, ctx, player, false);
            if (plot == null) return;
            String where = IslandProtectCommands.label(service, plot);
            String arg = ctx.get(name).trim();
            String tUuid = IslandBans.findBannedUuidByName(plot.id(), arg);
            if (tUuid == null) tUuid = resolve(plot, arg);
            if (tUuid == null || !IslandBans.unban(plot.id(), tUuid)) {
                IslandCommand.say(ctx, arg + " isn't banned from " + where + ". See /island bans.");
                return;
            }
            IslandCommand.say(ctx, arg + " can visit " + where + " again.");
        }
    }

    /** /island bans */
    static final class Bans extends AbstractPlayerCommand {
        private final IslandService service;

        Bans(IslandService service) {
            super("bans", "List the players banned from your island");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot plot = IslandProtectCommands.targetIsland(service, ctx, player, false);
            if (plot == null) return;
            String where = IslandProtectCommands.label(service, plot);
            Map<String, String> bans = IslandBans.bans(plot.id());
            if (bans.isEmpty()) {
                IslandCommand.say(ctx, "Nobody is banned from " + where + ".");
                return;
            }
            com.skyislands.ui.Sheet sheet = new com.skyislands.ui.Sheet("Banned players").sign(com.skyislands.ui.Sheet.Sign.VISITOR).hint("They can't come to your island. Let someone in again with their button.");
            bans.forEach((uuid, who) -> sheet.person(uuid, who, "", "").key("Let in again", com.skyislands.ui.Sheet.Color.COPPER, "island unban " + who));
            sheet.open(ctx);
        }
    }

    /** Pull #29: always a page, also when nothing was changed; {@code who} = only this player's changes, "" = everyone's. */
    static void showLog(IslandService service, CommandContext ctx, PlayerRef player, int page, String who) {
        IslandPlot plot = IslandProtectCommands.targetIsland(service, ctx, player, false);
        if (plot == null) return;
        String where = IslandProtectCommands.label(service, plot);
        List<GriefLog.Entry> all = GriefLog.forIsland(plot.id());
        List<String> names = all.stream().map(GriefLog.Entry::name).filter(s -> s != null && !s.isBlank()).distinct().limit(100).toList();
        String only = names.stream().filter(who::equalsIgnoreCase).findFirst().orElse(who);
        if (!only.isEmpty()) all = all.stream().filter(e -> only.equalsIgnoreCase(e.name())).toList();
        int pages = Math.max(1, (all.size() + LOG_PAGE - 1) / LOG_PAGE);
        page = Math.clamp(page, 1, pages);
        // Pull #25: a page, so the newest change is at the top (in the chat it had to be at the bottom)
        com.skyislands.ui.Sheet sheet = new com.skyislands.ui.Sheet("Block log").sign(com.skyislands.ui.Sheet.Sign.LOG)
                .hint("Block changes on " + where + ", newest first. Griefed? Use /report <player> <reason>.")
                .pages(page, pages, only.isEmpty() ? "island log " : "island log " + only + " ");
        if (!names.isEmpty()) sheet.pick("Everyone", names, names.contains(only) ? only : "", "island log ");
        if (all.isEmpty()) {
            sheet.line(com.skyislands.ui.Sheet.Gem.OFF, only.isEmpty() ? "No block changes logged on " + where + " in the last " + GriefLog.KEEP_DAYS + " days."
                    : "No block changes by " + only + " in the last " + GriefLog.KEEP_DAYS + " days.", "");
        }
        for (int i = (page - 1) * LOG_PAGE; i < Math.min(all.size(), page * LOG_PAGE); i++) {
            GriefLog.Entry e = all.get(i);
            boolean broke = "break".equals(e.action());
            String id = broke || com.skyislands.moderation.GriefLog.AIR.equals(e.after()) ? e.before() : e.after();
            String what = com.skyislands.ui.Clock.name(player, id, id.replace('_', ' '));
            // Pull #31: who (with their picture), what, and how far from here instead of coordinates
            var here = player.getTransform().getPosition();
            sheet.person(e.uuid(), e.name() == null || e.name().isBlank() ? "?" : e.name(), com.skyislands.social.Fr.text(player, (broke ? "broke " : "placed ") + what)
                    + ", " + com.skyislands.social.Fr.text(player, com.skyislands.util.Where.of(here.x, here.z, e.x(), e.z())),
                    com.skyislands.social.Visits.ago(e.time()));
        }
        sheet.open(ctx);
    }

    private static String ago(long t) {
        long s = Math.max(0, (System.currentTimeMillis() - t) / 1000);
        if (s < 60) return s + "s ago";
        if (s < 3600) return (s / 60) + "m ago";
        if (s < 86_400) return (s / 3600) + "h ago";
        return (s / 86_400) + "d ago";
    }

    /** /island log */
    static final class Log extends AbstractPlayerCommand {
        private final IslandService service;

        Log(IslandService service) {
            super("log", "See who broke or placed blocks on your island (last 7 days)");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            addUsageVariant(new LogPage(service));
            addUsageVariant(new LogPlayer(service));
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            showLog(service, ctx, player, 1, "");
        }
    }

    /** /island log <page>, or a player's name for only their changes */
    static final class LogPage extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<String> page;

        LogPage(IslandService service) {
            super("See a page of your island's block log, or one player's changes");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.page = withRequiredArg("page", "Page number, or a player's name", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            String what = ctx.get(page).trim();
            if (what.matches("\\d{1,6}")) showLog(service, ctx, player, Integer.parseInt(what), "");
            else showLog(service, ctx, player, 1, what);
        }
    }

    /** /island log <player> <page> */
    static final class LogPlayer extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<String> who;
        private final RequiredArg<Integer> page;

        LogPlayer(IslandService service) {
            super("See a page of one player's changes on your island");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.who = withRequiredArg("player", "Player name", ArgTypes.STRING);
            this.page = withRequiredArg("page", "Page number", ArgTypes.INTEGER);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            showLog(service, ctx, player, ctx.get(page), ctx.get(who).trim());
        }
    }
}
