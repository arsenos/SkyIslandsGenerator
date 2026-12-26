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
import com.skyislands.music.IslandMusic;
import com.skyislands.music.Loudness;
import com.skyislands.prompts.ActionPrompts;
import com.skyislands.ui.Clock;
import com.skyislands.ui.OpenPages;

import javax.annotation.Nonnull;

/** Pull #33: My settings (from My character): the player's language, the two chats (Pull #42) the music of islands and (Pull #45) the key hints. World thread only. */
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
                "#MusicLabel.Text", "Island music", "#MusicDown.Text", "Quieter", "#MusicDownOff.Text", "Quieter", "#MusicUp.Text", "Louder", "#MusicUpOff.Text", "Louder",
                "#MusicOn.Text", "On", "#MusicMuted.Text", "Muted", "#PromptsLabel.Text", "Key hints", "#PromptsOn.Text", "On", "#PromptsOff.Text", "Off",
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
        boolean muted = IslandMusic.muted(player);
        int level = IslandMusic.level(player);
        cmd.set("#MusicLevel.Text", level + "%");
        cmd.set("#MusicOn.Visible", !muted);
        cmd.set("#MusicMuted.Visible", muted);
        bind(events, "#MusicOn", "music-mute");
        bind(events, "#MusicMuted", "music-on");
        cmd.set("#PromptsRow.Visible", ActionPrompts.enabled());
        boolean hints = ActionPrompts.wants(player);
        cmd.set("#PromptsOn.Visible", hints);
        cmd.set("#PromptsOff.Visible", !hints);
        bind(events, "#PromptsOn", "hints-off");
        bind(events, "#PromptsOff", "hints-on");
        step(cmd, events, "#MusicDown", "#MusicDownOff", "music-down", !muted && level > Loudness.LOWEST);
        step(cmd, events, "#MusicUp", "#MusicUpOff", "music-up", !muted && level < Loudness.HIGHEST);
    }

    /** Copper when there is a step left, gray when there isn't or the music is muted. */
    private static void step(UICommandBuilder cmd, UIEventBuilder events, String id, String off, String action, boolean can) {
        cmd.set(id + ".Visible", can);
        cmd.set(off + ".Visible", !can);
        if (can) bind(events, id, action);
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
        if (a.startsWith("music-")) {
            music(a, store.getExternalData().getWorld());
            return;
        }
        if (a.equals("hints-on") || a.equals("hints-off")) {
            hints(a.equals("hints-on"));
            return;
        }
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

    /** Pull #45: the small keys at the bottom right, for this player only. */
    private void hints(boolean on) {
        ActionPrompts.set(player, on);
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        fill(cmd, events);
        cmd.set("#StatusText.Text", t(on ? "The key hints are back, at the bottom right." : "The key hints are off for you."));
        sendUpdate(cmd, events, false);
    }

    /** Counts right away, and only for this player. */
    private void music(String action, World world) {
        switch (action) {
            case "music-down" -> IslandMusic.step(player, world, false);
            case "music-up" -> IslandMusic.step(player, world, true);
            case "music-mute" -> IslandMusic.mute(player, world, true);
            case "music-on" -> IslandMusic.mute(player, world, false);
            default -> {
                return;
            }
        }
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        fill(cmd, events);
        cmd.set("#StatusText.Text", t(IslandMusic.muted(player) ? "Island music is off for you. Other players still hear it." : "Only you hear this change."));
        sendUpdate(cmd, events, false);
    }
}
