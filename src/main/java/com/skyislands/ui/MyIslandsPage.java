package com.skyislands.ui;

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
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistry;
import com.skyislands.hub.Spots;
import com.skyislands.social.Fr;
import com.skyislands.social.Visits;

import javax.annotation.Nonnull;
import java.util.List;

/**
 * Pull #33: every island of the player, each with a Delete key. Delete opens a big red window first; only its Yes deletes. The
 * licence of a deleted island comes back by itself (licence/IslandLicences). World thread only.
 */
public final class MyIslandsPage extends InteractiveCustomUIPage<MyIslandsPage.Data> {
    static final String PAGE_UI = "Pages/SkyIslands/MyIslandsPage.ui";
    private static final String ROW_UI = "Pages/SkyIslands/IslandSettingsRow.ui";

    /** What the client sends back. */
    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        String action;
    }

    private final IslandService service;
    private final PlayerRef player;
    /** The island the red window asks about, or null. */
    private String asking;
    private String status = "";

    private MyIslandsPage(IslandService service, PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.service = service;
        this.player = player;
    }

    public static void open(@Nonnull IslandService service, @Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        OpenPages.show(store, ref, new MyIslandsPage(service, player));
    }

    private String t(String english) {
        return Fr.text(player, english);
    }

    private static void bind(UIEventBuilder events, String selector, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector, new EventData().append(Data.KEY_ACTION, action), false);
    }

    private List<IslandPlot> mine() {
        return service.registry().findAllByOwner(player.getUuid().toString());
    }

    /** The name its owner gave it, else "Island 2". */
    private String nameOf(IslandPlot plot) {
        String own = Visits.nameOf(plot);
        return own != null ? own : t("Island " + (mine().indexOf(plot) + 1));
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        asking = null;
        cmd.append(PAGE_UI);
        cmd.set("#PageTitle.Text", t("Your islands"));
        fill(cmd, events);
    }

    private void fill(UICommandBuilder cmd, UIEventBuilder events) {
        OpenPages.keys(cmd, events, player);
        List<IslandPlot> all = mine();
        cmd.set("#Hint.Text", t(all.isEmpty() ? "You don't have an island yet." : "Deleting an island gives you its licence back. Everything built on it is gone for good."));
        cmd.set("#StatusText.Text", status.isEmpty() ? "" : t(status));
        cmd.clear("#Rows");
        int i = 0;
        for (IslandPlot p : Spots.forAdmins(player)) {   // Pull #59: no Delete here
            String row = "#Rows[" + i++ + "]";
            cmd.append("#Rows", "Pages/SkyIslands/ServerIslandRow.ui");
            cmd.set(row + " #Name.Text", t(Spots.nameOf(p)));
            cmd.set(row + " #Info.Text", t("Server island"));
            Fr.ui(cmd, player, row + " #Go.Text", "Visit", row + " #Tune.Text", "Island music");
            Clock.gear(cmd, row, true);
            bind(events, row + " #Go", "go:" + p.id());
            bind(events, row + " #Tune", "tune:" + p.id());
        }
        for (IslandPlot p : all) {
            String row = "#Rows[" + i++ + "]";
            cmd.append("#Rows", ROW_UI);
            cmd.set(row + " #Name.Text", nameOf(p));
            boolean going = IslandRegistry.DELETING.contains(p.id());
            cmd.set(row + " #Info.Text", going ? t("Being deleted...") : t(p.islandWidth() + " blocks wide")
                    + (p.createdAtMillis() > 0 ? ", " + t("made on") + " " + Visits.day(p.createdAtMillis(), Fr.isFrench(player)) : ""));
            cmd.set(row + " #Value.Text", "");
            Clock.gear(cmd, row, !going);
            if (!going) bind(events, Clock.key(cmd, row, "#A", t("Delete"), true), "delete:" + p.id());
        }
    }

    private void redraw() {
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        Ask.hide(cmd);
        fill(cmd, events);
        sendUpdate(cmd, events, false);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        if (asking != null) {   // the window is up: only its keys and X count
            if (a.equals("close")) OpenPages.nav(player, this, a);
            if (!a.equals(Ask.YES) && !a.equals(Ask.NO)) return;
            String id = asking;
            asking = null;
            status = a.equals(Ask.YES) ? delete(id, store.getExternalData().getWorld()) : "";
            redraw();
            return;
        }
        if (OpenPages.nav(player, this, a)) return;
        if (a.startsWith("go:") || a.startsWith("tune:")) {
            IslandPlot p = Spots.forAdmin(player, a.substring(a.indexOf(':') + 1));
            if (p == null) redraw();
            else if (a.startsWith("tune:")) com.skyislands.music.MusicPage.island(player, p, ref, store);
            else OpenPages.run(player, player, this, Spots.isOn(Spots.Kind.LOBBY, p) ? "island lobby" : "island market");
            return;
        }
        if (!a.startsWith("delete:")) return;
        IslandPlot plot = byId(a.substring("delete:".length()));
        if (plot == null) {
            redraw();
            return;
        }
        asking = plot.id();
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        Ask.show(cmd, events, player, true, "Delete this island?", "", "Yes, delete it", null, "Cancel");
        // the name is the player's own, so it goes in as it is
        Ask.text(cmd, nameOf(plot) + "\n\n" + t("This deletes the island and everything built on it. It can't be undone. You get its licence back."));
        sendUpdate(cmd, events, false);
    }

    private IslandPlot byId(String id) {
        for (IslandPlot p : mine()) if (p.id().equals(id) && !p.isStarter() && !IslandRegistry.DELETING.contains(id)) return p;
        return null;
    }

    /** Returns what to say. The same checks as /island delete. */
    private String delete(String id, World world) {
        if (!IslandService.isSkyWorld(world)) return "Go to the sky world first, then delete your island from there.";
        IslandPlot plot = byId(id);
        if (plot == null) return "That island is gone.";
        if (com.skyislands.hub.Spots.heldBy(plot.id()) != null) return "The server's lobby, market or landing is on this island. Move it first: /iadmin set";
        service.deleteIsland(player, world, plot);
        return "The island is being deleted. Its licence comes back when it's gone.";
    }
}
