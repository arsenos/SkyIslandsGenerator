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
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.ui.Clock;
import com.skyislands.ui.OpenPages;

import javax.annotation.Nonnull;
import java.util.UUID;

/** Pull #51 (Sam's drawing): Chat settings, from the gear of the chat or from My settings. Everything counts right away and is kept with the player. World thread only. */
public final class ChatSettingsPage extends InteractiveCustomUIPage<ChatSettingsPage.Data> {

    /** What the client sends back. */
    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        String action;
    }

    private static final String[] SIZE_KEYS = {"#TextSmall", "#TextNormal", "#TextBig"};
    private static final String[] SIZES = {"Small", "Normal", "Big"};
    private static final long TWICE_MS = 120L;

    private final PlayerRef player;
    private String pressed = "";
    private long pressedAt;

    private ChatSettingsPage(PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
    }

    public static void open(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        OpenPages.show(store, ref, new ChatSettingsPage(player));
    }

    private static void bind(UIEventBuilder events, String selector, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector, new EventData().append(Data.KEY_ACTION, action), false);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        cmd.append("Pages/SkyIslands/ChatSettingsPage.ui");
        Fr.ui(cmd, player, "#PageTitle.Text", "Chat settings", "#Hint.Text", "Changes count right away.",
                "#ReadLabel.Text", "Chats I read", "#ReadInfo.Text", "Click to turn on or off, as many as you like",
                "#TalkLabel.Text", "I talk in", "#TalkInfo.Text", "Other chats: the gold button in the chat",
                "#TextLabel.Text", "Text size", "#DarkLabel.Text", "Dark background", "#DarkInfo.Text", "How much you see through the chat",
                "#AutoHideLabel.Text", "Auto-hide chat", "#AutoHideInfo.Text", "75% see-through, 10 seconds after a message", "#SoundLabel.Text", "Sound for a new Psst!",
                "#Normal.Text", "Normal settings", "#EnterKey.Text", "Enter key", "#AutoHideOn.Text", "Yes", "#AutoHideOff.Text", "No", "#SoundOn.Text", "Yes", "#SoundOff.Text", "No");
        OpenPages.keys(cmd, events, player);
        for (ChatTab t : ChatTab.values()) {   // each key says what the player wants: one press may come twice
            bind(events, "#Off" + t.id(), "on-" + t.name());
            bind(events, "#On" + t.id(), "off-" + t.name());
        }
        String[] keys = {"#TalkFr", "talk-fr", "#TalkEn", "talk-en", "#TextSmall", "text-0", "#TextNormal", "text-1", "#TextBig", "text-2", "#Lighter", "lighter", "#Darker", "darker",
                "#AutoHideOn", "hide-off", "#AutoHideOff", "hide-on", "#SoundOn", "sound-off", "#SoundOff", "sound-on", "#Normal", "normal", "#EnterKey", "enter-key"};
        for (int i = 0; i < keys.length; i += 2) bind(events, keys[i], keys[i + 1]);
        fill(cmd);
    }

    /** How things are now. No keys are bound here. */
    private void fill(UICommandBuilder cmd) {
        UUID id = player.getUuid();
        SocialStore.PlayerData d = SocialStore.player(id.toString());
        for (ChatTab t : ChatTab.values()) {
            boolean on = ChatRead.reads(id, t);
            cmd.set("#On" + t.id() + "Tab.Visible", on);
            cmd.set("#Off" + t.id() + "Tab.Visible", !on);
            if (Fr.isFrench(player) && !t.french.equals(t.label)) {   // the .ui file has the English names
                cmd.set("#OnText" + t.id() + ".Text", t.french);
                cmd.set("#OffText" + t.id() + ".Text", t.french);
            }
        }
        cmd.set("#TabAdmin.Visible", ChatTabs.staff(player));
        ChatTab talk = ChatTabs.talks(player);
        boolean both = ChatTabs.both(player);
        Clock.tab(cmd, "#TalkFr", Fr.text(player, "French"), both || talk == ChatTab.FR);
        Clock.tab(cmd, "#TalkEn", Fr.text(player, "English"), both || talk == ChatTab.EN);
        int text = d.chatText == null ? 1 : d.chatText;
        for (int i = 0; i < 3; i++) Clock.tab(cmd, SIZE_KEYS[i], Fr.text(player, SIZES[i]), i == text);
        cmd.set("#DarkValue.Text", ChatRows.Look.of(id).dark() + (Fr.isFrench(player) ? " %" : "%"));
        cmd.set("#AutoHideOn.Visible", !d.chatFull);
        cmd.set("#AutoHideOff.Visible", d.chatFull);
        cmd.set("#SoundOn.Visible", !d.psstQuiet);
        cmd.set("#SoundOff.Visible", d.psstQuiet);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        if (OpenPages.nav(player, this, a)) return;
        if (a.equals("enter-key")) {   // Pull #52: how to open the chat with Enter
            OpenPages.show(store, ref, new ChatKeyPage(player));
            return;
        }
        long now = System.currentTimeMillis();
        if (a.equals(pressed) && now - pressedAt < TWICE_MS) return;
        pressed = a;
        pressedAt = now;
        UUID id = player.getUuid();
        SocialStore.PlayerData d = SocialStore.player(id.toString());
        String said = "";
        switch (a) {
            case "talk-fr", "talk-en" -> {
                String no = ChatTabs.pick(player, a.endsWith("fr") ? ChatTab.FR : ChatTab.EN);
                said = no != null ? no : ChatTabs.where(player);
            }
            case "text-0", "text-1", "text-2" -> d.chatText = a.charAt(5) - '0';
            case "lighter", "darker" -> d.chatDark = Math.clamp(ChatRows.Look.of(id).dark() + (a.equals("darker") ? 10 : -10), 0, 100);
            case "hide-on", "hide-off" -> {
                d.chatFull = a.equals("hide-off");
                said = d.chatFull ? "The chat always stays full." : "The chat goes see-through when nobody writes. A new message or T brings it back.";
            }
            case "sound-on", "sound-off" -> d.psstQuiet = a.equals("sound-off");
            case "normal" -> {
                d.chatWide = d.chatHigh = d.chatText = d.chatDark = null;
                d.chatsOff.clear();
                d.chatFull = d.psstQuiet = false;
                ChatChannels.normal(id);
                said = "Your chat is back to its normal settings.";
            }
            default -> {
                said = ChatRead.press(player, a);
                if (said == null) return;
            }
        }
        SocialStore.savePlayers();
        ChatLine.look(player);
        UICommandBuilder cmd = new UICommandBuilder();
        fill(cmd);
        cmd.set("#StatusText.Text", said.isEmpty() ? "" : Fr.text(player, said));
        sendUpdate(cmd, false);
    }
}
