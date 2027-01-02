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

    /**
     * Pull #34: a page with places inside it (the gears of the menu, tabs, page 2 of a list). Back goes through those too: a page
     * calls {@link #stepped} after it changed its place, and draws an older one when {@link #goTo} asks for it. Never an action.
     */
    public interface Steps {
        /** Where the page is now. */
        @Nonnull
        String step();

        /** World thread: be there again and draw it, with an update of the open page. */
        void goTo(@Nonnull String step, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store);
    }

    /** The places inside each page that Back still has to go through, the newest first. */
    private static final java.util.Map<CustomUIPage, java.util.ArrayDeque<String>> INSIDE = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    /** Pages that Back left for the island menu: the menu that opens over them starts without steps. */
    private static final java.util.Set<CustomUIPage> LEFT = java.util.Collections.synchronizedSet(java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>()));

    /** World thread: this page went from the place {@code before} to the one it is on now. */
    public static <P extends CustomUIPage & Steps> void stepped(@Nonnull P page, @Nonnull String before) {
        if (!before.equals(page.step())) INSIDE.computeIfAbsent(page, p -> new java.util.ArrayDeque<>()).push(before);
    }

    /** The place Back goes to inside this page, taken off the list; null when there is none left. */
    @Nullable
    static String stepBack(@Nonnull CustomUIPage page) {
        java.util.ArrayDeque<String> d = INSIDE.get(page);
        while (page instanceof Steps s && d != null && !d.isEmpty()) {
            String to = d.pop();
            if (!to.equals(s.step())) return to;
        }
        return null;
    }

    /** True when Back has somewhere to go: a place inside this page, or a page before it. */
    public static boolean canGoBack(@Nonnull CustomUIPage page) {
        java.util.ArrayDeque<String> d = INSIDE.get(page);
        return hasPageBefore(page) || page instanceof Steps s && d != null && d.stream().anyMatch(x -> !x.equals(s.step()));
    }

    /** Which page each open page came from: Back opens that one again, just as it was. No entry: Back goes to the island menu. */
    private static final java.util.Map<CustomUIPage, CustomUIPage> FROM = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    
    /** World thread: every page of ours is opened here, over the one that's open now. */
    public static void show(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull CustomUIPage page) {
        Player p = store.getComponent(ref, Player.getComponentType());
        if (p == null) return;
        cameFrom(page, p.getPageManager().getCustomPage());
        PlayerRef who = store.getComponent(ref, PlayerRef.getComponentType());
        if (who != null) com.skyislands.progress.Founders.acted(who.getUuid());   // draft 18: a menu is something they did
        p.getPageManager().openCustomPage(ref, store, page);
    }
    
    /** World thread: opens {@code page}, and its Back leads to {@code before}, which was never on the screen (Pull #52). */
    public static void showOver(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull CustomUIPage page, @Nonnull CustomUIPage before) {
        Player p = store.getComponent(ref, Player.getComponentType());
        if (p == null) return;
        FROM.put(page, before);
        p.getPageManager().openCustomPage(ref, store, page);
    }

    static void cameFrom(@Nonnull CustomUIPage page, @Nullable CustomUIPage old) {
        if (old == null || old == page || FROM.containsKey(page) || old instanceof com.skyislands.arrival.RideSkipPage || com.skyislands.film.Films.isFilm(old)) return;
        if (LEFT.remove(old)) return;
        // Pull #34: every step counts (Sam). Only the very same place drawn again, after one of its keys, isn't a new one.
        if (samePlace(old, page)) follow(page, old);
        else FROM.put(page, old);
    }

    /** {@code page} takes the place of {@code old}, with everything Back would have gone through from there. */
    private static void follow(CustomUIPage page, CustomUIPage old) {
        CustomUIPage before = FROM.get(old);
        if (before != null) FROM.put(page, before);
        java.util.ArrayDeque<String> inside = INSIDE.get(old);
        if (inside != null) INSIDE.put(page, new java.util.ArrayDeque<>(inside));
    }

    /**
     * World thread: a page with a Back of its own makes the page before it anew (the island creator, from its map). That one takes the
     * place of the old one, or Back would go round between the two forever.
     */
    public static void showBefore(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull CustomUIPage page) {
        Player p = store.getComponent(ref, Player.getComponentType());
        if (p == null) return;
        takePlace(page, p.getPageManager().getCustomPage());
        p.getPageManager().openCustomPage(ref, store, page);
    }

    static void takePlace(@Nonnull CustomUIPage page, @Nullable CustomUIPage now) {
        CustomUIPage old = now == null ? null : FROM.get(now);
        if (old == null) return;
        if (old.getClass() == page.getClass()) follow(page, old);
        else FROM.put(page, old);
    }
    
    private static boolean samePlace(CustomUIPage a, CustomUIPage b) {
        return a.getClass() == b.getClass() && (!(a instanceof SheetPage x) || x.sameList((SheetPage) b))
                && (!(a instanceof Steps x) || x.step().equals(((Steps) b).step()));
    }
    
    /** True when Back on this page leads to a page of that kind, so no second button for it is needed. */
    public static boolean backLeadsTo(@Nonnull CustomUIPage page, @Nonnull Class<? extends CustomUIPage> kind) {
        return kind.isInstance(FROM.get(page));
    }
    
    static boolean hasPageBefore(@Nonnull CustomUIPage page) {
        return FROM.get(page) != null;
    }

    /** The keys every page has: {@code #Back} and {@code #Menu} at the bottom (Pull #35) and {@code #X} in the corner. {@link #nav} answers them. */
    public static void keys(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull PlayerRef player) {
        cmd.set("#Back.Text", com.skyislands.social.Fr.text(player, "Back"));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Back", new EventData().append("Action", "back"), false);
        closeKey(events);
    }
    
    /** The X and Menu, for a page with a Back of its own. Its {@code #Menu} says Menu in both languages, so it's written in the .ui file. */
    public static void closeKey(@Nonnull UIEventBuilder events) {
        events.addEventBinding(CustomUIEventBindingType.Activating, "#X", new EventData().append("Action", "close"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Menu", new EventData().append("Action", "menu"), false);
    }
    
    /** World thread: true when the click was Back, Menu or X, and is done. Neither ever confirms or saves anything. */
    public static boolean nav(@Nonnull PlayerRef player, @Nonnull CustomUIPage page, @Nullable String action) {
        if ("close".equals(action)) close(player, page);
        else if ("back".equals(action)) back(player, page);
        else if ("menu".equals(action)) menu(player, page);
        else return false;
        return true;
    }
    
    /** World thread: the place before in this page, else the page this one came from, or the island menu. */
    public static void back(@Nonnull PlayerRef player, @Nonnull CustomUIPage page) {
        if (!isOpen(player, page)) return;
        Ref<EntityStore> ref = player.getReference();
        Store<EntityStore> store = ref.getStore();
        String step = stepBack(page);
        if (step != null) {
            ((Steps) page).goTo(step, ref, store);
            return;
        }
        CustomUIPage before = FROM.get(page);
        if (before == null) {
            if (LEFT.add(page)) run(player, player, page, "island");   // a double click asks once
            return;
        }
        Player p = store.getComponent(ref, Player.getComponentType());
        if (p != null) p.getPageManager().openCustomPage(ref, store, before);   // it keeps its own way back
    }
    
    /** World thread: Pull #35: straight to the island menu, from any page. A fresh start: Back has nothing to go through from there. */
    public static void menu(@Nonnull PlayerRef player, @Nonnull CustomUIPage page) {
        if (isOpen(player, page) && LEFT.add(page)) run(player, player, page, "island");   // a double click asks once
    }

    /** World thread: closes this page, but only while it's the one on the screen. */
    public static void close(@Nonnull PlayerRef player, @Nonnull CustomUIPage page) {
        if (!isOpen(player, page)) return;
        Ref<EntityStore> ref = player.getReference();
        Player p = ref.getStore().getComponent(ref, Player.getComponentType());
        p.getPageManager().setPage(ref, ref.getStore(), Page.None);
    }

    /** World thread: true while the player looks at a page (the small Skip key of the boat ride doesn't count). */
    public static boolean anyOpen(@Nonnull PlayerRef player) {
        try {
            Ref<EntityStore> ref = player.getReference();
            if (!player.isValid() || ref == null || !ref.isValid()) return true;   // on their way: ask again later
            Player p = ref.getStore().getComponent(ref, Player.getComponentType());
            CustomUIPage page = p == null ? null : p.getPageManager().getCustomPage();
            return p == null || page != null && !(page instanceof com.skyislands.arrival.RideSkipPage);
        } catch (RuntimeException e) {
            return true;
        }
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
