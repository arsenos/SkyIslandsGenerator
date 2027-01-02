package com.skyislands.market;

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
import com.hypixel.hytale.server.core.universe.world.World;
import com.skyislands.social.Fr;
import com.skyislands.ui.Clock;
import com.skyislands.ui.IslandMapPage;
import com.skyislands.ui.OpenPages;
import javax.annotation.Nonnull;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import com.skyislands.cards.Cards;
import com.skyislands.ui.Clock;
import com.skyislands.util.Where;
import java.util.Map;

/**
 * Pull #31: every rented stall as a small stall with a striped roof (/market list). Pull #36: {@link Mine}, the same page with
 * only the player's own stalls, where they pick one. World thread only.
 */
public class StallsPage extends InteractiveCustomUIPage<StallsPage.Data> {
    private static final String UI = "Pages/SkyIslands/";
    private static final int ACROSS = 3, MOST = 60;

    /** What the client sends back. */
    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        /** "rent", "mine", "all", "go", "eggs", "view:<index>", "items:<index>", "there:<index>". */
        String action;
    }

    /** A class of its own, so Back sees two pages. */
    private static final class Mine extends StallsPage {
        private Mine(PlayerRef player, String status) {
            super(player, status);
        }
    }

    private final PlayerRef player;
    private final String status;
    private boolean gone;

    private StallsPage(PlayerRef player, String status) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
        this.status = status;
    }

    /** World thread: My stalls. */
    public static void openMine(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        IslandMapPage.show(store, ref, new Mine(player, ""));
    }

    /** World thread: My stalls instead of the page of a stall that was given up, so Back never leads there. */
    static void openMineAfter(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull String status) {
        OpenPages.showBefore(store, ref, new Mine(player, status));
    }

    static void open(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        IslandMapPage.show(store, ref, new StallsPage(player, ""));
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
        cmd.append(UI + "StallsPage.ui");
        World world = store.getExternalData().getWorld();
        StallGrid g = MarketService.ensureGrid();
        boolean own = this instanceof Mine;
        List<MarketService.Stall> all = own ? MarketService.stallsOf(player.getUuid().toString()) : MarketService.allStalls();
        int count = g == null ? 0 : g.count();
        long owed = own ? MarketService.owed(player) : 0;
        cmd.set("#PageTitle.Text", t(own ? "My stalls" : "Market stalls"));
        cmd.set("#Count.Text", t(!own ? all.size() + " of " + count + " stalls rented" : owed > 0 ? "Waiting for you: " + MarketService.currency().format(owed) : "No money is waiting for you"));
        cmd.set("#Empty.Text", t(own ? "You have no stall yet. Rent one and sell your things, even while you are away." : "No stall is rented yet. Be the first to sell something!"));
        cmd.set("#Status.Text", t(status));
        cmd.set("#Status.Visible", !status.isEmpty());
        cmd.set("#Empty.Visible", all.isEmpty());
        cmd.set("#Go.Text", t("Go to the Sky Market"));
        boolean mine = MarketService.mine(player) != null;
        cmd.set("#Mine.Text", t(own ? "All stalls" : "My stall"));
        cmd.set("#Rent.Text", t(mine ? "Rent another stall" : "Rent a stall"));
        cmd.set("#Mine.Visible", own || mine);
        cmd.set("#Rent.Visible", MarketService.mayRent(player));
        OpenPages.keys(cmd, events, player);
        bind(events, "#Go", "go");
        bind(events, "#Mine", own ? "all" : "mine");
        bind(events, "#Rent", "rent");
        cmd.set("#Eggs.Text", t("Animal eggs"));   // Pull #38
        bind(events, "#Eggs", "eggs");
        cmd.set("#Shops.Text", t("The ten shops"));   // job 98
        bind(events, "#Shops", "shops");
        double[] here = MarketService.position(player);
        for (int i = 0; i < Math.min(MOST, all.size()); i++) {
            if (i % ACROSS == 0) cmd.append("#Rows", UI + "StallsLine.ui");
            String line = "#Rows[" + i / ACROSS + "]", at = line + "[" + i % ACROSS + "]";
            cmd.append(line, UI + "StallCard.ui");
            stall(cmd, at, all.get(i), g, here);
            if (own) {
                cmd.set(at + " #Owner.Text", t("Stall #" + (all.get(i).index + 1)));
                cmd.set(at + " #View.Text", t("My items"));
            }
            bind(events, at + " #View", (own ? "items:" : "view:") + all.get(i).index);
            bind(events, at + " #GoThere", "there:" + all.get(i).index);
            Cards.showFace(player, all.get(i).owner, picture -> world.execute(() -> {
                if (gone || !player.isValid() || !OpenPages.isOpen(player, this)) return;
                UICommandBuilder up = new UICommandBuilder();
                up.set(at + " #Face.Background", picture);
                up.set(at + " #Nobody.Visible", false);
                sendUpdate(up, new UIEventBuilder(), false);
            }));
        }
    }

    private void stall(UICommandBuilder cmd, String at, MarketService.Stall s, StallGrid g, double[] here) {
        cmd.set(at + " #RoofMine.Visible", s.owner.equals(player.getUuid().toString()));
        cmd.set(at + " #Owner.Text", s.ownerName);
        cmd.set(at + " #View.Text", t("View"));
        cmd.set(at + " #GoThere.Text", t("Go there"));
        cmd.set(at + " #Nothing.Visible", s.prices.isEmpty());
        cmd.set(at + " #NothingText.Text", t("Nothing for sale"));
        int n = 0;
        for (Map.Entry<String, Long> e : s.prices.entrySet()) {
            if (n == 3) break;
            String good = at + " #Good" + n;
            cmd.set(good + ".Visible", true);
            cmd.set(at + " #Icon" + n + ".ItemId", Clock.item(e.getKey()));
            cmd.set(at + " #GoodName" + n + ".Text", Clock.name(player, e.getKey(), MarketService.pretty(e.getKey())));
            cmd.set(at + " #Price" + n + ".Text", t(MarketService.currency().format(e.getValue())));
            n++;
        }
        cmd.set(at + " #More.Text", s.prices.size() > 3 ? t("+" + (s.prices.size() - 3) + " more") : "");
        double[] c = g == null ? null : g.centre(s.index);
        cmd.set(at + " #Far.Text", c == null || here == null ? "" : t(Where.of(here[0], here[2], c[0], c[1])));
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        if (gone || data.action == null) return;
        if (OpenPages.nav(player, this, data.action)) {
            gone = true;
            return;
        }
        String a = data.action;
        int index = -1;
        try {
            if (a.indexOf(':') > 0) index = Integer.parseInt(a.substring(a.indexOf(':') + 1));
        } catch (NumberFormatException e) {
            return;
        }
        if (a.startsWith("view:")) {
            gone = true;
            MarketShopPage.open(player, store.getExternalData().getWorld(), index);
        } else if (a.startsWith("items:")) {
            if (index < 0 || MarketService.own(player, index) == null) return;
            gone = true;
            StallPage.open(player, ref, store, index);
        } else if (a.startsWith("there:")) {
            if (MarketService.stall(index) == null) return;
            gone = true;
            OpenPages.close(player, this);
            MarketService.goTo(player, index);
        } else if (a.equals("mine")) {
            gone = true;
            openMine(player, ref, store);
        } else if (a.equals("all")) {
            gone = true;
            open(player, ref, store);
        } else if (a.equals("eggs")) {
            gone = true;
            EggShopPage.open(player, ref, store);
        } else if (a.equals("shops")) {
            gone = true;
            ShopsPage.open(player, ref, store);
        } else if (a.equals("rent")) {   // Pull #36: the answer stands on the page, with the new stall in it
            gone = true;
            IslandMapPage.show(store, ref, new Mine(player, MarketService.claim(player, store.getExternalData().getWorld())));
        } else {
            String command = switch (a) {
                case "go" -> "island market";
                default -> null;
            };
            if (command == null) return;
            gone = true;
            OpenPages.run(player, player, this, command);
        }
    }
}
