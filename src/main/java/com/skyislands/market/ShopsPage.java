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
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.social.Fr;
import com.skyislands.social.Lang;
import com.skyislands.ui.Clock;
import com.skyislands.ui.IslandMapPage;
import com.skyislands.ui.OpenPages;

import javax.annotation.Nonnull;
import java.util.List;

/** Job 98: the ten shops of the Sky Market (/market shops): first the shops, then the shelf of one, with a key to buy and a key to sell. World thread only. */
final class ShopsPage extends InteractiveCustomUIPage<ShopsPage.Data> implements OpenPages.Steps {
    private static final String UI = "Pages/SkyIslands/";

    /** What the client sends back. */
    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        /** "go", "shop:<id>", "buy:<price>:<item>" or "sell:<price>:<item>". */
        String action;

        public Data() {
        }
    }

    private final PlayerRef player;
    /** The shop on the page, "" = all ten. */
    private String at = "";
    private String status = "";

    private ShopsPage(@Nonnull PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
    }

    static void open(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        MarketService.refreshBalance(player.getUuid());
        IslandMapPage.show(store, ref, new ShopsPage(player));
    }

    @Nonnull
    @Override
    public String step() {
        return at;
    }

    @Override
    public void goTo(@Nonnull String step, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        at = step;
        status = "";
        refresh(ref, store);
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
        cmd.append(UI + "ShopsPage.ui");
        Fr.ui(cmd, player, "#ColItem.Text", "On the shelf", "#ColStock.Text", "You have", "#ColBuy.Text", "You buy", "#ColSell.Text", "You sell", "#Go.Text", "Go to the Sky Market");
        fill(cmd, events, ref, store);
    }

    private void fill(UICommandBuilder cmd, UIEventBuilder events, Ref<EntityStore> ref, Store<EntityStore> store) {
        World world = store.getExternalData().getWorld();
        Currency cur = MarketService.currency();
        SkyShops all = MarketService.shops();
        boolean fr = Lang.FR.equals(Lang.of(player)), here = MarketService.atMarket(player, world), open = cur.enabled();
        SkyShops.Shop shop = all == null ? null : all.shop(at);
        long bal = MarketService.cachedBalance(player.getUuid());
        cmd.set("#PageTitle.Text", shop == null ? t("The ten shops") : shop.name(fr));
        cmd.set("#Hint.Text", shop == null ? t("Each one sells its own things, and buys some of yours.") : shop.line(fr));
        cmd.set("#Money.Text", !open ? t("Buying opens soon.") : bal < 0 ? "" : t("Your balance: " + cur.format(bal)));
        int left = MarketService.shopCoinsLeft(player.getUuid());
        cmd.set("#StatusText.Text", t(!status.isEmpty() ? status : all == null || all.shops.isEmpty() ? "The shops are closed right now." : !here ? "Go to the Sky Market to buy and sell."
                : shop == null ? "" : "The shops still pay you up to " + cur.format(left) + " today."));
        cmd.set("#Go.Visible", !here);
        cmd.set("#Columns.Visible", shop != null);
        cmd.set("#Shops.Visible", shop == null);
        cmd.set("#Rows.Visible", shop != null);
        OpenPages.keys(cmd, events, player);
        bind(events, "#Go", "go");
        cmd.clear("#ShopsLeft");
        cmd.clear("#ShopsRight");
        cmd.clear("#Rows");
        if (shop == null) {
            List<SkyShops.Shop> list = all == null ? List.of() : all.shops;
            for (int i = 0; i < list.size(); i++) {
                SkyShops.Shop s = list.get(i);
                String side = i % 2 == 0 ? "#ShopsLeft" : "#ShopsRight", row = side + "[" + i / 2 + "]";
                cmd.append(side, UI + "ShopCard.ui");
                cmd.set(row + " #Name.Text", s.name(fr));
                cmd.set(row + " #Line.Text", s.line(fr));
                cmd.set(row + " #Icon.ItemId", Clock.item(s.icon()));
                cmd.set(row + " #Look.Text", t("Look inside"));
                bind(events, row + " #Look", "shop:" + s.id());
            }
            return;
        }
        int i = 0;
        for (SkyShops.Good g : shop.goods()) {
            if (!MarketService.itemExists(g.item())) continue;   // an update of the game took it away
            String row = "#Rows[" + i++ + "]";
            int have = MarketService.inBag(ref, g.item());
            cmd.append("#Rows", UI + "ShopRow.ui");
            cmd.set(row + " #Name.Text", (g.amount() == 1 ? "" : g.amount() + " x ") + Clock.name(player, g.item(), MarketService.pretty(g.item())));
            cmd.set(row + " #Icon.ItemId", Clock.item(g.item()));
            cmd.set(row + " #Stock.Text", have == 0 ? "" : String.valueOf(have));
            cmd.set(row + " #Buy.Visible", g.buy() > 0);
            cmd.set(row + " #Sell.Visible", g.sell() > 0);
            if (g.buy() > 0) {
                cmd.set(row + " #Buy.Text", t(cur.format(g.buy())));
                cmd.set(row + " #Buy.Disabled", !open || !here);
                if (open && here) bind(events, row + " #Buy", "buy:" + g.buy() + ":" + g.item());
            }
            if (g.sell() > 0) {
                boolean can = open && here && have >= g.amount() && left >= g.sell();
                cmd.set(row + " #Sell.Text", "+ " + t(cur.format(g.sell())));
                cmd.set(row + " #Sell.Disabled", !can);
                if (can) bind(events, row + " #Sell", "sell:" + g.sell() + ":" + g.item());
            }
        }
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        if (OpenPages.nav(player, this, a)) return;
        if (a.equals("go")) {
            OpenPages.run(player, player, this, "island market");
            return;
        }
        SkyShops all = MarketService.shops();
        if (all == null) return;
        if (a.startsWith("shop:") && all.shop(a.substring(5)) != null) {
            String was = at;
            at = a.substring(5);
            status = "";
            OpenPages.stepped(this, was);
            refresh(ref, store);
            return;
        }
        String[] deal = a.split(":", 3);
        SkyShops.Shop shop = all.shop(at);
        SkyShops.Good g = deal.length == 3 && shop != null ? shop.good(deal[2]) : null;
        if (g == null || !deal[1].matches("\\d{1,9}")) return;
        World world = store.getExternalData().getWorld();
        long shown = Long.parseLong(deal[1]);
        if (deal[0].equals("sell")) status = MarketService.sellGood(player, ref, world, g, shown);
        else if (deal[0].equals("buy")) status = MarketService.buyGood(player, ref, world, g, shown, msg -> {
            status = msg;
            if (OpenPages.isOpen(player, this)) refresh(ref, store);
            else if (player.isValid()) player.sendMessage(Fr.raw(player, MarketService.PREFIX + msg));
        });
        else return;
        refresh(ref, store);
    }

    /** World thread, and only while the page is open. */
    private void refresh(Ref<EntityStore> ref, Store<EntityStore> store) {
        if (!ref.isValid()) return;
        try {
            UICommandBuilder cmd = new UICommandBuilder();
            UIEventBuilder events = new UIEventBuilder();
            fill(cmd, events, ref, store);
            sendUpdate(cmd, events, false);
        } catch (RuntimeException ignored) {
            // the page was closed before the answer came
        }
    }
}
