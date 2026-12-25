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
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pull #22: what a Moderator may do besides /reports: mute, unmute, see the mutes, and undo a griefer's edits.
 *
 * /mod mute &lt;player&gt; [minutes] | unmute &lt;player&gt; | mutes | rollback &lt;player&gt; &lt;minutes&gt;
 * /mod cardpicture (takes the owner's own pictures off the Island Cards of the island you stand on)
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
        addSubCommand(new CardPicture());
    }

    /** /mod cardpicture: the island you stand on. */
    static final class CardPicture extends CommandBase {
        CardPicture() {
            super("cardpicture", "Remove the owner's own pictures from the Island Cards of the island you stand on");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            PlayerRef caller = staff(ctx);
            if (caller == null) return;
            var plot = com.skyislands.social.Chat.islandUnder(caller);
            if (plot == null) {
                say(ctx, "Stand on the island whose card picture you want to remove.");
                return;
            }
            int n = com.skyislands.cards.Cards.removeOwnPictures(plot.id(), caller.getUsername());
            say(ctx, n == 0 ? "The cards of this island have no picture of their own." : "Removed. The cards of this island show the island again.");
        }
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

    /** Runs EssentialsPlus's own command as the console, so its permission checks don't stop it. Finishes when it's done. */
    private static CompletableFuture<Void> asConsole(String command) {
        try {
            return CommandManager.get().handleCommand(ConsoleSender.INSTANCE, command);
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    /**
     * Pull #22, item 10: the reason as the player may read it. No quotes, backslashes, &lt; &gt;, control characters or
     * line breaks; 120 characters at most. The moderator's name is never added here (it goes to the server log).
     */
    static String cleanReason(@Nullable String reason) {
        if (reason == null) return "";
        String s = reason.replaceAll("[\\p{Cc}\\p{Cf}]", " ").replaceAll("[\\\\\"<>]", "").replaceAll("\\s+", " ").strip();
        return s.length() > 120 ? s.substring(0, 120).strip() : s;
    }

    /** The reason as EssentialsPlus's commands read it: as plain words behind the name it is thrown away. */
    static String reasonArgument(@Nonnull String why) {
        return why.isEmpty() ? "" : " --reason=\"" + why + "\"";
    }

    /** Runs this after about a second: a player who is kicked needs a moment to be gone. */
    private static void aMomentLater(Runnable check) {
        CompletableFuture.delayedExecutor(1, java.util.concurrent.TimeUnit.SECONDS).execute(check);
    }

    /** True when this player isn't on the server any more. */
    private static boolean gone(PlayerRef target) {
        try {
            return !target.isValid() || Universe.get().getPlayer(target.getUuid()) == null;
        } catch (RuntimeException e) {
            return !target.isValid();
        }
    }

    /**
     * Whether the player is banned, from EssentialsPlus's list ({@code listed}, null = it can't be read), or without a
     * list only when the command worked and the player is really gone.
     */
    static boolean banWorked(@Nullable Boolean listed, boolean commandWorked, boolean gone) {
        return listed != null ? listed : commandWorked && gone;
    }

    /** Pull #22, item 6: one plain name (letters, digits, _, . and - inside, no dash at the start, no spaces or quotes). */
    private static final Pattern PLAIN_NAME = Pattern.compile("[\\p{L}\\p{N}_][\\p{L}\\p{N}_.\\-]{0,31}");
    private static final String NAME_HELP = "Type one player name, with no spaces, quotes or dashes at the start.";

    static boolean plainName(@Nullable String text) {
        return text != null && PLAIN_NAME.matcher(text.strip()).matches();
    }

    /** The answer to the moderator who asked, sent when the command has finished. */
    private static void reply(@Nonnull PlayerRef who, @Nonnull String text) {
        try {
            who.sendMessage(com.skyislands.social.Fr.raw(who, ModIO.PREFIX + text));
        } catch (RuntimeException ignored) {
            // the moderator has left
        }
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

    /** The online target of a moderator's command, after the same checks as /mod mute; null when it's been answered. */
    @Nullable
    private static PlayerRef checkedTarget(CommandContext ctx, PlayerRef caller, String name) {
        PlayerRef target = online(name.strip());
        if (target == null) {
            say(ctx, "No online player called " + name.strip() + ".");
            return null;
        }
        return protectedStaff(ctx, caller, target) ? null : target;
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
        PlayerRef caller = staff(ctx);
        if (caller == null) return;
        if (!plainName(name)) {
            say(ctx, NAME_HELP);
            return;
        }
        if (name.strip().equalsIgnoreCase("all")) {
            say(ctx, "Name not allowed.");
            return;
        }
        PlayerRef target = checkedTarget(ctx, caller, name);
        if (target == null) return;
        String exact = target.getUsername();
        String why = cleanReason(reason);
        String cmd = "kick " + exact + reasonArgument(why);
        ModIO.LOG.at(java.util.logging.Level.INFO).log("[SkyIslands] " + caller.getUsername() + " kicks " + exact
                + (why.isEmpty() ? "" : ": " + why));
        asConsole(cmd).whenComplete((v, err) -> {
            if (err == null && gone(target)) reply(caller, "Kicked " + exact + ".");
            else aMomentLater(() -> reply(caller, err == null && gone(target) ? "Kicked " + exact + "." : "Couldn't kick " + exact + "."));
        });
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
        PlayerRef caller = staff(ctx);
        if (caller == null) return;
        if (!plainName(name)) {
            say(ctx, NAME_HELP);
            return;
        }
        if (name.strip().equalsIgnoreCase("all")) {
            say(ctx, "Name not allowed.");
            return;
        }
        PlayerRef target = checkedTarget(ctx, caller, name);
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
        String exact = target.getUsername();
        String time = timeText.strip().toLowerCase(Locale.ROOT);
        String why = cleanReason(reason);
        String cmd = "tempban " + exact + " " + time + reasonArgument(why);
        long until = System.currentTimeMillis() + ms;
        ModIO.LOG.at(java.util.logging.Level.INFO).log("[SkyIslands] " + caller.getUsername() + " temp-bans " + exact
                + " for " + time + (why.isEmpty() ? "" : ": " + why));
        asConsole(cmd).whenComplete((v, err) -> {
            if (Boolean.TRUE.equals(ModBans.tempBanned(exact))) banned(caller, target, exact, time, until);
            else aMomentLater(() -> {
                if (banWorked(ModBans.tempBanned(exact), err == null, gone(target))) banned(caller, target, exact, time, until);
                else reply(caller, "Couldn't ban " + exact + ".");
            });
        });
    }

    /** The ban is real. Its end is kept as EssentialsPlus has it, so a ban an operator gives later can be told apart. */
    private static void banned(PlayerRef caller, PlayerRef target, String exact, String time, long until) {
        String uuid = target.getUuid().toString();
        Long end = ModBans.banEnd(exact, uuid);
        // another end: someone else banned the player first and EssentialsPlus refused ours, so it isn't this Moderator's ban
        if (end != null && end != ModBans.NOT_BANNED && Math.abs(end - until) > 60_000L) {
            reply(caller, "Couldn't ban " + exact + ".");
            return;
        }
        ModBans.put(new ModBans.Ban(exact, end == null || end <= 0 ? until : end, caller.getUsername(), uuid));
        reply(caller, "Banned " + exact + " for " + time + ".");
    }

    /**
     * /mod untempban &lt;player&gt;: ends a temporary ban that a Moderator gave (ModBans). A permanent ban or an
     * operator's ban is refused here: only operators end those.
     */
    static final class UnTempBan extends CommandBase {
        private final RequiredArg<String> player;

        UnTempBan() {
            super("untempban", "End a temporary ban a Moderator gave: /mod untempban <player>");
            setPermissionGroup(GameMode.Adventure);
            this.player = withRequiredArg("player", "The player's name", ArgTypes.STRING);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            unTempBan(ctx, ctx.get(player));
        }
    }

    private static void unTempBan(CommandContext ctx, String raw) {
        PlayerRef caller = staff(ctx);
        if (caller == null) return;
        if (!plainName(raw)) {
            say(ctx, NAME_HELP);
            return;
        }
        String name = raw.strip();
        if (name.equalsIgnoreCase("all")) {
            say(ctx, "Name not allowed.");
            return;
        }
        ModBans.Ban ban = ModBans.get(name);
        if (ban == null) {
            say(ctx, name + " wasn't banned by a Moderator, so only an operator can end that ban.");
            return;
        }
        // the exact name from the saved ban, so EssentialsPlus can't match a longer name by its start
        String exact = ban.name();
        Long end = ModBans.banEnd(exact, ban.uuid());
        String no = ModBans.refusal(ban, end);
        if (no != null) {
            if (end != null && end == ModBans.NOT_BANNED) ModBans.remove(exact);
            say(ctx, no);
            return;
        }
        asConsole("untempban " + exact).whenComplete((v, err) -> {
            Boolean still = ModBans.tempBanned(exact);
            boolean ended = still == null ? err == null : !still;
            if (ended) {
                ModBans.remove(exact);
                ModIO.LOG.at(java.util.logging.Level.INFO).log("[SkyIslands] " + caller.getUsername() + " ended the temporary ban of " + exact);
                reply(caller, "Unbanned " + exact + ".");
            } else {
                reply(caller, "Couldn't end the ban on " + exact + ".");
            }
        });
    }
}
