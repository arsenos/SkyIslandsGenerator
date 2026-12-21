package com.skyislands.moderation;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.skyislands.protect.IslandProtection;

import javax.annotation.Nonnull;
import java.util.List;
import java.util.UUID;

/**
 * Admin-only chat moderation (no permission group: ops or players given the permission):
 *
 * /islandadmin mute &lt;player&gt;                     - mute an online player until unmuted
 * /islandadmin mute &lt;player&gt; &lt;minutes&gt; [reason]  - mute for a while (0 = until unmuted), reason shown to them
 * /islandadmin unmute &lt;player&gt;                   - by name (works offline) or UUID
 * /islandadmin mutes                             - list muted players
 * /islandadmin mutelog                           - the last mutes and unmutes (all in mute-log.txt)
 * /islandadmin chatfilter                        - reload chat-filter.txt
 * /islandadmin rollback &lt;player&gt; &lt;minutes&gt;        - undo a player's logged block edits (grief log)
 *
 * Server-wide kicks and bans use the server's own commands (or EssentialsPlus): see SERVER-GUIDE.md.
 * Island owners kick/ban visitors from their own island with /island kick|ban.
 */
public final class ModerationCommands {

    private ModerationCommands() {
    }

    public static void addToAdmin(@Nonnull AbstractCommandCollection admin) {
        admin.addSubCommand(new Mute());
        admin.addSubCommand(new Unmute());
        admin.addSubCommand(new Mutes());
        admin.addSubCommand(new ReloadFilter());
        admin.addSubCommand(new MuteLog());
        admin.addSubCommand(new Rollback());
    }

    /** Name of whoever ran the command ("console" if not a player). */
    static String senderName(CommandContext ctx) {
        try {
            if (ctx.isPlayer()) {
                PlayerRef p = com.hypixel.hytale.server.core.universe.Universe.get().getPlayer(ctx.sender().getUuid());
                if (p != null) return p.getUsername();
            }
        } catch (RuntimeException ignored) {
            // fall through
        }
        return "console";
    }

    static void doMute(CommandContext ctx, PlayerRef target, int min, String reason) {
        if (IslandProtection.isAdmin(target)) {
            say(ctx, target.getUsername() + " is an admin and can't be muted.");
            return;
        }
        reason = reason.strip();
        if (reason.length() > 120) reason = reason.substring(0, 120);
        ChatFilter.mute(target.getUuid().toString(), target.getUsername(), min, reason, senderName(ctx));
        String how = min > 0 ? " for " + min + " minute(s)" : " until unmuted";
        say(ctx, target.getUsername() + " is muted" + how + (reason.isEmpty() ? "" : " (" + reason + ")") + "." + offNote());
        target.sendMessage(Message.raw("[Sky Islands] You have been muted" + how
                + (reason.isEmpty() ? "" : ": " + reason) + ". See /rules.").color("#ff9c9c"));
    }

    private static void say(CommandContext ctx, String text) {
        ctx.sendMessage(Message.raw("[Sky Islands] " + text));
    }

    private static String offNote() {
        return ChatFilter.active() ? "" : " (Note: chat moderation is off on this server version; see the startup log.)";
    }

    static final class Mute extends CommandBase {
        private final RequiredArg<PlayerRef> player;
        private final OptionalArg<Integer> minutes;

        Mute() {
            super("mute", "Mute a player in chat: <player> [minutes] [reason] (no minutes = until unmuted)");
            this.player = withRequiredArg("player", "An online player", ArgTypes.PLAYER_REF);
            this.minutes = withOptionalArg("minutes", "How long, in minutes", ArgTypes.INTEGER);
            addUsageVariant(new MuteTimed());
            addUsageVariant(new MuteReason());
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            doMute(ctx, ctx.get(player), ctx.provided(minutes) ? ctx.get(minutes) : 0, "");
        }
    }

    /** /islandadmin mute <player> <minutes> */
    static final class MuteTimed extends CommandBase {
        private final RequiredArg<PlayerRef> player;
        private final RequiredArg<Integer> minutes;

        MuteTimed() {
            super("Mute a player for some minutes (0 = until unmuted)");
            this.player = withRequiredArg("player", "An online player", ArgTypes.PLAYER_REF);
            this.minutes = withRequiredArg("minutes", "How long, in minutes (0 = until unmuted)", ArgTypes.INTEGER);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            doMute(ctx, ctx.get(player), ctx.get(minutes), "");
        }
    }

    /** /islandadmin mute <player> <minutes> <reason...> */
    static final class MuteReason extends CommandBase {
        private final RequiredArg<PlayerRef> player;
        private final RequiredArg<Integer> minutes;
        private final RequiredArg<String> reason;

        MuteReason() {
            super("Mute a player for some minutes, with a reason they will see");
            this.player = withRequiredArg("player", "An online player", ArgTypes.PLAYER_REF);
            this.minutes = withRequiredArg("minutes", "How long, in minutes (0 = until unmuted)", ArgTypes.INTEGER);
            this.reason = withRequiredArg("reason", "Why (shown to the player and in mute-log.txt)", ArgTypes.STRING);
            CommandText.allowExtraWords(this);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            doMute(ctx, ctx.get(player), ctx.get(minutes), CommandText.rest(ctx, "mute", 2, ctx.get(reason)));
        }
    }

    static final class Unmute extends CommandBase {
        private final RequiredArg<String> name;

        Unmute() {
            super("unmute", "Unmute a player: <player name or UUID>");
            this.name = withRequiredArg("player", "Player name (see /islandadmin mutes) or UUID", ArgTypes.STRING);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            String arg = ctx.get(name).trim();
            String uuid = ChatFilter.mutedUuidByName(arg);
            if (uuid == null) {
                try {
                    uuid = UUID.fromString(arg).toString();
                } catch (IllegalArgumentException ignored) {
                    // not a UUID
                }
            }
            if (uuid == null || !ChatFilter.unmute(uuid, senderName(ctx))) {
                say(ctx, arg + " isn't muted. See /islandadmin mutes.");
                return;
            }
            say(ctx, arg + " can chat again.");
            PlayerRef online = com.skyislands.IslandService.onlinePlayer(uuid);
            if (online != null) online.sendMessage(Message.raw("[Sky Islands] You can chat again."));
        }
    }

    static final class Mutes extends CommandBase {
        Mutes() {
            super("mutes", "List muted players");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            List<String> list = ChatFilter.muteList();
            say(ctx, list.isEmpty() ? "Nobody is muted." + offNote() : "Muted: " + String.join(", ", list) + offNote());
        }
    }

    static final class ReloadFilter extends CommandBase {
        ReloadFilter() {
            super("chatfilter", "Reload the chat word filter (chat-filter.txt in the plugin folder)");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            int n = ChatFilter.reloadWords();
            say(ctx, "Chat filter reloaded: " + n + " word(s)." + offNote());
        }
    }

    /** /islandadmin mutelog */
    static final class MuteLog extends CommandBase {
        MuteLog() {
            super("mutelog", "Show the last mutes and unmutes (full list in mute-log.txt)");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            List<String> lines = ChatFilter.muteLog(10);
            if (lines.isEmpty()) {
                say(ctx, "The mute log is empty.");
                return;
            }
            say(ctx, "Last " + lines.size() + " mute log entries (newest first):");
            for (String l : lines) ctx.sendMessage(Message.raw("  " + l));
        }
    }

    /** /islandadmin rollback <player> <minutes> */
    static final class Rollback extends CommandBase {
        private final RequiredArg<String> name;
        private final RequiredArg<Integer> minutes;

        Rollback() {
            super("rollback", "Undo a player's block edits on islands from the last N minutes (grief log)");
            this.name = withRequiredArg("player", "Player name (online, or seen in the grief log) or UUID", ArgTypes.STRING);
            this.minutes = withRequiredArg("minutes", "How far back, in minutes (max " + GriefLog.KEEP_DAYS + " days)", ArgTypes.INTEGER);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            String arg = ctx.get(name).trim();
            int min = ctx.get(minutes);
            if (min < 1 || min > GriefLog.KEEP_DAYS * 24 * 60) {
                say(ctx, "Minutes must be from 1 to " + (GriefLog.KEEP_DAYS * 24 * 60) + ".");
                return;
            }
            String uuid = null;
            String shown = arg;
            PlayerRef online = null;
            try {
                online = com.hypixel.hytale.server.core.universe.Universe.get()
                        .getPlayerByUsername(arg, com.hypixel.hytale.server.core.NameMatching.EXACT_IGNORE_CASE);
            } catch (RuntimeException ignored) {
                // offline
            }
            if (online != null) {
                uuid = online.getUuid().toString();
                shown = online.getUsername();
            }
            if (uuid == null) uuid = GriefLog.uuidByName(arg);
            if (uuid == null) uuid = ModIO.uuidOrNull(arg);
            if (uuid == null) {
                say(ctx, "No player called " + arg + " in the grief log (last " + GriefLog.KEEP_DAYS + " days).");
                return;
            }
            String known = GriefLog.nameOfPlayer(uuid);
            if (known != null) shown = known;
            PlayerRef staff = null;
            try {
                if (ctx.isPlayer()) staff = com.hypixel.hytale.server.core.universe.Universe.get().getPlayer(ctx.sender().getUuid());
            } catch (RuntimeException ignored) {
                // console
            }
            final PlayerRef to = staff;
            final String who = shown;
            ModIO.LOG.at(java.util.logging.Level.INFO).log("[SkyIslands] " + senderName(ctx) + " started a rollback of "
                    + who + " (" + min + " min)");
            GriefLog.rollback(uuid, min, line -> {
                String text = "Rollback " + who + ": " + line;
                if (to != null) to.sendMessage(Message.raw("[Sky Islands] " + text));
                else ModIO.LOG.at(java.util.logging.Level.INFO).log("[SkyIslands] " + text);
            });
        }
    }
}
