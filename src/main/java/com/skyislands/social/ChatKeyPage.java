package com.skyislands.social;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.ui.OpenPages;

import javax.annotation.Nonnull;

/**
 * Pull #52 (Sam): how to open our chat with Enter. Enter is the game's own key for Hytale's chat and a server can't change a player's keys, so this page shows the
 * steps. It opens every time somebody writes in Hytale's box ({@link ChatWindow#wrongBox}), with the chat and their words behind it, and from Chat settings.
 */
public final class ChatKeyPage extends InteractiveCustomUIPage<ChatKeyPage.Data> {

    /** What the client sends back. */
    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        String action;
    }

    private final PlayerRef player;

    ChatKeyPage(@Nonnull PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        cmd.append("Pages/SkyIslands/ChatKeyPage.ui");
        Fr.ui(cmd, player, "#PageTitle.Text", "Open the chat with Enter", "#Hint.Text", "Enter opens Hytale's old chat. T opens ours. Want Enter for ours? Take it off the old chat, once.",
                "#DoOpen.Text", "Press Esc, then Settings, then Controls", "#MoreOpen.Text", "Close this page first: T brings the chat back, its gear brings this page back",
                "#DoOld.Text", "Find Toggle Chat and unbind its key", "#MoreOld.Text", "Or give it another key you never use",
                "#DoOurs.Text", "Back in the game, press Enter", "#MoreOurs.Text", "That's all: Enter opens our chat from now on, and T still does", "#Keep.Text", "I'll keep T");
        OpenPages.keys(cmd, events, player);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Keep", new EventData().append(Data.KEY_ACTION, "keep"), false);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        if (OpenPages.nav(player, this, data.action)) return;
        if ("keep".equals(data.action)) OpenPages.back(player, this);   // the chat again, with their words
    }
}
