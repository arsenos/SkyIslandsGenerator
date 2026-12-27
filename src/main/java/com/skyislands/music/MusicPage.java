package com.skyislands.music;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.grid.IslandPlot;
import com.skyislands.protect.IslandProtection;
import com.skyislands.social.Chat;
import com.skyislands.social.Fr;
import com.skyislands.ui.OpenPages;
import com.skyislands.ui.Wanted;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.List;

/**
 * /i music (Pull #39). Pull #49 (Sam): one menu for everybody: our songs on the left, Hytale's on the right. On and Off are for this player's ears
 * only. Play picks the song of the island for everybody on it: gray for who doesn't own it. World thread.
 */
public final class MusicPage extends InteractiveCustomUIPage<MusicPage.Data> {

    private static final String UI = "Pages/SkyIslands/";

    public static final class Data {
        static final String KEY_ACTION = "Action", KEY_NUM = "@Num";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .append(new KeyedCodec<>(KEY_NUM, Codec.FLOAT), (d, v) -> d.num = v, d -> d.num).add()
                .build();
        /** "play:<song>", "stop", "song:<song>:on", "side:HYTALE:off", "mute:me:on", "slide" or "slid". */
        String action;
        /** Where the volume slider stands, 0 to 1. */
        Float num;

        public Data() {
        }
    }

    private final PlayerRef player;
    /** The island under their feet when the page opened, or null. */
    private final IslandPlot plot;
    private final List<String> isles = IslandMusic.songs(MusicChoice.Side.ISLES), hytale = IslandMusic.songs(MusicChoice.Side.HYTALE);

    private MusicPage(PlayerRef player, @Nullable IslandPlot plot) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
        this.plot = plot;
    }

    private String t(String english) {
        return Fr.text(player, english);
    }

    /** The owner on their island; admins everywhere, so also in the lobby. */
    private boolean mayPick() {
        return plot != null && (!plot.isStarter() && plot.ownerUuid().equals(player.getUuid().toString()) || IslandProtection.isAdmin(player));
    }

    private static void bind(UIEventBuilder events, String key, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, key, new EventData().append(Data.KEY_ACTION, action), false);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        cmd.append(UI + "MusicPage.ui");
        Fr.ui(cmd, player, "#PageTitle.Text", "Island music", "#IslesTitle.Text", "The Isles Music", "#HytaleTitle.Text", "Hytale Music", "#IslesOn.Text", "Enabled", "#IslesOff.Text", "Disabled",
                "#HytaleOn.Text", "Enabled", "#HytaleOff.Text", "Disabled", "#VolumeLabel.Text", "Volume", "#Mute.Text", "Mute", "#Muted.Text", "Muted", "#Stop.Text", "Stop", "#StopOff.Text", "Stop");
        OpenPages.keys(cmd, events, player);
        // every key once: a key says what it wants, so a press that counts twice does no harm (Pulls #46 and #47)
        bind(events, "#IslesOn", Wanted.key("side", "ISLES", true));
        bind(events, "#IslesOff", Wanted.key("side", "ISLES", false));
        bind(events, "#HytaleOn", Wanted.key("side", "HYTALE", true));
        bind(events, "#HytaleOff", Wanted.key("side", "HYTALE", false));
        bind(events, "#Mute", Wanted.key("mute", "me", false));
        bind(events, "#Muted", Wanted.key("mute", "me", true));
        bind(events, "#Stop", "stop");
        slider(events, "#Volume", Data.KEY_ACTION, Data.KEY_NUM);
        cmd.set("#Volume.Value", Loudness.slider(IslandMusic.level(player)));
        rows(cmd, events, "#Isles", isles);
        rows(cmd, events, "#Hytale", hytale);
        fill(cmd);
    }

    /**
     * The volume slider, here and in My settings: "slide" while it moves, "slid" when the mouse is let go. A page answers only "slid" with an update: the server
     * drops whatever comes while an update is on its way, and then the last step would be lost.
     */
    public static void slider(@Nonnull UIEventBuilder events, @Nonnull String id, @Nonnull String action, @Nonnull String num) {
        events.addEventBinding(CustomUIEventBindingType.ValueChanged, id, new EventData().append(action, "slide").append(num, id + ".Value"), false);
        events.addEventBinding(CustomUIEventBindingType.MouseButtonReleased, id, new EventData().append(action, "slid").append(num, id + ".Value"), false);
    }

    private void rows(UICommandBuilder cmd, UIEventBuilder events, String list, List<String> songs) {
        boolean pick = mayPick();
        String play = t("Play"), on = t("On"), off = t("Off");
        for (int i = 0; i < songs.size(); i++) {
            String row = list + "[" + i + "]", song = songs.get(i);
            cmd.append(list, UI + "MusicSongRow.ui");
            cmd.set(row + " #Name.Text", String.valueOf(IslandMusic.nameOf(song)));
            cmd.set(row + " #Play.Text", play);
            cmd.set(row + " #PlayOff.Text", play);
            cmd.set(row + " #On.Text", on);
            cmd.set(row + " #Off.Text", off);
            cmd.set(row + " #Play.Visible", pick);
            cmd.set(row + " #PlayOff.Visible", !pick);
            if (pick) bind(events, row + " #Play", "play:" + song);
            bind(events, row + " #On", Wanted.key("song", song, true));
            bind(events, row + " #Off", Wanted.key("song", song, false));
        }
    }

    /** How everything is now. No bindings here. */
    private void fill(UICommandBuilder cmd) {
        boolean pick = mayPick(), muted = IslandMusic.muted(player);
        MusicChoice c = IslandMusic.choice(player);
        String picked = plot == null ? "" : IslandMusic.songOf(plot), heard = IslandMusic.heard(player);
        String name = heard == null ? null : IslandMusic.nameOf(heard);
        cmd.set("#Now.Text", name == null ? t("Quiet for a moment, then the next song") : t("Now playing:") + " " + name);
        cmd.set("#Hint.Text", t(muted ? "All music is muted for you. Other players still hear it."
                : plot == null ? "On and Off are for your ears only. Stand on your island to pick its song."
                : pick ? "On and Off are for your ears only. Play picks the song of your island for everyone on it."
                : "On and Off are for your ears only. Only the owner picks the song of this island."));
        show(cmd, "#IslesOn", "#IslesOff", c.on(MusicChoice.Side.ISLES));
        show(cmd, "#HytaleOn", "#HytaleOff", c.on(MusicChoice.Side.HYTALE));
        show(cmd, "#Muted", "#Mute", muted);
        show(cmd, "#Stop", "#StopOff", pick && !picked.isEmpty());
        cmd.set("#VolumeText.Text", IslandMusic.level(player) + "%");
        songs(cmd, "#Isles", isles, MusicChoice.Side.ISLES, c, heard);
        songs(cmd, "#Hytale", hytale, MusicChoice.Side.HYTALE, c, heard);
    }

    private static void songs(UICommandBuilder cmd, String list, List<String> songs, MusicChoice.Side side, MusicChoice c, @Nullable String heard) {
        for (int i = 0; i < songs.size(); i++) {
            String row = list + "[" + i + "] ";
            show(cmd, row + "#On", row + "#Off", c.on(side, songs.get(i)));
            boolean now = songs.get(i).equals(heard);
            cmd.set(row + "#Now.Visible", now);
            cmd.set(row + "#Gear.Visible", now);
        }
    }

    private static void show(UICommandBuilder cmd, String yes, String no, boolean on) {
        cmd.set(yes + ".Visible", on);
        cmd.set(no + ".Visible", !on);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        if (OpenPages.nav(player, this, a)) return;
        World w = store.getExternalData().getWorld();
        if (a.equals("slide") || a.equals("slid")) {
            if (data.num != null) IslandMusic.loud(player, Loudness.slid(data.num), a.equals("slid"));
            if (a.equals("slide")) return;
        } else if (Wanted.read("song", a) instanceof Wanted s) {
            IslandMusic.song(player, w, s.what(), s.on());
        } else if (Wanted.read("side", a) instanceof Wanted s) {
            IslandMusic.side(player, w, s.what().equals("HYTALE") ? MusicChoice.Side.HYTALE : MusicChoice.Side.ISLES, s.on());
        } else if (Wanted.read("mute", a) instanceof Wanted m) {
            IslandMusic.mute(player, w, m.on());
        } else if (a.equals("stop") && mayPick()) {
            IslandMusic.play(plot, "");
            IslandMusic.hear(player, w);
        } else if (a.startsWith("play:") && mayPick() && IslandMusic.side(a.substring(5)) != null) {
            String song = a.substring(5);
            IslandMusic.song(player, w, song, true);   // they want to hear what they pick
            IslandMusic.play(plot, song);
            IslandMusic.hear(player, w);
        } else {
            return;
        }
        UICommandBuilder cmd = new UICommandBuilder();
        fill(cmd);
        sendUpdate(cmd, false);
    }

    public static final class Command extends AbstractPlayerCommand {
        public Command() {
            super("music", "Pick the song of your island, or which songs you hear yourself");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            OpenPages.show(store, ref, new MusicPage(player, Chat.islandUnder(player)));
        }
    }
}
