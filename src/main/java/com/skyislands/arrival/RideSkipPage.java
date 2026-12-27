package com.skyislands.arrival;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.social.Fr;
import com.skyislands.ui.IslandMapPage;

import javax.annotation.Nonnull;

/**
 * Pull #28: a Skip key on the screen during the arrival ride. A layer on the screen (HUD) takes no clicks in Hytale, so this
 * is a small page without the dark background. Esc puts it away and the ride goes on. Off with "skipButton" in arrival.json.
 */
public final class RideSkipPage extends InteractiveCustomUIPage<RideSkipPage.Data> {

    static final String PAGE_UI = "Pages/SkyIslands/RideSkipPage.ui";

    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        String action;

        public Data() {
        }
    }

    private final PlayerRef player;

    /** Pull #49: the bars of the film around it, black until the boat leaves; and whether there is a key at all. */
    private final boolean film, key;
    private boolean dark;

    private RideSkipPage(@Nonnull PlayerRef player, boolean film, boolean key) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
        this.film = film;
        this.key = key;
        this.dark = film;
    }

    /** World thread. The land is there: the black goes. {@code bars}: the film runs, so its bars stay. */
    void light(boolean bars) {
        dark = false;
        if (!com.skyislands.ui.OpenPages.isOpen(player, this)) return;
        UICommandBuilder cmd = new UICommandBuilder();
        cmd.set("#Dark.Visible", false);
        cmd.set("#Bars.Visible", bars);
        sendUpdate(cmd, false);
    }

    /** World thread. The page, so the ride can take it away at its end. */
    @Nonnull
    static RideSkipPage open(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, boolean film, boolean key) {
        RideSkipPage page = new RideSkipPage(player, film, key);
        IslandMapPage.show(store, ref, page);
        return page;
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        cmd.append(PAGE_UI);
        cmd.set("#Dark.Visible", dark);
        cmd.set("#Bars.Visible", film);
        cmd.set("#Skip.Visible", key);
        cmd.set("#Hint.Visible", key);
        if (film) {   // down in the black bar, out of the picture
            com.hypixel.hytale.server.core.ui.Anchor a = new com.hypixel.hytale.server.core.ui.Anchor();
            a.setBottom(com.hypixel.hytale.server.core.ui.Value.of(0));
            a.setWidth(com.hypixel.hytale.server.core.ui.Value.of(460));
            a.setHeight(com.hypixel.hytale.server.core.ui.Value.of(96));
            cmd.setObject("#Frame.Anchor", a);
        }
        Fr.ui(cmd, player, "#Skip.Text", "Skip the ride", "#Hint.Text", "Esc hides this button");
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Skip", new EventData().append(Data.KEY_ACTION, "skip"), false);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        if ("skip".equals(data.action)) ArrivalService.skip(player);   // the end of the ride takes this page away
    }
}
