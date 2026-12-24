package com.skyislands.command;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import org.joml.Vector3d;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.moderation.IslandBans;
import com.skyislands.moderation.IslandTrust;
import com.skyislands.protect.IslandFlags;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Batch 13 (items 25, 29): /island permissions and /island trust (with no name) open this menu. Tab 1: every
 * visitor permission with an On / Off switch. Tab 2: who is trusted (with Remove), and the players online in
 * this world who aren't, closest first, with Build and Visit buttons. Picking chests for a chest-trusted
 * player stays a command (/island trust <player> chest), since it's done by opening the chests.
 */
public final class IslandSettingsPage extends InteractiveCustomUIPage<IslandSettingsPage.Data> {
    static final String PAGE_UI = "Pages/SkyIslands/IslandSettingsPage.ui";
    static final String ROW_UI = "Pages/SkyIslands/IslandSettingsRow.ui";
    static final int MAX_ROWS = 12;

    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        /** "close", "tab:perms", "tab:trust", "flag:<KEY>", "untrust:<uuid>", "build:<uuid>", "visit:<uuid>". */
        String action;

        public Data() {
        }
    }

    private final IslandService service;
    private final PlayerRef player;
    private final String plotId;
    private boolean trustTab;
    private String status = "";

    private IslandSettingsPage(IslandService service, PlayerRef player, IslandPlot plot, boolean trustTab) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.service = service;
        this.player = player;
        this.plotId = plot.id();
        this.trustTab = trustTab;
    }

    static void open(IslandService service, PlayerRef player, Ref<EntityStore> ref, Store<EntityStore> store,
                     IslandPlot plot, boolean trustTab) {
        com.skyislands.ui.IslandMapPage.show(store, ref, new IslandSettingsPage(service, player, plot, trustTab));
    }

    private IslandPlot plot() {
        return service.registry().findById(plotId).orElse(null);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        cmd.append(PAGE_UI);
        fill(cmd, events);
    }

    private static String fr(PlayerRef p, String en) {
        return com.skyislands.social.Fr.text(p, en);
    }

    private void bind(UIEventBuilder events, String selector, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector,
                new EventData().append(Data.KEY_ACTION, action), false);
    }

    private void fill(UICommandBuilder cmd, UIEventBuilder events) {
        bind(events, "#Close", "close");
        bind(events, "#TabPerms", "tab:perms");
        bind(events, "#TabTrust", "tab:trust");
        cmd.set("#TabPerms.Text", (trustTab ? "" : "> ") + fr(player, "Visitor permissions"));
        cmd.set("#TabTrust.Text", (trustTab ? "> " : "") + fr(player, "Trusted players"));
        cmd.set("#StatusText.Text", fr(player, status));
        com.skyislands.social.Fr.ui(cmd, player, "#Close.Text", "Close");   // Pull #15 (item 21)
        cmd.clear("#Rows");
        IslandPlot plot = plot();
        if (plot == null) {
            cmd.set("#Title.Text", fr(player, "Island settings"));
            cmd.set("#Hint.Text", fr(player, "That island is gone."));
            return;
        }
        String where = IslandProtectCommands.label(service, plot);
        cmd.set("#Title.Text", where);
        if (!trustTab) {
            cmd.set("#Hint.Text", fr(player, "What visitors can do here. Trusted players can always open doors and chests."));
            int i = 0;
            for (IslandFlags.Flag f : IslandFlags.Flag.values()) {
                boolean on = IslandFlags.get().get(plot.id(), f);
                String row = "#Rows[" + i + "]";
                cmd.append("#Rows", ROW_UI);
                cmd.set(row + " #Name.Text", IslandProtectCommands.settingName(f));
                cmd.set(row + " #Info.Text", fr(player, f.description));
                cmd.set(row + " #Value.Text", on ? "ON" : "OFF");
                cmd.set(row + " #A.Text", on ? fr(player, "Turn off") : fr(player, "Turn on"));
                cmd.set(row + " #B.Visible", false);
                cmd.set(row + " #C.Visible", false);
                bind(events, row + " #A", "flag:" + f.name());
                i++;
            }
            return;
        }
        cmd.set("#Hint.Text", fr(player, "Build = can build and open everything. Visit = can visit when the island is closed. "
                + "Chests = only the chests you tick."));
        int i = 0;
        // trusted now
        Map<String, String[]> trusted = new LinkedHashMap<>();   // uuid -> {name, level}
        for (String u : plot.trustedPlayers().stream().sorted().toList()) {
            trusted.put(u, new String[]{IslandProtectCommands.displayName(plot, u), "build"});
        }
        IslandTrust.chestPlayers(plot.id()).forEach((u, n) -> trusted.putIfAbsent(u, new String[]{n, "chests"}));
        IslandTrust.visitPlayers(plot.id()).forEach((u, n) -> trusted.putIfAbsent(u, new String[]{n, "visit"}));
        for (Map.Entry<String, String[]> e : trusted.entrySet()) {
            if (i >= MAX_ROWS) break;
            String row = "#Rows[" + i + "]";
            cmd.append("#Rows", ROW_UI);
            cmd.set(row + " #Name.Text", e.getValue()[0]);
            cmd.set(row + " #Info.Text", fr(player, "Trusted"));
            cmd.set(row + " #Value.Text", e.getValue()[1]);
            cmd.set(row + " #A.Text", fr(player, "Remove"));
            bind(events, row + " #A", "untrust:" + e.getKey());
            boolean build = "build".equals(e.getValue()[1]);
            cmd.set(row + " #B.Text", build ? fr(player, "Visit only") : fr(player, "Build"));
            bind(events, row + " #B", (build ? "visit:" : "build:") + e.getKey());
            cmd.set(row + " #C.Text", fr(player, "Chests"));   // Pull #21
            cmd.set(row + " #C.Visible", !build);
            if (!build) bind(events, row + " #C", "chests:" + e.getKey());
            i++;
        }
        // online players who could be trusted, closest first
        List<PlayerRef> others = new ArrayList<>();
        for (PlayerRef p : Universe.get().getPlayers()) {
            String u = p.getUuid().toString();
            if (u.equals(plot.ownerUuid()) || trusted.containsKey(u) || !sameWorld(p)) continue;
            others.add(p);
        }
        Vector3d me = pos(player);
        others.sort(java.util.Comparator.comparingDouble(p -> dist2(me, pos(p))));
        for (PlayerRef p : others) {
            if (i >= MAX_ROWS) break;
            String row = "#Rows[" + i + "]";
            cmd.append("#Rows", ROW_UI);
            cmd.set(row + " #Name.Text", p.getUsername());
            cmd.set(row + " #Info.Text", fr(player, "Online, not trusted"));
            cmd.set(row + " #Value.Text", "");
            cmd.set(row + " #A.Text", fr(player, "Build"));
            bind(events, row + " #A", "build:" + p.getUuid());
            cmd.set(row + " #B.Text", fr(player, "Visit"));
            bind(events, row + " #B", "visit:" + p.getUuid());
            cmd.set(row + " #C.Text", fr(player, "Chests"));
            bind(events, row + " #C", "chests:" + p.getUuid());
            i++;
        }
        if (i == 0) cmd.set("#Hint.Text", fr(player, "Nobody is trusted yet, and nobody else is online in this world."));
    }

    private boolean sameWorld(PlayerRef p) {
        try {
            return java.util.Objects.equals(p.getWorldUuid(), player.getWorldUuid());
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static Vector3d pos(PlayerRef p) {
        try {
            return p.getTransform().getPosition();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static double dist2(Vector3d a, Vector3d b) {
        if (a == null || b == null) return Double.MAX_VALUE;
        double dx = a.x - b.x, dz = a.z - b.z;
        return dx * dx + dz * dz;
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        if (a.equals("close")) {
            close();
            return;
        }
        IslandPlot plot = plot();
        // only the owner (or staff) may change anything: the island was picked by targetIsland on open
        boolean allowed = plot != null && (plot.ownerUuid().equals(player.getUuid().toString())
                || com.skyislands.protect.IslandProtection.isAdmin(player));
        if (a.equals("tab:perms") || a.equals("tab:trust")) {
            trustTab = a.equals("tab:trust");
            status = "";
        } else if (!allowed) {
            status = fr(player, "Only the island's owner can change this.");
        } else if (a.startsWith("flag:")) {
            try {
                IslandFlags.Flag f = IslandFlags.Flag.valueOf(a.substring(5));
                boolean on = !IslandFlags.get().get(plot.id(), f);
                IslandFlags.get().set(plot.id(), f, on);
                status = IslandProtectCommands.settingName(f) + ": " + (on ? "ON" : "OFF");
            } catch (IllegalArgumentException e) {
                status = "";
            }
        } else if (a.startsWith("untrust:")) {
            status = untrust(plot, a.substring(8));
        } else if (a.startsWith("chests:")) {
            // Pull #21: the chest level (the player keeps any chest they already had), then the list to tick
            String uuid = a.substring(7);
            if (IslandBans.isBanned(plot, uuid)) {
                status = fr(player, "That player is banned here. Use /island unban first.");
            } else if (!uuid.equals(plot.ownerUuid()) && !plot.trustedPlayers().contains(uuid)) {
                PlayerRef target = IslandService.onlinePlayer(uuid);
                String name = target != null ? target.getUsername() : IslandTrust.containers(plot.id()).get(uuid);
                if (name != null) {
                    IslandTrust.addChestPlayer(plot.id(), uuid, name);
                    IslandChestsPage.open(service, player, plot, uuid);
                    return;
                }
            }
        } else if (a.startsWith("build:") || a.startsWith("visit:")) {
            status = trust(plot, a.substring(6), a.startsWith("build:"));
        }
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        fill(cmd, events);
        sendUpdate(cmd, events, false);
    }

    private String untrust(IslandPlot plot, String uuid) {
        String shown = IslandProtectCommands.displayName(plot, uuid);
        boolean wasBuild = plot.trustedPlayers().contains(uuid);
        boolean wasOther = IslandTrust.removeContainers(plot.id(), uuid);
        if (wasBuild) {
            Set<String> t = new HashSet<>(plot.trustedPlayers());
            t.remove(uuid);
            service.registry().replace(plot.withTrusted(t));
            IslandFlags.get().forgetTrustedName(plot.id(), uuid);
        }
        return wasBuild || wasOther ? fr(player, shown + " is no longer trusted.") : "";
    }

    private String trust(IslandPlot plot, String uuid, boolean build) {
        if (uuid.equals(plot.ownerUuid())) return "";
        if (IslandBans.isBanned(plot, uuid)) return fr(player, "That player is banned here. Use /island unban first.");
        PlayerRef target = IslandService.onlinePlayer(uuid);
        String name = target != null ? target.getUsername() : IslandProtectCommands.displayName(plot, uuid);
        String where = IslandProtectCommands.label(service, plot);
        boolean isBuild = plot.trustedPlayers().contains(uuid);
        if (build) {
            if (isBuild) return "";
            IslandTrust.removeContainers(plot.id(), uuid);
            Set<String> t = new HashSet<>(plot.trustedPlayers());
            t.add(uuid);
            service.registry().replace(plot.withTrusted(t));
            IslandFlags.get().rememberTrustedName(plot.id(), uuid, name);
            if (target != null) {
                target.sendMessage(com.skyislands.social.Fr.raw(target, "[Sky Islands] " + player.getUsername() + " trusted you on " + where
                        + ". You can build there now."));
            }
            return fr(player, name + " can now build on " + where + ".");
        }
        if (isBuild) {
            Set<String> t = new HashSet<>(plot.trustedPlayers());
            t.remove(uuid);
            service.registry().replace(plot.withTrusted(t));
            IslandFlags.get().forgetTrustedName(plot.id(), uuid);
        }
        IslandTrust.removeContainers(plot.id(), uuid);
        IslandTrust.addVisit(plot.id(), uuid, name);
        if (target != null) {
            target.sendMessage(com.skyislands.social.Fr.raw(target, "[Sky Islands] " + player.getUsername() + " added you as a visitor friend of " + where + "."));
        }
        return fr(player, name + " can now visit " + where + " even when it's closed to visitors.");
    }
}
