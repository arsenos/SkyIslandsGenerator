package com.skyislands.command;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import org.joml.Vector3d;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.moderation.IslandBans;
import com.skyislands.moderation.IslandTrust;
import com.skyislands.protect.IslandFlags;
import com.skyislands.protect.Partners;
import com.skyislands.social.Visits;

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
 *
 * <p>Pull #22, item 1: two more tabs. "Name and arrival" (a text field for the island's name, and where visitors
 * arrive) and "Partners" (partners to end, requests to answer, and online neighbours to ask). Their buttons run the
 * same commands as typed (/island name, /island setvisit, /island partner ...) as the player, so every check in
 * those commands still counts.
 */
public final class IslandSettingsPage extends InteractiveCustomUIPage<IslandSettingsPage.Data> {
    static final String PAGE_UI = "Pages/SkyIslands/IslandSettingsPage.ui";
    static final String ROW_UI = "Pages/SkyIslands/IslandSettingsRow.ui";
    static final int MAX_ROWS = 12;

    /** The four tabs. */
    enum Tab { PERMS, TRUST, NAME, PARTNERS }

    public static final class Data {
        static final String KEY_ACTION = "Action";
        static final String KEY_NAME = "NameText";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .append(new KeyedCodec<>(KEY_NAME, Codec.STRING), (d, v) -> d.nameText = v, d -> d.nameText).add()
                .build();
        /** "close", "tab:perms", "tab:trust", "tab:name", "tab:partners", "flag:<KEY>", "untrust:<uuid>", "build:<uuid>",
         *  "visit:<uuid>", "name:save", "name:remove", "arrive:here", "arrive:spawn", "pask:<name>", "paccept:<name>",
         *  "pdeny:<name>", "pend:<name>". */
        String action;
        /** The name typed in the name box (only with "name:save"). */
        String nameText;

        public Data() {
        }
    }

    private final IslandService service;
    private final PlayerRef player;
    private final String plotId;
    private Tab tab;
    private String status = "";
    /** Partners: the name whose "End" was pressed once; a second press ends the partnership. */
    private String pendingEnd = "";

    private IslandSettingsPage(IslandService service, PlayerRef player, IslandPlot plot, Tab tab) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.service = service;
        this.player = player;
        this.plotId = plot.id();
        this.tab = tab;
    }

    static void open(IslandService service, PlayerRef player, Ref<EntityStore> ref, Store<EntityStore> store,
                     IslandPlot plot, Tab tab) {
        com.skyislands.ui.IslandMapPage.show(store, ref, new IslandSettingsPage(service, player, plot, tab));
    }

    private IslandPlot plot() {
        return service.registry().findById(plotId).orElse(null);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        cmd.append(PAGE_UI);
        com.skyislands.social.Fr.ui(cmd, player, "#NameLabel.Text", "Island name", "#NameSave.Text", "Save name",
                "#NameRemove.Text", "Remove name", "#ArriveHere.Text", "Visitors arrive where I stand",
                "#ArriveSpawn.Text", "Visitors arrive at the island spawn");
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
        bind(events, "#TabName", "tab:name");
        bind(events, "#TabPartners", "tab:partners");
        cmd.set("#TabPerms.Text", (tab == Tab.PERMS ? "> " : "") + fr(player, "Visitor permissions"));
        cmd.set("#TabTrust.Text", (tab == Tab.TRUST ? "> " : "") + fr(player, "Trusted players"));
        cmd.set("#TabName.Text", (tab == Tab.NAME ? "> " : "") + fr(player, "Name and arrival"));
        cmd.set("#TabPartners.Text", (tab == Tab.PARTNERS ? "> " : "") + fr(player, "Partners"));
        cmd.set("#StatusText.Text", fr(player, status));
        com.skyislands.social.Fr.ui(cmd, player, "#Close.Text", "Close");   // Pull #15 (item 21)
        cmd.clear("#Rows");
        cmd.set("#NamePanel.Visible", tab == Tab.NAME);
        IslandPlot plot = plot();
        if (plot == null) {
            cmd.set("#Title.Text", fr(player, "Island settings"));
            cmd.set("#Hint.Text", fr(player, "That island is gone."));
            return;
        }
        String where = IslandProtectCommands.label(service, plot);
        cmd.set("#Title.Text", where);
        if (tab == Tab.NAME) {
            fillName(cmd, events, plot);
            return;
        }
        if (tab == Tab.PARTNERS) {
            fillPartners(cmd, events, plot);
            return;
        }
        if (tab == Tab.PERMS) {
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

    /** Pull #22, item 1: the island's name in a text box, and where visitors arrive. */
    private void fillName(UICommandBuilder cmd, UIEventBuilder events, IslandPlot plot) {
        String name = Visits.nameOf(plot);
        cmd.set("#NameInput.Value", name == null ? "" : name);
        cmd.set("#Hint.Text", fr(player, "The name shows to visitors. Remove name clears it."));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#NameSave", new EventData()
                .append(Data.KEY_ACTION, "name:save").append(Data.KEY_NAME, "#NameInput.Value"), false);
        bind(events, "#NameRemove", "name:remove");
        bind(events, "#ArriveHere", "arrive:here");
        bind(events, "#ArriveSpawn", "arrive:spawn");
    }

    /** Pull #22, item 1: partners to end (press twice), requests to answer, and online neighbours to ask. */
    private void fillPartners(UICommandBuilder cmd, UIEventBuilder events, IslandPlot plot) {
        cmd.set("#Hint.Text", fr(player, "Partners share the sky between two islands that face each other, side by side."));
        List<String[]> rows = new ArrayList<>();   // {name, kind}: kind partner, request or ask
        for (String other : Partners.partnersOf(plot.id())) {
            IslandPlot o = service.registry().findById(other).orElse(null);
            if (o != null) rows.add(new String[]{o.ownerName(), "partner"});
        }
        for (Partners.Request r : Partners.requestsTo(player.getUuid())) rows.add(new String[]{r.fromName(), "request"});
        for (PlayerRef p : Universe.get().getPlayers()) {
            if (p.getUuid().equals(player.getUuid())) continue;
            boolean near = false;
            for (IslandPlot t : service.registry().findAllByOwner(p.getUuid().toString())) {
                if (Partners.strip(plot, t) != null && !Partners.arePartners(plot.id(), t.id())) {
                    near = true;
                    break;
                }
            }
            if (near) rows.add(new String[]{p.getUsername(), "ask"});
        }
        if (rows.isEmpty()) cmd.set("#Hint.Text", fr(player, "No partners yet. Nobody is online on a neighbouring island."));
        int i = 0;
        for (String[] r : rows) {
            if (i >= MAX_ROWS) break;
            String row = "#Rows[" + i + "]";
            String name = r[0];
            cmd.append("#Rows", ROW_UI);
            cmd.set(row + " #Name.Text", name);
            cmd.set(row + " #Value.Text", "");
            cmd.set(row + " #B.Visible", false);
            cmd.set(row + " #C.Visible", false);
            switch (r[1]) {
                case "partner" -> {
                    cmd.set(row + " #Info.Text", fr(player, "Partner"));
                    cmd.set(row + " #A.Text", fr(player, pendingEnd.equals(name) ? "Press again to end" : "End"));
                    bind(events, row + " #A", "pend:" + name);
                }
                case "request" -> {
                    cmd.set(row + " #Info.Text", fr(player, "Asks to partner up"));
                    cmd.set(row + " #A.Text", fr(player, "Accept"));
                    bind(events, row + " #A", "paccept:" + name);
                    cmd.set(row + " #B.Text", fr(player, "Decline"));
                    cmd.set(row + " #B.Visible", true);
                    bind(events, row + " #B", "pdeny:" + name);
                }
                default -> {
                    cmd.set(row + " #Info.Text", fr(player, "Online neighbour, not partners yet"));
                    cmd.set(row + " #A.Text", fr(player, "Ask"));
                    bind(events, row + " #A", "pask:" + name);
                }
            }
            i++;
        }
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
        if (a.startsWith("tab:")) {
            tab = switch (a) {
                case "tab:trust" -> Tab.TRUST;
                case "tab:name" -> Tab.NAME;
                case "tab:partners" -> Tab.PARTNERS;
                default -> Tab.PERMS;
            };
            status = "";
            pendingEnd = "";
        } else if (!allowed) {
            status = fr(player, "Only the island's owner can change this.");
        } else if (a.startsWith("name:") || a.startsWith("arrive:") || a.startsWith("pask:") || a.startsWith("paccept:")
                || a.startsWith("pdeny:") || a.startsWith("pend:")) {
            handleAction(a, data, store);
            return;   // the page is redrawn when the command has answered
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

    /**
     * Pull #22, item 1: runs the command the button stands for, as the player (the same checks as typing it). The
     * answer comes in the chat; the page is redrawn after it.
     */
    private void handleAction(String a, Data data, Store<EntityStore> store) {
        String command;
        if (a.equals("name:save")) {
            String text = data.nameText == null ? "" : data.nameText.strip();
            String plain = Visits.withoutQuotes(text);
            int n = plain.codePointCount(0, plain.length());
            if (plain.isEmpty() || n > Visits.NAME_MAX) {
                status = plain.isEmpty() ? fr(player, "Type a name first.")
                        : fr(player, "That name is too long: " + n + " characters. It can have " + Visits.NAME_MAX + " at most.");
                redraw(store);
                return;
            }
            command = "island name " + plain.replace("'", "\\'");   // a ' in front of a word would open a quote
        } else if (a.equals("name:remove")) {
            command = "island name clear";
        } else if (a.equals("arrive:here")) {
            command = "island setvisit";
        } else if (a.equals("arrive:spawn")) {
            command = "island setvisit clear";
        } else if (a.startsWith("pend:")) {
            String name = a.substring(5);
            if (!pendingEnd.equals(name)) {
                pendingEnd = name;   // the first press only asks
                status = fr(player, "Press End again to end the partnership.");
                redraw(store);
                return;
            }
            pendingEnd = "";
            command = "island partner end " + name;
        } else if (a.startsWith("paccept:")) {
            command = "island partner accept " + a.substring(8);
        } else if (a.startsWith("pdeny:")) {
            command = "island partner deny " + a.substring(6);
        } else {
            command = "island partner " + a.substring(5);   // pask:
        }
        status = fr(player, "Sent. The answer is in the chat.");
        try {
            CommandManager.get().handleCommand(player, command).whenComplete((v, err) -> {
                try {
                    World w = store.getExternalData().getWorld();
                    w.execute(() -> redraw(store));
                } catch (RuntimeException ignored) {
                    // the page was closed
                }
            });
        } catch (RuntimeException e) {
            status = fr(player, "That didn't work. Try again.");
            redraw(store);
        }
    }

    /** Redraws the page. World thread (the command's answer is sent there). A closed page is skipped: the answer is in the chat. */
    private void redraw(Store<EntityStore> store) {
        if (!com.skyislands.ui.OpenPages.isOpen(player, this)) return;
        try {
            UICommandBuilder cmd = new UICommandBuilder();
            UIEventBuilder events = new UIEventBuilder();
            fill(cmd, events);
            sendUpdate(cmd, events, false);
        } catch (RuntimeException ignored) {
            // the page was closed before the answer came
        }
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
