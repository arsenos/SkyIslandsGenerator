package com.skyislands.mounts;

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
import com.skyislands.protect.IslandProtection;
import com.skyislands.social.Fr;
import com.skyislands.ui.Ask;
import com.skyislands.ui.Clock;
import com.skyislands.ui.OpenPages;

import javax.annotation.Nonnull;

/** DRAFT. The mount menu: /mount, and the Mounts key of the island menu. */
public final class MountsPage extends InteractiveCustomUIPage<MountsPage.Data> {

    private static final String UI = "Pages/SkyIslands/";

    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add().build();
        String action;
    }

    /** The keys, as they are at the start. Each player can change them in the game's Controls settings. */
    private static final String[][] KEYS = {
            {"W key", "Fly forward"}, {"Mouse", "Steer: the mount turns to where you look"}, {"A and D", "Go sideways"}, {"Space", "Go up"},
            {"Ctrl", "Go down"}, {"Shift", "Boost: faster, but it gets tired sooner"}, {"Alt in a turn", "Drift: slide through the turn"}, {"Wheel", "Camera closer or further"}, {"F key", "Get off your mount"}};

    private final PlayerRef player;
    private MountKind picked;
    private boolean keys, asking;
    private String status = "";

    private MountsPage(PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
        MountKind f = Mounts.out(player.getUuid());
        if (f == null) f = Mounts.favorite(player.getUuid());
        if (f == null) for (MountKind k : Mounts.mountsOf(player.getUuid())) if (f == null) f = k;
        picked = f == null ? MountKind.CLOCKSHEET_GHOST : f;
    }

    /** World thread. */
    public static void open(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        OpenPages.show(store, ref, new MountsPage(player));
    }

    private String t(String english) {
        return Fr.text(player, english);
    }

    private static void bind(UIEventBuilder events, String selector, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector, new EventData().append(Data.KEY_ACTION, action), false);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        cmd.append(UI + "MountsPage.ui");
        OpenPages.keys(cmd, events, player);
        Fr.ui(cmd, player, "#PageTitle.Text", "Your mounts", "#ShowKeys.Text", "How to fly", "#ShowStats.Text", "Its numbers", "#Favorite.Text", "Make favorite",
                "#FavoriteOff.Text", "Not my favorite", "#Settings.Text", "Settings", "#Home.Text", "Send home", "#Call.Text", "Call it", "#CallOff.Text", "Call it", "#Gift.Text", "Take my gift");
        for (String[] b : new String[][]{{"#ShowKeys", "keys"}, {"#ShowStats", "stats"}, {"#Favorite", "favorite"}, {"#FavoriteOff", "favorite"}, {"#Home", "home"}, {"#Call", "call"}, {"#Settings", "settings"}, {"#Gift", "gift"}}) bind(events, b[0], b[1]);
        int i = 0;
        for (MountKind k : MountKind.values()) {
            cmd.append("#Rows", UI + "MountRow.ui");
            cmd.set("#Rows[" + i + "] #Name.Text", MountCommand.name(player, k));
            bind(events, "#Rows[" + i++ + "] #Pick", "pick:" + k.id);
        }
        for (int j = 0; j < 6; j++) cmd.append("#Stats", UI + "MountStat.ui");
        for (int j = 0; j < KEYS.length; j++) {
            cmd.append("#Keys", UI + "MountKey.ui");
            cmd.set("#Keys[" + j + "] #Key.Text", t(KEYS[j][0]));
            cmd.set("#Keys[" + j + "] #Does.Text", t(KEYS[j][1]));
        }
        fill(cmd);
        if (asking) ask(cmd, events);
    }

    /** Are you sure: a first mount is for good. */
    private void ask(UICommandBuilder cmd, UIEventBuilder events) {
        Ask.show(cmd, events, player, false, "Your first mount", "", null, "Yes, this one", "No");
        String name = MountCommand.name(player, picked);
        Ask.text(cmd, Fr.isFrench(player) ? "Choisir " + name + " ? Tu ne peux pas changer après." : "Pick " + name + "? You can't change it later.");
    }

    /** How everything is now. No bindings here, so a press that counts twice does no harm. */
    private void fill(UICommandBuilder cmd) {
        var id = player.getUuid();
        MountKind out = Mounts.out(id), best = Mounts.favorite(id);
        int mine = Mounts.mountsOf(id).size(), i = 0;
        boolean gift = Mounts.giftOpen(id);
        cmd.set("#Hint.Text", gift ? t("Your first mount. It is a gift. Pick one. You can't change it later.") : mine + " / 6");
        for (MountKind k : MountKind.values()) {
            String row = "#Rows[" + i++ + "]";
            boolean has = Mounts.has(id, k);
            cmd.set(row + " #Info.Text", t(k == out ? "It is out now" : has ? "Ready" : gift && k.size() == MountKind.Size.SMALL ? "Free gift: pick one" : unlock(k)));
            cmd.set(row + " #Picked.Visible", k == picked);
            cmd.set(row + " #Plain.Visible", k != picked);
            cmd.set(row + " #Star.Visible", k == best);
            Clock.gear(cmd, row, has);
        }
        boolean has = Mounts.has(id, picked);
        cmd.set("#PickedName.Text", MountCommand.name(player, picked));
        cmd.set("#About.Text", t(about(picked)));
        MountSettings s = Mounts.SETTINGS;
        stat(cmd, 0, "Speed", s.get(picked, MountSettings.Key.CRUISE) / 20, n(s.get(picked, MountSettings.Key.CRUISE)) + " " + t("blocks a second"));
        stat(cmd, 1, "Boost", s.get(picked, MountSettings.Key.BOOST) / 20, n(s.get(picked, MountSettings.Key.BOOST)) + " " + t("blocks a second"));
        stat(cmd, 2, "Turning", picked.turn / 10, n(s.get(picked, MountSettings.Key.TURN)) + "° " + t("a second"));
        stat(cmd, 3, "Gliding", s.get(picked, MountSettings.Key.GLIDE) / 10, n(s.get(picked, MountSettings.Key.GLIDE)) + " / 10");
        stat(cmd, 4, "Energy", Math.min(1, s.get(picked, MountSettings.Key.STAMINA) / 420), n(s.get(picked, MountSettings.Key.STAMINA)) + " " + t("seconds"));
        stat(cmd, 5, "Seats", (1 + picked.passengers) / 2, t(picked.passengers > 0 ? "You and a friend" : "Only you"));
        cmd.set("#Stats.Visible", !keys);
        cmd.set("#Keys.Visible", keys);
        cmd.set("#ShowStats.Visible", keys);
        cmd.set("#ShowKeys.Visible", !keys);
        cmd.set("#Favorite.Visible", has && picked != best);
        cmd.set("#FavoriteOff.Visible", has && picked == best);
        cmd.set("#Home.Visible", out != null);
        cmd.set("#Call.Visible", has && picked != out);
        String off = "#CallOff";   // gray, no click
        boolean take = gift && !has && picked.size() == MountKind.Size.SMALL;
        cmd.set("#Gift.Visible", take);
        cmd.set(off + ".Visible", !has && !take);
        cmd.set("#Settings.Visible", IslandProtection.isAdmin(player));
        cmd.set("#StatusText.Text", status.isEmpty() ? "" : t(status));
    }

    private void stat(UICommandBuilder cmd, int i, String name, double part, String value) {
        cmd.set("#Stats[" + i + "] #Name.Text", t(name));
        cmd.set("#Stats[" + i + "] #Bar.Value", (float) Math.max(0, Math.min(1, part)));
        cmd.set("#Stats[" + i + "] #Value.Text", value);
    }

    private String n(double v) {
        String s = v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
        return Fr.isFrench(player) ? s.replace('.', ',') : s;
    }

    static String about(MountKind k) {
        return switch (k) {
            case CLOCKSHEET_GHOST -> "A ghost under a clockwork sheet. It has no pilot: the sheet flies by itself. Light and easy to steer.";
            case GEAR_ZOMBIE_BALLOON -> "A sleepy zombie turns the big crank. Calm, steady and good for long trips.";
            case GHOST_PIRATE_BOAT -> "A zombie captain at the ship's wheel. Wide and heavy. It turns slowly and carries a friend.";
            case PENDULUM_BAT -> "The quickest to turn. It is fast, but it gets tired soon.";
            case TOY_TRAIN_WHALE -> "A whale that puffs like a train. Slow, strong and it flies the longest. A friend can ride along.";
            case CRYSTAL_COFFIN_KITE -> "A kite of crystal. It has the strongest boost of all, and needs rest soon.";
        };
    }

    /** How a player gets it. At launch an admin gives them; the ways to earn them come later. */
    static String unlock(MountKind k) {
        return "Not yours yet";
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        if (OpenPages.nav(player, this, a)) return;
        if (asking) {
            if (!a.equals(Ask.MORE) && !a.equals(Ask.NO)) return;
            asking = false;
            status = a.equals(Ask.MORE) ? Mounts.gift(player, picked) : "";
            UICommandBuilder c = new UICommandBuilder();
            Ask.hide(c);
            fill(c);
            sendUpdate(c, false);
            return;
        }
        status = "";
        if (a.equals("gift")) {
            if (!Mounts.giftOpen(player.getUuid())) status = "You already have your gift.";
            else if (picked.size() == MountKind.Size.SMALL && !Mounts.has(player.getUuid(), picked)) {
                asking = true;
                UICommandBuilder c = new UICommandBuilder();
                UIEventBuilder ev = new UIEventBuilder();
                ask(c, ev);
                sendUpdate(c, ev, false);
                return;
            }
        } else if (a.startsWith("pick:")) {
            MountKind k = MountKind.of(a.substring(5));
            if (k != null) picked = k;
        } else if (a.equals("keys") || a.equals("stats")) keys = a.equals("keys");
        else if (a.equals("favorite")) Mounts.favorite(player.getUuid(), picked);
        else if (a.equals("settings")) {
            if (IslandProtection.isAdmin(player)) MountSettingsPage.open(player, ref, store);
            return;
        } else if (a.equals("home")) status = Mounts.dismiss(player) ? "Your mount flew home." : "You have no mount out.";
        else if (a.equals("call")) {
            status = Mounts.summon(player, picked, ref, store);
            if (Mounts.out(player.getUuid()) == picked) {   // it came: out of the way, the line goes to the chat
                MountCommand.say(player, status);
                OpenPages.close(player, this);
                return;
            }
        } else return;
        UICommandBuilder cmd = new UICommandBuilder();
        fill(cmd);
        sendUpdate(cmd, false);
    }
}
