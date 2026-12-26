package com.skyislands.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.protocol.packets.interface_.Page;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.command.system.CommandSender;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/** Which menu is on the player's screen, and going from one menu to the next. */
public final class OpenPages {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();

    /** How long a command gets to put its own menu up before the old one is closed. A few world steps, too short to notice. */
    private static final long CLOSE_AFTER_MS = 350;

    private OpenPages() {
    }

    /**
     * World thread: a button that stands for a command. Runs it in the player's name and closes the menu afterwards, unless
     * the command put another menu in its place (that one replaces this one by itself).
     *
     * <p>Never close a menu and open the next one in the same moment: the game answers the closing with "dismissed", the
     * server applies that answer to whatever menu is open by then, and the new menu stays on the screen with dead buttons.
     */
    public static void run(@Nonnull PlayerRef player, @Nonnull CommandSender sender, @Nonnull CustomUIPage page, @Nonnull String command) {
        try {
            CommandManager.get().handleCommand(sender, command).whenComplete((v, err) -> {
                try {
                    World w = player.getWorldUuid() == null ? null : Universe.get().getWorld(player.getWorldUuid());
                    if (w == null) return;
                    // Pull #31: not on the next step. A command may need several steps to open its page (Sky Bounties needed two),
                    // and closing in between left that page with dead buttons.
                    CompletableFuture.delayedExecutor(CLOSE_AFTER_MS, TimeUnit.MILLISECONDS).execute(() -> {
                        try {
                            w.execute(() -> close(player, page));
                        } catch (RuntimeException ignored) {
                            // the world is closing
                        }
                    });
                } catch (RuntimeException ignored) {
                    // they left
                }
            });
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The menu couldn't run /" + command + " for " + player.getUsername());
            close(player, page);
        }
    }

    /** Which page each open page came from: Back opens that one again, just as it was. No entry: Back goes to the island menu. */
    private static final java.util.Map<CustomUIPage, CustomUIPage> FROM = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    
    /** World thread: every page of ours is opened here, over the one that's open now. */
    public static void show(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull CustomUIPage page) {
        Player p = store.getComponent(ref, Player.getComponentType());
        if (p == null) return;
        cameFrom(page, p.getPageManager().getCustomPage());
        p.getPageManager().openCustomPage(ref, store, page);
    }
    
    static void cameFrom(@Nonnull CustomUIPage page, @Nullable CustomUIPage old) {
        if (old == null || old == page || FROM.containsKey(page) || old instanceof com.skyislands.arrival.RideSkipPage) return;
        // the same place again (page 2 of a list, or round in a circle): Back leaves it instead of walking through every step
        for (CustomUIPage p = old; p != null; p = FROM.get(p)) {
            if (!samePlace(p, page)) continue;
            CustomUIPage before = FROM.get(p);
            if (before != null) FROM.put(page, before);
            return;
        }
        FROM.put(page, old);
    }
    
    private static boolean samePlace(CustomUIPage a, CustomUIPage b) {
        return a.getClass() == b.getClass() && (!(a instanceof SheetPage x) || x.sameList((SheetPage) b));
    }
    
    /** True when Back on this page leads to a page of that kind, so no second button for it is needed. */
    public static boolean backLeadsTo(@Nonnull CustomUIPage page, @Nonnull Class<? extends CustomUIPage> kind) {
        return kind.isInstance(FROM.get(page));
    }
    
    static boolean hasPageBefore(@Nonnull CustomUIPage page) {
        return FROM.get(page) != null;
    }

    /** The two keys every page has: {@code #Back} at the bottom and {@code #X} in the corner. {@link #nav} answers them. */
    public static void keys(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull PlayerRef player) {
        cmd.set("#Back.Text", com.skyislands.social.Fr.text(player, "Back"));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Back", new EventData().append("Action", "back"), false);
        closeKey(events);
    }
    
    /** Only the X, for a page with a Back of its own. */
    public static void closeKey(@Nonnull UIEventBuilder events) {
        events.addEventBinding(CustomUIEventBindingType.Activating, "#X", new EventData().append("Action", "close"), false);
    }
    
    /** World thread: true when the click was Back or X, and is done. Neither ever confirms or saves anything. */
    public static boolean nav(@Nonnull PlayerRef player, @Nonnull CustomUIPage page, @Nullable String action) {
        if ("close".equals(action)) close(player, page);
        else if ("back".equals(action)) back(player, page);
        else return false;
        return true;
    }
    
    /** World thread: the page this one came from, or the island menu. */
    public static void back(@Nonnull PlayerRef player, @Nonnull CustomUIPage page) {
        if (!isOpen(player, page)) return;
        CustomUIPage before = FROM.get(page);
        if (before == null) {
            run(player, player, page, "island");
            return;
        }
        Ref<EntityStore> ref = player.getReference();
        show(ref.getStore(), ref, before);
    }
    
    /** World thread: closes this page, but only while it's the one on the screen. */
    public static void close(@Nonnull PlayerRef player, @Nonnull CustomUIPage page) {
        if (!isOpen(player, page)) return;
        Ref<EntityStore> ref = player.getReference();
        Player p = ref.getStore().getComponent(ref, Player.getComponentType());
        p.getPageManager().setPage(ref, ref.getStore(), Page.None);
    }

    /**
     * World thread: true while this very page is open. Ask before an update that comes late (a payment, a picture): the
     * server counts every update of a page and waits for the player's game to confirm it. One sent to a page that is
     * closed is never confirmed, and then the buttons of the next menu don't answer.
     */
    public static boolean isOpen(@Nonnull PlayerRef player, @Nonnull CustomUIPage page) {
        try {
            Ref<EntityStore> ref = player.getReference();
            if (!player.isValid() || ref == null || !ref.isValid()) return false;
            Player p = ref.getStore().getComponent(ref, Player.getComponentType());
            return p != null && p.getPageManager().getCustomPage() == page;
        } catch (RuntimeException e) {
            return false;   // on their way to another world, or gone
        }
    }
}
