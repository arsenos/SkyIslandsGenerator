package com.skyislands.moderation;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.console.ConsoleSender;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.skyislands.protect.IslandProtection;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pull #22: what a Moderator may do besides /reports: mute, unmute, see the mutes, and undo a griefer's edits.
 *
 * /mod mute &lt;player&gt; [minutes] | unmute &lt;player&gt; | mutes | rollback &lt;player&gt; &lt;minutes&gt;
 * /mod kick &lt;player&gt; [reason] | tempban &lt;player&gt; &lt;time&gt; [reason] (7 days at most) | untempban &lt;player&gt;
 *
 * <p>Kick and temporary ban run EssentialsPlus's own commands as the console, after our rank and staff checks, so
 * Moderators never get EssentialsPlus's raw permissions (kick all, longer bans). A permanent ban stays with operators.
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
        addSubCommand(new Kick());
        addSubCommand(new TempBan());
        addSubCommand(new UnTempBan());
    }

    /** Longest temporary ban a Moderator can give: 7 days. A permanent ban stays with operators (/ban). */
    static final long MAX_TEMP_BAN_MS = 7L * 24 * 60 * 60 * 1000;
    private static final Pattern BAN_TIME = Pattern.compile("(\\d{1,4})([smhdw])");

    /** Milliseconds for a time like 10m, 2h, 7d or 1w; -1 when it isn't one of those forms. */
    static long banMillis(String text) {
        Matcher m = BAN_TIME.matcher(text.strip().toLowerCase(Locale.ROOT));
        if (!m.matches()) return -1;
        long n = Long.parseLong(m.group(1));
        long unit = switch (m.group(2)) {
            case "s" -> 1_000L;
            case "m" -> 60_000L;
            case "h" -> 3_600_000L;
            case "d" -> 86_400_000L;
            default -> 604_800_000L;
        };
        return n * unit;
    }

    /** Runs EssentialsPlus's own command as the console, so its permission checks don't stop it. */
    private static void asConsole(String command) {
        CommandManager.get().handleCommand(ConsoleSender.INSTANCE, command);
    }

    /** A reason can't break the quoted text EssentialsPlus reads. */
    private static String reasonText(@Nullable String reason) {
        return reason == null ? "" : reason.replace('"', '\'').replace('\n', ' ').strip();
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

    /** The staff caller and the online target, after the same checks as /mod mute; null when it's been answered. */
    @Nullable
    private static PlayerRef checkedTarget(CommandContext ctx, String name) {
        PlayerRef caller = staff(ctx);
        if (caller == null) return null;
        PlayerRef target = online(name.strip());
        if (target == null) {
            say(ctx, "No online player called " + name.strip() + ".");
            return null;
        }
        return protectedStaff(ctx, caller, target) ? null : target;
    }

    private static String byWho(CommandContext ctx) {
        return ctx.sender().getUsername();
    }

    /** /mod kick &lt;player&gt; [reason] (a reason in quotes if it has spaces) */
    static final class Kick extends CommandBase {
        private final RequiredArg<String> player;

        Kick() {
            super("kick", "Kick a player from the server: /mod kick <player> [reason]");
            setPermissionGroup(GameMode.Adventure);
            this.player = withRequiredArg("player", "An online player", ArgTypes.STRING);
            addUsageVariant(new KickWhy());
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            kick(ctx, ctx.get(player), "");
        }
    }

    /** /mod kick &lt;player&gt; &lt;reason&gt; */
    static final class KickWhy extends CommandBase {
        private final RequiredArg<String> player;
        private final RequiredArg<String> reason;

        KickWhy() {
            super("Kick a player and say why");
            setPermissionGroup(GameMode.Adventure);
            this.player = withRequiredArg("player", "An online player", ArgTypes.STRING);
            this.reason = withRequiredArg("reason", "Why, in quotes if it has spaces", ArgTypes.STRING);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            kick(ctx, ctx.get(player), ctx.get(reason));
        }
    }

    private static void kick(CommandContext ctx, String name, String reason) {
        PlayerRef target = checkedTarget(ctx, name);
        if (target == null) return;
        String why = reasonText(reason) + (reason.isBlank() ? "" : " ") + "(by " + byWho(ctx) + ")";
        asConsole("kick " + target.getUsername() + " \"" + why + "\"");
        ModIO.LOG.at(java.util.logging.Level.INFO).log("[SkyIslands] " + byWho(ctx) + " kicked " + target.getUsername());
    }

    /** /mod tempban &lt;player&gt; &lt;time&gt; [reason]: time like 10m, 2h, 7d; 7 days at most. */
    static final class TempBan extends CommandBase {
        private final RequiredArg<String> player;
        private final RequiredArg<String> time;

        TempBan() {
            super("tempban", "Ban a player for a while, 7 days at most: /mod tempban <player> <time> [reason]");
            setPermissionGroup(GameMode.Adventure);
            this.player = withRequiredArg("player", "An online player", ArgTypes.STRING);
            this.time = withRequiredArg("time", "10m, 2h or 7d (7 days at most)", ArgTypes.STRING);
            addUsageVariant(new TempBanWhy());
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            tempBan(ctx, ctx.get(player), ctx.get(time), "");
        }
    }

    /** /mod tempban &lt;player&gt; &lt;time&gt; &lt;reason&gt; */
    static final class TempBanWhy extends CommandBase {
        private final RequiredArg<String> player;
        private final RequiredArg<String> time;
        private final RequiredArg<String> reason;

        TempBanWhy() {
            super("Temporarily ban a player and say why");
            setPermissionGroup(GameMode.Adventure);
            this.player = withRequiredArg("player", "An online player", ArgTypes.STRING);
            this.time = withRequiredArg("time", "10m, 2h or 7d (7 days at most)", ArgTypes.STRING);
            this.reason = withRequiredArg("reason", "Why, in quotes if it has spaces", ArgTypes.STRING);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            tempBan(ctx, ctx.get(player), ctx.get(time), ctx.get(reason));
        }
    }

    private static void tempBan(CommandContext ctx, String name, String timeText, String reason) {
        PlayerRef target = checkedTarget(ctx, name);
        if (target == null) return;
        long ms = banMillis(timeText);
        if (ms <= 0) {
            say(ctx, "Use a time like 10m, 2h or 7d.");
            return;
        }
        if (ms > MAX_TEMP_BAN_MS) {
            say(ctx, "A Moderator can ban for 7 days at most. Longer bans are for an operator.");
            return;
        }
        String why = reasonText(reason) + (reason.isBlank() ? "" : " ") + "(by " + byWho(ctx) + ")";
        asConsole("tempban " + target.getUsername() + " " + timeText.strip().toLowerCase(Locale.ROOT) + " \"" + why + "\"");
        ModIO.LOG.at(java.util.logging.Level.INFO).log("[SkyIslands] " + byWho(ctx) + " temp-banned " + target.getUsername() + " for " + timeText.strip());
    }

    /** /mod untempban &lt;player&gt;: ends a temporary ban (EssentialsPlus's own check decides if it worked). */
    static final class UnTempBan extends CommandBase {
        private final RequiredArg<String> player;

        UnTempBan() {
            super("untempban", "End a temporary ban: /mod untempban <player>");
            setPermissionGroup(GameMode.Adventure);
            this.player = withRequiredArg("player", "The player's name", ArgTypes.STRING);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            if (staff(ctx) == null) return;
            String name = ctx.get(player).strip();
            asConsole("untempban " + name);
            say(ctx, "Unban sent for " + name + ".");
        }
    }
}
