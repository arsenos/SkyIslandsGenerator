package com.skyislands.moderation;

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
import com.hypixel.hytale.server.core.universe.Universe;
import com.skyislands.social.Fr;
import com.skyislands.ui.Clock;
import com.skyislands.ui.IslandMapPage;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;

/** Pull #28: /report as a page, from the menu's Help group: pick who (or type the name), write what happened, send. */
public final class ReportPage extends InteractiveCustomUIPage<ReportPage.Data> {

    static final String PAGE_UI = "Pages/SkyIslands/ReportPage.ui";
    static final String ROW_UI = "Pages/SkyIslands/IslandSettingsRow.ui";
    private static final int MOST = 100;

    public static final class Data {
        static final String KEY_ACTION = "Action", KEY_NAME = "Who", KEY_REASON = "Reason";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .append(new KeyedCodec<>(KEY_NAME, Codec.STRING), (d, v) -> d.who = v, d -> d.who).add()
                .append(new KeyedCodec<>(KEY_REASON, Codec.STRING), (d, v) -> d.reason = v, d -> d.reason).add()
                .build();
        /** "close", "send" or "pick:<name>". */
        String action;
        /** The two boxes (only with "send"). */
        String who, reason;

        public Data() {
        }
    }

    private final PlayerRef player;

    private ReportPage(@Nonnull PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
    }

    /** World thread. */
    public static void open(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        IslandMapPage.show(store, ref, new ReportPage(player));
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        cmd.append(PAGE_UI);
        Fr.ui(cmd, player, "#PageTitle.Text", "Report a player", "#NameLabel.Text", "Who", "#ReasonLabel.Text", "What happened",
                "#Close.Text", "Close", "#Send.Text", "Send to the staff");
        cmd.set("#Hint.Text", Fr.text(player, "Only the staff sees it. Pick a player, or type the name of someone who left."));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Close", new EventData().append(Data.KEY_ACTION, "close"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Send", new EventData().append(Data.KEY_ACTION, "send")
                .append(Data.KEY_NAME, "#NameInput.Value").append(Data.KEY_REASON, "#ReasonInput.Value"), false);
        List<String> names = new ArrayList<>();
        for (PlayerRef p : Universe.get().getPlayers()) if (!p.getUuid().equals(player.getUuid())) names.add(p.getUsername());
        names.sort(String.CASE_INSENSITIVE_ORDER);
        for (int i = 0; i < Math.min(names.size(), MOST); i++) {
            String row = "#Rows[" + i + "]";
            cmd.append("#Rows", ROW_UI);
            cmd.set(row + " #Name.Text", names.get(i));
            cmd.set(row + " #Info.Text", Fr.text(player, "Online"));
            cmd.set(row + " #Value.Text", "");
            Clock.gear(cmd, row, true);
            events.addEventBinding(CustomUIEventBindingType.Activating, Clock.key(cmd, row, "#A", Fr.text(player, "Pick"), false),
                    new EventData().append(Data.KEY_ACTION, "pick:" + names.get(i)), false);
        }
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        UICommandBuilder cmd = new UICommandBuilder();
        if (a.equals("close")) {
            close();
            return;
        } else if (a.startsWith("pick:")) {
            cmd.set("#NameInput.Value", a.substring(5));
            cmd.set("#StatusText.Text", "");
        } else if (a.equals("send")) {
            String who = data.who == null ? "" : data.who.strip();
            String answer = who.isEmpty() ? "Pick a player first, or type a name." : Reports.submit(player, who, data.reason == null ? "" : data.reason);
            cmd.set("#StatusText.Text", Fr.text(player, answer));
            if (answer.equals(Reports.SENT_TEXT)) cmd.set("#ReasonInput.Value", "");   // not sent twice by a second press
        } else {
            return;
        }
        sendUpdate(cmd, new UIEventBuilder(), false);
    }
}
