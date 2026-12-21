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
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.vote.VoteService;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** /island list: every built island with Visit and Vote buttons and this week's vote counts. */
public final class IslandListPage extends InteractiveCustomUIPage<IslandListPage.Data> {
    static final String PAGE_UI = "Pages/SkyIslands/IslandListPage.ui";
    static final String ROW_UI = "Pages/SkyIslands/IslandListRow.ui";
    static final int PER_PAGE = 12;

    /** What the client sends back. */
    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        /** "close", "prev", "next", "visit:<id>", "vote:<id>". */
        String action;

        public Data() {
        }
    }

    private final IslandService service;
    private final PlayerRef player;
    private int page;
    private String status = "";

    private IslandListPage(@Nonnull IslandService service, @Nonnull PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.service = service;
        this.player = player;
    }

    public static void open(@Nonnull IslandService service, @Nonnull PlayerRef player,
                            @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        IslandMapPage.show(store, ref, new IslandListPage(service, player));
    }

    private List<IslandPlot> islands() {
        List<IslandPlot> out = new ArrayList<>();
        for (IslandPlot p : service.registry().allPlots()) {
            if (p.isStarter() || !p.built() || com.skyislands.grid.Realms.shared(p) || !com.skyislands.grid.Realms.current(p)) continue;
            out.add(p);
        }
        out.sort(Comparator.comparingInt((IslandPlot p) -> -VoteService.votesFor(p.id()))
                .thenComparing(p -> p.ownerName().toLowerCase(Locale.ROOT))
                .thenComparingLong(IslandPlot::createdAtMillis));
        return out;
    }

    private static String nice(Object e) {
        if (e == null) return "";
        String s = e.toString().toLowerCase(Locale.ROOT).replace('_', ' ');
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        cmd.append(PAGE_UI);
        fill(cmd, events);
    }

    private void fill(UICommandBuilder cmd, UIEventBuilder events) {
        List<IslandPlot> all = islands();
        int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
        page = Math.clamp(page, 0, pages - 1);
        String me = String.valueOf(player.getUuid());
        String mine = VoteService.votedPlotId(me);
        cmd.set("#WeekLabel.Text", "Vote week " + VoteService.week() + ": one vote per player, change it any time. "
                + all.size() + " island(s).");
        String last = VoteService.lastWinnerText();
        cmd.set("#WinnerLabel.Text", last == null ? "No winner yet: the first trophy goes to this week's favourite." : "Trophy: " + last);
        cmd.set("#PageLabel.Text", "Page " + (page + 1) + " / " + pages);
        cmd.set("#StatusText.Text", status);
        cmd.clear("#Rows");
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Close",
                new EventData().append(Data.KEY_ACTION, "close"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Prev",
                new EventData().append(Data.KEY_ACTION, "prev"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Next",
                new EventData().append(Data.KEY_ACTION, "next"), false);

        int from = page * PER_PAGE;
        for (int i = 0; i < PER_PAGE && from + i < all.size(); i++) {
            IslandPlot p = all.get(from + i);
            String row = "#Rows[" + i + "]";
            cmd.append("#Rows", ROW_UI);
            int votes = VoteService.votesFor(p.id());
            boolean own = p.ownerUuid().equals(me);
            boolean votedHere = p.id().equals(mine);
            cmd.set(row + " #Name.Text", p.ownerName() + "'s island #" + Math.max(1, VoteService.numberOf(p))
                    + (votedHere ? "  (your vote)" : ""));
            cmd.set(row + " #Info.Text", nice(p.primaryBiome()) + ", " + p.islandWidth() + " wide");
            cmd.set(row + " #Votes.Text", String.valueOf(votes));
            cmd.set(row + " #Vote.Visible", !own && !votedHere);
            events.addEventBinding(CustomUIEventBindingType.Activating, row + " #Visit",
                    new EventData().append(Data.KEY_ACTION, "visit:" + p.id()), false);
            events.addEventBinding(CustomUIEventBindingType.Activating, row + " #Vote",
                    new EventData().append(Data.KEY_ACTION, "vote:" + p.id()), false);
        }
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        if (a.equals("close")) {
            close();
            return;
        }
        if (a.equals("prev")) page--;
        else if (a.equals("next")) page++;
        else if (a.startsWith("visit:")) {
            IslandPlot p = service.registry().findById(a.substring(6)).orElse(null);
            if (p != null && p.built()) {
                close();
                service.teleportToIsland(player, p);
                return;
            }
            status = "That island is gone.";
        } else if (a.startsWith("vote:")) {
            IslandPlot p = service.registry().findById(a.substring(5)).orElse(null);
            if (p == null) {
                status = "That island is gone.";
            } else {
                String refusal = VoteService.castVote(String.valueOf(player.getUuid()), p);
                status = refusal != null ? refusal : "Your vote this week goes to " + p.ownerName() + "'s island.";
            }
        }
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        fill(cmd, events);
        sendUpdate(cmd, events, false);
    }
}
