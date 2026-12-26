package com.skyislands.social;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.logging.Level;

/**
 * Batch 11, item 7: the first thing a new player sees after landing from the arrival boat: English or
 * Français. Then the Welcome page opens in that language. Closing it without a pick means English.
 */
public final class LanguagePage extends InteractiveCustomUIPage<LanguagePage.Data> {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    static final String PAGE_UI = "Pages/SkyIslands/LanguagePage.ui";

    public static final class Data {
        static final String KEY = "Lang";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY, Codec.STRING), (d, v) -> d.lang = v, d -> d.lang).add()
                .build();
        String lang;

        public Data() {
        }
    }

    private final IslandService service;
    private final PlayerRef player;
    private final boolean thenWelcome;
    /** What comes after the pick (the menu it was opened from), or null. */
    @Nullable
    private final Runnable then;

    /** Pull #39: a new player: this menu is the very first thing they see; what comes next, once, also after Esc. */
    @Nullable
    private Runnable first;

    /** World thread. The very first page of a new player, on a black screen. {@code next} runs on the world thread, whatever they do here. */
    public static void openFirst(@Nullable IslandService service, @Nonnull PlayerRef player, @Nonnull Runnable next) {
        try {
            Ref<EntityStore> ref = player.getReference();
            if (ref == null || !ref.isValid()) return;
            LanguagePage page = new LanguagePage(service, player, true, null);
            page.first = next;
            com.skyislands.ui.OpenPages.show(ref.getStore(), ref, page);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not open the language page for " + player.getUsername());
            next.run();
        }
    }

    private boolean goOn() {
        Runnable next = first;
        first = null;
        if (next == null) return false;
        next.run();
        return true;
    }

    /** Esc: no language picked, so English for now, and they are asked again after landing. */
    @Override
    public void onDismiss(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        if (first != null) store.getExternalData().getWorld().execute(this::goOn);   // not in here: the page is still being put away
    }

    private LanguagePage(IslandService service, PlayerRef player, boolean thenWelcome, @Nullable Runnable then) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.service = service;
        this.player = player;
        this.thenWelcome = thenWelcome;
        this.then = then;
    }

    /**
     * World thread. Shows the picker if the player hasn't chosen yet (thenWelcome: the Welcome page
     * follows); if they have, goes straight to the Welcome page.
     */
    public static void openAfterArrival(@Nullable IslandService service, @Nonnull PlayerRef player) {
        if (Lang.chosen(player)) {
            com.skyislands.arrival.WelcomePage.open(service, player);
            return;
        }
        open(service, player, true);
    }

    /** World thread. Opens the picker (falls back to a chat line). */
    public static void open(@Nullable IslandService service, @Nonnull PlayerRef player, boolean thenWelcome) {
        open(service, player, thenWelcome, null);
    }

    /** World thread. Opened from a menu: {@code then} opens that menu again after the pick, in the new language. */
    public static void openThen(@Nullable IslandService service, @Nonnull PlayerRef player, @Nonnull Runnable then) {
        open(service, player, false, then);
    }

    private static void open(@Nullable IslandService service, PlayerRef player, boolean thenWelcome, @Nullable Runnable then) {
        try {
            Ref<EntityStore> ref = player.getReference();
            if (ref == null || !ref.isValid()) return;
            Store<EntityStore> store = ref.getStore();
            Player p = store.getComponent(ref, Player.getComponentType());
            if (p == null) return;
            com.skyislands.ui.OpenPages.show(store, ref, new LanguagePage(service, player, thenWelcome, then));
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not open the language page for " + player.getUsername());
            player.sendMessage(com.skyislands.social.Fr.raw(player, SocialStore.PREFIX + "Type /lang en for English, or /lang fr pour le français."));
            if (thenWelcome) com.skyislands.arrival.WelcomePage.open(service, player);
        }
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        cmd.append(PAGE_UI);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#English",
                new EventData().append(Data.KEY, Lang.EN), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#French",
                new EventData().append(Data.KEY, Lang.FR), false);
        // a new player picks first; from the menu they can go back or close without a pick
        cmd.set("#Night.Visible", first != null);
        cmd.set("#Back.Visible", !thenWelcome);
        cmd.set("#Menu.Visible", !thenWelcome);
        cmd.set("#X.Visible", !thenWelcome);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Back", new EventData().append(Data.KEY, "back"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Menu", new EventData().append(Data.KEY, "menu"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#X", new EventData().append(Data.KEY, "close"), false);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        if (!thenWelcome && com.skyislands.ui.OpenPages.nav(player, this, data.lang)) return;
        if (!Lang.FR.equals(data.lang) && !Lang.EN.equals(data.lang)) {   // never save a language nobody picked
            LOG.at(Level.WARNING).log("[SkyIslands] Language page: unreadable pick from " + player.getUsername());
            return;
        }
        String pick = data.lang;
        Lang.set(player, pick);
        LOG.at(Level.INFO).log("[SkyIslands] " + player.getUsername() + " picked the language " + pick);
        Lang.say(player, "lang.set");
        if (goOn()) return;   // the film takes this page's place
        if (thenWelcome) {
            // the Welcome page replaces this one
            com.skyislands.arrival.WelcomePage.open(service, player);
        } else if (then != null) {
            then.run();   // takes this page's place
        } else {
            close();
        }
    }
}
