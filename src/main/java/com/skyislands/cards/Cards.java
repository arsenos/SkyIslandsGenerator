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
 * <p>{@link CardScreen} draws the Island Card top left and {@link CharacterCard} the Character Card top right. Setting
 * {@link #screen} to null switches it all off: no commands, no buttons, no files.
 *
 * <p>Pictures on the cards (avatars, views of the island, the owner's own) are on since Pull #27, unless {@code cardPictures} is
 * false in social.json. Off means: nothing is fetched, drawn or sent, and the menu has no picture buttons.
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
    private static volatile AvatarPictures avatars;
    /** An avatar that couldn't be fetched is tried once more after this long. */
    private static final long AVATAR_RETRY_MS = 10 * 60_000L;

    private Cards() {
    }

    /** True once cards can be shown; before that nothing of them is visible anywhere. */
    public static boolean ready() {
        return screen != null;
    }

    /** The one setting for every picture on the cards. */
    public static boolean pictures() {
        return com.skyislands.social.SocialConfig.get().cardPictures;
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
        CardPictures.install(dir.resolve("card-pictures"), service);
        PictureSender.install();
        java.util.Set<java.util.UUID> unknown = java.util.concurrent.ConcurrentHashMap.newKeySet();
        avatars = new AvatarPictures(dir.resolve("card-pictures").resolve("avatars"), id -> {
            // Pull #31: drawn here from the game's own files; the public service, which knows few players, is only the backup
            java.awt.image.BufferedImage own = AvatarLook.paint(id, AvatarSource.SIZE);
            if (own != null) {
                unknown.remove(id);
                return own;
            }
            AvatarSource.Answer got = AvatarSource.ask(AvatarSource.address(AvatarSource.SERVICE, id));
            if (got.unknown()) unknown.add(id);
            else unknown.remove(id);
            if (got.picture() == null) LOG.at(Level.INFO).log("[SkyIslands] No player picture from crafthead.net: " + got.why() + ".");
            return got.picture();
        }, AVATAR_RETRY_MS);
        avatars.unknown = unknown::contains;
        avatars.fresh = id -> AvatarLook.paint(id, AvatarSource.SIZE);
        CharacterCard.install();
        protection = new IslandProtection(service.registry());
        store = s;
        CardWatch watch = new CardWatch(plot -> s.active(true, plot),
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
        // once Hytale has loaded its files: draws a made-up player, so the log says whether it works on this server
        worker.schedule(() -> LOG.at(Level.INFO).log("[SkyIslands] Player pictures are drawn " + (AvatarLook.works() ? "here, from the game's own files."
                : "by crafthead.net: the game's files weren't found.")), 60, TimeUnit.SECONDS);
        worker.scheduleWithFixedDelay(() -> {
            try {
                Map<String, String> where = where();
                AvatarPictures a = avatars;
                if (a != null && pictures()) a.online(where.keySet().stream().map(java.util.UUID::fromString).collect(java.util.stream.Collectors.toSet()));
                ahead(where);   // first, so the picture of a card that opens now goes along
                watch.tick(System.currentTimeMillis(), where);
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
        CharacterCard.stop();
        PictureSender.stop();
        AvatarPictures a = avatars;
        avatars = null;
        if (a != null) a.stop();
        CardPictures.stop();
        if (dirty) write();
    }

    /** Every online player's uuid with the island they're on; null in the open sky, the lobby and other worlds. */
    private static Map<String, String> where() {
        Map<String, String> out = new HashMap<>();
        for (PlayerRef p : Universe.get().getPlayers()) {
            IslandPlot plot = com.skyislands.social.Chat.islandUnder(p);
            // Pull #39: nobody is anywhere during a film; the Island Card shows when it is over
            out.put(p.getUuid().toString(), plot == null || plot.isStarter() || com.skyislands.film.Films.busy(p.getUuid()) ? null : plot.id());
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

    /** The saved picture of a player's avatar, or null when there is none or pictures are off. */
    @Nullable
    static Path avatar(@Nonnull java.util.UUID player) {
        AvatarPictures a = avatars;
        return a == null || !pictures() ? null : a.file(player);
    }

    /** Pull #31: a player's picture for any page. {@code ready} gets its name from a background thread once this viewer's game has it.
     *  One that isn't there yet goes when no page is open (Pull #35), so the page shows it the next time. */
    public static void showFace(@Nonnull com.hypixel.hytale.server.core.universe.PlayerRef viewer, @Nonnull String who, @Nonnull java.util.function.Consumer<String> ready) {
        try {
            Path f = avatar(java.util.UUID.fromString(who));
            if (f != null) PictureSender.show(viewer, f, AvatarSource.SIZE, ready);
        } catch (IllegalArgumentException e) {
            // no such player: the plain figure stays
        }
    }

    /**
     * Pull #35: all sides of an island at once, so turning it needs nothing more: 0 from the top, 1 to 4 from the north, east, south
     * and west, 5 the owner's own picture. {@code ready} gets each one's name from a background thread. Drawn first when not there yet.
     */
    public static void showSides(@Nonnull com.hypixel.hytale.server.core.universe.PlayerRef viewer, @Nonnull String plotId,
                                 @Nullable com.hypixel.hytale.server.core.universe.world.World world,
                                 @Nonnull java.util.function.BiConsumer<Integer, String> ready) {
        if (!pictures()) return;
        Runnable all = () -> {
            for (int i = 0; i < SIDES; i++) {
                int side = i;
                PictureSender.show(viewer, CardPictures.view(plotId, CardStore.Picture.values()[i]), CardScreen.PICTURE_WIDTH, true, name -> ready.accept(side, name));
            }
            CardStore.Card card = store == null ? null : store.active(true, plotId);
            if (card != null && card.picture == CardStore.Picture.OWN) {
                PictureSender.show(viewer, CardPictures.fileFor(plotId, card), CardScreen.PICTURE_WIDTH, true, name -> ready.accept(SIDES, name));
            }
        };
        if (CardPictures.view(plotId, CardStore.Picture.SIDE_1) != null) all.run();
        else drawViews(plotId, world, all);
    }

    private static final int SIDES = 5, FACES_AHEAD = 20, OWN_AHEAD = 2, AHEAD_EVERY = 5;
    /** Islands whose views were asked for ahead since the server started, so a failing one isn't drawn again and again. */
    private static final java.util.Set<String> DRAWN_AHEAD = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static Map<String, String> lastWhere = Map.of();
    private static int ticks;

    /**
     * Pull #35: the pictures a player may look at soon go to their game while no page is open: the own face, the own islands, the
     * island they stand on and the faces of who is online. So a page finds them there, and doesn't flash while they arrive.
     */
    private static void ahead(Map<String, String> where) {
        boolean moved = !where.equals(lastWhere);
        lastWhere = where;
        if (!pictures() || !moved && ++ticks % AHEAD_EVERY != 0) return;
        for (PlayerRef p : Universe.get().getPlayers()) {
            Map<Path, Integer> files = new java.util.LinkedHashMap<>();
            face(files, p.getUuid());
            java.util.Set<String> islands = new java.util.LinkedHashSet<>();
            IslandProtection prot = protection;
            if (prot != null) prot.registry().findAllByOwner(p.getUuid().toString()).stream().limit(OWN_AHEAD).forEach(plot -> islands.add(plot.id()));
            String here = where.get(p.getUuid().toString());
            if (here != null) islands.add(here);
            for (String id : islands) {
                if (CardPictures.view(id, CardStore.Picture.SIDE_1) == null) {
                    if (DRAWN_AHEAD.add(id)) drawViews(id, p.getWorldUuid() == null ? null : Universe.get().getWorld(p.getWorldUuid()), () -> { });
                    continue;
                }
                for (int i = 0; i < SIDES; i++) {
                    Path f = CardPictures.view(id, CardStore.Picture.values()[i]);
                    if (f != null) files.put(f, CardScreen.PICTURE_WIDTH);
                }
                CardStore.Card card = store == null ? null : store.active(true, id);
                Path own = card == null ? null : CardPictures.fileFor(id, card);
                if (own != null) files.put(own, CardScreen.PICTURE_WIDTH);
            }
            where.keySet().stream().limit(FACES_AHEAD).forEach(id -> face(files, java.util.UUID.fromString(id)));
            PictureSender.ahead(p, files);
        }
    }

    private static void face(Map<Path, Integer> files, java.util.UUID id) {
        Path f = avatar(id);
        if (f != null) files.put(f, AvatarSource.SIZE);
    }

    /** Pull #34: the side its card shows, as in {@link #showSides}; -1 for a picture of the owner's own. */
    public static int sideOf(@Nonnull String plotId) {
        CardStore.Card card = store == null ? null : store.active(true, plotId);
        if (card == null || card.picture == null) return CardStore.Picture.SIDE_1.ordinal();
        return card.picture == CardStore.Picture.OWN ? -1 : card.picture.ordinal();
    }

    /** Pull #31: the mood of an island's card in use, or NONE. */
    @Nonnull
    public static CardLook.Mood moodOf(@Nonnull String plotId) {
        CardStore.Card card = store == null ? null : store.active(true, plotId);
        return card == null || card.mood == null ? CardLook.Mood.NONE : card.mood;
    }

    /** Pull #39: a picture of this island as a file: the owner's own one on the card in use, else the mod's view from the north; null when there is none yet. */
    @Nullable
    public static Path pictureOf(@Nonnull String plotId) {
        if (!pictures()) return null;
        CardStore.Card card = store == null ? null : store.active(true, plotId);
        Path own = card == null ? null : CardPictures.fileFor(plotId, card);
        return own != null ? own : CardPictures.view(plotId, CardStore.Picture.SIDE_1);
    }

    /** Pull #39: the owner's own motto on the card in use, or null. */
    @Nullable
    public static String mottoOf(@Nonnull String plotId) {
        CardStore.Card card = store == null ? null : store.active(true, plotId);
        String m = card == null ? null : card.motto();
        return m == null || m.isBlank() ? null : m;
    }

    /** Pull #36: the words on the plate of an island's card in use, as this reader sees them, or "". */
    @Nonnull
    public static String plateOf(@Nonnull PlayerRef reader, @Nonnull String plotId) {
        CardStore.Card card = store == null ? null : store.active(true, plotId);
        return card == null ? "" : CardArt.plate(reader, card);
    }

    /** Pull #36: that plate in the color of this look. */
    public static void plateLook(@Nonnull com.hypixel.hytale.server.core.ui.builder.UICommandBuilder cmd, @Nonnull CardLook.Mood look) {
        CardArt.plateLook(cmd, "", look);
    }

    /** Runs this once, from a background thread, when this player's first picture has been saved. */
    static void whenAvatar(@Nonnull java.util.UUID player, @Nonnull Runnable then) {
        AvatarPictures a = avatars;
        if (a != null && pictures()) a.whenSaved(player, then);
    }

    /** "Update my picture": the answer comes in English, from a background thread. */
    static void updateAvatar(@Nonnull java.util.UUID player, @Nonnull java.util.function.Consumer<String> done) {
        AvatarPictures a = avatars;
        if (a == null || !pictures()) done.accept("Pictures are off on this server right now.");
        else a.update(player, System.currentTimeMillis(), done);
    }

    /** Draws the views of an island whose card has none yet. {@code done}: from a background thread, when they're there. */
    static void drawViews(@Nonnull String plotId, @Nullable com.hypixel.hytale.server.core.universe.world.World world, @Nonnull Runnable done) {
        IslandProtection p = protection;
        if (p == null || !IslandService.isSkyWorld(world)) return;
        p.registry().findById(plotId).ifPresent(plot -> CardPictures.drawViews(world, plot, done));
    }

    /**
     * Staff take the owner's own pictures off every card of an island (the cards show the island from above again).
     * Answers how many there were.
     */
    public static int removeOwnPictures(@Nonnull String plotId, @Nonnull String by) {
        CardStore s = store;
        if (s == null) return 0;
        java.util.List<CardStore.Card> gone = s.removeOwnPictures(plotId);
        for (CardStore.Card c : gone) {
            CardPictures.forgetOwn(plotId, c.id);
            LOG.at(Level.INFO).log("[SkyIslands] " + by + " removed a Discord picture from a card of " + plotId + ": " + c.pictureFrom + " (put there by " + c.pictureBy + ")");
        }
        if (!gone.isEmpty()) changed();
        return gone.size();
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

    /** Pull #60: a block changed on this island: its pictures are made again by themselves, once a day at most. */
    public static void blockChanged(@Nonnull String plotId) {
        if (store != null) CardPictures.changed(plotId);
    }

    /** False once an island is gone. */
    static boolean exists(@Nonnull String plotId) {
        IslandProtection p = protection;
        return p != null && p.registry().findById(plotId).isPresent();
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
