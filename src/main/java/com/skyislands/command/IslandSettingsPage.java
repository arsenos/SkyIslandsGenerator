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
import com.skyislands.ui.Wanted;
import com.skyislands.protect.Partners;
import com.skyislands.social.Visits;
import com.skyislands.ui.Clock;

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
 * <p>Pull #22, item 1: two more tabs. "Change name" (a text field for the island's name; where visitors arrive
 * is in the menu since Pull #31) and "Allies" (partners to end, requests to answer, and online neighbours to ask). Their buttons run the
 * same commands as typed (/island name, /island setvisit, /island partner ...) as the player, so every check in
 * those commands still counts.
 *
 * <p>Pull #34: three tabs are left, together "Permissions And Allies". Change name and Visitors are pages of their own, without tabs,
 * opened by their buttons in the island menu.
 */
public final class IslandSettingsPage extends InteractiveCustomUIPage<IslandSettingsPage.Data> implements com.skyislands.ui.OpenPages.Steps {
    static final String PAGE_UI = "Pages/SkyIslands/IslandSettingsPage.ui";
    static final String ROW_UI = "Pages/SkyIslands/IslandSettingsRow.ui";
    static final int MAX_ROWS = 12;
    /** Rows of the Visitors tab; the list scrolls. */
    private static final int MAX_VISITORS = 60;

    /** Three tabs, and two that are a page of their own (NAME, VISITORS). */
    enum Tab { PERMS, TRUST, NAME, PARTNERS, VISITORS }

    public static final class Data {
        static final String KEY_ACTION = "Action";
        static final String KEY_NAME = "@NameText";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .append(new KeyedCodec<>(KEY_NAME, Codec.STRING), (d, v) -> d.nameText = v, d -> d.nameText).add()
                .build();
        /** "close", "tab:perms", "tab:trust", "tab:partners", "flag:<KEY>:on" (or off), "untrust:<uuid>", "build:<uuid>",
         *  "visit:<uuid>", "name:save", "name:remove", "pask:<name>", "paccept:<name>",
         *  "pdeny:<name>", "pend:<name>", "kick:<uuid>", "ban:<uuid>" (both ask first), "sure", "unsure", "unban:<uuid>". */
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
    /** Visitors: "kick:<uuid>" or "ban:<uuid>" that waits for "Are you sure?", or "". */
    private String asking = "";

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
                "#NameRemove.Text", "Remove name");
        if (tab == Tab.NAME) {   // only a text box and two keys: a small frame
            com.hypixel.hytale.server.core.ui.Anchor frame = new com.hypixel.hytale.server.core.ui.Anchor();
            frame.setWidth(com.hypixel.hytale.server.core.ui.Value.of(760));
            frame.setHeight(com.hypixel.hytale.server.core.ui.Value.of(500));
            cmd.setObject("#Frame.Anchor", frame);
        }
        fill(cmd, events);
    }

    private static String fr(PlayerRef p, String en) {
        return com.skyislands.social.Fr.text(p, en);
    }

    /** The switches' names on the page; the commands keep their short ones. */
    private static final Map<String, String> SETTING_NAMES = Map.of("VISITORS_CAN_OPEN_DOORS", "Doors", "VISITORS_CAN_USE_CONTAINERS", "Chests",
            "PVP", "Fighting (PvP)", "VISITORS_CAN_USE_FURNITURE", "Furniture", "VISITORS_CAN_PICK_UP", "Picking up items",
            "VISITS_OPEN", "Open to visits");

    private void bind(UIEventBuilder events, String selector, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector,
                new EventData().append(Data.KEY_ACTION, action), false);
    }

    private boolean alone() {
        return tab == Tab.NAME || tab == Tab.VISITORS;
    }

    @Override
    public String step() {
        return tab.name();
    }

    @Override
    public void goTo(@Nonnull String step, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        tab = Tab.valueOf(step);
        status = "";
        pendingEnd = "";
        asking = "";
        redraw(store);
    }

    private void fill(UICommandBuilder cmd, UIEventBuilder events) {
        com.skyislands.ui.OpenPages.keys(cmd, events, player);
        bind(events, "#TabPerms", "tab:perms");
        bind(events, "#TabTrust", "tab:trust");
        bind(events, "#TabPartners", "tab:partners");
        cmd.set("#Tabs.Visible", !alone());
        cmd.set("#Title.Text", fr(player, tab == Tab.NAME ? "Change name" : tab == Tab.VISITORS ? "Visitors" : "Permissions And Allies"));
        Clock.tab(cmd, "#TabPerms", fr(player, "Visitor permissions"), tab == Tab.PERMS);
        Clock.tab(cmd, "#TabTrust", fr(player, "Trusted players"), tab == Tab.TRUST);
        Clock.tab(cmd, "#TabPartners", fr(player, "Allies"), tab == Tab.PARTNERS);
        cmd.set("#StatusText.Text", fr(player, status));
        cmd.clear("#Rows");
        cmd.set("#NamePanel.Visible", tab == Tab.NAME);
        IslandPlot plot = plot();
        if (plot == null) {
            cmd.set("#Where.Text", "");
            cmd.set("#Hint.Text", fr(player, "That island is gone."));
            return;
        }
        String where = IslandProtectCommands.label(service, plot);
        String own = Visits.nameOf(plot);   // an island's own name stays as it is
        cmd.set("#Where.Text", own != null ? own : fr(player, plot.isStarter() ? "Starter Lobby" : where));
        if (tab == Tab.NAME) {
            fillName(cmd, events, plot);
            return;
        }
        if (tab == Tab.PARTNERS) {
            fillPartners(cmd, events, plot);
            return;
        }
        if (tab == Tab.VISITORS) {
            fillVisitors(cmd, events, plot);
            return;
        }
        if (tab == Tab.PERMS) {
            cmd.set("#Hint.Text", fr(player, "What visitors can do here. Trusted players can always open doors and chests."));
            int i = 0;
            for (IslandFlags.Flag f : IslandFlags.Flag.values()) {
                boolean on = IslandFlags.get().get(plot.id(), f);
                String row = "#Rows[" + i + "]";
                cmd.append("#Rows", ROW_UI);
                cmd.set(row + " #Name.Text", fr(player, SETTING_NAMES.getOrDefault(f.name(), IslandProtectCommands.settingName(f))));
                cmd.set(row + " #Info.Text", fr(player, f.description));
                cmd.set(row + " #Value.Text", fr(player, on ? "ON" : "OFF"));
                Clock.gear(cmd, row, on);
                bind(events, Clock.key(cmd, row, "#A", fr(player, on ? "Turn off" : "Turn on"), on), Wanted.key("flag", f.name(), on));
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
            cmd.set(row + " #Value.Text", fr(player, switch (e.getValue()[1]) {
                case "build" -> "Builds";
                case "chests" -> "Chests";
                default -> "Visits";
            }));
            Clock.gear(cmd, row, Clock.online(e.getKey()));
            bind(events, Clock.key(cmd, row, "#A", fr(player, "Remove"), true), "untrust:" + e.getKey());
            boolean build = "build".equals(e.getValue()[1]);
            bind(events, Clock.key(cmd, row, "#B", fr(player, build ? "Visit only" : "Build"), build), (build ? "visit:" : "build:") + e.getKey());
            if (!build) bind(events, Clock.key(cmd, row, "#C", fr(player, "Chests"), false), "chests:" + e.getKey());   // Pull #21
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
            Clock.gear(cmd, row, true);
            bind(events, Clock.key(cmd, row, "#A", fr(player, "Build"), false), "build:" + p.getUuid());
            bind(events, Clock.key(cmd, row, "#B", fr(player, "Visit"), false), "visit:" + p.getUuid());
            bind(events, Clock.key(cmd, row, "#C", fr(player, "Chests"), false), "chests:" + p.getUuid());
            i++;
        }
        if (i == 0) cmd.set("#Hint.Text", fr(player, "Nobody is trusted yet, and nobody else is online in this world."));
    }

    /** Pull #22, item 1: the island's name in a text box. */
    private void fillName(UICommandBuilder cmd, UIEventBuilder events, IslandPlot plot) {
        String name = Visits.nameOf(plot);
        cmd.set("#NameInput.Value", name == null ? "" : name);
        cmd.set("#Hint.Text", fr(player, "The name shows to visitors. Remove name clears it."));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#NameSave", new EventData()
                .append(Data.KEY_ACTION, "name:save").append(Data.KEY_NAME, "#NameInput.Value"), false);
        bind(events, "#NameRemove", "name:remove");
    }

    /** Pull #22, item 1: partners to end (press twice), requests to answer, and online neighbours to ask. */
    private void fillPartners(UICommandBuilder cmd, UIEventBuilder events, IslandPlot plot) {
        cmd.set("#Hint.Text", fr(player, "Allies share the sky between two islands that face each other, side by side."));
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
        if (rows.isEmpty()) cmd.set("#Hint.Text", fr(player, "No allies yet. Nobody is online on a neighbouring island."));
        int i = 0;
        for (String[] r : rows) {
            if (i >= MAX_ROWS) break;
            String row = "#Rows[" + i + "]";
            String name = r[0];
            cmd.append("#Rows", ROW_UI);
            cmd.set(row + " #Name.Text", name);
            cmd.set(row + " #Value.Text", "");
            switch (r[1]) {
                case "partner" -> {
                    cmd.set(row + " #Info.Text", fr(player, "Ally"));
                    bind(events, Clock.key(cmd, row, "#A", fr(player, pendingEnd.equals(name) ? "Press again to end" : "End"), true), "pend:" + name);
                }
                case "request" -> {
                    cmd.set(row + " #Info.Text", fr(player, "Asks to be your ally"));
                    bind(events, Clock.key(cmd, row, "#A", fr(player, "Accept"), false), "paccept:" + name);
                    bind(events, Clock.key(cmd, row, "#B", fr(player, "Decline"), true), "pdeny:" + name);
                }
                default -> {
                    cmd.set(row + " #Info.Text", fr(player, "Online neighbour, not allies yet"));
                    Clock.gear(cmd, row, true);
                    bind(events, Clock.key(cmd, row, "#A", fr(player, "Ask"), false), "pask:" + name);
                }
            }
            i++;
        }
    }

    /** One line of the Visitors tab. {@code info}: the small line, in English. */
    private record Visitor(String uuid, String name, String info, boolean here, boolean online, boolean banned) {
    }

    /** Pull #33: the groups of the Visitors tab, in order: who is here, who came lately (with the time), who is banned, who else is online. */
    private Map<String, List<Visitor>> visitors(IslandPlot plot) {
        List<Visitor> here = new ArrayList<>(), last = new ArrayList<>(), banned = new ArrayList<>(), online = new ArrayList<>();
        Map<String, String> bans = IslandBans.bans(plot.id());
        Map<String, Visits.Visit> came = new LinkedHashMap<>();   // each player's newest visit
        for (Visits.Visit v : Visits.visits(plot, MAX_VISITORS)) {
            if (!v.uuid().equals(plot.ownerUuid()) && !v.uuid().equals(player.getUuid().toString()) && !bans.containsKey(v.uuid())) came.putIfAbsent(v.uuid(), v);
        }
        for (PlayerRef p : Universe.get().getPlayers()) {
            String u = p.getUuid().toString();
            if (u.equals(plot.ownerUuid()) || p.getUuid().equals(player.getUuid()) || bans.containsKey(u)) continue;
            if (IslandBans.isInside(p, plot)) {
                Visits.Visit v = came.remove(u);
                here.add(new Visitor(u, p.getUsername(), v == null ? "On this island now" : "Came " + Visits.ago(v.time()), true, true, false));
            } else if (!came.containsKey(u)) {
                online.add(new Visitor(u, p.getUsername(), "Online", false, true, false));
            }
        }
        for (Visits.Visit v : came.values()) last.add(new Visitor(v.uuid(), v.name(), Visits.ago(v.time()), false, Clock.online(v.uuid()), false));
        bans.forEach((u, n) -> banned.add(new Visitor(u, n, "Banned from this island", false, Clock.online(u), true)));
        Map<String, List<Visitor>> out = new LinkedHashMap<>();
        out.put("Here now", here);
        out.put("Last visits", last);
        out.put("Banned", banned);
        out.put("Online, not here", online);
        return out;
    }

    private void fillVisitors(UICommandBuilder cmd, UIEventBuilder events, IslandPlot plot) {
        Map<String, List<Visitor>> all = visitors(plot);
        cmd.set("#Hint.Text", fr(player, "Kick sends someone to the Starter Lobby. Ban also keeps them away."));
        int i = 0, shown = 0;
        for (Map.Entry<String, List<Visitor>> group : all.entrySet()) {
            boolean always = group.getKey().equals("Here now") || group.getKey().equals("Last visits");
            if (group.getValue().isEmpty() && !always) continue;
            cmd.append("#Rows", "Pages/SkyIslands/SheetHead.ui");
            cmd.set("#Rows[" + i++ + "] #Title.Text", fr(player, group.getKey()));
            if (group.getValue().isEmpty()) {   // say so instead of an empty heading
                String row = "#Rows[" + i++ + "]";
                cmd.append("#Rows", ROW_UI);
                cmd.set(row + " #Name.Text", fr(player, "Nobody"));
                cmd.set(row + " #Info.Text", fr(player, group.getKey().equals("Here now") ? "No visitor is on your island right now." : "Nobody has visited yet. Invite a friend to come and see your island!"));
                cmd.set(row + " #Value.Text", "");
                continue;
            }
            for (Visitor v : group.getValue()) {
                if (shown++ >= MAX_VISITORS) break;
                visitorRow(cmd, events, "#Rows[" + i++ + "]", v);
            }
        }
    }

    private void visitorRow(UICommandBuilder cmd, UIEventBuilder events, String row, Visitor v) {
        cmd.append("#Rows", ROW_UI);
        cmd.set(row + " #Name.Text", v.name());
        cmd.set(row + " #Value.Text", "");
        Clock.gear(cmd, row, v.online());
        if (asking.equals("kick:" + v.uuid()) || asking.equals("ban:" + v.uuid())) {
            boolean kick = asking.startsWith("kick:");
            cmd.set(row + " #Info.Text", fr(player, kick ? "Kick them: are you sure?" : "Ban them: are you sure?"));
            bind(events, Clock.key(cmd, row, "#A", fr(player, kick ? "Yes, kick" : "Yes, ban"), true), "sure");
            bind(events, Clock.key(cmd, row, "#B", fr(player, "Cancel"), false), "unsure");
            return;
        }
        cmd.set(row + " #Info.Text", fr(player, v.info()));
        if (v.banned()) {
            bind(events, Clock.key(cmd, row, "#A", fr(player, "Unban"), false), "unban:" + v.uuid());
            return;
        }
        if (v.here()) bind(events, Clock.key(cmd, row, "#A", fr(player, "Kick"), true), "kick:" + v.uuid());
        bind(events, Clock.key(cmd, row, "#B", fr(player, "Ban"), true), "ban:" + v.uuid());
    }

    /** Pull #28: a key of the Visitors tab. Returns what to say. World thread; the caller checked that this is the owner or staff. */
    private String visitorAction(IslandPlot plot, String a) {
        String was = asking;
        asking = "";
        if (a.equals("unsure")) return "";
        if (a.startsWith("unban:")) {
            String uuid = a.substring(6), name = IslandBans.bans(plot.id()).get(uuid);
            return name != null && IslandBans.unban(plot.id(), uuid)
                    ? name + " can visit " + IslandProtectCommands.label(service, plot) + " again." : "";
        }
        if (!a.equals("sure")) {   // the first press only asks
            asking = a;
            return "";
        }
        String uuid = was.substring(was.indexOf(':') + 1);
        if (was.startsWith("kick:")) {
            PlayerRef target = IslandService.onlinePlayer(uuid);
            return target == null ? "They already left." : IslandModCommands.kick(service, plot, player, target);
        }
        if (!was.startsWith("ban:")) return "";
        for (List<Visitor> group : visitors(plot).values()) for (Visitor v : group) if (v.uuid().equals(uuid)) return IslandModCommands.ban(service, plot, player, uuid, v.name());
        return "They already left.";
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
        if (com.skyislands.ui.OpenPages.nav(player, this, a)) return;
        IslandPlot plot = plot();
        // only the owner (or staff) may change anything: the island was picked by targetIsland on open
        boolean allowed = plot != null && (plot.ownerUuid().equals(player.getUuid().toString())
                || com.skyislands.protect.IslandProtection.isAdmin(player));
        if (a.startsWith("tab:")) {
            if (alone()) return;
            String was = step();
            tab = switch (a) {
                case "tab:trust" -> Tab.TRUST;
                case "tab:partners" -> Tab.PARTNERS;
                default -> Tab.PERMS;
            };
            com.skyislands.ui.OpenPages.stepped(this, was);
            status = "";
            pendingEnd = "";
            asking = "";
        } else if (!allowed) {
            status = fr(player, "Only the island's owner can change this.");
        } else if (a.startsWith("name:") || a.startsWith("pask:") || a.startsWith("paccept:")
                || a.startsWith("pdeny:") || a.startsWith("pend:")) {
            handleAction(a, data, store);
            return;   // the page is redrawn when the command has answered
        } else if (Wanted.read("flag", a) instanceof Wanted w) {   // Pull #47: on or off, never "the other way"
            try {
                IslandFlags.Flag f = IslandFlags.Flag.valueOf(w.what());
                boolean on = w.on();
                if (IslandFlags.get().get(plot.id(), f) != on) IslandFlags.get().set(plot.id(), f, on);
                status = fr(player, SETTING_NAMES.getOrDefault(f.name(), IslandProtectCommands.settingName(f))) + ": " + fr(player, on ? "ON" : "OFF");
            } catch (IllegalArgumentException e) {
                status = "";
            }
        } else if (a.startsWith("kick:") || a.startsWith("ban:") || a.startsWith("unban:") || a.equals("sure") || a.equals("unsure")) {
            status = fr(player, visitorAction(plot, a));
        } else if (a.startsWith("untrust:")) {
            status = untrust(plot, a.substring(8));
        } else if (a.startsWith("chests:")) {
            // Pull #21: the chest level (the player keeps any chest they already had), then the list to tick
            String uuid = a.substring(7);
            if (IslandBans.isBanned(plot, uuid)) {
                status = fr(player, "That player is banned here. Use /i unban first.");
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
        } else if (a.startsWith("pend:")) {
            String name = a.substring(5);
            if (!pendingEnd.equals(name)) {
                pendingEnd = name;   // the first press only asks
                status = fr(player, "Press End again to end the alliance.");
                redraw(store);
                return;
            }
            pendingEnd = "";
            command = "island ally end " + name;
        } else if (a.startsWith("paccept:")) {
            command = "island ally accept " + a.substring(8);
        } else if (a.startsWith("pdeny:")) {
            command = "island ally deny " + a.substring(6);
        } else {
            command = "island ally " + a.substring(5);   // pask:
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
        if (IslandBans.isBanned(plot, uuid)) return fr(player, "That player is banned here. Use /i unban first.");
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
