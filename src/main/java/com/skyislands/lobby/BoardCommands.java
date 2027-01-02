package com.skyislands.lobby;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.moderation.CommandText;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import java.util.List;
import java.util.logging.Level;

/**
 * Admin commands for the batch 12 lobby boards (under /iadmin, so operators only):
 *
 * <pre>
 * /iadmin board list                         boards and where they stand
 * /iadmin board show &lt;board&gt;                 a board's text with line numbers
 * /iadmin board title &lt;board&gt; &lt;text&gt;         change the title
 * /iadmin board set &lt;board&gt; &lt;line&gt; &lt;text&gt;    change one line ("-" makes it an empty gap line)
 * /iadmin board add &lt;board&gt; &lt;text&gt;           add a line at the end
 * /iadmin board insert &lt;board&gt; &lt;line&gt; &lt;text&gt; add a line before line N
 * /iadmin board remove &lt;board&gt; &lt;line&gt;       remove a line
 * /iadmin board reset &lt;board&gt;                back to the default text
 * /iadmin board reload                       re-read lobby-boards.json after editing it by hand
 * /iadmin board spawn &lt;board&gt;                a new copy of that board in front of you, facing you
 * /iadmin board delete &lt;board&gt;               takes down the nearest copy of that board (within 24 blocks)
 * /iadmin board defaults                     takes down the default boards here and puts them up again
 * /iadmin board looks                        the board designs in the boards folder, and what is wrong with one
 * /iadmin board save                         keeps the nearest board, as it stands, as the design for its height
 * /iadmin board restyle                      reads the designs again and builds every board here with them
 * </pre>
 * Boards: welcome, rules, tutorial, commands, top.
 */
public final class BoardCommands {

    private static final double DELETE_RANGE = 24;

    private BoardCommands() {
    }

    /** Adds "board" to /iadmin. Landing lives in hub/SpotsPage: it sets the spot, builds nothing. */
    public static void addToAdmin(@Nonnull AbstractCommandCollection admin) {
        admin.addSubCommand(new Board());
    }

    static void say(CommandContext ctx, String text) {
        ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, LobbyBoards.PREFIX + text));
    }

    static void say(PlayerRef p, String text) {
        p.sendMessage(com.skyislands.social.Fr.raw(p, LobbyBoards.PREFIX + text));
    }

    /** The board name, or null after telling the admin the names. */
    static String board(CommandContext ctx, String typed) {
        String b = LobbyBoards.boardName(typed);
        if (b == null) say(ctx, "Unknown board \"" + typed + "\". Boards: " + String.join(", ", LobbyBoards.names()) + ".");
        return b;
    }

    static int number(String s) {
        try {
            return Integer.parseInt(s.strip());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** "-" or "blank" means an empty gap line. */
    static String lineText(String t) {
        String s = t.strip();
        return s.equals("-") || s.equalsIgnoreCase("blank") ? "" : s;
    }

    static final class Board extends AbstractCommandCollection {
        Board() {
            super("board", "Lobby boards: list, show, title, set, add, insert, remove, reset, reload, spawn, delete, defaults");
            addSubCommand(new ListCmd());
            addSubCommand(new Show());
            addSubCommand(new Title());
            addSubCommand(new SetLine());
            addSubCommand(new Add());
            addSubCommand(new Insert());
            addSubCommand(new Remove());
            addSubCommand(new Reset());
            addSubCommand(new Reload());
            addSubCommand(new Spawn());
            addSubCommand(new Delete());
            addSubCommand(new Defaults());
            addSubCommand(new Looks());
            addSubCommand(new Save());
            addSubCommand(new Restyle());
        }
    }

    static final class ListCmd extends CommandBase {
        ListCmd() {
            super("list", "List the lobby boards and where they stand");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            List<String> lines = LobbyBoards.status();
            for (int i = 0; i < lines.size(); i++) ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, i == 0 ? LobbyBoards.PREFIX + lines.get(i) : lines.get(i)));
        }
    }

    static final class Show extends CommandBase {
        private final RequiredArg<String> name;

        Show() {
            super("show", "Show a board's text with line numbers");
            name = withRequiredArg("board", "welcome, rules, tutorial, commands or top", ArgTypes.STRING);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            String b = board(ctx, ctx.get(name));
            if (b == null) return;
            LobbyBoards.BoardText t = LobbyBoards.text(b);
            if (t == null) return;
            say(ctx, b + " board. Title: " + t.title);
            for (int i = 0; i < t.lines.size(); i++) {
                String l = t.lines.get(i);
                ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, "  " + (i + 1) + ": " + (l.isEmpty() ? "(empty gap line)" : l)));
            }
            if (LobbyBoards.TOP.equals(b)) ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, "  (the top islands list is added by the mod above these lines)"));
            ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, "  Change a line: /iadmin board set " + b + " <line> <text>"));
        }
    }

    static final class Title extends CommandBase {
        private final RequiredArg<String> name;
        private final RequiredArg<String> text;

        Title() {
            super("title", "Change a board's title");
            name = withRequiredArg("board", "welcome, rules, tutorial, commands or top", ArgTypes.STRING);
            text = withRequiredArg("text", "The new title (several words are fine)", ArgTypes.STRING);
            CommandText.allowExtraWords(this);
            com.skyislands.command.MultiWord.addTo(this, "Change a board's title", List.of("board"), "text", 2, 16,
                    (ctx, store, ref, player, world, lead, t) -> title(ctx, lead.get(0), t));
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            title(ctx, ctx.get(name), CommandText.rest(ctx, "title", 1, ctx.get(text)).strip());
        }

        static void title(CommandContext ctx, String typed, String t) {
            String b = board(ctx, typed);
            if (b == null) return;
            LobbyBoards.editText(b, bt -> bt.title = t);
            say(ctx, "The " + b + " board's title is now: " + t);
        }
    }

    static final class SetLine extends CommandBase {
        private final RequiredArg<String> name;
        private final RequiredArg<Integer> line;
        private final RequiredArg<String> text;

        SetLine() {
            super("set", "Change one line of a board (\"-\" for an empty gap line)");
            name = withRequiredArg("board", "welcome, rules, tutorial, commands or top", ArgTypes.STRING);
            line = withRequiredArg("line", "Line number (see /iadmin board show)", ArgTypes.INTEGER);
            text = withRequiredArg("text", "The new text (several words are fine)", ArgTypes.STRING);
            CommandText.allowExtraWords(this);
            com.skyislands.command.MultiWord.addTo(this, "Change one line of a board", List.of("board", "line"), "text", 2, 30,
                    (ctx, store, ref, player, world, lead, t) -> set(ctx, lead.get(0), number(lead.get(1)), lineText(t)));
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            set(ctx, ctx.get(name), ctx.get(line), lineText(CommandText.rest(ctx, "set", 2, ctx.get(text))));
        }

        static void set(CommandContext ctx, String typed, int n, String t) {
            String b = board(ctx, typed);
            if (b == null) return;
            LobbyBoards.BoardText cur = LobbyBoards.text(b);
            if (cur == null || n < 1 || n > cur.lines.size()) {
                say(ctx, "The " + b + " board has lines 1 to " + (cur == null ? 0 : cur.lines.size()) + ". /iadmin board add puts one at the end.");
                return;
            }
            LobbyBoards.editText(b, bt -> {
                if (n <= bt.lines.size()) bt.lines.set(n - 1, t);
            });
            say(ctx, "Line " + n + " of the " + b + " board changed. The board updates within a few seconds.");
        }
    }

    static final class Add extends CommandBase {
        private final RequiredArg<String> name;
        private final RequiredArg<String> text;

        Add() {
            super("add", "Add a line at the end of a board");
            name = withRequiredArg("board", "welcome, rules, tutorial, commands or top", ArgTypes.STRING);
            text = withRequiredArg("text", "The text (several words are fine; \"-\" for an empty gap line)", ArgTypes.STRING);
            CommandText.allowExtraWords(this);
            com.skyislands.command.MultiWord.addTo(this, "Add a line at the end of a board", List.of("board"), "text", 2, 30,
                    (ctx, store, ref, player, world, lead, t) -> add(ctx, lead.get(0), lineText(t)));
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            add(ctx, ctx.get(name), lineText(CommandText.rest(ctx, "add", 1, ctx.get(text))));
        }

        static void add(CommandContext ctx, String typed, String t) {
            String b = board(ctx, typed);
            if (b == null) return;
            LobbyBoards.editText(b, bt -> bt.lines.add(t));
            say(ctx, "Line added to the " + b + " board.");
        }
    }

    static final class Insert extends CommandBase {
        private final RequiredArg<String> name;
        private final RequiredArg<Integer> line;
        private final RequiredArg<String> text;

        Insert() {
            super("insert", "Add a line before line N of a board");
            name = withRequiredArg("board", "welcome, rules, tutorial, commands or top", ArgTypes.STRING);
            line = withRequiredArg("line", "The new line goes before this line number", ArgTypes.INTEGER);
            text = withRequiredArg("text", "The text (several words are fine; \"-\" for an empty gap line)", ArgTypes.STRING);
            CommandText.allowExtraWords(this);
            com.skyislands.command.MultiWord.addTo(this, "Add a line before line N of a board", List.of("board", "line"), "text", 2, 30,
                    (ctx, store, ref, player, world, lead, t) -> insert(ctx, lead.get(0), number(lead.get(1)), lineText(t)));
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            insert(ctx, ctx.get(name), ctx.get(line), lineText(CommandText.rest(ctx, "insert", 2, ctx.get(text))));
        }

        static void insert(CommandContext ctx, String typed, int n, String t) {
            String b = board(ctx, typed);
            if (b == null) return;
            LobbyBoards.editText(b, bt -> bt.lines.add(Math.max(0, Math.min(bt.lines.size(), n - 1)), t));
            say(ctx, "Line added to the " + b + " board.");
        }
    }

    static final class Remove extends CommandBase {
        private final RequiredArg<String> name;
        private final RequiredArg<Integer> line;

        Remove() {
            super("remove", "Remove one line from a board");
            name = withRequiredArg("board", "welcome, rules, tutorial, commands or top", ArgTypes.STRING);
            line = withRequiredArg("line", "Line number (see /iadmin board show)", ArgTypes.INTEGER);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            String b = board(ctx, ctx.get(name));
            if (b == null) return;
            int n = ctx.get(line);
            LobbyBoards.BoardText cur = LobbyBoards.text(b);
            if (cur == null || n < 1 || n > cur.lines.size()) {
                say(ctx, "The " + b + " board has lines 1 to " + (cur == null ? 0 : cur.lines.size()) + ".");
                return;
            }
            LobbyBoards.editText(b, bt -> {
                if (n <= bt.lines.size()) bt.lines.remove(n - 1);
            });
            say(ctx, "Line " + n + " removed from the " + b + " board.");
        }
    }

    static final class Reset extends CommandBase {
        private final RequiredArg<String> name;

        Reset() {
            super("reset", "Put a board's text back to the default");
            name = withRequiredArg("board", "welcome, rules, tutorial, commands or top", ArgTypes.STRING);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            String b = board(ctx, ctx.get(name));
            if (b == null) return;
            LobbyBoards.resetText(b);
            say(ctx, "The " + b + " board's text is back to the default.");
        }
    }

    static final class Reload extends CommandBase {
        Reload() {
            super("reload", "Re-read lobby-boards.json after editing it by hand");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            LobbyBoards.reload();
            say(ctx, "lobby-boards.json reloaded. The boards update within a few seconds.");
        }
    }

    /** Horizontal look direction snapped to N/E/S/W: {dx, dz}. World thread. */
    static int[] lookCardinal(Store<EntityStore> store, Ref<EntityStore> ref) {
        double x = 0, z = -1;
        try {
            HeadRotation hr = store.getComponent(ref, HeadRotation.getComponentType());
            if (hr != null) {
                Vector3d d = hr.getDirection();
                if (d != null && d.x * d.x + d.z * d.z > 1e-4) {
                    x = d.x;
                    z = d.z;
                }
            }
        } catch (RuntimeException | LinkageError ignored) {
            // north
        }
        if (Math.abs(x) > Math.abs(z)) return new int[]{x > 0 ? 1 : -1, 0};
        return new int[]{0, z > 0 ? 1 : -1};
    }

    static final class Spawn extends AbstractPlayerCommand {
        private final RequiredArg<String> name;

        Spawn() {
            super("spawn", "Put up a new copy of a board 4 blocks in front of you, facing you");
            name = withRequiredArg("board", "welcome, rules, tutorial, commands or top", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            String b = board(ctx, ctx.get(name));
            if (b == null) return;
            if (!IslandService.isSkyWorld(world)) {
                say(ctx, "Boards go in the sky world.");
                return;
            }
            world.execute(() -> {
                try {
                    Vector3d pos = player.getTransform().getPosition();
                    int[] d = lookCardinal(store, ref);
                    int x = (int) Math.floor(pos.x) + d[0] * 4, z = (int) Math.floor(pos.z) + d[1] * 4;
                    LobbyBoards.Placed p = LobbyBoards.place(world, b, x, (int) Math.floor(pos.y), z, -d[0], -d[1], false);
                    if (p == null) {
                        say(player, "That spot isn't loaded yet. Try again in a moment.");
                        return;
                    }
                    say(player, "New " + b + " board at " + p.x + ", " + p.y + ", " + p.z + ", facing you. "
                            + "/iadmin board delete " + b + " takes the nearest one down.");
                } catch (RuntimeException e) {
                    LobbyBoards.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] board spawn failed");
                    say(player, "Could not put the board up: " + e.getMessage());
                }
            });
        }
    }

    static final class Delete extends AbstractPlayerCommand {
        private final RequiredArg<String> name;

        Delete() {
            super("delete", "Take down the nearest copy of a board (within 24 blocks); \"any\" for the nearest board of any kind");
            name = withRequiredArg("board", "welcome, rules, tutorial, commands, top or any", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            String typed = ctx.get(name).strip();
            boolean any = typed.equalsIgnoreCase("any") || typed.equalsIgnoreCase("nearest");
            String b = any ? null : board(ctx, typed);
            if (!any && b == null) return;
            world.execute(() -> {
                Vector3d pos = player.getTransform().getPosition();
                LobbyBoards.Placed best = null;
                double bd = DELETE_RANGE;
                for (LobbyBoards.Placed p : LobbyBoards.placedIn(world.getName())) {
                    if (b != null && !p.board.equals(b)) continue;
                    double d = Math.hypot(p.x + 0.5 - pos.x, p.z + 0.5 - pos.z);
                    if (d <= bd) {
                        bd = d;
                        best = p;
                    }
                }
                if (best == null) {
                    say(player, "No " + (b == null ? "" : b + " ") + "board within " + (int) DELETE_RANGE + " blocks of you.");
                    return;
                }
                if (!LobbyBoards.remove(world, best)) {
                    say(player, "That board isn't loaded yet. Try again in a moment.");
                    return;
                }
                say(player, "The " + best.board + " board at " + best.x + ", " + best.y + ", " + best.z + " is gone. "
                        + "/iadmin board spawn " + best.board + " puts a new one up where you look.");
            });
        }
    }

    static final class Defaults extends AbstractPlayerCommand {
        Defaults() {
            super("defaults", "Take down the default lobby boards in this world and put them up again at their default spots");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            world.execute(() -> {
                int down = 0, waiting = 0;
                for (LobbyBoards.Placed p : LobbyBoards.placedIn(world.getName())) {
                    if (!p.auto) continue;
                    if (LobbyBoards.remove(world, p)) down++;
                    else waiting++;
                }
                LobbyBoards.clearAutoPlaced(world.getName());
                say(player, down + " default board(s) taken down" + (waiting > 0 ? " (" + waiting + " not loaded, left as they are)" : "")
                        + ". They go up again at their default spots within a few seconds. Boards you put up with spawn stay.");
            });
            com.skyislands.hub.Spots.warnOldLobby(ctx);
        }
    }

    static final class Looks extends CommandBase {
        Looks() {
            super("looks", "The board designs in the boards folder, and what is wrong with one");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            List<Integer> s = BoardPrefabs.sizes();
            if (s.isEmpty()) say(ctx, "No board designs yet. Every board has the normal look.");
            else for (int n : s) say(ctx, "Board design for " + n + " rows and more.");
            for (String p : BoardPrefabs.problems()) say(ctx, "Left out: " + p);
        }
    }

    static final class Save extends AbstractPlayerCommand {
        Save() {
            super("save", "Keep the nearest board, as it stands now, as the design for its height");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            world.execute(() -> {
                Vector3d pos = player.getTransform().getPosition();
                LobbyBoards.Placed best = null;
                double bd = DELETE_RANGE;
                for (LobbyBoards.Placed p : LobbyBoards.placedIn(world.getName())) {
                    double d = Math.hypot(p.x + 0.5 - pos.x, p.z + 0.5 - pos.z);
                    if (d <= bd) {
                        bd = d;
                        best = p;
                    }
                }
                if (best == null) {
                    say(player, "No board within " + (int) DELETE_RANGE + " blocks of you.");
                    return;
                }
                String problem = LobbyBoards.saveDesign(world, best);
                say(player, problem != null ? problem : "Kept as the design for " + best.height + " rows. /iadmin board restyle gives it to the other boards.");
            });
        }
    }

    static final class Restyle extends AbstractPlayerCommand {
        Restyle() {
            super("restyle", "Read the board designs again and build every board here with them");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            world.execute(() -> {
                LobbyBoards.readDesigns();
                int[] n = LobbyBoards.restyle(world);
                say(player, n[0] + " board(s) built again.");
                if (n[1] > 0) say(player, n[1] + " board(s) aren't loaded. Go near them and do it again.");
            });
        }
    }
}
