package com.skyislands.mounts;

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
import com.skyislands.ui.OpenPages;

import javax.annotation.Nonnull;
import java.util.List;

/** DRAFT. Admins only: every number of the mounts and the mobs, changed while the server runs. Every press asks again whether they are an admin. */
public final class MountSettingsPage extends InteractiveCustomUIPage<MountsPage.Data> {

    private static final String UI = "Pages/SkyIslands/";
    private static final int THINGS = MountKind.values().length + MobSettings.Mob.values().length;

    private final PlayerRef player;
    /** 0 to 5: a mount. 6 to 8: a mob. */
    private int picked;
    private boolean log, asking;
    private String status = "";

    private MountSettingsPage(PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, MountsPage.Data.CODEC);
        this.player = player;
    }

    public static void open(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        if (IslandProtection.isAdmin(player)) OpenPages.show(store, ref, new MountSettingsPage(player));
    }

    private String t(String english) {
        return Fr.text(player, english);
    }

    private MountKind mount() {
        return picked < MountKind.values().length ? MountKind.values()[picked] : null;
    }

    private MobSettings.Mob mob() {
        return MobSettings.Mob.values()[picked - MountKind.values().length];
    }

    private String nameOf(int i) {
        boolean fr = Fr.isFrench(player);
        if (i < MountKind.values().length) return fr ? MountKind.values()[i].french : MountKind.values()[i].english;
        MobSettings.Mob m = MobSettings.Mob.values()[i - MountKind.values().length];
        return fr ? m.french : m.english;
    }

    private static void bind(UIEventBuilder events, String selector, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector, new EventData().append(MountsPage.Data.KEY_ACTION, action), false);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        asking = false;
        cmd.append(UI + "MountSettingsPage.ui");
        Fr.ui(cmd, player, "#PageTitle.Text", "Mount and mob settings", "#Hint.Text", "A change works right away for everybody. Every change is written down.", "#Reset.Text", "Start values");
        fill(cmd, events);
    }

    private void fill(UICommandBuilder cmd, UIEventBuilder events) {
        OpenPages.keys(cmd, events, player);
        bind(events, "#Reset", "reset");
        bind(events, "#Log", "log");
        cmd.set("#Log.Text", t(log ? "The numbers" : "Last changes"));
        cmd.clear("#Rows");
        for (int i = 0; i < THINGS; i++) {
            String row = "#Rows[" + i + "]";
            cmd.append("#Rows", UI + "MountRow.ui");
            cmd.set(row + " #Name.Text", nameOf(i));
            cmd.set(row + " #Info.Text", t(i < MountKind.values().length ? "Mount" : MobSettings.Mob.values()[i - MountKind.values().length].launch ? "Mob" : "Mob, not in the game yet"));
            com.skyislands.ui.Clock.gear(cmd, row, i < MountKind.values().length || MobSettings.Mob.values()[i - MountKind.values().length].launch);
            cmd.set(row + " #Picked.Visible", i == picked);
            cmd.set(row + " #Plain.Visible", i != picked);
            bind(events, row + " #Pick", "pick:" + i);
        }
        cmd.clear("#Numbers");
        if (log) {
            List<String> lines = Mounts.lastChanges();
            int n = 0;
            for (String l : lines.isEmpty() ? List.of(t("Nothing was changed since the server started.")) : lines) {
                cmd.append("#Numbers", UI + "MountKey.ui");
                cmd.set("#Numbers[" + n + "] #Key.Visible", false);
                cmd.set("#Numbers[" + n++ + "] #Does.Text", l);
            }
        } else if (mount() != null) {
            int n = 0;
            for (MountSettings.Key k : MountSettings.Key.values()) number(cmd, events, n++, Fr.isFrench(player) ? k.french : k.english, k.id, Mounts.SETTINGS.get(mount(), k), MountSettings.normal(mount(), k));
        } else {
            int n = 0;
            for (MobSettings.Key k : MobSettings.Key.values()) number(cmd, events, n++, Fr.isFrench(player) ? k.french : k.english, k.id, Mounts.MOBS.get(mob(), k), mob().normal[k.ordinal()]);
        }
        cmd.set("#StatusText.Text", status);
    }

    private void number(UICommandBuilder cmd, UIEventBuilder events, int i, String name, String id, double now, double start) {
        String row = "#Numbers[" + i + "]";
        cmd.append("#Numbers", UI + "MountNumberRow.ui");
        cmd.set(row + " #Name.Text", name);
        cmd.set(row + " #Value.Text", show(now));
        cmd.set(row + " #Was.Text", now == start ? "" : t("start:") + " " + show(start));
        bind(events, row + " #Less", "less:" + id);
        bind(events, row + " #More", "more:" + id);
    }

    private String show(double v) {
        String s = v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(Math.round(v * 100) / 100.0);
        return Fr.isFrench(player) ? s.replace('.', ',') : s;
    }

    /** One step, on the steps themselves, so 3.0000001 never happens, and never past the end. */
    static double step(double now, double step, double min, double max, boolean more) {
        double v = Math.round((now + (more ? step : -step)) / step) * step;
        return Math.max(min, Math.min(max, Math.round(v * 1000) / 1000.0));
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull MountsPage.Data data) {
        String a = data.action == null ? "" : data.action;
        if (asking) {
            if (a.equals("close")) {
                OpenPages.nav(player, this, a);
                return;
            }
            if (!a.equals(Ask.YES) && !a.equals(Ask.NO)) return;
            asking = false;
            if (a.equals(Ask.YES)) {
                boolean done = mount() != null ? Mounts.reset(player, mount()) : Mounts.reset(player, mob());
                status = nameOf(picked) + ": " + t(done ? "All its numbers are back to the start values." : "Only an admin can do this.");
            }
            redraw(true);
            return;
        }
        if (OpenPages.nav(player, this, a)) return;
        if (!IslandProtection.isAdmin(player)) return;
        status = "";
        if (a.startsWith("pick:")) {
            int i;
            try {
                i = Integer.parseInt(a.substring(5));
            } catch (NumberFormatException e) {
                return;
            }
            if (i < 0 || i >= THINGS) return;
            picked = i;
            log = false;
        } else if (a.equals("log")) log = !log;
        else if (a.equals("reset")) {
            asking = true;
            UICommandBuilder cmd = new UICommandBuilder();
            UIEventBuilder events = new UIEventBuilder();
            Ask.show(cmd, events, player, true, "Back to the start values?", "", "Yes, put them back", null, "Cancel");
            Ask.text(cmd, nameOf(picked) + "\n\n" + t("All its numbers go back to how they were at the start. Everybody feels it right away."));
            sendUpdate(cmd, events, false);
            return;
        } else if (a.startsWith("less:") || a.startsWith("more:")) {
            boolean more = a.startsWith("more:");
            String id = a.substring(5), no;
            if (mount() != null) {
                MountSettings.Key k = MountSettings.Key.of(id);
                if (k == null) return;
                no = Mounts.set(player, mount(), k, step(Mounts.SETTINGS.get(mount(), k), k.step, k.min, k.max, more));
            } else {
                MobSettings.Key k = MobSettings.Key.of(id);
                if (k == null) return;
                no = Mounts.set(player, mob(), k, step(Mounts.MOBS.get(mob(), k), k.step, k.min, k.max, more));
            }
            status = no == null ? t("Changed. It works right away, also for mounts in the air.") : t(no);
        } else return;
        redraw(false);
    }

    private void redraw(boolean hide) {
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        if (hide) Ask.hide(cmd);
        fill(cmd, events);
        sendUpdate(cmd, events, false);
    }
}
