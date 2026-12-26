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
final class MarketGuidePage extends InteractiveCustomUIPage<MarketGuidePage.Data> implements com.skyislands.ui.OpenPages.Steps {

    static final String PAGE_UI = "Pages/SkyIslands/MarketGuidePage.ui";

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
                        "2. Clique le panneau d'un kiosque libre. Mon kiosque, en bas, prend le plus proche à ta place.",
                        "3. Le kiosque est à toi : toi seul peux y construire. Mon kiosque te dit où il est.",
                        "4. Tu n'en veux plus ? Vide son coffre, puis ouvre Mon kiosque et appuie sur Rendre mon kiosque.")),
                new Topic("Vendre", List.of(
                        "1. Pose un coffre dans ton kiosque, mets-toi à côté, ouvre Mon kiosque et appuie sur Utiliser le coffre à côté.",
                        "2. Mets dans ce coffre ce que tu veux vendre. Mon kiosque en montre la liste.",
                        "3. Écris le prix à l'unité dans Mon kiosque, puis appuie sur Fixer le prix à côté de l'objet. Ne plus vendre l'enlève.",
                        "4. Ça se vend même quand tu es absent. L'argent t'attend : Prendre mon argent.")),
                new Topic("Acheter", List.of(
                        "1. Va sur l'île du marché et ouvre le coffre d'un kiosque, ou tape /market shop quand tu es devant.",
                        "2. Le menu montre chaque objet, son prix et combien il en reste.",
                        "3. Acheter 1 prend un objet et te le donne tout de suite. Garde une case libre.",
                        "4. Tous les kiosques, dans Mon kiosque, montre ceux qui sont loués. Œufs d'animaux, sur la même page, en vend pour ton île.",
                        "5. Des pièces ? Tu en reçois avec la récompense du jour, les primes du ciel et tes propres ventes.")));
        return List.of(
                new Topic("Rent a stall", List.of(
                        "1. Go to the market island with /i market.",
                        "2. Click the sign of a free stall. My stall, below, takes the nearest one for you instead.",
                        "3. The stall is yours: only you can build there. My stall tells you where it is.",
                        "4. Done with it? Empty its chest, then open My stall and press Give up my stall.")),
                new Topic("Sell", List.of(
                        "1. Place a chest in your stall, stand next to it, open My stall and press Use the chest next to me.",
                        "2. Put what you want to sell in that chest. My stall lists it.",
                        "3. Type the price for one in My stall, then press Set price next to the item. Stop selling takes it off.",
                        "4. It sells while you're away too. Your money waits for you: Collect my money.")),
                new Topic("Buy", List.of(
                        "1. Go to the market island and open a stall's chest, or type /market shop when you stand at it.",
                        "2. The menu shows each item, its price and how many are left.",
                        "3. Buy 1 takes one item and gives it to you right away. Keep a slot free.",
                        "4. All stalls, in My stall, shows every rented stall. Animal eggs, on the same page, sells animals for your island.",
                        "5. Need coins? You get some with the daily reward, with Sky Bounties and with your own sales.")));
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

    @Override
    public String step() {
        return String.valueOf(topic);
    }

    @Override
    public void goTo(@Nonnull String step, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        topic = Integer.parseInt(step);
        redraw();
    }

    private void redraw() {
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        fill(cmd, events);
        sendUpdate(cmd, events, false);
    }

    private void fill(UICommandBuilder cmd, UIEventBuilder events) {
        List<Topic> all = topics(Fr.isFrench(player));
        topic = Math.clamp(topic, 0, all.size() - 1);
        Fr.ui(cmd, player, "#PageTitle.Text", "How the market works", "#Next.Text", "Next",
                "#Stall.Text", "My stall");
        for (int i = 0; i < all.size(); i++) {
            com.skyislands.ui.Clock.tab(cmd, "#Tab" + i, all.get(i).title(), i == topic);
            bind(events, "#Tab" + i, "tab:" + i);
        }
        cmd.clear("#Rows");
        List<String> lines = all.get(topic).lines();
        for (int i = 0; i < lines.size(); i++) {
            com.skyislands.ui.Paragraph.add(cmd, "#Rows", i, Fr.isFrench(player) ? com.skyislands.command.FrenchCommands.in(lines.get(i)) : lines.get(i), 840);
        }
        cmd.set("#Next.Visible", topic < all.size() - 1);
        com.skyislands.ui.OpenPages.keys(cmd, events, player);
        bind(events, "#Stall", "stall");
        bind(events, "#Next", "next");
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        if (com.skyislands.ui.OpenPages.nav(player, this, a)) return;
        String was = step();
        switch (a) {
            case "stall" -> {
                StallsPage.openMine(player, ref, store);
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
        redraw();
        com.skyislands.ui.OpenPages.stepped(this, was);
    }
}
