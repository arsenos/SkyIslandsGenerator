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
import com.skyislands.social.DiscordInvite;
import com.skyislands.social.Fr;
import com.skyislands.ui.Ask;
import com.skyislands.ui.OpenPages;

import javax.annotation.Nonnull;
import java.util.List;

/**
 * Pull #22: the island menu, opened by /i or /island alone (the lobby boards promised it). Every button runs
 * the command it stands for as the player who opened it, then the menu goes away, so it can do exactly what that player may type.
 */
public final class IslandMenuPage extends InteractiveCustomUIPage<IslandMenuPage.Data> implements com.skyislands.ui.OpenPages.Steps {

    static final String PAGE_UI = "Pages/SkyIslands/IslandMenuPage.ui";

    public static final class Data {
        static final String KEY_ACTION = "Action";
        static final String KEY_TYPED = "@Typed";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .append(new KeyedCodec<>(KEY_TYPED, Codec.STRING), (d, v) -> d.typed = v, d -> d.typed).add()
                .build();
        /** "close", "make", "tab-0" to "tab-4", "typed", an answer of ui/Ask or a button's id. */
        String action;
        /** What is in the box nobody sees. */
        String typed;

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
            new Entry("#Perms", "Visitor permissions", "island permissions"),
            new Entry("#Trust", "Trusted players", "island trust"),
            new Entry("#Visitors", "Visitors", "island visitors"),
            new Entry("#Log", "Block log", "island log"),
            new Entry("#Border", "Show my border", "island border"),
            new Entry("#Music", "Island music", "island music"),   // Pull #39
            new Entry("#Characters", "Character Cards", "island character"),
            new Entry("#Card", "Island Cards", "island card"),
            new Entry("#List", "Islands to visit", "island list"),
            new Entry("#Map", "World map", "island world"),   // the new world map; /i map stays for choosing a spot
            new Entry("#Mounts", "Mounts", "mount"),
            new Entry("#Market", "Sky Market", "island market"),
            new Entry("#Shops", "The ten shops", "market shops"),   // Pull #61
            new Entry("#News", "Notice board", "island news"),
            new Entry("#Lobby", "Return to lobby", "island lobby"),
            new Entry("#GoHome", "Go home", "island home"),   // Pull #33: Explore has it too
            new Entry("#Stuck", "I'm stuck", "island unstuck"),
            new Entry("#StuckToo", "I'm stuck", "island unstuck"),
            new Entry("#Vote", "Vote for this island", "island vote"),
            new Entry("#Top", "Top islands", "island top"),
            new Entry("#Contest", "Weekly contest", "island contest"),   // Pull #38
            new Entry("#Surprise", "Surprise visit", "island surprise"),
            new Entry("#Bounties", "Sky Bounties", "island bounties"),
            new Entry("#BountyTop", "Bounty ranking", "island bountytop"),
            new Entry("#Achievements", "Achievements", "achievements"),
            new Entry("#Stats", "My stats", "stats"),
            new Entry("#Titles", "My titles", "title"),
            new Entry("#Checklist", "First steps", "checklist"),
            new Entry("#Steps", "First steps", "checklist"),
            new Entry("#MarketHelp", "Market guide", "market help"),
            new Entry("#Rules", "Server rules", "island rules"),
            new Entry("#Commands", "All commands", "island help"),
            new Entry("#Report", "Report a problem", "report"),   // Pull #28: opens its page
            // Pull #22, item 7: the last commands that had no button
            new Entry("#Welcome", "Replay the arrival", "island welcome"),
            new Entry("#Discord", "Our Discord", "island discord"),
            new Entry("#SetVisit", "Visitors arrive where I stand", "island setvisit"),
            new Entry("#SetVisitSpawn", "Visitors arrive at the island spawn", "island setvisit clear"),
            // Pull #22, item 1: partners and the island's name open their tabs in Settings
            new Entry("#Partners", "Allies", "island ally"),
            new Entry("#Name", "Change name", "island name"),
            // Pull #33: these open their page without a command
            new Entry("#Survival", "Survival world", ""),
            new Entry("#Daily", "Daily reward", ""),
            new Entry("#Licences", "My licences", ""),
            new Entry("#Settings", "My settings", ""),
            new Entry("#Stall", "My stall", ""),
            new Entry("#Friends", "My friends", "friends"));
    /** Only for players who own an island. */
    private static final List<String> OWNERS = List.of("#Home", "#GoHome", "#Perms", "#Trust", "#Visitors", "#Log", "#Border", "#Card",
            "#SetVisit", "#SetVisitSpawn", "#Partners", "#Name");
    /** Hidden until the cards are on. */
    private static final List<String> CARDS = List.of("#Characters", "#Card");
    /** Hidden while EssentialsPlus has no Discord invite. */
    private static final List<String> NEEDS_DISCORD = List.of("#Discord");
    /** Pull #23: the five small gears beside the big one, and the hint of their group of buttons. */
    private static final int TABS = 5, EXPLORE = 1;
    /** The title is the name of the picked gear (Sam, Pull #31). */
    private static final String[] TITLES = {"Your island", "Explore", "Votes and rewards", "Help", "My character"};
    private static final String[] HINTS = {"Pick what you want to do on your island.", "Pick where you want to go.",
            "Vote, do bounties, and see how you rank.", "New here? Start with the first steps.",
            "Who are you in these islands? Your card shows it."};
    /** Pull #31: I closes the menu too. Not in the first moment (that is the I that opened it), and a key held down doesn't count. */
    private static final long OPENING_MS = 600, HELD_MS = 150;
    private static final String NO_ISLAND = "You don't have an island yet. Press Make a new island to start.";

    /** Pull #35: the gear each player was on, until they leave the server: every join has a connection of its own. */
    private static final java.util.Map<Object, Integer> LAST = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    private final IslandService service;
    private final PlayerRef player;
    private final Object sender;
    /** The group of buttons that shows. */
    private int first;
    private boolean done;
    private boolean owner;
    /** A window (ui/Ask) is over the menu. */
    private boolean asking;
    private long openedAt, typedAt;

    private IslandMenuPage(IslandService service, PlayerRef player, Object sender) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.service = service;
        this.player = player;
        this.sender = sender;
    }

    /** World thread. {@code sender} is who typed the command; the buttons run theirs in the same name. */
    static void open(@Nonnull IslandService service, @Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref,
                     @Nonnull Store<EntityStore> store, @Nonnull Object sender) {
        open(service, player, ref, store, sender, LAST.getOrDefault(player.getPacketHandler(), EXPLORE));   // Pull #34: Explore first (Sam); Pull #35: then the gear they were on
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

    @Override
    public String step() {
        return String.valueOf(first);
    }

    @Override
    public void goTo(@Nonnull String step, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        first = Integer.parseInt(step);
        redraw();
    }

    /** Shows the picked group; the menu stays open. */
    private void redraw() {
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        tab(cmd, first);
        keyBox(cmd, events);
        sendUpdate(cmd, events, false);
    }

    private static void bind(UIEventBuilder events, String selector, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector, new EventData().append(Data.KEY_ACTION, action), false);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        cmd.append(PAGE_UI);
        done = false;   // Back can bring this menu again, on the group of buttons it was on
        Fr.ui(cmd, player, "#Close.Text", "Close", "#Back.Text", "Back", "#Make.Text", "Make a new island",
                "#MakeBig.Text", "Make a new island", "#VotingTitle.Text", "Voting", "#RewardsTitle.Text", "Rewards",
                "#ColIsland.Text", "Your island", "#ColExplore.Text", "Explore", "#ColRewards.Text", "Votes and rewards", "#ColHelp.Text", "Help", "#ColCommands.Text", "Commands", "#ColCharacter.Text", "My character");
        owner = !service.registry().findAllByOwner(player.getUuid().toString()).isEmpty();
        openedAt = System.currentTimeMillis();
        keyBox(cmd, events);
        String here = ownIslandHere(ref, store);
        if (here != null) {
            cmd.set("#IslandName.Text", here);
            cmd.set("#IslandName.Visible", true);
        }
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
            if (e.id().equals("#Music")) cmd.set("#Music.Visible", com.skyislands.music.MusicPage.hasIsland(player));   // Pull #59: the island's music only
            bind(events, e.id(), e.id());
        }
        // Pull #29: a row without keys takes no room, so what's left stays in the middle
        cmd.set("#Row0.Visible", !owner);   // Pull #33: the key is always there, with or without a licence
        cmd.set("#Row1.Visible", owner);
        asking = false;
        me(cmd, store);
        for (String row : List.of("#Row3", "#Row4", "#Row5", "#Gap1", "#Gap2")) cmd.set(row + ".Visible", owner);
        bind(events, "#Make", "make");
        bind(events, "#MakeBig", "make");
        bind(events, "#Close", "close");
        bind(events, "#Back", "back");
        bind(events, "#TabGear5", "#Commands");   // Pull #34: the sixth gear opens All commands right away
    }

    /** The island's name when the player stands on an island of their own (not one where they are only trusted), else null. */
    @javax.annotation.Nullable
    private String ownIslandHere(Ref<EntityStore> ref, Store<EntityStore> store) {
        try {
            var t = store.getComponent(ref, com.hypixel.hytale.server.core.modules.entity.component.TransformComponent.getComponentType());
            if (t == null || !IslandService.isSkyWorld(store.getExternalData().getWorld())) return null;
            var plot = new com.skyislands.protect.IslandProtection(service.registry())
                    .plotAt((int) Math.floor(t.getPosition().x), (int) Math.floor(t.getPosition().z));
            if (plot == null || plot.isStarter() || !plot.ownerUuid().equals(player.getUuid().toString())) return null;
            String own = com.skyislands.social.Visits.nameOf(plot);   // a name the player gave stays as it is
            return own != null ? own : Fr.text(player, IslandProtectCommands.label(service, plot));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** A new box each time, so the keyboard is on it again after a click on a button. */
    private static void keyBox(UICommandBuilder cmd, UIEventBuilder events) {
        if (!com.skyislands.social.SocialConfig.get().menuKey) return;
        cmd.clear("#KeyHolder");
        cmd.append("#KeyHolder", "Pages/SkyIslands/MenuKeyBox.ui");
        events.addEventBinding(CustomUIEventBindingType.ValueChanged, "#KeyHolder[0]",
                new EventData().append(Data.KEY_ACTION, "typed").append(Data.KEY_TYPED, "#KeyHolder[0].Value"), false);
    }

    /** Something was typed while the menu is open: an i closes it. */
    private void typed(String text) {
        long now = System.currentTimeMillis();
        boolean held = now - typedAt < HELD_MS, opening = now - openedAt < OPENING_MS;
        typedAt = now;
        if (held || opening || text == null || !text.toLowerCase(java.util.Locale.ROOT).endsWith("i")) return;
        done = true;
        close();
    }

    /** Pull #23: shows one group of buttons. Its gear on the rim turns gold and spins; the others are copper and still. */
    private void tab(UICommandBuilder cmd, int tab) {
        LAST.put(player.getPacketHandler(), tab);
        for (int i = 0; i < TABS; i++) {
            cmd.set("#Page" + i + ".Visible", i == tab);
            cmd.set("#TabOn" + i + ".Visible", i == tab);
            cmd.set("#TabGear" + i + ".Visible", i != tab);
        }
        cmd.set("#Back.Visible", OpenPages.canGoBack(this));   // Pull #34: only with a step to go back to
        cmd.set("#PageTitle.Text", Fr.text(player, TITLES[tab]));
        cmd.set("#Hint.Text", Fr.text(player, tab == 0 && !owner ? NO_ISLAND : HINTS[tab]));
    }

    /** Pull #33: the panel on top of My character. The picture comes a moment later. */
    private void me(UICommandBuilder cmd, Store<EntityStore> store) {
        cmd.set("#MyName.Text", player.getUsername());
        String titles = com.skyislands.social.Achievements.chatPrefix(player).strip().replace("] [", ", ").replace("[", "").replace("]", "");
        cmd.set("#MyTitle.Text", titles.isEmpty() ? Fr.text(player, "No title shown") : titles);
        cmd.set("#MyRank.Text", Fr.text(player, "Rank") + ": " + Fr.text(player, com.skyislands.social.Ranks.nameOf(player)));
        int left = com.skyislands.licence.IslandLicences.left(service, player);
        cmd.set("#MyLicences.Text", Fr.text(player, "Island licences") + ": " + (left < 0 ? Fr.text(player, "No limit") : String.valueOf(left)));
        com.hypixel.hytale.server.core.universe.world.World world = store.getExternalData().getWorld();
        com.skyislands.cards.Cards.showFace(player, player.getUuid().toString(), picture -> world.execute(() -> {
            if (done || !player.isValid() || !OpenPages.isOpen(player, this)) return;
            UICommandBuilder up = new UICommandBuilder();
            up.set("#MyFace.Background", picture);
            up.set("#MyNobody.Visible", false);
            sendUpdate(up, new UIEventBuilder(), false);
        }));
    }

    /** Pull #33: Make a new island. The creator when they can, else a window that says why not and what to do. */
    private void make(Ref<EntityStore> ref, Store<EntityStore> store) {
        var world = store.getExternalData().getWorld();
        int max = service.maxIslandsFor(player);
        boolean noneLeft = max != Integer.MAX_VALUE && service.registry().findAllByOwner(player.getUuid().toString()).size() >= max;
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        if (noneLeft) {
            Ask.show(cmd, events, player, false, "You need an island licence", owner
                            ? "Every island takes one licence, and you have none left. There are different ways to get more: press Learn more. You can also delete one of your islands to get its licence back."
                            : "Every island takes one licence, and you have none. There are different ways to get one: press Learn more.",
                    owner ? "Pick an island to delete" : null, "Learn more", "Cancel");
        } else {
            String no = !IslandService.isSkyWorld(world) ? "Islands can only be created in the sky world." : service.createBlockedReason(player);
            if (no == null) no = com.skyislands.licence.IslandLicences.missingReason(service, player);
            if (no == null) {
                done = true;
                com.skyislands.ui.IslandCreatorPage.openFromButton(service, player, ref, store, world);   // takes this menu's place
                OpenPages.close(player, this);
                return;
            }
            Ask.show(cmd, events, player, false, "Not right now", no, null, null, "OK");
        }
        asking = true;
        sendUpdate(cmd, events, false);
    }

    /** The window's answer. */
    private void answer(String a, Ref<EntityStore> ref, Store<EntityStore> store) {
        if (a.equals(Ask.YES)) {
            done = true;
            com.skyislands.ui.MyIslandsPage.open(service, player, ref, store);
        } else if (a.equals(Ask.MORE)) {
            done = true;
            com.skyislands.licence.IslandLicences.openPage(service, player);
        } else {
            asking = false;
            UICommandBuilder cmd = new UICommandBuilder();
            UIEventBuilder events = new UIEventBuilder();
            Ask.hide(cmd);
            keyBox(cmd, events);
            sendUpdate(cmd, events, false);
        }
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        if (done || data.action == null) return;   // a double click would run the command twice
        if (data.action.equals("typed")) {
            typed(data.typed);
            return;
        }
        if (asking) {   // the window is up: only its own keys count
            if (data.action.startsWith("ask-")) answer(data.action, ref, store);
            return;
        }
        if (data.action.startsWith("tab-")) {      // Pull #23: another group of buttons, the menu stays open
            int tab = data.action.charAt(data.action.length() - 1) - '0';
            if (tab < 0 || tab >= TABS) return;
            String was = step();
            first = tab;
            OpenPages.stepped(this, was);
            redraw();
            return;
        }
        if (data.action.equals("back")) {
            if (OpenPages.canGoBack(this)) OpenPages.back(player, this);
            return;
        }
        if (data.action.equals("close")) {
            done = true;
            close();
            return;
        }
        if (data.action.equals("make")) {
            make(ref, store);
            return;
        }
        for (Entry e : ENTRIES) {
            if (!e.id().equals(data.action)) continue;
            done = true;
            if (e.id().equals("#Report")) {
                com.skyislands.moderation.ReportPage.open(player, ref, store);
            } else if (e.command().isEmpty()) {
                page(e.id(), ref, store);
            } else if (sender instanceof CommandSender s) {
                OpenPages.run(player, s, this, e.command());
            } else {
                close();
            }
            return;
        }
    }

    /** Pull #33: the keys that open their page without a command. */
    private void page(String id, Ref<EntityStore> ref, Store<EntityStore> store) {
        switch (id) {
            case "#Survival" -> {
                OpenPages.close(player, this);
                com.skyislands.portals.PortalService.visit(player);
            }
            case "#Daily" -> com.skyislands.social.DailyReward.open(player);
            case "#Licences" -> com.skyislands.licence.IslandLicences.openPage(service, player);
            case "#Settings" -> com.skyislands.social.MySettingsPage.open(player, ref, store);
            case "#Stall" -> com.skyislands.market.StallsPage.openMine(player, ref, store);
            default -> close();
        }
    }
}
