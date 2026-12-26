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
import com.skyislands.ui.IslandMapPage;
import com.skyislands.ui.OpenPages;

import javax.annotation.Nonnull;

/** Pull #28: the titles a player earned, each with a key to show it in the chat or hide it (two at most, like /title). */
final class TitlesPage extends InteractiveCustomUIPage<TitlesPage.Data> {

    static final String PAGE_UI = "Pages/SkyIslands/TitlesPage.ui";
    static final String ROW_UI = "Pages/SkyIslands/IslandSettingsRow.ui";

    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        /** "close", "list", "clear" or "flip:<achievement>". */
        String action;

        public Data() {
        }
    }

    private final PlayerRef player;
    private String status = "";

    private TitlesPage(@Nonnull PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
    }

    /** World thread. */
    static void open(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        IslandMapPage.show(store, ref, new TitlesPage(player));
    }

    private static void bind(UIEventBuilder events, String selector, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector, new EventData().append(Data.KEY_ACTION, action), false);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        cmd.append(PAGE_UI);
        Fr.ui(cmd, player, "#PageTitle.Text", "My titles", "#Achievements.Text", "Achievements", "#Clear.Text", "Show no title");
        fill(cmd, events);
    }

    /** Pull #35: the height of the page without its list, and of one line of it. */
    private static final int BARE = 314, ROW = 46;

    private void fill(UICommandBuilder cmd, UIEventBuilder events) {
        SocialStore.PlayerData d = SocialStore.player(player.getUuid().toString());
        String lang = Lang.of(player);
        com.skyislands.ui.OpenPages.keys(cmd, events, player);
        cmd.set("#Achievements.Visible", !com.skyislands.ui.OpenPages.backLeadsTo(this, com.skyislands.ui.Sheet.PAGE));
        bind(events, "#Achievements", "list");
        bind(events, "#Clear", "clear");
        cmd.set("#Hint.Text", Fr.text(player, d.achievements.isEmpty() ? "No title yet. Every achievement gives you one."
                : "Titles show in front of your name in the chat. You can show two at once."));
        cmd.set("#Clear.Visible", !d.shownTitles.isEmpty());
        cmd.set("#StatusText.Text", status);
        // Pull #35: as tall as the list, up to the old size; a longer list scrolls
        long rows = Achievements.ALL.values().stream().filter(x -> d.achievements.contains(x.id())).count();
        com.hypixel.hytale.server.core.ui.Anchor frame = new com.hypixel.hytale.server.core.ui.Anchor();
        frame.setWidth(com.hypixel.hytale.server.core.ui.Value.of(940));
        frame.setHeight(com.hypixel.hytale.server.core.ui.Value.of((int) Math.clamp(BARE + rows * ROW, BARE + 2 * ROW, 760)));
        cmd.setObject("#Frame.Anchor", frame);
        cmd.clear("#Rows");
        int i = 0;
        for (Achievements.Achievement a : Achievements.ALL.values()) {
            if (!d.achievements.contains(a.id())) continue;
            boolean shown = d.shownTitles.contains(a.id());
            String row = "#Rows[" + i++ + "]";
            cmd.append("#Rows", ROW_UI);
            cmd.set(row + " #Name.Text", a.title(lang));
            cmd.set(row + " #Info.Text", a.how(lang));
            cmd.set(row + " #Value.Text", "");
            Clock.gear(cmd, row, shown);
            bind(events, Clock.key(cmd, row, "#A", Fr.text(player, shown ? "Hide" : "Show"), shown), "flip:" + a.id());
        }
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        if (com.skyislands.ui.OpenPages.nav(player, this, a)) return;
        if (a.equals("list")) {
            OpenPages.run(player, player, this, "achievements");
            return;
        }
        if (a.equals("clear")) {
            status = PlayerCommands.Title.clear(player);
        } else if (a.startsWith("flip:")) {
            SocialStore.PlayerData d = SocialStore.player(player.getUuid().toString());
            Achievements.Achievement title = Achievements.ALL.get(a.substring(5));
            if (title == null || !d.achievements.contains(title.id())) return;
            status = PlayerCommands.Title.flip(player, title);
        } else {
            return;
        }
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        fill(cmd, events);
        sendUpdate(cmd, events, false);
    }
}
