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
            super("mute", "Mute a player in chat: <player> [minutes] (no minutes = until unmuted)");
            this.player = withRequiredArg("player", "An online player", ArgTypes.PLAYER_REF);
            this.minutes = withOptionalArg("minutes", "How long, in minutes", ArgTypes.INTEGER);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            PlayerRef target = ctx.get(player);
            if (IslandProtection.isAdmin(target)) {
                say(ctx, target.getUsername() + " is an admin and can't be muted.");
                return;
            }
            int min = ctx.provided(minutes) ? ctx.get(minutes) : 0;
            ChatFilter.mute(target.getUuid().toString(), target.getUsername(), min);
            String how = min > 0 ? " for " + min + " minute(s)" : " until unmuted";
            say(ctx, target.getUsername() + " is muted" + how + "." + offNote());
            target.sendMessage(Message.raw("[Sky Islands] You have been muted" + how + ". See /rules.").color("#ff9c9c"));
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
            if (uuid == null || !ChatFilter.unmute(uuid)) {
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
}
