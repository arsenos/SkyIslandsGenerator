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
import com.skyislands.eggs.AnimalEggs;
import com.skyislands.social.Fr;
import com.skyislands.ui.Clock;
import com.skyislands.ui.IslandMapPage;
import com.skyislands.ui.OpenPages;

import javax.annotation.Nonnull;
import java.util.List;

/**
 * Pull #38: the market's egg shop (/market eggs): one row per animal, with its price and how many of its eggs you carry. The
 * server sells them, so they never run out and the coins leave the game. Prices: eggPrices in market-config.json. World thread only.
 */
final class EggShopPage extends InteractiveCustomUIPage<EggShopPage.Data> {
    private static final String UI = "Pages/SkyIslands/";

    /** What the client sends back. */
    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        /** "go" or "buy:<price>:<animal>". */
        String action;

        public Data() {
        }
    }

    private final PlayerRef player;
    private String status = "";

    private EggShopPage(@Nonnull PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
    }

    static void open(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        MarketService.refreshBalance(player.getUuid());
        IslandMapPage.show(store, ref, new EggShopPage(player));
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
        cmd.append(UI + "EggShopPage.ui");
        Fr.ui(cmd, player, "#PageTitle.Text", "Animal eggs", "#ColItem.Text", "Egg", "#ColPrice.Text", "Price each", "#ColStock.Text", "You have",
                "#Go.Text", "Go to the Sky Market");
        fill(cmd, events, ref, store);
    }

    private void fill(UICommandBuilder cmd, UIEventBuilder events, Ref<EntityStore> ref, Store<EntityStore> store) {
        World world = store.getExternalData().getWorld();
        Currency cur = MarketService.currency();
        boolean here = MarketService.atMarket(player, world), open = cur.enabled();
        List<AnimalEggs.Egg> eggs = AnimalEggs.onSale().stream().filter(e -> MarketService.eggPrice(e) > 0)
                .sorted(java.util.Comparator.comparingLong(MarketService::eggPrice)).toList();
        long bal = MarketService.cachedBalance(player.getUuid());
        cmd.set("#Hint.Text", t("Right click with an egg on your island, and the animal comes out."));
        cmd.set("#Money.Text", !open ? t("Buying opens soon.") : bal < 0 ? "" : t("Your balance: " + cur.format(bal)));
        cmd.set("#StatusText.Text", t(!status.isEmpty() ? status : here ? "" : "Go to the Sky Market to buy an egg."));
        cmd.set("#Go.Visible", !here);
        cmd.set("#EmptyText.Visible", eggs.isEmpty());
        cmd.set("#EmptyText.Text", t("There are no eggs for sale right now."));
        OpenPages.keys(cmd, events, player);
        bind(events, "#Go", "go");
        cmd.clear("#Rows");
        for (int i = 0; i < eggs.size(); i++) {
            AnimalEggs.Egg e = eggs.get(i);
            long price = MarketService.eggPrice(e);
            int have = AnimalEggs.have(ref, e);
            String row = "#Rows[" + i + "]";
            cmd.append("#Rows", UI + "MarketOfferRow.ui");
            cmd.set(row + " #Name.Text", Clock.name(player, e.item(), MarketService.pretty(e.item())));
            cmd.set(row + " #Icon.ItemId", Clock.item(e.item()));
            cmd.set(row + " #Price.Text", t(cur.format(price)));
            cmd.set(row + " #Stock.Text", have == 0 ? "" : String.valueOf(have));
            cmd.set(row + " #Buy.Text", t(open ? "Buy 1" : "Buying opens soon"));
            cmd.set(row + " #Buy.Disabled", !open || !here);
            if (open && here) bind(events, row + " #Buy", "buy:" + price + ":" + e.name());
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
        String[] buy = a.split(":", 3);
        if (buy.length != 3 || !buy[0].equals("buy") || !buy[1].matches("\\d{1,9}")) return;
        for (AnimalEggs.Egg e : AnimalEggs.onSale()) {
            if (!e.name().equals(buy[2])) continue;
            status = MarketService.buyEgg(player, ref, store.getExternalData().getWorld(), e, Long.parseLong(buy[1]), msg -> {
                status = msg;
                if (OpenPages.isOpen(player, this)) refresh(ref, store);
                else if (player.isValid()) player.sendMessage(Fr.raw(player, MarketService.PREFIX + msg));
            });
            refresh(ref, store);
            return;
        }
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
