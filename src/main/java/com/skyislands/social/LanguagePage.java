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

    private LanguagePage(IslandService service, PlayerRef player, boolean thenWelcome) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.service = service;
        this.player = player;
        this.thenWelcome = thenWelcome;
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
        try {
            Ref<EntityStore> ref = player.getReference();
            if (ref == null || !ref.isValid()) return;
            Store<EntityStore> store = ref.getStore();
            Player p = store.getComponent(ref, Player.getComponentType());
            if (p == null) return;
            p.getPageManager().openCustomPage(ref, store, new LanguagePage(service, player, thenWelcome));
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
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String pick = Lang.FR.equals(data.lang) ? Lang.FR : Lang.EN;
        Lang.set(player, pick);
        Lang.say(player, "lang.set");
        if (thenWelcome) {
            // the Welcome page replaces this one
            com.skyislands.arrival.WelcomePage.open(service, player);
        } else {
            close();
        }
    }
}
