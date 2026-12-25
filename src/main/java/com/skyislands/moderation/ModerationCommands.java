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
 * /islandadmin mute &lt;player&gt; [minutes]   - mute an online player (no minutes = until unmuted)
 * /islandadmin unmute &lt;player&gt;           - by name (works offline) or UUID
 * /islandadmin mutes                     - list muted players
 * /islandadmin chatfilter                - reload chat-filter.txt
 *
 * Kicking and banning use the server's own commands (or EssentialsPlus): see SERVER-GUIDE.md.
 */
public final class ModerationCommands {

    private ModerationCommands() {
    }

    public static void addToAdmin(@Nonnull AbstractCommandCollection admin) {
        admin.addSubCommand(new Mute());
        admin.addSubCommand(new Unmute());
        admin.addSubCommand(new Mutes());
        admin.addSubCommand(new ReloadFilter());
        admin.addSubCommand(new Rollback());
    }

    private static void say(CommandContext ctx, String text) {
        ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, "[Sky Islands] " + text));
    }

    private static String offNote() {
        return ChatFilter.active() ? "" : " (Note: chat moderation is off on this server version; see the startup log.)";
    }

    static final class Mute extends CommandBase {
        private final RequiredArg<PlayerRef> player;
        private final OptionalArg<Integer> minutes;

        Mute() {
            super("mute", "Mute a player in chat: <player> [minutes] (no minutes = until unmuted)");
            this.player = withRequiredArg("player", "An online player", ArgTypes.PLAYER_REF);
            this.minutes = withOptionalArg("minutes", "How long, in minutes", ArgTypes.INTEGER);
            addUsageVariant(new MuteFor());   // "mute Sam 10" without --minutes=
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            adminMute(ctx, ctx.get(player), ctx.provided(minutes) ? ctx.get(minutes) : 0);
        }
    }

    /** /islandadmin mute <player> <minutes> */
    static final class MuteFor extends CommandBase {
        private final RequiredArg<PlayerRef> player;
        private final RequiredArg<Integer> minutes;

        MuteFor() {
            super("Mute a player in chat for some minutes");
            this.player = withRequiredArg("player", "An online player", ArgTypes.PLAYER_REF);
            this.minutes = withRequiredArg("minutes", "How long, in minutes", ArgTypes.INTEGER);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            adminMute(ctx, ctx.get(player), ctx.get(minutes));
        }
    }

    private static void adminMute(CommandContext ctx, PlayerRef target, int min) {
        if (IslandProtection.isAdmin(target)) {
            say(ctx, target.getUsername() + " is an admin and can't be muted.");
            return;
        }
        mute(ctx, target, min);
    }

    /** Shared by /islandadmin mute and /mod mute; 0 minutes = until unmuted. */
    static void mute(CommandContext ctx, PlayerRef target, int min) {
        ChatFilter.mute(target.getUuid().toString(), target.getUsername(), min);
        String how = min > 0 ? " for " + min + " minute(s)" : " until unmuted";
        say(ctx, target.getUsername() + " is muted" + how + "." + offNote());
        target.sendMessage(com.skyislands.social.Fr.raw(target, "[Sky Islands] You have been muted" + how + ". See /i rules.").color(com.skyislands.social.Tone.NO.hex));
    }

    static final class Unmute extends CommandBase {
        private final RequiredArg<String> name;

        Unmute() {
            super("unmute", "Unmute a player: <player name or UUID>");
            this.name = withRequiredArg("player", "Player name (see /islandadmin mutes) or UUID", ArgTypes.STRING);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            unmute(ctx, ctx.get(name).trim());
        }
    }

    /** Shared by /islandadmin unmute and /mod unmute. */
    static void unmute(CommandContext ctx, String arg) {
        String uuid = ChatFilter.mutedUuidByName(arg);
        if (uuid == null) {
            try {
                uuid = UUID.fromString(arg).toString();
            } catch (IllegalArgumentException ignored) {
                // not a UUID
            }
        }
        if (uuid == null || !ChatFilter.unmute(uuid)) {
            say(ctx, arg + " isn't muted.");
            return;
        }
        say(ctx, arg + " can chat again.");
        PlayerRef online = com.skyislands.IslandService.onlinePlayer(uuid);
        if (online != null) online.sendMessage(com.skyislands.social.Fr.raw(online, "[Sky Islands] You can chat again."));
    }

    static final class Mutes extends CommandBase {
        Mutes() {
            super("mutes", "List muted players");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            mutes(ctx);
        }
    }

    static void mutes(CommandContext ctx) {
        List<String> list = ChatFilter.muteList();
        say(ctx, list.isEmpty() ? "Nobody is muted." + offNote() : "Muted: " + String.join(", ", list) + offNote());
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
            rollback(ctx, ctx.get(name).trim(), ctx.get(minutes));
        }
    }

    /** Shared by /islandadmin rollback and /mod rollback. */
    static void rollback(CommandContext ctx, String arg, int min) {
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
            if (to != null) to.sendMessage(com.skyislands.social.Fr.raw(to, "[Sky Islands] " + text));
            else ModIO.LOG.at(java.util.logging.Level.INFO).log("[SkyIslands] " + text);
        });
    }
}
