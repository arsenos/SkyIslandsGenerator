package com.skyislands.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.social.Fr;
import com.skyislands.social.Tone;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/**
 * Pull #25: a list for a player to read. A command fills it once; {@link #open} shows it as a page ({@link SheetPage}) to a
 * player, and writes it as text for the console (and for a player whose page can't open). Texts are in English, or already
 * in the reader's language; both go through {@link Fr}.
 */
public final class Sheet {

    /** The kind of page a sheet opens as, for {@link OpenPages#backLeadsTo}. */
    public static final Class<? extends com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage> PAGE = SheetPage.class;

    private static final HytaleLogger LOG = HytaleLogger.getLogger();

    /** The crystal in front of a line: teal = normal or done, gold = the one that counts, off = not yet. */
    public enum Gem {TEAL, GOLD, OFF}

    /** One Sky Bounty: bring {@code need} of {@code item}; {@code have} is -1 when the bag can't be read. {@code command} hands in this one. {@code coins}: "50 coins", or "". */
    public record Goal(String item, String itemName, int have, int need, boolean done, int points,
                       @Nullable String reward, @Nonnull String rewardName, int rewardAmount, @Nullable String command, @Nonnull String coins) {
        /** True when there is enough to hand it in. */
        boolean ready() {
            return !done && command != null && have >= need;
        }
    }

    /** A line, a heading ({@code head}) or a bounty ({@code goal}). */
    record Row(boolean head, Gem gem, String text, String right, @Nullable Goal goal, @Nullable Extra extra) {
        Row(boolean head, Gem gem, String text, String right, @Nullable Goal goal) {
            this(head, gem, text, right, goal, null);
        }
    }

    /** Pull #31: what makes a line more than text: a player ({@code person}), a picture ({@code sign}) and a key that runs a command. */
    record Extra(boolean person, @Nullable String uuid, String small, @Nullable Sign sign, boolean empty,
                 @Nullable String key, @Nullable Color color, @Nullable String command) {
    }

    /** The color of a key says what it does: purple takes you somewhere, teal opens a page, copper happens right away. */
    public enum Color {PURPLE, TEAL, COPPER}

    final String title;
    final List<Row> rows = new ArrayList<>();
    String hint = "";
    int done, all;
    String goLabel, goCommand;
    boolean goActs;
    int page = 1, pages = 1;
    String pageCommand;
    String pickAll, picked, pickCommand;
    List<String> picks = List.of();

    public Sheet(@Nonnull String title) {
        this.title = title;
    }

    /** The picture in the middle of the page's top gear; the names are in SheetPage.ui. */
    public enum Sign {HELP, STAR, STATS, BOUNTY, TROPHY, MAP, MARKET, LOG, VISITOR, RULES, CHECK, HOME}

    Sign sign;

    @Nonnull
    public Sheet sign(@Nonnull Sign s) {
        sign = s;
        return this;
    }

    /** The small text under the title. */
    @Nonnull
    public Sheet hint(@Nonnull String text) {
        hint = text;
        return this;
    }

    @Nonnull
    public Sheet head(@Nonnull String text) {
        rows.add(new Row(true, Gem.TEAL, text, "", null));
        return this;
    }

    @Nonnull
    public Sheet line(@Nonnull String text) {
        return line(Gem.TEAL, text, "");
    }

    @Nonnull
    public Sheet line(@Nonnull Gem gem, @Nonnull String text, @Nonnull String right) {
        rows.add(new Row(false, gem, text, right, null));
        return this;
    }

    /** Pull #31: a player with their picture, a small line under the name and a value on the right. */
    @Nonnull
    public Sheet person(@Nullable String uuid, @Nonnull String name, @Nonnull String small, @Nonnull String right) {
        rows.add(new Row(false, Gem.TEAL, name, right, null, new Extra(true, uuid, small, null, false, null, null, null)));
        return this;
    }

    /** Pull #31: a fact with a small picture in front of it. */
    @Nonnull
    public Sheet fact(@Nonnull Sign sign, @Nonnull String text, @Nonnull String right) {
        rows.add(new Row(false, Gem.TEAL, text, right, null, new Extra(false, null, "", sign, false, null, null, null)));
        return this;
    }

    /** Pull #31: instead of an empty list: a big picture and a friendly line. */
    @Nonnull
    public Sheet empty(@Nonnull Sign sign, @Nonnull String text) {
        rows.add(new Row(false, Gem.OFF, text, "", null, new Extra(false, null, "", sign, true, null, null, null)));
        return this;
    }

    /** Pull #31: a key on the player that was added last; it runs this command as the reader. */
    @Nonnull
    public Sheet key(@Nonnull String label, @Nonnull Color color, @Nonnull String command) {
        Row r = rows.removeLast();
        Extra x = r.extra();
        rows.add(new Row(r.head(), r.gem(), r.text(), r.right(), r.goal(), new Extra(true, x.uuid(), x.small(), null, false, label, color, command)));
        return this;
    }

    /** A line like "Owner: Sam": a short value goes to the right, a long one stays in the text. */
    @Nonnull
    public Sheet pair(@Nonnull String line) {
        int at = line.lastIndexOf(": ");
        String value = at < 0 ? "" : line.substring(at + 2).strip();
        if (at <= 0 || value.isEmpty() || value.length() > 28) return line(line.strip());
        return line(Gem.TEAL, line.substring(0, at).strip(), value);
    }

    @Nonnull
    public Sheet goal(@Nonnull Goal goal) {
        rows.add(new Row(false, goal.done() ? Gem.TEAL : Gem.OFF, "", "", goal));
        return this;
    }

    /** The teal bar at the top: {@code done} of {@code all}. */
    @Nonnull
    public Sheet progress(int done, int all) {
        this.done = done;
        this.all = all;
        return this;
    }

    /** The teal key: opens another page, with this command as the player. */
    @Nonnull
    public Sheet go(@Nonnull String label, @Nonnull String command) {
        goLabel = label;
        goCommand = command;
        goActs = false;
        return this;
    }

    /** Pull #35: the gold key: does something right away, with this command as the player. */
    @Nonnull
    public Sheet act(@Nonnull String label, @Nonnull String command) {
        go(label, command);
        goActs = true;
        return this;
    }

    /** Previous and Next run {@code command} with the page number behind it. */
    @Nonnull
    public Sheet pages(int page, int pages, @Nonnull String command) {
        this.page = page;
        this.pages = pages;
        this.pageCommand = command;
        return this;
    }

    /** Pull #29: the choices above the list; picking one runs {@code command} with it behind. The first one ("") is everything. */
    @Nonnull
    public Sheet pick(@Nonnull String all, @Nonnull List<String> names, @Nonnull String picked, @Nonnull String command) {
        pickAll = all;
        picks = List.copyOf(names);
        this.picked = picked;
        pickCommand = command;
        return this;
    }

    /** Any thread. The page for a player, the text for the console. */
    public void open(@Nonnull CommandContext ctx) {
        PlayerRef player = null;
        try {
            if (ctx.isPlayer()) player = Universe.get().getPlayer(ctx.sender().getUuid());
        } catch (RuntimeException e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] List: no player behind this command");
        }
        if (player != null) {
            open(player);
            return;
        }
        for (String line : text(null)) ctx.sendMessage(Tone.HELP.raw(null, line));
    }

    /** Any thread. */
    public void open(@Nonnull PlayerRef player) {
        World world = player.getWorldUuid() == null ? null : Universe.get().getWorld(player.getWorldUuid());
        if (world == null) {
            say(player);
            return;
        }
        Runnable open = () -> {
            try {
                Ref<EntityStore> ref = player.getReference();
                if (!player.isValid() || ref == null || !ref.isValid()) return;
                Store<EntityStore> store = ref.getStore();
                IslandMapPage.show(store, ref, new SheetPage(player, this));
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The list \"" + title + "\" couldn't open; it goes in the chat");
                say(player);
            }
        };
        // Pull #31: at once when we are already on the world's thread, so the page never comes a step late
        if (world.isInThread()) open.run();
        else world.execute(open);
    }

    private void say(PlayerRef player) {
        for (String line : text(player)) player.sendMessage(Tone.HELP.raw(null, line));
    }

    /** The list as plain lines, in the reader's language. */
    @Nonnull
    List<String> text(@Nullable PlayerRef reader) {
        List<String> out = new ArrayList<>();
        out.add("=== " + Fr.text(reader, title) + (all > 0 ? " (" + done + "/" + all + ")" : "") + " ===");
        if (!hint.isEmpty()) out.add(Fr.text(reader, hint));
        for (Row r : rows) {
            Goal g = r.goal();
            if (g != null) {
                out.add("  " + (g.done() ? "[x] " : "[ ] ") + g.need() + " " + g.itemName() + "  ->  "
                        + (g.reward() == null ? "" : g.rewardAmount() + " " + g.rewardName() + " + ") + (g.coins().isEmpty() ? "" : Fr.text(reader, g.coins()) + " + ") + g.points() + " " + Fr.text(reader, "Sky Renown"));
            } else if (r.head()) {
                out.add("-- " + Fr.text(reader, r.text()));
            } else {
                String small = r.extra() == null || r.extra().small().isEmpty() ? "" : ": " + Fr.text(reader, r.extra().small());
                out.add("  " + Fr.text(reader, r.text()) + small + (r.right().isEmpty() ? "" : "  -  " + Fr.text(reader, r.right())));
            }
        }
        if (pages > 1) out.add(Fr.text(reader, "Page " + page + " / " + pages) + (page < pages ? "  (/" + pageCommand + (page + 1) + ")" : ""));
        return out;
    }
}
