package com.skyislands.music;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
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
import com.skyislands.protect.IslandProtection;
import com.skyislands.social.Fr;
import com.skyislands.ui.Clock;
import com.skyislands.ui.OpenPages;

import javax.annotation.Nonnull;

/** Pull #43: /iadmin music: listen to our own songs, switch each one on or off for everybody, and pick where it plays. World thread. */
public final class OurSongsPage extends InteractiveCustomUIPage<OurSongsPage.Data> {

    private static final String UI = "Pages/SkyIslands/";

    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        /** "listen:", "place:", "on:" or "off:" with a song's id, or "quiet". */
        String action;

        public Data() {
        }
    }

    private final PlayerRef player;
    private String status = "";

    OurSongsPage(@Nonnull PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
    }

    private String t(String english) {
        return Fr.text(player, english);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        status = "";
        cmd.append(UI + "OurSongsPage.ui");
        Fr.ui(cmd, player, "#PageTitle.Text", "Our own songs", "#Hint.Text", "Players hear only the songs that are on. They take turns, with a pause in between.");
        OpenPages.keys(cmd, events, player);
        fill(cmd, events);
    }

    private void fill(UICommandBuilder cmd, UIEventBuilder events) {
        OurSongs.Tune heard = IslandMusic.listening(player);
        cmd.set("#Status.Text", status);
        cmd.set("#Folder.Text", t("New song: put the .ogg file in this folder, then restart the server.") + "\n" + OurSongs.folder()
                + (OurSongs.unusable().isEmpty() ? "" : "\n" + t("Can't be played:") + " " + String.join(", ", OurSongs.unusable())));
        cmd.clear("#Rows");
        int i = 0;
        for (OurSongs.Tune s : OurSongs.all()) {
            String row = "#Rows[" + i++ + "]";
            boolean on = OurSongs.isOn(s), here = IslandMusic.known(s.id());
            cmd.append("#Rows", UI + "IslandSettingsRow.ui");
            cmd.set(row + " #Name.Text", s.name());
            cmd.set(row + " #Info.Text", here ? s.length() + "  |  " + t("Plays:") + " " + t(OurSongs.place(s).label) : t("Its sound file is missing"));
            cmd.set(row + " #Value.Text", "");
            Clock.gear(cmd, row, on);
            if (!here) continue;
            bind(events, Clock.key(cmd, row, "#A", t(s.equals(heard) ? "Stop" : "Listen"), false), s.equals(heard) ? "quiet" : "listen:" + s.id());
            bind(events, Clock.key(cmd, row, "#B", t("Other place"), false), "place:" + s.id());
            bind(events, Clock.key(cmd, row, "#C", t(on ? "Turn off" : "Turn on"), on), (on ? "off:" : "on:") + s.id());
        }
    }

    private static void bind(UIEventBuilder events, String key, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, key, new EventData().append(Data.KEY_ACTION, action), false);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        if (OpenPages.nav(player, this, a)) return;
        if (!IslandProtection.isAdmin(player)) return;
        World w = store.getExternalData().getWorld();
        OurSongs.Tune s = OurSongs.byId(a.substring(a.indexOf(':') + 1));
        if (a.equals("quiet")) {
            IslandMusic.listen(player, w, null);
            status = "";
        } else if (s == null) {
            return;
        } else if (a.startsWith("listen:")) {
            IslandMusic.listen(player, w, s);
            status = t("Only you hear it now. You can close this menu.");
        } else if (a.startsWith("place:")) {
            status = OurSongs.set(s, OurSongs.isOn(s), OurSongs.place(s).next()) ? "" : t("It could not be saved. Nothing changed.");
        } else {
            boolean on = a.startsWith("on:");
            status = !OurSongs.set(s, on, OurSongs.place(s)) ? t("It could not be saved. Nothing changed.") : t(on ? "It's on. Everybody hears it when it's its turn." : "It's off. Nobody hears it any more.");
        }
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        fill(cmd, events);
        sendUpdate(cmd, events, false);
    }

    public static final class Command extends AbstractPlayerCommand {
        public Command() {
            super("music", "Our own songs: listen, switch them on or off, and pick where they play");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            OpenPages.show(store, ref, new OurSongsPage(player));
        }
    }
}
