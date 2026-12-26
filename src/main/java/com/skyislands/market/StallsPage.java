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

/** Pull #31: every rented stall as a small stall with a striped roof (/market list). World thread only. */
final class StallsPage extends InteractiveCustomUIPage<StallsPage.Data> {
    private static final String UI = "Pages/SkyIslands/";
    private static final int ACROSS = 3, MOST = 60;

    /** What the client sends back. */
    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        /** "rent", "mine", "go", "view:<index>", "there:<index>". */
        String action;
    }

    private final PlayerRef player;
    private boolean gone;

    private StallsPage(PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
    }

    static void open(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        IslandMapPage.show(store, ref, new StallsPage(player));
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
        List<MarketService.Stall> all = MarketService.allStalls();
        int count = g == null ? 0 : g.count();
        cmd.set("#PageTitle.Text", t("Market stalls"));
        cmd.set("#Count.Text", t(all.size() + " of " + count + " stalls rented"));
        cmd.set("#Empty.Text", t("No stall is rented yet. Be the first to sell something!"));
        cmd.set("#Empty.Visible", all.isEmpty());
        cmd.set("#Go.Text", t("Go to the market"));
        cmd.set("#Mine.Text", t("My stall"));
        cmd.set("#Rent.Text", t("Rent a stall"));
        boolean mine = MarketService.mine(player) != null;
        cmd.set("#Mine.Visible", mine);
        cmd.set("#Rent.Visible", !mine && all.size() < count);
        OpenPages.keys(cmd, events, player);
        bind(events, "#Go", "go");
        bind(events, "#Mine", "mine");
        bind(events, "#Rent", "rent");
        double[] here = MarketService.position(player);
        for (int i = 0; i < Math.min(MOST, all.size()); i++) {
            if (i % ACROSS == 0) cmd.append("#Rows", UI + "StallsLine.ui");
            String line = "#Rows[" + i / ACROSS + "]", at = line + "[" + i % ACROSS + "]";
            cmd.append(line, UI + "StallCard.ui");
            stall(cmd, at, all.get(i), g, here);
            bind(events, at + " #View", "view:" + all.get(i).index);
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
            cmd.set(at + " #Price" + n + ".Text", MarketService.currency().format(e.getValue()));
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
        } else if (a.startsWith("there:")) {
            if (MarketService.stall(index) == null) return;
            gone = true;
            OpenPages.close(player, this);
            MarketService.goTo(player, index);
        } else if (a.equals("mine")) {
            gone = true;
            StallPage.open(player, ref, store);
        } else {
            String command = switch (a) {
                case "go" -> "island market";
                case "rent" -> "market claim";
                default -> null;
            };
            if (command == null) return;
            gone = true;
            OpenPages.run(player, player, this, command);
        }
    }
}
