package com.skyislands.command;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;

/**
 * Batch 13 (item 26): free text with spaces, like "/i name First Island Test". This server version counts
 * words as arguments and has no "rest of the line" argument, and optional arguments need --name=. So a
 * command gets one usage variant per word count (1 to max), each with that many plain words, joined back
 * into one text.
 */
public final class MultiWord extends AbstractPlayerCommand {

    /** What to do with the joined text. */
    public interface Handler {
        void run(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world, String text);
    }

    /** Same, with the leading words (a player name, a board name, a line number...) given separately. */
    public interface LeadHandler {
        void run(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world,
                 List<String> lead, String text);
    }

    private final List<RequiredArg<String>> leads = new ArrayList<>();
    private final List<RequiredArg<String>> words = new ArrayList<>();
    private final Handler handler;
    private final LeadHandler leadHandler;

    private MultiWord(String description, int count, String label, Handler handler) {
        this(description, List.of(), count, label, handler, null);
    }

    private MultiWord(String description, List<String> leadLabels, int count, String label, Handler handler,
                      LeadHandler leadHandler) {
        super(description);
        setPermissionGroup(GameMode.Adventure);
        this.handler = handler;
        this.leadHandler = leadHandler;
        for (String l : leadLabels) leads.add(withRequiredArg(l, l, ArgTypes.STRING));
        for (int i = 1; i <= count; i++) {
            words.add(withRequiredArg(count == 1 ? label : label + i, count == 1 ? "The text" : "Word " + i, ArgTypes.STRING));
        }
    }

    @Override
    protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                           @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
        StringBuilder sb = new StringBuilder();
        for (RequiredArg<String> a : words) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(ctx.get(a).replace("\"", ""));
        }
        if (leadHandler != null) {
            List<String> lead = new ArrayList<>();
            for (RequiredArg<String> a : leads) lead.add(ctx.get(a).replace("\"", "").strip());
            leadHandler.run(ctx, store, ref, player, world, lead, sb.toString().strip());
        } else {
            handler.run(ctx, store, ref, player, world, sb.toString().strip());
        }
    }

    /** A typed number, or 0 when it isn't one (no island, stall or page has number 0). */
    public static int number(@Nonnull String text) {
        String s = text.strip();
        return s.matches("#?[0-9]{1,6}") ? Integer.parseInt(s.replace("#", "")) : 0;
    }

    /** Adds usage variants with the leading words and then from..max words of text. */
    public static void addTo(@Nonnull AbstractCommand cmd, @Nonnull String description, @Nonnull List<String> leadLabels,
                             @Nonnull String label, int from, int max, @Nonnull LeadHandler handler) {
        for (int n = from; n <= max; n++) cmd.addUsageVariant(new MultiWord(description, leadLabels, n, label, null, handler));
    }

    /** Adds usage variants for 1..max words to cmd. */
    public static void addTo(@Nonnull AbstractCommand cmd, @Nonnull String description, @Nonnull String label,
                             int max, @Nonnull Handler handler) {
        for (int n = 1; n <= max; n++) cmd.addUsageVariant(new MultiWord(description, n, label, handler));
    }
}
