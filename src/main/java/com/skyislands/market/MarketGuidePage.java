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
import com.skyislands.social.Fr;

import javax.annotation.Nonnull;
import java.util.List;

/**
 * Pull #21: the market guide, three short pages (rent, sell, buy) in English or French. Opened with /market help and from
 * the "How it works" button in a stall's shop menu; coming from a shop, "Back to the shop" goes back there.
 */
final class MarketGuidePage extends InteractiveCustomUIPage<MarketGuidePage.Data> {

    static final String PAGE_UI = "Pages/SkyIslands/MarketGuidePage.ui";
    static final String ROW_UI = "Pages/SkyIslands/WelcomeRow.ui";

    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        String action;

        public Data() {
        }
    }

    private record Topic(String title, List<String> lines) {
    }

    private static List<Topic> topics(boolean fr) {
        if (fr) return List.of(
                new Topic("Louer un kiosque", List.of(
                        "1. Va sur l'île du marché avec /i market.",
                        "2. Clique le panneau d'un kiosque libre. /market claim prend le plus proche à ta place.",
                        "3. Le kiosque est à toi : toi seul peux y construire. /market where te dit où il est.",
                        "4. Tu n'en veux plus ? Vide son coffre, puis /market unclaim.")),
                new Topic("Vendre", List.of(
                        "1. Pose un coffre dans ton kiosque, mets-toi à côté et tape /market chest.",
                        "2. Mets dans ce coffre ce que tu veux vendre. /market stock en donne la liste, avec un numéro pour chaque objet.",
                        "3. Fixe un prix à l'unité : /market price 1 25 vend l'objet numéro 1 à 25. /market unprice l'enlève.",
                        "4. Ça se vend même quand tu es absent. L'argent t'attend : /market earnings.")),
                new Topic("Acheter", List.of(
                        "1. Va sur l'île du marché et ouvre le coffre d'un kiosque, ou tape /market shop quand tu es devant.",
                        "2. Le menu montre chaque objet, son prix et combien il en reste.",
                        "3. Acheter 1 prend un objet et te le donne tout de suite. Garde une case libre.",
                        "4. /market list montre tous les kiosques loués.")));
        return List.of(
                new Topic("Rent a stall", List.of(
                        "1. Go to the market island with /i market.",
                        "2. Click the sign of a free stall. /market claim takes the nearest one for you instead.",
                        "3. The stall is yours: only you can build there. /market where tells you where it is.",
                        "4. Done with it? Empty its chest, then /market unclaim.")),
                new Topic("Sell", List.of(
                        "1. Place a chest in your stall, stand next to it and type /market chest.",
                        "2. Put what you want to sell in that chest. /market stock lists it, with a number for each item.",
                        "3. Set a price for one: /market price 1 25 sells item number 1 for 25. /market unprice takes it off.",
                        "4. It sells while you're away too. Your money waits for you: /market earnings.")),
                new Topic("Buy", List.of(
                        "1. Go to the market island and open a stall's chest, or type /market shop when you stand at it.",
                        "2. The menu shows each item, its price and how many are left.",
                        "3. Buy 1 takes one item and gives it to you right away. Keep a slot free.",
                        "4. /market list shows every rented stall.")));
    }

    private final PlayerRef player;
    /** The stall whose shop this was opened from, or -1. */
    private final int fromStall;
    private int topic;

    private MarketGuidePage(@Nonnull PlayerRef player, int fromStall) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
        this.fromStall = fromStall;
    }

    /** World thread. */
    static void open(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, int fromStall) {
        com.skyislands.ui.IslandMapPage.show(store, ref, new MarketGuidePage(player, fromStall));
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        cmd.append(PAGE_UI);
        fill(cmd, events);
    }

    private static void bind(UIEventBuilder events, String selector, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector, new EventData().append(Data.KEY_ACTION, action), false);
    }

    private void fill(UICommandBuilder cmd, UIEventBuilder events) {
        List<Topic> all = topics(Fr.isFrench(player));
        topic = Math.clamp(topic, 0, all.size() - 1);
        Fr.ui(cmd, player, "#PageTitle.Text", "How the market works", "#Close.Text", "Close", "#Shop.Text", "Back to the shop", "#Next.Text", "Next");
        for (int i = 0; i < all.size(); i++) {
            cmd.set("#Tab" + i + ".Text", (i == topic ? "> " : "") + all.get(i).title());
            bind(events, "#Tab" + i, "tab:" + i);
        }
        cmd.clear("#Rows");
        List<String> lines = all.get(topic).lines();
        for (int i = 0; i < lines.size(); i++) {
            cmd.append("#Rows", ROW_UI);
            cmd.set("#Rows[" + i + "] #Text.Text", lines.get(i));
        }
        cmd.set("#Shop.Visible", fromStall >= 0);
        cmd.set("#Next.Visible", topic < all.size() - 1);
        bind(events, "#Close", "close");
        bind(events, "#Shop", "shop");
        bind(events, "#Next", "next");
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        switch (a) {
            case "close" -> {
                close();
                return;
            }
            case "shop" -> {
                close();
                if (fromStall >= 0) MarketShopPage.open(player, store.getExternalData().getWorld(), fromStall);
                return;
            }
            case "next" -> topic++;
            case "tab:0" -> topic = 0;
            case "tab:1" -> topic = 1;
            case "tab:2" -> topic = 2;
            default -> {
                return;
            }
        }
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        fill(cmd, events);
        sendUpdate(cmd, events, false);
    }
}
