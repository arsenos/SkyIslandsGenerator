package com.skyislands.market;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.ui.IslandMapPage;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A stall's shop: the owner's offers (item, price each, how many are in the stall chest) with a Buy button
 * per row. With the currency switched off every Buy button reads "Buying opens soon" and does nothing.
 * Opened by using a stall chest (non-owners) or /market shop [number]. World thread only.
 */
final class MarketShopPage extends InteractiveCustomUIPage<MarketShopPage.Data> implements com.skyislands.ui.OpenPages.Steps {
    static final String PAGE_UI = "Pages/SkyIslands/MarketShopPage.ui";
    static final String ROW_UI = "Pages/SkyIslands/MarketOfferRow.ui";
    static final int PER_PAGE = 10;

    /** What the client sends back. */
    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        /** "close", "prev", "next", "buy:<price>:<item id>". */
        String action;

        public Data() {
        }
    }

    private final PlayerRef player;
    private final int stallIndex;
    private int page;
    private String status = "";

    private MarketShopPage(@Nonnull PlayerRef player, int stallIndex) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
        this.stallIndex = stallIndex;
    }

    /** World thread of {@code world} (the player's world). */
    static void open(@Nonnull PlayerRef player, @Nonnull World world, int stallIndex) {
        if (MarketService.stall(stallIndex) == null) {
            player.sendMessage(com.skyislands.social.Fr.raw(player, MarketService.PREFIX + "Stall #" + (stallIndex + 1) + " is free: nothing for sale there."));
            return;
        }
        Ref<EntityStore> ref = player.getReference();
        if (ref == null || !ref.isValid()) return;
        MarketService.refreshBalance(player.getUuid());   // Pull #22: read in the background, shown on the next refresh
        IslandMapPage.show(world.getEntityStore().getStore(), ref, new MarketShopPage(player, stallIndex));
    }

    /** One row: item, price, stock (-1 unknown). */
    private record Offer(String item, long price, int stock) {
    }

    private List<Offer> offers(@Nullable MarketService.Stall s, World world) {
        List<Offer> out = new ArrayList<>();
        if (s == null) return out;
        Map<String, Integer> in = MarketService.stock(s, world);
        for (var e : s.prices.entrySet()) {
            int stock = in == null ? -1 : in.getOrDefault(e.getKey(), 0);
            out.add(new Offer(e.getKey(), e.getValue(), stock));
        }
        out.sort((a, b) -> {
            boolean ao = a.stock == 0, bo = b.stock == 0;   // sold out last
            if (ao != bo) return ao ? 1 : -1;
            return MarketService.pretty(a.item).compareToIgnoreCase(MarketService.pretty(b.item));
        });
        return out;
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        cmd.append(PAGE_UI);
        com.skyislands.social.Fr.ui(cmd, player, "#Guide.Text", "How it works");   // Pull #21
        fill(cmd, events, store);
    }

    @Override
    public String step() {
        return String.valueOf(page);
    }

    @Override
    public void goTo(@Nonnull String step, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        page = Integer.parseInt(step);
        status = "";
        refreshFrom(store);
    }

    private void fill(UICommandBuilder cmd, UIEventBuilder events, Store<EntityStore> store) {
        World world = store.getExternalData().getWorld();
        MarketService.Stall s = MarketService.stall(stallIndex);
        Currency cur = MarketService.currency();
        boolean own = s != null && s.owner.equals(player.getUuid().toString());
        List<Offer> all = offers(s, world);
        int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
        page = Math.clamp(page, 0, pages - 1);

        // Pull #15 (item 21): French for French players
        boolean fr = com.skyislands.social.Fr.isFrench(player);
        com.skyislands.social.Fr.ui(cmd, player, "#ColItem.Text", "Item", "#ColPrice.Text", "Price each", "#ColStock.Text", "In stock", "#Prev.Text", "Previous", "#Next.Text", "Next");
        cmd.set("#ShopTitle.Text", s == null ? (fr ? "Kiosque libre n°" : "Free stall #") + (stallIndex + 1)
                : fr ? "Kiosque n°" + (stallIndex + 1) + " " + com.skyislands.social.Fr.of(s.ownerName) : s.ownerName + "'s stall #" + (stallIndex + 1));
        String hint;
        if (s == null) hint = fr ? "Personne ne vend ici pour l'instant. /market claim te donne ton propre kiosque."
                : "Nobody sells here right now. /market claim gets you a stall of your own.";
        else if (own) hint = fr ? "C'est ton kiosque. Remplis son coffre ; fixe les prix avec /market price (/market stock liste le coffre)."
                : "This is your stall. Stock your stall chest; set prices with /market price (/market stock lists the chest).";
        else if (!cur.enabled()) hint = fr ? "Les achats ouvrent bientôt. Les prix sont affichés pour que tu puisses prévoir."
                : "Buying opens soon. Prices are shown so you can plan.";
        else {
            long bal = MarketService.cachedBalance(player.getUuid());   // Pull #22: never waits on the payment system
            hint = fr ? "Prix à l'unité. Les ventes restent ouvertes même quand le vendeur est absent." + (bal >= 0 ? "  Ton solde : " + com.skyislands.social.Fr.text(player, cur.format(bal)) + "." : "")
                    : "Prices are per item. Sales are open even when the owner is away." + (bal >= 0 ? "  Your balance: " + cur.format(bal) + "." : "");
        }
        cmd.set("#ShopHint.Text", fr ? com.skyislands.command.FrenchCommands.in(hint) : hint);
        cmd.set("#PageLabel.Text", "Page " + (page + 1) + " / " + pages);
        cmd.set("#StatusText.Text", com.skyislands.social.Fr.text(player, status));
        cmd.set("#EmptyText.Visible", all.isEmpty());
        cmd.set("#EmptyText.Text", s == null ? "" : own
                ? (fr ? "Tu n'as encore rien en vente : /market price <objet> <prix>." : "You have no offers yet: /market price <item> <price>.")
                : (fr ? "Ce kiosque n'a encore rien à vendre." : "This stall has nothing for sale yet."));
        cmd.clear("#Rows");
        com.skyislands.ui.OpenPages.keys(cmd, events, player);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Guide",
                new EventData().append(Data.KEY_ACTION, "guide"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Prev",
                new EventData().append(Data.KEY_ACTION, "prev"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Next",
                new EventData().append(Data.KEY_ACTION, "next"), false);

        int from = page * PER_PAGE;
        for (int i = 0; i < PER_PAGE && from + i < all.size(); i++) {
            Offer o = all.get(from + i);
            String row = "#Rows[" + i + "]";
            cmd.append("#Rows", ROW_UI);
            cmd.set(row + " #Name.Text", com.skyislands.ui.Clock.name(player, o.item, MarketService.pretty(o.item)));   // Pull #24: in the player's language
            cmd.set(row + " #Icon.ItemId", com.skyislands.ui.Clock.item(o.item));   // Pull #24: the item's own picture
            cmd.set(row + " #Price.Text", com.skyislands.social.Fr.text(player, cur.format(o.price)));
            cmd.set(row + " #Stock.Text", o.stock < 0 ? "?" : o.stock == 0 ? (fr ? "Épuisé" : "Sold out") : String.valueOf(o.stock));
            boolean canBuy = !own && cur.enabled() && o.stock != 0;
            cmd.set(row + " #Buy.Visible", !own);
            cmd.set(row + " #Buy.Text", cur.enabled() ? (o.stock == 0 ? (fr ? "Épuisé" : "Sold out") : (fr ? "Acheter 1" : "Buy 1"))
                    : (fr ? "Achats bientôt" : "Buying opens soon"));
            cmd.set(row + " #Buy.Disabled", !canBuy);
            if (canBuy) {
                events.addEventBinding(CustomUIEventBindingType.Activating, row + " #Buy",
                        new EventData().append(Data.KEY_ACTION, "buy:" + o.price + ":" + o.item), false);
            }
        }
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        if (com.skyislands.ui.OpenPages.nav(player, this, a)) return;
        if (a.equals("guide")) {
            MarketGuidePage.open(player, ref, store, stallIndex);
            return;
        }
        String was = step();
        if (a.equals("prev")) page--;
        else if (a.equals("next")) page++;
        else if (a.startsWith("buy:")) {
            String rest = a.substring(4);
            int colon = rest.indexOf(':');
            long price = -1;
            String item = null;
            if (colon > 0) {
                try {
                    price = Long.parseLong(rest.substring(0, colon));
                    item = rest.substring(colon + 1);
                } catch (NumberFormatException ignored) {
                    // bad event
                }
            }
            // Pull #22: the payment is waited for in the background; the result comes back through this callback
            status = item == null || item.isEmpty() ? "" : MarketService.buy(player, ref, store, stallIndex, item, price,
                    msg -> {
                        status = msg;
                        if (com.skyislands.ui.OpenPages.isOpen(player, this)) refreshFrom(store);
                        else if (player.isValid()) player.sendMessage(com.skyislands.social.Fr.raw(player, "[Sky Islands] " + msg));
                    });
        }
        refreshFrom(store);
        com.skyislands.ui.OpenPages.stepped(this, was);
    }

    /** Redraws the page. World thread, and only while it's open ({@link com.skyislands.ui.OpenPages}). */
    private void refreshFrom(Store<EntityStore> store) {
        try {
            UICommandBuilder cmd = new UICommandBuilder();
            UIEventBuilder events = new UIEventBuilder();
            fill(cmd, events, store);
            sendUpdate(cmd, events, false);
        } catch (RuntimeException ignored) {
            // the page was closed before the answer came
        }
    }
}
