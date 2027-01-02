package com.skyislands.moderation;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;

import javax.annotation.Nonnull;
import java.util.List;
import java.util.Locale;

/**
 * /report &lt;player&gt; &lt;reason&gt;  - any player
 * /reports [page]                        - staff: open reports
 * /reports view|close|tp &lt;id&gt;        - staff
 * /reports close &lt;id&gt; &lt;note&gt;   - staff
 *
 * <p>Staff = permission skyislands.moderator, skyislands.admin, or op. /reports is open to everyone at
 * the command level (so moderators who aren't ops can use it) and checks staff itself; others get the
 * same answer as for an unknown command.
 */
public final class ReportCommands {

    private static final int PAGE = 8;

    private ReportCommands() {
    }

    private static void say(CommandContext ctx, String text) {
        ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, ModIO.PREFIX + text));
    }

    // ------------------------------------------------------------------ /report

    public static final class Report extends AbstractPlayerCommand {
        private final RequiredArg<String> player;
        private final RequiredArg<String> reason;

        public Report() {
            super("report", "Report a player to the staff: /report <player> <reason>");
            setPermissionGroup(GameMode.Adventure);
            this.player = withRequiredArg("player", "Who you are reporting", ArgTypes.STRING);
            this.reason = withRequiredArg("reason", "What happened (5-200 characters)", ArgTypes.STRING);
            CommandText.allowExtraWords(this);
            // batch 13: "/report Bob broke my house" (each word counts as an argument on this server)
            com.skyislands.command.MultiWord.addTo(this, "Report a player: /report <player> <what happened>",
                    java.util.List.of("player"), "reason", 2, 30,
                    (ctx, store, ref, sender, world, lead, text) -> say(ctx, Reports.submit(sender, lead.get(0), text)));
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef sender, @Nonnull World world) {
            String why = CommandText.rest(ctx, "report", 1, ctx.get(reason));
            say(ctx, Reports.submit(sender, ctx.get(player), why));
        }
    }

    /** Pull #38: /bug opens the page, /bug and some words send them. */
    public static final class Bug extends AbstractPlayerCommand {
        public Bug() {
            super("bug", "Report a bug: /bug <what happened>");
            addAliases("bogue");   // its French name before Pull #46
            setPermissionGroup(GameMode.Adventure);
            com.skyislands.command.MultiWord.addTo(this, "Report a bug: /bug <what happened>", "reason", 40,
                    (ctx, store, ref, sender, world, text) -> say(ctx, Reports.submitBug(sender, text, "", "")));
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef sender, @Nonnull World world) {
            ReportPage.openBug(sender, ref, store);
        }
    }

    // ------------------------------------------------------------------ /reports

    static boolean denied(CommandContext ctx, PlayerRef p) {
        if (Reports.isStaff(p)) return false;
        say(ctx, "You don't have permission to use this command.");
        return true;
    }

    static void list(CommandContext ctx, int page) {
        List<Reports.Report> open = Reports.open();
        if (open.isEmpty()) {
            say(ctx, "No open reports.");
            return;
        }
        int pages = (open.size() + PAGE - 1) / PAGE;
        page = Math.clamp(page, 1, pages);
        say(ctx, open.size() + " open report(s), page " + page + "/" + pages + ":");
        for (int i = (page - 1) * PAGE; i < Math.min(open.size(), page * PAGE); i++) {
            Reports.Report r = open.get(i);
            String reason = r.reason().length() > 50 ? r.reason().substring(0, 47) + "..." : r.reason();
            say(ctx, "#" + r.id() + "  " + r.reported() + " (by " + r.reporter() + ", " + ModIO.ago(r.time()) + "): " + reason);
        }
        say(ctx, "/reports view <id>, /reports tp <id>, /reports close <id> [note]"
                + (pages > 1 ? ", /reports list <page>" : ""));
    }

    static void view(CommandContext ctx, int id) {
        Reports.Report r = Reports.find(id);
        if (r == null) {
            say(ctx, "No report #" + id + ".");
            return;
        }
        say(ctx, "Report #" + r.id() + (r.open() ? " (open)" : " (closed by " + r.closedBy() + ")"));
        say(ctx, "  Reported: " + r.reported() + "   Reporter: " + r.reporter());
        say(ctx, "  Reason: " + r.reason());
        if (!r.expected().isEmpty()) say(ctx, "  Expected: " + r.expected());
        if (!r.again().isEmpty()) say(ctx, "  Again: " + r.again());
        say(ctx, "  Where: " + (r.world().isEmpty() ? "?" : r.world()) + " " + r.x() + " " + r.y() + " " + r.z());
        say(ctx, "  When: " + Reports.when(r.time()));
        if (!r.testId().isEmpty()) say(ctx, "  In /testlist, group Bug Report: " + r.testId());
        if (!r.open() && !r.note().isEmpty()) say(ctx, "  Note: " + r.note());
    }

    static void tp(CommandContext ctx, PlayerRef staff, int id) {
        Reports.Report r = Reports.find(id);
        if (r == null) {
            say(ctx, "No report #" + id + ".");
            return;
        }
        World target = null;
        for (World w : Universe.get().getWorlds().values()) {
            if (w.getName().equals(r.world())) {
                target = w;
                break;
            }
        }
        if (target == null) {
            say(ctx, "The world of report #" + id + " (" + r.world() + ") isn't loaded.");
            return;
        }
        IslandService.teleport(staff, target, new Transform(r.x() + 0.5, r.y() + 0.1, r.z() + 0.5));
        say(ctx, "Taking you to report #" + id + ".");
    }

    static void close(CommandContext ctx, PlayerRef staff, int id, String note) {
        if (Reports.close(id, staff.getUsername(), note)) {
            say(ctx, "Report #" + id + " closed.");
            Reports.tellStaff(staff.getUsername() + " closed report #" + id + (note.isBlank() ? "." : ": " + note));
        } else {
            say(ctx, Reports.find(id) == null ? "No report #" + id + "." : "Report #" + id + " is already closed.");
        }
    }

    static void action(CommandContext ctx, PlayerRef staff, String action, String idText, String note) {
        int id;
        try {
            id = Integer.parseInt(idText.trim().replace("#", ""));
        } catch (NumberFormatException e) {
            say(ctx, "Use a report number, like /reports view 3.");
            return;
        }
        switch (com.skyislands.command.FrenchCommands.word(action).trim().toLowerCase(Locale.ROOT)) {
            case "list", "page" -> list(ctx, id);
            case "view", "show", "info" -> view(ctx, id);
            case "tp", "goto", "go" -> tp(ctx, staff, id);
            case "close", "done", "resolve" -> close(ctx, staff, id, note);
            default -> say(ctx, "Use /reports view|tp|close <id>.");
        }
    }

    /** /reports */
    public static final class ReportsCmd extends AbstractPlayerCommand {
        public ReportsCmd() {
            super("reports", "Staff: list and handle player reports");
            setPermissionGroup(GameMode.Adventure);
            addUsageVariant(new ReportsAction());
            com.skyislands.command.MultiWord.addTo(this, "Staff: close a report with a note", java.util.List.of("action", "id"), "note", 1, 20,
                    (ctx, store, ref, player, world, lead, text) -> {
                        if (!denied(ctx, player)) action(ctx, player, lead.get(0), lead.get(1), text);
                    });
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            if (denied(ctx, player)) return;
            list(ctx, 1);
        }
    }

    /** /reports view|tp|close|list <id> */
    static final class ReportsAction extends AbstractPlayerCommand {
        private final RequiredArg<String> action;
        private final RequiredArg<String> id;

        ReportsAction() {
            super("Staff: view, tp to or close a report");
            setPermissionGroup(GameMode.Adventure);
            this.action = withRequiredArg("action", "view, tp, close or list", ArgTypes.STRING);
            this.id = withRequiredArg("id", "Report number (or page for list)", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            if (denied(ctx, player)) return;
            action(ctx, player, ctx.get(action), ctx.get(id), "");
        }
    }
}
