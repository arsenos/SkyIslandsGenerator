package com.skyislands.command;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.market.ChestFinder;
import com.skyislands.moderation.IslandTrust;
import com.skyislands.protect.IslandProtection;
import com.skyislands.social.Fr;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/**
 * Pull #21: every chest on an island in one list (what kind it is and where it stands), with a tick box for the ones a
 * friend may open. Opened by /island trust &lt;player&gt; chest, /island chest menu and the Chests button in the trust menu.
 * Opening the chests one by one still works too.
 */
final class IslandChestsPage extends InteractiveCustomUIPage<IslandChestsPage.Data> implements com.skyislands.ui.OpenPages.Steps {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    static final String PAGE_UI = "Pages/SkyIslands/IslandChestsPage.ui";
    static final String ROW_UI = "Pages/SkyIslands/IslandChestRow.ui";
    private static final int PER_PAGE = 11;

    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        String action;

        public Data() {
        }
    }

    private final IslandService service;
    private final PlayerRef player;
    private final String plotId;
    private String friend;
    private String friendName;
    private int page;
    private boolean closed;
    /** Null while still looking. */
    private List<ChestFinder.Found> chests;
    private boolean partial;

    private IslandChestsPage(IslandService service, PlayerRef player, IslandPlot plot, String friend, String friendName) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.service = service;
        this.player = player;
        this.plotId = plot.id();
        this.friend = friend;
        this.friendName = friendName;
    }

    /** World thread. {@code friend} is a player with the chest level on this island, or null for the first one. */
    static void open(@Nonnull IslandService service, @Nonnull PlayerRef player, @Nonnull IslandPlot plot, String friend) {
        Ref<EntityStore> ref = player.getReference();
        if (ref == null || !ref.isValid()) return;
        var all = IslandTrust.chestPlayers(plot.id());
        if (friend == null || !all.containsKey(friend)) friend = all.isEmpty() ? null : all.keySet().iterator().next();
        IslandChestsPage p = new IslandChestsPage(service, player, plot, friend, friend == null ? "" : all.get(friend));
        com.skyislands.ui.IslandMapPage.show(ref.getStore(), ref, p);
        World sky = IslandService.skyWorldFor(player);
        if (sky == null) sky = IslandService.currentSkyWorld();
        World home = ref.getStore().getExternalData().getWorld();
        ChestFinder.find(sky, plot, (found, missed) -> home.execute(() -> p.found(found, missed)));
    }

    private void found(List<ChestFinder.Found> list, boolean missed) {
        if (closed || !stillOpen()) return;
        chests = new ArrayList<>(list);
        partial = missed;
        // chests shared before that weren't found (their part of the island isn't loaded) stay in the list
        for (String who : IslandTrust.chestPlayers(plotId).keySet()) {
            for (String key : IslandTrust.chestsOf(plotId, who)) {
                if (chests.stream().noneMatch(c -> c.key().equals(key))) chests.add(ChestFinder.Found.of(key));
            }
        }
        try {
            refresh();
        } catch (RuntimeException e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Chest menu was closed before the list was ready");
        }
    }

    /** False when the player closed the menu (or opened another one) while the chests were being looked for. */
    private boolean stillOpen() {
        try {
            Ref<EntityStore> ref = player.getReference();
            if (ref == null || !ref.isValid()) return false;
            Player p = ref.getStore().getComponent(ref, Player.getComponentType());
            if (p == null) return false;
            Object now = p.getPageManager().getClass().getMethod("getCustomPage").invoke(p.getPageManager());
            return now == this;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return true;   // can't tell on this server version
        }
    }

    private String t(String en) {
        return Fr.text(player, en);
    }

    private static void bind(UIEventBuilder events, String selector, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector, new EventData().append(Data.KEY_ACTION, action), false);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        cmd.append(PAGE_UI);
        closed = false;   // Back can bring this page again
        fill(cmd, events);
    }

    @Override
    public String step() {
        return page + ":" + (friend == null ? "" : friend);
    }

    @Override
    public void goTo(@Nonnull String step, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        int at = step.indexOf(':');
        page = Integer.parseInt(step.substring(0, at));
        String who = step.substring(at + 1);
        if (IslandTrust.chestPlayers(plotId).containsKey(who)) {   // they can have been removed since
            friend = who;
            friendName = IslandTrust.chestPlayers(plotId).get(who);
        }
        refresh();
    }

    private void refresh() {
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        fill(cmd, events);
        sendUpdate(cmd, events, false);
    }

    private void fill(UICommandBuilder cmd, UIEventBuilder events) {
        List<String> friends = new ArrayList<>(IslandTrust.chestPlayers(plotId).keySet());
        Fr.ui(cmd, player, "#PageTitle.Text", "Shared chests", "#ColChest.Text", "Chest", "#ColWhere.Text", "Where", "#ColOpen.Text", "Can open it", "#Prev.Text", "Previous", "#Next.Text", "Next", "#OtherFriend.Text", "Next friend");
        cmd.set("#Friend.Text", friend == null ? "" : t("For " + friendName));
        cmd.set("#OtherFriend.Visible", friends.size() > 1);
        if (friend != null) com.skyislands.ui.Clock.gear(cmd, "#Panel", com.skyislands.ui.Clock.online(friend));
        com.skyislands.ui.OpenPages.keys(cmd, events, player);
        bind(events, "#Prev", "prev");
        bind(events, "#Next", "next");
        bind(events, "#OtherFriend", "friend");
        int n = chests == null ? 0 : chests.size();
        int pages = Math.max(1, (n + PER_PAGE - 1) / PER_PAGE);
        page = Math.clamp(page, 0, pages - 1);
        cmd.set("#PageLabel.Text", "Page " + (page + 1) + " / " + pages);
        cmd.set("#Hint.Text", t(friend == null ? "Nobody has the chest level yet. Use /i trust <player> chest first."
                : chests == null ? "Looking for the chests on your island..."
                : n == 0 ? "No chests found on this island."
                : partial ? "Part of the island isn't loaded, so some chests may be missing. Walk there and open this menu again."
                : "Tick the chests this friend may open. They can't open the others."));
        cmd.clear("#Rows");
        if (friend == null || chests == null) return;
        List<String> given = IslandTrust.chestsOf(plotId, friend);
        for (int i = 0; i < PER_PAGE && page * PER_PAGE + i < n; i++) {
            ChestFinder.Found c = chests.get(page * PER_PAGE + i);
            String row = "#Rows[" + i + "]";
            cmd.append("#Rows", ROW_UI);
            cmd.set(row + " #Name.Text", c.name().isEmpty() ? t("Chest (not loaded)") : c.name());
            cmd.set(row + " #Where.Text", c.x() + ", " + c.y() + ", " + c.z());
            boolean may = given.contains(c.key());
            com.skyislands.ui.Clock.tab(cmd, row + " #Tick", t(may ? "Yes" : "No"), may);
            com.skyislands.ui.Clock.gear(cmd, row, may);
            bind(events, row + (may ? " #TickOn" : " #Tick"), com.skyislands.ui.Wanted.key("tick", c.key(), may));
        }
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        IslandPlot plot = service.registry().findById(plotId).orElse(null);
        if (com.skyislands.ui.OpenPages.nav(player, this, a)) {
            closed = !com.skyislands.ui.OpenPages.isOpen(player, this);   // Back can stay on this page
            return;
        }
        String was = step();
        if (plot == null) {
            closed = true;
            close();
            return;
        }
        if (!plot.ownerUuid().equals(player.getUuid().toString()) && !IslandProtection.isAdmin(player)) return;
        if (a.equals("prev")) {
            page--;
        } else if (a.equals("next")) {
            page++;
        } else if (a.equals("friend")) {
            List<String> friends = new ArrayList<>(IslandTrust.chestPlayers(plotId).keySet());
            if (friends.isEmpty()) return;
            friend = friends.get((friends.indexOf(friend) + 1) % friends.size());
            friendName = IslandTrust.chestPlayers(plotId).getOrDefault(friend, "");
        } else if (com.skyislands.ui.Wanted.read("tick", a) instanceof com.skyislands.ui.Wanted w && friend != null && IslandTrust.chestPlayers(plotId).containsKey(friend)) {
            // only chests from the list: the client can't name another place
            String key = w.what();
            if (chests != null) {
                for (ChestFinder.Found c : chests) {
                    if (c.key().equals(key)) {
                        IslandTrust.setChest(plotId, friend, c.x(), c.y(), c.z(), w.on());
                        break;
                    }
                }
            }
        } else {
            return;
        }
        refresh();
        com.skyislands.ui.OpenPages.stepped(this, was);
    }
}
