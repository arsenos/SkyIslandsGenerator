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
        static final String KEY_ACTION = "Action", KEY_NUM = "@Num";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .append(new KeyedCodec<>(KEY_NUM, Codec.FLOAT), (d, v) -> d.num = v, d -> d.num).add()
                .build();
        String action;
        /** Where the volume slider stands, 0 to 1. */
        Float num;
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
                "#MusicLabel.Text", "Island music", "#MusicMute.Text", "Mute", "#MusicMuted.Text", "Muted", "#HytaleLabel.Text", "Hytale's music",
                "#HytaleInfo.Text", "Enables or disables Hytale's own music. When it's disabled, you only hear the songs of The Floating Isles.", "#HytaleOn.Text", "Enabled", "#HytaleOff.Text", "Disabled", "#QuietLabel.Text", "Hide the quiet chat", "#QuietOn.Text", "On", "#QuietOff.Text", "Off", "#PromptsLabel.Text", "Key hints", "#PromptsOn.Text", "On", "#PromptsOff.Text", "Off",
                "#Hint.Text", "Changes count right away.",
                "#ChatEn.Text", "On", "#ChatEnOff.Text", "Off", "#ChatFr.Text", "On", "#ChatFrOff.Text", "Off");
        OpenPages.keys(cmd, events, player);
        // Pull #46: every key once, when the page opens. Bound again at each change, one press could count more than once
        String[] keys = {"#LangEn", "lang-" + Lang.EN, "#LangFr", "lang-" + Lang.FR, "#ChatEn", "chat-en-off", "#ChatEnOff", "chat-en-on", "#ChatFr", "chat-fr-off", "#ChatFrOff", "chat-fr-on",
                "#MusicMute", "music-mute", "#MusicMuted", "music-on", "#HytaleOn", "hytale-off", "#HytaleOff", "hytale-on", "#PromptsOn", "hints-off", "#PromptsOff", "hints-on", "#QuietOn", "quiet-off", "#QuietOff", "quiet-on"};
        for (int i = 0; i < keys.length; i += 2) bind(events, keys[i], keys[i + 1]);
        com.skyislands.music.MusicPage.slider(events, "#MusicVolume", Data.KEY_ACTION, Data.KEY_NUM);   // Pull #49: in place of Quieter and Louder
        cmd.set("#MusicVolume.Value", Loudness.slider(IslandMusic.level(player)));
        fill(cmd);
    }

    /** Which keys show. No bindings here. */
    private void fill(UICommandBuilder cmd) {
        boolean fr = Fr.isFrench(player);
        Clock.tab(cmd, "#LangEn", "English", !fr);
        Clock.tab(cmd, "#LangFr", "Français", fr);
        chat(cmd, "#ChatEn", "#ChatEnOff", Lang.EN);
        chat(cmd, "#ChatFr", "#ChatFrOff", Lang.FR);
        boolean muted = IslandMusic.muted(player), hytale = IslandMusic.hytale(player);
        cmd.set("#MusicLevel.Text", IslandMusic.level(player) + "%");
        cmd.set("#MusicMute.Visible", !muted);
        cmd.set("#MusicMuted.Visible", muted);
        cmd.set("#HytaleOn.Visible", hytale);
        cmd.set("#HytaleOff.Visible", !hytale);
        cmd.set("#HytaleGearOn.Visible", hytale);
        cmd.set("#HytaleGearOff.Visible", !hytale);
        boolean quiet = SocialStore.player(player.getUuid().toString()).chatFades;
        cmd.set("#QuietOn.Visible", quiet);
        cmd.set("#QuietOff.Visible", !quiet);
        cmd.set("#PromptsRow.Visible", ActionPrompts.enabled());
        boolean hints = ActionPrompts.wants(player);
        cmd.set("#PromptsOn.Visible", hints);
        cmd.set("#PromptsOff.Visible", !hints);
    }

    /** Green when that chat is on, gray when it's off. */
    private void chat(UICommandBuilder cmd, String id, String off, String lang) {
        boolean chats = ChatChannels.enabled(), on = chats && ChatChannels.hears(player.getUuid(), lang);
        cmd.set(id + ".Visible", on);
        cmd.set(off + ".Visible", chats && !on);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        if (gone || OpenPages.nav(player, this, a)) return;
        if (a.equals("slide") || a.equals("slid")) {
            if (data.num != null) IslandMusic.loud(player, Loudness.slid(data.num), a.equals("slid"));
            if (a.equals("slid")) changed("Only you hear this change.");   // no answer while it moves (MusicPage.slider)
            return;
        }
        if (a.equals("hytale-on") || a.equals("hytale-off")) {
            boolean on = a.equals("hytale-on");
            IslandMusic.hytale(player, store.getExternalData().getWorld(), on);
            changed(on ? "Hytale's songs now take turns with ours." : "You only hear the songs of The Floating Isles now.");
            return;
        }
        if (a.startsWith("music-")) {
            music(a, store.getExternalData().getWorld());
            return;
        }
        if (a.equals("hints-on") || a.equals("hints-off")) {
            hints(a.equals("hints-on"));
            return;
        }
        if (a.equals("quiet-on") || a.equals("quiet-off")) {   // Pull #49
            SocialStore.player(player.getUuid().toString()).chatFades = a.equals("quiet-on");
            SocialStore.savePlayers();
            changed(a.equals("quiet-on") ? "The chat box goes away when nobody talks, and comes back with a message." : "The chat box stays on the screen.");
            return;
        }
        if (a.startsWith("chat-")) {
            String back = ChatChannels.enabled() ? ChatChannels.press(player.getUuid(), a) : null;
            // Pull #30: one of the two always stays on, so say why both changed, or where they talk now
            if (back != null) changed(back.isEmpty() ? ChatChannels.where(player) : back);
            return;
        }
        String lang = a.endsWith("-" + Lang.FR) ? Lang.FR : a.endsWith("-" + Lang.EN) ? Lang.EN : null;
        if (lang == null) return;
        if (a.startsWith("lang-")) {
            if (lang.equals(Lang.FR) == Fr.isFrench(player) && Lang.chosen(player)) return;
            Lang.set(player, lang);
            gone = true;
            open(player, ref, store);   // the whole page again, in the new language
        }
    }

    /** Shows how things are now, and one line about it. */
    private void changed(String english) {
        UICommandBuilder cmd = new UICommandBuilder();
        fill(cmd);
        cmd.set("#StatusText.Text", t(english));
        sendUpdate(cmd, false);
    }

    /** Pull #45: the small keys at the bottom right, for this player only. */
    private void hints(boolean on) {
        ActionPrompts.set(player, on);
        changed(on ? "The key hints are back, at the bottom right." : "The key hints are off for you.");
    }

    /** Counts right away, and only for this player. */
    private void music(String action, World world) {
        switch (action) {
            case "music-mute" -> IslandMusic.mute(player, world, true);
            case "music-on" -> IslandMusic.mute(player, world, false);
            default -> {
                return;
            }
        }
        changed(IslandMusic.muted(player) ? "All music is muted for you. Other players still hear it." : "Only you hear this change.");
    }
}
