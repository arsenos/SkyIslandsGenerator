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
import com.skyislands.social.SocialStore;
import com.skyislands.ui.Clock;
import com.skyislands.ui.OpenPages;
import com.skyislands.ui.Wanted;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.List;

/** Pull #39: /i music: pick the song of the island you stand on, stop it, or switch island music off for yourself. World thread. */
public final class MusicPage extends InteractiveCustomUIPage<MusicPage.Data> {

    private static final String UI = "Pages/SkyIslands/";

    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        /** "play:<song id>", "stop", "quiet" or "ours". */
        String action;

        public Data() {
        }
    }

    private final PlayerRef player;
    /** The island under their feet when the page opened, or null. */
    private final IslandPlot plot;
    private final List<Songs.Song> songs = IslandMusic.list();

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

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        cmd.append(UI + "MusicPage.ui");
        Fr.ui(cmd, player, "#PageTitle.Text", "Island music", "#Stop.Text", "Stop", "#Quiet.Text", "Off for me", "#QuietOff.Text", "On for me");
        OpenPages.keys(cmd, events, player);
        if (IslandProtection.isAdmin(player)) {   // Pull #43
            cmd.set("#Ours.Visible", true);
            cmd.set("#Ours.Text", t("Our own songs"));
            events.addEventBinding(CustomUIEventBindingType.Activating, "#Ours", new EventData().append(Data.KEY_ACTION, "ours"), false);
        }
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Quiet", new EventData().append(Data.KEY_ACTION, "quiet:me:on"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#QuietOff", new EventData().append(Data.KEY_ACTION, "quiet:me:off"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Stop", new EventData().append(Data.KEY_ACTION, "stop"), false);
        fill(cmd, events);
    }

    private void fill(UICommandBuilder cmd, UIEventBuilder events) {
        boolean pick = mayPick(), off = SocialStore.player(player.getUuid().toString()).musicOff;
        String now = plot == null ? "" : IslandMusic.songOf(plot);
        Songs.Song playing = Songs.byId(now);
        cmd.set("#Now.Text", playing == null ? t("No song plays on this island") : t("Now playing:") + " " + playing.name());
        cmd.set("#Hint.Text", t(off ? "Island music is off for you. Other players still hear it."
                : plot == null ? "Stand on your island to pick its song."
                : pick ? "Everybody on this island hears the song you pick, again and again." : "Only the owner picks the song of this island."));
        cmd.set("#Quiet.Visible", !off);
        cmd.set("#QuietOff.Visible", off);
        cmd.set("#Stop.Visible", pick && playing != null);
        cmd.clear("#Rows");
        for (int i = 0; i < songs.size(); i++) {
            Songs.Song s = songs.get(i);
            String row = "#Rows[" + i + "]";
            boolean on = s.id().equals(now);
            cmd.append("#Rows", UI + "IslandSettingsRow.ui");
            cmd.set(row + " #Name.Text", s.name());
            cmd.set(row + " #Info.Text", s.mood().isEmpty() ? "" : t(s.mood()));
            cmd.set(row + " #Value.Text", "");
            Clock.gear(cmd, row, on);
            if (pick && !on) {
                events.addEventBinding(CustomUIEventBindingType.Activating, Clock.key(cmd, row, "#A", t("Play"), false),
                        new EventData().append(Data.KEY_ACTION, "play:" + s.id()), false);
            }
        }
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        if (OpenPages.nav(player, this, a)) return;
        if (a.equals("ours") && IslandProtection.isAdmin(player)) {
            OpenPages.show(store, ref, new OurSongsPage(player));
            return;
        }
        if (Wanted.read("quiet", a) instanceof Wanted w) {
            SocialStore.PlayerData me = SocialStore.player(player.getUuid().toString());
            me.musicOff = w.on();   // Pull #47: never "the other way"
            SocialStore.savePlayers();
        } else if (a.equals("stop") && mayPick()) {
            IslandMusic.play(plot, "");
        } else if (a.startsWith("play:") && mayPick() && Songs.byId(a.substring(5)) != null) {
            IslandMusic.play(plot, a.substring(5));
        } else {
            return;
        }
        IslandMusic.hear(player, store.getExternalData().getWorld());
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        fill(cmd, events);
        sendUpdate(cmd, events, false);
    }

    public static final class Command extends AbstractPlayerCommand {
        public Command() {
            super("music", "Pick the song of your island, or switch island music off for yourself");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            OpenPages.show(store, ref, new MusicPage(player, Chat.islandUnder(player)));
        }
    }
}
