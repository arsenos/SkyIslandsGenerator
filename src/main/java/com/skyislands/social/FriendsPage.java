package com.skyislands.social;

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
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.ui.Clock;
import com.skyislands.ui.OpenPages;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Pull #33: My friends: who asks, the friends (online first), and the players online who could be asked. World thread only. */
public final class FriendsPage extends InteractiveCustomUIPage<FriendsPage.Data> {
    static final String PAGE_UI = "Pages/SkyIslands/FriendsPage.ui";
    static final String ROW_UI = "Pages/SkyIslands/FriendRow.ui";
    private static final int MOST_ONLINE = 60;

    /** What the client sends back. */
    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        String action;
    }

    private final PlayerRef player;
    private final String me;
    /** The friend whose Remove was pressed once. */
    private String asking = "";
    private String status = "";
    private boolean gone;
    /** Goes up with each drawing, so a picture that comes late never lands on another player's line. */
    private int drawing;

    private FriendsPage(PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
        this.me = player.getUuid().toString();
    }

    public static void open(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        OpenPages.show(store, ref, new FriendsPage(player));
    }

    private String t(String english) {
        return Fr.text(player, english);
    }

    private static void bind(UIEventBuilder events, String selector, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector, new EventData().append(Data.KEY_ACTION, action), false);
    }

    static String nameOf(String uuid) {
        PlayerRef p = IslandService.onlinePlayer(uuid);
        if (p != null) return p.getUsername();
        SocialStore.PlayerData d = SocialStore.playerIfKnown(uuid);
        return d == null || d.name.isEmpty() ? "?" : d.name;
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        gone = false;
        asking = "";
        cmd.append(PAGE_UI);
        cmd.set("#PageTitle.Text", t("My friends"));
        fill(cmd, events, store.getExternalData().getWorld());
    }

    private void fill(UICommandBuilder cmd, UIEventBuilder events, World world) {
        OpenPages.keys(cmd, events, player);
        drawing++;
        cmd.set("#StatusText.Text", status);
        cmd.clear("#Rows");
        List<String> asks = Friends.asking(me), friends = Friends.of(me), online = new ArrayList<>();
        for (PlayerRef p : Universe.get().getPlayers()) {
            String u = p.getUuid().toString();
            if (!u.equals(me) && !friends.contains(u) && !asks.contains(u) && online.size() < MOST_ONLINE) online.add(u);
        }
        friends.sort(Comparator.comparing((String u) -> !Clock.online(u)).thenComparing(u -> nameOf(u).toLowerCase(java.util.Locale.ROOT)));
        cmd.set("#Hint.Text", t(friends.isEmpty() && asks.isEmpty() ? "No friends yet. When a player is online here, press Add friend beside their name."
                : "A green gear means online. Visit takes you to a friend's island."));
        int i = 0;
        if (!asks.isEmpty()) i = head(cmd, i, "Wants to be your friend");
        for (String u : asks) {
            String row = person(cmd, i++, u, "", world);
            bind(events, key(cmd, row, "#A", "Accept"), "accept:" + u);
            bind(events, key(cmd, row, "#BRed", "Decline"), "decline:" + u);
        }
        if (!friends.isEmpty()) i = head(cmd, i, "Friends");
        for (String u : friends) {
            boolean sure = asking.equals(u);
            SocialStore.PlayerData d = SocialStore.playerIfKnown(u);
            String row = person(cmd, i++, u, sure ? "Remove this friend: are you sure?" : Clock.online(u) ? "Online"
                    : d != null && d.lastSeen > 0 ? Visits.ago(d.lastSeen) : "Offline", world);
            if (sure) {
                bind(events, key(cmd, row, "#A", "Cancel"), "unsure");
                bind(events, key(cmd, row, "#BRed", "Yes, remove"), "remove:" + u);
                continue;
            }
            bind(events, key(cmd, row, "#Go", "Visit"), "visit:" + u);
            bind(events, key(cmd, row, "#BRed", "Remove"), "ask:" + u);
        }
        if (!online.isEmpty()) i = head(cmd, i, "Online now");
        for (String u : online) {
            boolean waits = Friends.asked(me, u);
            String row = person(cmd, i++, u, waits ? "Asked. Waiting for an answer." : "", world);
            if (!waits) bind(events, key(cmd, row, "#A", "Add friend"), "add:" + u);
        }
    }

    private int head(UICommandBuilder cmd, int i, String text) {
        cmd.append("#Rows", "Pages/SkyIslands/SheetHead.ui");
        cmd.set("#Rows[" + i + "] #Title.Text", t(text));
        return i + 1;
    }

    private String key(UICommandBuilder cmd, String row, String id, String label) {
        cmd.set(row + " " + id + ".Text", t(label));
        cmd.set(row + " " + id + ".Visible", true);
        return row + " " + id;
    }

    private String person(UICommandBuilder cmd, int i, String uuid, String info, World world) {
        String row = "#Rows[" + i + "]";
        cmd.append("#Rows", ROW_UI);
        cmd.set(row + " #Name.Text", nameOf(uuid));
        cmd.set(row + " #Info.Text", info.isEmpty() ? "" : t(info));
        Clock.gear(cmd, row, Clock.online(uuid));
        int now = drawing;
        com.skyislands.cards.Cards.showFace(player, uuid, picture -> world.execute(() -> {
            if (gone || now != drawing || !player.isValid() || !OpenPages.isOpen(player, this)) return;
            UICommandBuilder up = new UICommandBuilder();
            up.set(row + " #Face.Background", picture);
            up.set(row + " #Nobody.Visible", false);
            sendUpdate(up, new UIEventBuilder(), false);
        }));
        return row;
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        if (gone) return;
        if (OpenPages.nav(player, this, a)) {
            gone = true;
            return;
        }
        int at = a.indexOf(':');
        String who = at < 0 ? "" : a.substring(at + 1), name = who.isEmpty() ? "" : nameOf(who);
        PlayerRef other = who.isEmpty() ? null : IslandService.onlinePlayer(who);
        status = "";
        asking = "";
        switch (at < 0 ? a : a.substring(0, at)) {
            case "add" -> {
                if (other == null) {
                    status = t("They already left.");
                    break;
                }
                switch (Friends.ask(me, who, System.currentTimeMillis())) {
                    case ASKED -> {
                        status = t("You asked " + name + ". They'll see it right away.");
                        Notice.VISITOR.show(other, player.getUsername() + " wants to be your friend", "Open /i, My character, My friends to answer.");
                    }
                    case FRIENDS -> friends(name, other);
                    case WAITING -> status = t("You already asked " + name + ". Give them a moment.");
                    case FULL -> status = t("That friends list is full.");
                    default -> {
                    }
                }
            }
            case "accept" -> {
                if (Friends.accept(me, who)) friends(name, other);
                else status = t("That friends list is full.");
            }
            case "decline" -> Friends.decline(me, who);
            case "ask" -> asking = who;
            case "remove" -> {
                if (Friends.remove(me, who)) status = t(name + " is no longer your friend.");
            }
            case "visit" -> {
                if (!Friends.of(me).contains(who)) return;
                gone = true;
                OpenPages.run(player, player, this, "island visit " + name);
                return;
            }
            case "unsure" -> {
            }
            default -> {
                return;
            }
        }
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        fill(cmd, events, store.getExternalData().getWorld());
        sendUpdate(cmd, events, false);
    }

    private void friends(String name, PlayerRef other) {
        status = t("You and " + name + " are friends now.");
        if (other != null) Notice.VISITOR.show(other, "You and " + player.getUsername() + " are friends now.");
    }
}
