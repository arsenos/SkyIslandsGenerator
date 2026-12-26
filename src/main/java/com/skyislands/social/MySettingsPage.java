package com.skyislands.social;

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
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.ui.Clock;
import com.skyislands.ui.OpenPages;

import javax.annotation.Nonnull;

/** Pull #33: My settings (from My character): the player's language and the two chats. World thread only. */
public final class MySettingsPage extends InteractiveCustomUIPage<MySettingsPage.Data> {
    static final String PAGE_UI = "Pages/SkyIslands/MySettingsPage.ui";

    /** What the client sends back. */
    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        String action;
    }

    private final PlayerRef player;
    private boolean gone;

    private MySettingsPage(PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
    }

    public static void open(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        OpenPages.show(store, ref, new MySettingsPage(player));
    }

    private String t(String english) {
        return Fr.text(player, english);
    }

    private static void bind(UIEventBuilder events, String selector, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector, new EventData().append(Data.KEY_ACTION, action), false);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        gone = false;
        cmd.append(PAGE_UI);
        Fr.ui(cmd, player, "#PageTitle.Text", "My settings", "#LangLabel.Text", "Language", "#ChatEnLabel.Text", "English chat", "#ChatFrLabel.Text", "French chat",
                "#Hint.Text", "Changes count right away.");
        fill(cmd, events);
    }

    private void fill(UICommandBuilder cmd, UIEventBuilder events) {
        OpenPages.keys(cmd, events, player);
        boolean fr = Fr.isFrench(player);
        Clock.tab(cmd, "#LangEn", "English", !fr);
        Clock.tab(cmd, "#LangFr", "Français", fr);
        bind(events, "#LangEn", "lang-" + Lang.EN);
        bind(events, "#LangFr", "lang-" + Lang.FR);
        chat(cmd, events, "#ChatEn", "#ChatEnOff", Lang.EN);
        chat(cmd, events, "#ChatFr", "#ChatFrOff", Lang.FR);
    }

    /** Green when that chat is on, gray when it's off. */
    private void chat(UICommandBuilder cmd, UIEventBuilder events, String id, String off, String lang) {
        boolean chats = ChatChannels.enabled(), on = chats && ChatChannels.hears(player.getUuid(), lang);
        cmd.set(id + ".Visible", on);
        cmd.set(off + ".Visible", chats && !on);
        cmd.set(id + ".Text", t("On"));
        cmd.set(off + ".Text", t("Off"));
        if (!chats) return;
        bind(events, id, "chat-" + lang);
        bind(events, off, "chat-" + lang);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        if (gone || OpenPages.nav(player, this, a)) return;
        String lang = a.endsWith("-" + Lang.FR) ? Lang.FR : a.endsWith("-" + Lang.EN) ? Lang.EN : null;
        if (lang == null) return;
        if (a.startsWith("lang-")) {
            if (lang.equals(Lang.FR) == Fr.isFrench(player) && Lang.chosen(player)) return;
            Lang.set(player, lang);
            gone = true;
            open(player, ref, store);   // the whole page again, in the new language
            return;
        }
        if (!a.startsWith("chat-") || !ChatChannels.enabled()) return;
        boolean back = ChatChannels.set(player.getUuid(), lang, !ChatChannels.hears(player.getUuid(), lang));
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        fill(cmd, events);
        // Pull #30: one of the two always stays on, so say why both changed, or where they talk now
        cmd.set("#StatusText.Text", t(back ? ChatChannels.backOn(lang) : ChatChannels.where(player)));
        sendUpdate(cmd, events, false);
    }
}
