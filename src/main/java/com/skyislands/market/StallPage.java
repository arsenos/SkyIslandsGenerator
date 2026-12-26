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

/**
 * Pull #28: the player's own stall, opened from the market guide. The keys do what /market claim, unclaim, where, list, chest,
 * stock, price, unprice, npc and earnings do, through the same {@link MarketService} methods, so every check there counts.
 */
public final class StallPage extends InteractiveCustomUIPage<StallPage.Data> {

    static final String PAGE_UI = "Pages/SkyIslands/StallPage.ui";
    static final String ROW_UI = "Pages/SkyIslands/StallRow.ui";
    private static final int MOST = 100;

    public static final class Data {
        static final String KEY_ACTION = "Action", KEY_PRICE = "@Price";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .append(new KeyedCodec<>(KEY_PRICE, Codec.STRING), (d, v) -> d.price = v, d -> d.price).add()
                .build();
        /** "close", "guide", "all", "claim", "unclaim", "chest", "npc", "earnings", "price:<item>" or "stop:<item>". */
        String action;
        /** What's typed in the price box (only with "price:"). */
        String price;

        public Data() {
        }
    }

    private final PlayerRef player;
    /** Pull #36: the stall every key of this page works on, wherever the player stands; -1 = not known yet. */
    private int index;
    private String status = "";
    /** "Give up my stall" was pressed once; the second press does it. */
    private boolean sure;

    private StallPage(@Nonnull PlayerRef player, int index) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
        this.index = index;
    }

    /** World thread. The page of the player's own stall with this index. */
    static void open(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, int index) {
        IslandMapPage.show(store, ref, new StallPage(player, index));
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
        cmd.append(PAGE_UI);
        Fr.ui(cmd, player, "#Chest.Text", "Use the chest next to me", "#Npc.Text", "Keeper stands here", "#Earnings.Text", "Collect my money",
                "#PriceLabel.Text", "Price for one item", "#Claim.Text", "Rent the nearest free stall",
                "#Guide.Text", "Market guide", "#All.Text", "All stalls");
        fill(cmd, events, store.getExternalData().getWorld());
    }

    private void fill(UICommandBuilder cmd, UIEventBuilder events, World world) {
        for (String id : new String[]{"guide", "all", "claim", "unclaim", "chest", "npc", "earnings"}) {
            bind(events, "#" + Character.toUpperCase(id.charAt(0)) + id.substring(1), id);
        }
        OpenPages.keys(cmd, events, player);
        cmd.set("#Guide.Visible", !OpenPages.backLeadsTo(this, MarketGuidePage.class));
        MarketService.Stall s = MarketService.own(player, index);
        if (s != null) index = s.index;
        boolean has = s != null;
        for (String id : new String[]{"#Tools", "#PriceBar", "#Unclaim"}) cmd.set(id + ".Visible", has);
        cmd.set("#Claim.Visible", !has && MarketService.mayRent(player));   // Pull #35: no key when there is nothing to rent
        cmd.set("#Unclaim.Text", t(sure ? "Press again to give up" : "Give up my stall"));
        cmd.set("#StatusText.Text", t(status));
        cmd.clear("#Rows");
        // where it is and its chest, in the words of /market where
        List<String> where = MarketService.whereText(player);
        if (!has) {
            cmd.set("#PageTitle.Text", t("My stall"));
            cmd.set("#Hint.Text", t(MarketService.mine(player) == null ? where.getFirst() : "You don't have that stall any more."));
            cmd.set("#ChestText.Text", "");
            return;
        }
        cmd.set("#PageTitle.Text", t("My stall #" + (s.index + 1)));
        int at = 0;
        for (int i = 0; i < where.size(); i++) if (where.get(i).startsWith("Your stall #" + (s.index + 1) + ":")) at = i;
        cmd.set("#Hint.Text", t(where.get(at)));
        cmd.set("#ChestText.Text", t(s.chest == null ? "No chest yet: put one in your stall, stand next to it and press Use the chest next to me."
                : "Put what you sell in your chest, type a price, then press Set price next to the item."));
        long owed = MarketService.owed(player);
        Currency cur = MarketService.currency();
        cmd.set("#MoneyText.Text", owed <= 0 ? "" : t("Waiting for you: " + cur.format(owed)));

        Map<String, Integer> in = MarketService.stock(s, world);
        TreeMap<String, Integer> all = new TreeMap<>();   // item -> how many, -1 when the chest can't be read from here
        for (String item : s.prices.keySet()) all.put(item, in == null ? -1 : 0);
        if (in != null) all.putAll(in);
        if (s.chest != null && in == null && status.isEmpty()) {
            cmd.set("#StatusText.Text", t("Your stall chest can't be read from here. Go to your stall and try again."));
        }
        int i = 0;
        for (Map.Entry<String, Integer> e : all.entrySet()) {
            if (i >= MOST) break;
            String item = e.getKey(), row = "#Rows[" + i++ + "]";
            Long price = s.prices.get(item);
            cmd.append("#Rows", ROW_UI);
            Fr.ui(cmd, player, row + " #SetPrice.Text", "Set price", row + " #Stop.Text", "Stop selling");
            cmd.set(row + " #Icon.ItemId", Clock.item(item));
            cmd.set(row + " #Name.Text", Clock.name(player, item, MarketService.pretty(item)));
            cmd.set(row + " #Stock.Text", e.getValue() < 0 ? "?" : e.getValue() == 0 ? t("Sold out") : "x" + e.getValue());
            cmd.set(row + " #Price.Text", price == null ? t("Not for sale") : t(cur.format(price)));
            cmd.set(row + " #Stop.Visible", price != null);
            events.addEventBinding(CustomUIEventBindingType.Activating, row + " #SetPrice", new EventData()
                    .append(Data.KEY_ACTION, "price:" + item).append(Data.KEY_PRICE, "#PriceInput.Value"), false);
            if (price != null) bind(events, row + " #Stop", "stop:" + item);
        }
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        World world = store.getExternalData().getWorld();
        if (OpenPages.nav(player, this, a)) return;
        boolean was = sure;
        sure = false;
        switch (a) {
            case "guide" -> {
                MarketGuidePage.open(player, ref, store, -1);
                return;
            }
            case "all" -> {
                OpenPages.run(player, player, this, "market list");
                return;
            }
            case "claim" -> {
                index = -1;
                status = MarketService.claim(player, world);
            }
            case "chest" -> status = MarketService.setChest(player, world, index);
            case "npc" -> status = MarketService.setNpcSpot(player, index);
            case "earnings" -> status = MarketService.earnings(player);
            case "unclaim" -> {
                sure = !was;
                status = sure ? "Your stall and its prices go. Press the red button again if you are sure." : MarketService.unclaim(player, world, index);
                if (!sure && MarketService.own(player, index) == null) {   // it's gone: back to the stalls that are left
                    StallsPage.openMineAfter(player, ref, store, status);
                    return;
                }
            }
            default -> {
                if (a.startsWith("price:")) {
                    int price = price(data.price);
                    status = price < 0 ? "Type a price first: a whole number, like 25." : MarketService.setPrice(player, world, a.substring(6), price, index);
                } else if (a.startsWith("stop:")) {
                    status = MarketService.removePrice(player, world, a.substring(5), index);
                } else {
                    return;
                }
            }
        }
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        fill(cmd, events, world);
        sendUpdate(cmd, events, false);
    }

    /** The typed price, or -1 when it isn't a whole number. "1 000" is fine; the market's own limits are checked by the market. */
    static int price(String typed) {
        String n = typed == null ? "" : typed.replaceAll("[\\s\\u00a0\\u202f]", "");
        return n.matches("\\d{1,9}") ? Integer.parseInt(n) : -1;
    }
}
