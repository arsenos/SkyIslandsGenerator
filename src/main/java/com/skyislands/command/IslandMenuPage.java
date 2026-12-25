package com.skyislands.command;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.command.system.CommandSender;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.social.ChatChannels;
import com.skyislands.social.DiscordInvite;
import com.skyislands.social.Fr;
import com.skyislands.ui.OpenPages;

import javax.annotation.Nonnull;
import java.util.List;

/**
 * Pull #22: the island menu, opened by /i or /island alone (the lobby boards promised it). Every button runs
 * the command it stands for as the player who opened it, then the menu goes away, so it can do exactly what that player may type.
 */
public final class IslandMenuPage extends InteractiveCustomUIPage<IslandMenuPage.Data> {

    static final String PAGE_UI = "Pages/SkyIslands/IslandMenuPage.ui";

    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        /** "close", "make", "tab-0" to "tab-3", "chat-en", "chat-fr" or a button's id. */
        String action;

        public Data() {
        }
    }

    /** A button of the .ui file, its English text and the command it runs. */
    private record Entry(String id, String text, String command) {
    }

    /** /island and not /i: another mod may own /i. */
    private static final List<Entry> ENTRIES = List.of(
            new Entry("#Home", "Go home", "island home"),
            new Entry("#Info", "Island info", "island info"),
            new Entry("#Perms", "Visitor settings", "island permissions"),
            new Entry("#Trust", "Trusted players", "island trust"),
            new Entry("#Visitors", "Who visited", "island visitors"),
            new Entry("#Log", "Block log", "island log"),
            new Entry("#Border", "Show my border", "island border"),
            new Entry("#Characters", "Character Cards", "island character"),
            new Entry("#Card", "Island Cards", "island card"),
            new Entry("#List", "Islands to visit", "island list"),
            new Entry("#Map", "Island map", "island map"),
            new Entry("#Market", "Market island", "island market"),
            new Entry("#Lobby", "Return to lobby", "island lobby"),
            new Entry("#Stuck", "I'm stuck", "island unstuck"),
            new Entry("#StuckHalf", "I'm stuck", "island unstuck"),
            new Entry("#ShowCard", "Show island card", "island showcard"),
            new Entry("#Vote", "Vote for this island", "island vote"),
            new Entry("#Top", "Top islands", "island top"),
            new Entry("#Bounties", "Sky Bounties", "island bounties"),
            new Entry("#TurnIn", "Hand in items", "island turnin"),
            new Entry("#BountyTop", "Bounty ranking", "island bountytop"),
            new Entry("#Achievements", "Achievements", "achievements"),
            new Entry("#Stats", "My stats", "stats"),
            new Entry("#Checklist", "First steps", "checklist"),
            new Entry("#MarketHelp", "Market guide", "market help"),
            new Entry("#Rules", "Server rules", "island rules"),
            new Entry("#Lang", "Language", "island lang"),
            new Entry("#Commands", "All commands", "island help"),
            new Entry("#Report", "Report a player", "report"),   // Pull #28: opens its page
            // Pull #22, item 7: the last commands that had no button
            new Entry("#Welcome", "Replay the arrival", "island welcome"),
            new Entry("#Discord", "Our Discord", "island discord"),
            new Entry("#SetVisit", "Visitors arrive where I stand", "island setvisit"),
            new Entry("#SetVisitSpawn", "Visitors arrive at the island spawn", "island setvisit clear"),
            // Pull #22, item 1: partners and the island's name open their tabs in Settings
            new Entry("#Partners", "Partners", "island partner"),
            new Entry("#Name", "Name and arrival", "island name"));
    /** Only for players who own an island. */
    private static final List<String> OWNERS = List.of("#Home", "#Perms", "#Trust", "#Visitors", "#Log", "#Border", "#Card",
            "#SetVisit", "#SetVisitSpawn", "#Partners", "#Name");
    /** Hidden until the cards are on. */
    private static final List<String> CARDS = List.of("#Characters", "#Card", "#ShowCard");
    /** Hidden while EssentialsPlus has no Discord invite. */
    private static final List<String> NEEDS_DISCORD = List.of("#Discord");
    /** The two chat buttons: button id, chat language, English label. Hidden when chats are off. */
    private static final String[][] CHATS = {{"#ChatEn", "en", "English chat"}, {"#ChatFr", "fr", "French chat"}};

    /** Pull #23: the four small gears on the rim, and the hint of their group of buttons. */
    private static final int TABS = 4, EXPLORE = 1, HELP = 3, PLACES = 6;
    private static final String[] HINTS = {"Pick what you want to do. You can also type the commands: see All commands.", "Pick where you want to go.",
            "Vote, do bounties, and see how you rank.", "New here? Start with the first steps."};
    private static final String NO_ISLAND = "You don't have an island yet. Press Make my island to start.";

    private final IslandService service;
    private final PlayerRef player;
    private final Object sender;
    /** The group of buttons shown when it opens. */
    private int first;
    private boolean done;
    private boolean owner;

    private IslandMenuPage(IslandService service, PlayerRef player, Object sender) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.service = service;
        this.player = player;
        this.sender = sender;
    }

    /** World thread. {@code sender} is who typed the command; the buttons run theirs in the same name. */
    static void open(@Nonnull IslandService service, @Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref,
                     @Nonnull Store<EntityStore> store, @Nonnull Object sender) {
        open(service, player, ref, store, sender, 0);
    }

    /** Pull #29: /island waypoints. World thread. */
    public static void openExplore(@Nonnull IslandService service, @Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref,
                                   @Nonnull Store<EntityStore> store, @Nonnull Object sender) {
        open(service, player, ref, store, sender, EXPLORE);
    }

    private static void open(IslandService service, PlayerRef player, Ref<EntityStore> ref, Store<EntityStore> store, Object sender, int tab) {
        IslandMenuPage page = new IslandMenuPage(service, player, sender);
        page.first = tab;
        com.skyislands.ui.IslandMapPage.show(store, ref, page);
    }

    private static void bind(UIEventBuilder events, String selector, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector, new EventData().append(Data.KEY_ACTION, action), false);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        cmd.append(PAGE_UI);
        done = false;   // Back can bring this menu again, on the group of buttons it was on
        Fr.ui(cmd, player, "#PageTitle.Text", "Island menu", "#Close.Text", "Close", "#Make.Text", "Make my island",
                "#MakeBig.Text", "Make my island",
                "#ColIsland.Text", "Your island", "#ColExplore.Text", "Explore", "#ColRewards.Text", "Votes and rewards", "#ColHelp.Text", "Help");
        owner = !service.registry().findAllByOwner(player.getUuid().toString()).isEmpty();
        tab(cmd, first);
        for (int i = 0; i < TABS; i++) bind(events, "#TabGear" + i, "tab-" + i);
        for (Entry e : ENTRIES) {
            Fr.ui(cmd, player, e.id() + ".Text", e.text());
            if (CARDS.contains(e.id()) && !com.skyislands.cards.Cards.ready()) {
                cmd.set(e.id() + ".Visible", false);
                continue;
            }
            if (NEEDS_DISCORD.contains(e.id()) && DiscordInvite.link() == null) {
                cmd.set(e.id() + ".Visible", false);
                continue;
            }
            if (OWNERS.contains(e.id())) cmd.set(e.id() + ".Visible", owner);
            bind(events, e.id(), e.id());
        }
        boolean card = com.skyislands.cards.Cards.ready() && com.skyislands.cards.Cards.cardHere(player);
        cmd.set("#Stuck.Visible", !card);
        cmd.set("#StuckRow.Visible", card);
        List<String> places = com.skyislands.hub.HubService.places(player);
        for (int i = 0; i < Math.min(PLACES, places.size()); i++) {
            cmd.set("#Place" + i + ".Text", places.get(i));
            cmd.set("#Place" + i + ".Visible", true);
        }
        chatButtons(cmd, events);
        boolean make = service.canCreateAnother(player);
        cmd.set("#Make.Visible", make && owner);
        cmd.set("#MakeBig.Visible", make && !owner);
        bind(events, "#Make", "make");
        bind(events, "#MakeBig", "make");
        bind(events, "#Close", "close");
    }

    /** Pull #23: shows one group of buttons. Its gear on the rim turns gold and spins; the others are copper and still. */
    private void tab(UICommandBuilder cmd, int tab) {
        for (int i = 0; i < TABS; i++) {
            cmd.set("#Page" + i + ".Visible", i == tab);
            cmd.set("#TabOn" + i + ".Visible", i == tab);
            cmd.set("#TabGear" + i + ".Visible", i != tab);
        }
        cmd.set("#Hint.Text", Fr.text(player, tab == 0 && !owner ? NO_ISLAND : HINTS[tab]));
    }

    /** Pull #22, item 7: the two chat buttons say whether that chat is on. They change in place and the menu stays open. */
    private void chatButtons(UICommandBuilder cmd, UIEventBuilder events) {
        boolean on = ChatChannels.enabled();
        for (String[] c : CHATS) {
            cmd.set(c[0] + ".Visible", on);
            if (!on) continue;
            boolean hears = ChatChannels.hears(player.getUuid(), c[1]);
            cmd.set(c[0] + ".Text", Fr.text(player, c[2] + ": " + (hears ? "on" : "off")));
            bind(events, c[0], "chat-" + c[1]);
        }
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        if (done || data.action == null) return;   // a double click would run the command twice
        if (data.action.startsWith("tab-")) {      // Pull #23: another group of buttons, the menu stays open
            int tab = data.action.charAt(data.action.length() - 1) - '0';
            if (tab < 0 || tab >= TABS) return;
            UICommandBuilder cmd = new UICommandBuilder();
            first = tab;
            tab(cmd, tab);
            sendUpdate(cmd, new UIEventBuilder(), false);
            return;
        }
        if (data.action.startsWith("chat-")) {     // Pull #22, item 7: flip one chat, keep the menu open
            String lang = data.action.substring("chat-".length());
            ChatChannels.set(player.getUuid(), lang, !ChatChannels.hears(player.getUuid(), lang));
            UICommandBuilder cmd = new UICommandBuilder();
            UIEventBuilder events = new UIEventBuilder();
            chatButtons(cmd, events);
            sendUpdate(cmd, events, false);
            return;
        }
        if (data.action.equals("close")) {
            done = true;
            close();
            return;
        }
        if (data.action.equals("make")) {
            done = true;
            // the creator takes this menu's place; without a licence nothing opens, so close it then
            com.skyislands.ui.IslandCreatorPage.openFromButton(service, player, ref, store, store.getExternalData().getWorld());
            OpenPages.close(player, this);
            return;
        }
        for (Entry e : ENTRIES) {
            if (!e.id().equals(data.action)) continue;
            done = true;
            if (e.id().equals("#Report")) {
                com.skyislands.moderation.ReportPage.open(player, ref, store);
            } else if (e.id().equals("#Lang")) {   // back to this menu after the pick, so it's seen in the new language
                com.skyislands.social.LanguagePage.openThen(service, player, () -> open(service, player, ref, store, sender, HELP));
            } else if (sender instanceof CommandSender s) {
                OpenPages.run(player, s, this, e.command());
            } else {
                close();
            }
            return;
        }
    }
}
