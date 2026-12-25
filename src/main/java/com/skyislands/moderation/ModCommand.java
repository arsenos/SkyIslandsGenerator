package com.skyislands.moderation;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.skyislands.protect.IslandProtection;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Pull #22: what a Moderator may do besides /reports: mute, unmute, see the mutes, and undo a griefer's edits.
 *
 * /mod mute &lt;player&gt; [minutes] | unmute &lt;player&gt; | mutes | rollback &lt;player&gt; &lt;minutes&gt;
 *
 * <p>/islandadmin stays for operators only. Like /reports, this command is open at the command level and checks the rank
 * itself; anyone else gets the usual "no permission" answer. Moderators can't use it on other staff.
 */
public final class ModCommand extends AbstractCommandCollection {

    public ModCommand() {
        super("mod", "Moderators: mute, unmute, mutes, rollback");
        setPermissionGroup(GameMode.Adventure);
        addSubCommand(new Mute());
        addSubCommand(new Unmute());
        addSubCommand(new Mutes());
        addSubCommand(new Rollback());
    }

    private static void say(CommandContext ctx, String text) {
        ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, ModIO.PREFIX + text));
    }

    /** The staff member who typed it, or null (the refusal has been sent). */
    @Nullable
    private static PlayerRef staff(CommandContext ctx) {
        PlayerRef p = null;
        try {
            if (ctx.isPlayer()) p = Universe.get().getPlayer(ctx.sender().getUuid());
        } catch (RuntimeException ignored) {
            // not a player
        }
        if (p == null) {
            say(ctx, "This command is for players. From the console, use /islandadmin.");
            return null;
        }
        return ReportCommands.denied(ctx, p) ? null : p;
    }

    @Nullable
    private static PlayerRef online(String name) {
        try {
            return Universe.get().getPlayerByUsername(name, com.hypixel.hytale.server.core.NameMatching.EXACT_IGNORE_CASE);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** True (and answered) when the target is staff and the caller isn't an admin. */
    private static boolean protectedStaff(CommandContext ctx, PlayerRef caller, @Nullable PlayerRef target) {
        if (target == null || !Reports.isStaff(target) || IslandProtection.isAdmin(caller)) return false;
        say(ctx, target.getUsername() + " is staff. Ask an admin.");
        return true;
    }

    private static void mute(CommandContext ctx, String name, int minutes) {
        PlayerRef caller = staff(ctx);
        if (caller == null) return;
        PlayerRef target = online(name.strip());
        if (target == null) {
            say(ctx, "No online player called " + name.strip() + ".");
            return;
        }
        if (protectedStaff(ctx, caller, target)) return;
        if (IslandProtection.isAdmin(target)) {
            say(ctx, target.getUsername() + " is an admin and can't be muted.");
            return;
        }
        if (minutes < 0) {
            say(ctx, "Minutes must be 1 or more.");
            return;
        }
        ModerationCommands.mute(ctx, target, minutes);
        ModIO.LOG.at(java.util.logging.Level.INFO).log("[SkyIslands] " + caller.getUsername() + " muted " + target.getUsername()
                + (minutes > 0 ? " for " + minutes + " min" : ""));
    }

    /** /mod mute &lt;player&gt; */
    static final class Mute extends CommandBase {
        private final RequiredArg<String> player;

        Mute() {
            super("mute", "Mute a player in chat until you unmute them: /mod mute <player> [minutes]");
            setPermissionGroup(GameMode.Adventure);
            this.player = withRequiredArg("player", "An online player", ArgTypes.STRING);
            addUsageVariant(new MuteFor());
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            mute(ctx, ctx.get(player), 0);
        }
    }

    /** /mod mute &lt;player&gt; &lt;minutes&gt; */
    static final class MuteFor extends CommandBase {
        private final RequiredArg<String> player;
        private final RequiredArg<Integer> minutes;

        MuteFor() {
            super("Mute a player in chat for some minutes");
            setPermissionGroup(GameMode.Adventure);
            this.player = withRequiredArg("player", "An online player", ArgTypes.STRING);
            this.minutes = withRequiredArg("minutes", "How long, in minutes", ArgTypes.INTEGER);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            int min = ctx.get(minutes);
            mute(ctx, ctx.get(player), min == 0 ? -1 : min);   // 0 would mean "until unmuted"
        }
    }

    static final class Unmute extends CommandBase {
        private final RequiredArg<String> player;

        Unmute() {
            super("unmute", "Let a muted player chat again");
            setPermissionGroup(GameMode.Adventure);
            this.player = withRequiredArg("player", "Player name (see /mod mutes)", ArgTypes.STRING);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            if (staff(ctx) != null) ModerationCommands.unmute(ctx, ctx.get(player).strip());
        }
    }

    static final class Mutes extends CommandBase {
        Mutes() {
            super("mutes", "List the muted players");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            if (staff(ctx) != null) ModerationCommands.mutes(ctx);
        }
    }

    static final class Rollback extends CommandBase {
        private final RequiredArg<String> player;
        private final RequiredArg<Integer> minutes;

        Rollback() {
            super("rollback", "Undo a player's block edits from the last minutes, on every island, their own too");
            setPermissionGroup(GameMode.Adventure);
            this.player = withRequiredArg("player", "Player name (online, or seen in the last 7 days)", ArgTypes.STRING);
            this.minutes = withRequiredArg("minutes", "How far back, in minutes", ArgTypes.INTEGER);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            PlayerRef caller = staff(ctx);
            if (caller == null) return;
            String name = ctx.get(player).strip();
            String uuid = ModIO.uuidOrNull(name);
            if (protectedStaff(ctx, caller, uuid == null ? online(name) : com.skyislands.IslandService.onlinePlayer(uuid))) return;
            ModerationCommands.rollback(ctx, name, ctx.get(minutes));
        }
    }
}
