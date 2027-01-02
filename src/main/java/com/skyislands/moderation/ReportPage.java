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
import com.skyislands.checklist.BugReports;
import com.skyislands.social.Fr;
import com.skyislands.ui.Clock;
import com.skyislands.ui.IslandMapPage;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;

/** Pull #28: /report as a page, from the menu's Help group: pick who (or type the name), write what happened, send. Pull #38: a second tab for a bug. */
public final class ReportPage extends InteractiveCustomUIPage<ReportPage.Data> implements com.skyislands.ui.OpenPages.Steps {

    static final String PAGE_UI = "Pages/SkyIslands/ReportPage.ui";
    static final String ROW_UI = "Pages/SkyIslands/IslandSettingsRow.ui";
    private static final int MOST = 100;

    public static final class Data {
        static final String KEY_ACTION = "Action", KEY_NAME = "@Who", KEY_REASON = "@Reason", KEY_EXPECTED = "@Expected", KEY_AGAIN = "@Again";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .append(new KeyedCodec<>(KEY_NAME, Codec.STRING), (d, v) -> d.who = v, d -> d.who).add()
                .append(new KeyedCodec<>(KEY_REASON, Codec.STRING), (d, v) -> d.reason = v, d -> d.reason).add()
                .append(new KeyedCodec<>(KEY_EXPECTED, Codec.STRING), (d, v) -> d.expected = v, d -> d.expected).add()
                .append(new KeyedCodec<>(KEY_AGAIN, Codec.STRING), (d, v) -> d.again = v, d -> d.again).add()
                .build();
        /** "send" (a player), "bug" (a bug), "tab:player", "tab:bug" or "pick:<name>". */
        String action;
        /** The boxes (only with "send" and "bug"). */
        String who, reason, expected, again;

        public Data() {
        }
    }

    private final PlayerRef player;
    /** The tab: a bug, or a player. */
    private boolean bug;
    /** BUG-004: the report this page started in the Testing Checklist, until it is sent; else null. */
    private String testId;

    private ReportPage(@Nonnull PlayerRef player, boolean bug) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
        this.bug = bug;
    }

    /** World thread: on the tab for a bug (/bug and the bug key). What the game shows now is saved first, before the page is on the screen. */
    public static void openBug(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        ReportPage page = new ReportPage(player, true);
        page.testId = BugReports.start(player, ref, store);
        IslandMapPage.show(store, ref, page);
    }

    @Override
    public String step() {
        return String.valueOf(bug);
    }

    @Override
    public void goTo(@Nonnull String step, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        bug = Boolean.parseBoolean(step);
        UICommandBuilder cmd = new UICommandBuilder();
        tab(cmd);
        sendUpdate(cmd, new UIEventBuilder(), false);
    }

    /** Shows the picked tab. What was typed on the other one stays in its boxes. */
    private void tab(UICommandBuilder cmd) {
        Clock.tab(cmd, "#TabPlayer", Fr.text(player, "A player"), !bug);
        Clock.tab(cmd, "#TabBug", Fr.text(player, "A bug"), bug);
        cmd.set("#Player.Visible", !bug);
        cmd.set("#Bug.Visible", bug);
        cmd.set("#StatusText.Text", "");
        cmd.set("#Hint.Text", Fr.text(player, bug && testId != null ? "Your bug report is started. Where you are, what you hold and what you look at are saved. Now say what happened."
                : bug ? "Something in the game is broken? Tell us. Where you stand and the time go along by themselves."
                : "Only the staff sees it. Pick a player, or type the name of someone who left."));
        cmd.set("#Send.Visible", !bug);
        cmd.set("#SendBug.Visible", bug);
    }

    /** World thread. */
    public static void open(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        IslandMapPage.show(store, ref, new ReportPage(player, false));
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        cmd.append(PAGE_UI);
        Fr.ui(cmd, player, "#PageTitle.Text", "Report a problem", "#WhatLabel.Text", "What happened", "#ExpectedLabel.Text", "What you expected (optional)",
                "#AgainLabel.Text", "How to make it happen again (optional)", "#NameLabel.Text", "Who", "#ReasonLabel.Text", "What happened", "#Send.Text", "Send to the staff", "#SendBug.Text", "Send to the staff");
        tab(cmd);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Send", new EventData().append(Data.KEY_ACTION, "send")
                .append(Data.KEY_NAME, "#NameInput.Value").append(Data.KEY_REASON, "#ReasonInput.Value"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#SendBug", new EventData().append(Data.KEY_ACTION, "bug").append(Data.KEY_REASON, "#WhatInput.Value")
                .append(Data.KEY_EXPECTED, "#ExpectedInput.Value").append(Data.KEY_AGAIN, "#AgainInput.Value"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#TabPlayer", new EventData().append(Data.KEY_ACTION, "tab:player"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#TabBug", new EventData().append(Data.KEY_ACTION, "tab:bug"), false);
        com.skyislands.ui.OpenPages.keys(cmd, events, player);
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
        if (com.skyislands.ui.OpenPages.nav(player, this, a)) return;
        if (a.startsWith("tab:")) {
            String was = step();
            if (a.equals("tab:bug") && !bug && testId == null) testId = BugReports.start(player, ref, store);
            goTo(String.valueOf(a.equals("tab:bug")), ref, store);
            com.skyislands.ui.OpenPages.stepped(this, was);
            return;
        }
        if (a.equals("bug")) {
            String answer = Reports.submitBug(player, data.reason == null ? "" : data.reason, data.expected == null ? "" : data.expected, data.again == null ? "" : data.again, testId);
            if (answer.equals(Reports.BUG_SENT_TEXT)) {
                testId = null;   // another one from the same page is a new report
                tab(cmd);
                for (String box : new String[]{"#WhatInput", "#ExpectedInput", "#AgainInput"}) cmd.set(box + ".Value", "");
            }
            cmd.set("#StatusText.Text", Fr.text(player, answer));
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
