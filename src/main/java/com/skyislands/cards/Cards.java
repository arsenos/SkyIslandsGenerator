package com.skyislands.cards;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.protect.IslandProtection;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Pull #22: Character Cards and Island Cards on the server: loads and saves them, looks who is on which island and hands
 * it to {@link CardWatch}, and gives the character's name to island chat.
 *
 * <p><b>Everything is off until {@link #screen} is set.</b> How a card is drawn over the game (and how a click on a player
 * arrives) has to be looked up in Hytale's files first. Until then the commands aren't registered, the island menu has no
 * card buttons, nothing is loaded and nothing is written, so players never meet half a feature. What's left to do:
 * <ol>
 *   <li>a {@link CardWatch.Screen} that draws the Island Card (big and small) top left, with {@link CardPictures#fileFor};</li>
 *   <li>set {@link #screen} to it below;</li>
 *   <li>the Character Card top right when a player is clicked ({@link #character}), and the avatar picture.</li>
 * </ol>
 */
public final class Cards {

    static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final long TICK_MS = 1_000L;

    /** Draws the Island Cards on players' screens (Pull #22, item 1). Null would switch the cards off. */
    @Nullable
    private static final CardWatch.Screen screen = new CardScreen();

    private static volatile CardStore store;
    private static volatile IslandProtection protection;
    private static ScheduledExecutorService worker;
    private static volatile boolean dirty;

    private Cards() {
    }

    /** True once cards can be shown; before that nothing of them is visible anywhere. */
    public static boolean ready() {
        return screen != null;
    }

    /** From the plugin's setup(), after the chat filter. Never throws. */
    public static synchronized void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService service) {
        if (!ready()) return;
        stop();
        Path dir = plugin.getDataDirectory();
        CardStore s = new CardStore(dir.resolve("cards.json"), com.skyislands.moderation.ChatFilter::filter);
        try {
            s.load();
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read cards.json; the cards start empty (the old file is kept as cards.json.broken).");
        }
        CardPictures.install(dir.resolve("card-pictures"));
        CharacterCard.install(plugin);
        protection = new IslandProtection(service.registry());
        store = s;
        CardWatch watch = new CardWatch(plot -> s.active(true, plot),
                (player, plot) -> service.registry().findById(plot).map(p -> IslandProtection.isMember(p, player)).orElse(false),
                (player, plot) -> {
                    boolean first = s.firstVisit(player, plot);
                    if (first) dirty = true;
                    return first;
                }, screen);
        worker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Cards");
            t.setDaemon(true);
            return t;
        });
        worker.scheduleWithFixedDelay(() -> {
            try {
                watch.tick(System.currentTimeMillis(), where());
                if (dirty) write();
            } catch (Throwable t) {
                LOG.at(Level.FINE).withCause(t).log("[SkyIslands] Card tick failed");
            }
        }, 5_000L, TICK_MS, TimeUnit.MILLISECONDS);
    }

    public static synchronized void stop() {
        ScheduledExecutorService w = worker;
        worker = null;
        if (w == null) return;
        w.shutdownNow();
        CardPictures.stop();
        if (dirty) write();
    }

    /** Every online player's uuid with the island they're on; null in the open sky, the lobby and other worlds. */
    private static Map<String, String> where() {
        Map<String, String> out = new HashMap<>();
        for (PlayerRef p : Universe.get().getPlayers()) {
            IslandPlot plot = com.skyislands.social.Chat.islandUnder(p);
            out.put(p.getUuid().toString(), plot == null || plot.isStarter() ? null : plot.id());
        }
        return out;
    }

    /** Saved within a second, on the cards' own thread. */
    static void changed() {
        dirty = true;
    }

    private static void write() {
        dirty = false;
        CardStore s = store;
        if (s == null) return;
        try {
            s.save();
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save cards.json");
        }
    }

    /** Only when {@link #ready()}. */
    @Nonnull
    static CardStore store() {
        return store;
    }

    /** The character this player has picked, or null. For the Character Card and island chat. */
    @Nullable
    public static CardStore.Card character(@Nonnull PlayerRef player) {
        CardStore s = store;
        return s == null ? null : s.active(false, player.getUuid().toString());
    }

    /**
     * How this player is called in island chat: "Mira Windborne (Sam)" with a character, else just their name. The
     * player's own name stays, so nobody can pass for someone else.
     */
    @Nonnull
    public static String chatName(@Nonnull PlayerRef player) {
        CardStore.Card c = character(player);
        return c == null ? player.getUsername() : c.title() + " (" + player.getUsername() + ")";
    }

    /** The island was deleted. */
    public static void forgetIsland(@Nonnull String plotId) {
        CardStore s = store;
        if (s == null) return;
        s.forgetIsland(plotId);
        CardPictures.forget(plotId);
        changed();
    }
}
