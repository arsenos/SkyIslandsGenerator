package com.skyislands.ui;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.cards.CardsPage;
import com.skyislands.cards.IslandPictures;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistry;
import com.skyislands.hub.Compass;
import com.skyislands.hub.Spots;
import com.skyislands.map.MapPlan;
import com.skyislands.map.MapPlan.Filter;
import com.skyislands.map.MapPlan.Isle;
import com.skyislands.map.MapPlan.Kind;
import com.skyislands.map.MapPlan.Mark;
import com.skyislands.map.MapPlan.Spot;
import com.skyislands.map.MapPlan.View;
import com.skyislands.social.Fr;
import com.skyislands.social.Friends;
import com.skyislands.social.Visits;
import com.skyislands.vote.VoteService;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pull #60: the world map: every island at its real place and size, as its own picture, from the top or from the side (always seen from the south).
 * Opens with /i world and the World map key of the island menu. Hytale's own map (M) stays as it is.
 *
 * <p>The number of islands on the page is fixed when it opens (one WorldMapIsle each, hidden when it is outside), so a press that counts twice
 * never meets a list that was made again.
 */
public final class WorldMapPage extends InteractiveCustomUIPage<WorldMapPage.Data> implements OpenPages.Steps {

    private static final String UI = "Pages/SkyIslands/";
    private static final int ARROWS = 9;
    private static final String[] FACTS = {"Biome", "Width", "Votes this week", "Distance"};

    public static final class Data {
        static final String KEY_ACTION = "Action", KEY_NUM = "@Num";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .append(new KeyedCodec<>(KEY_NUM, Codec.FLOAT), (d, v) -> d.num = v, d -> d.num).add().build();
        String action;
        Float num;
    }

    private final IslandService service;
    private final PlayerRef player;
    private final List<Isle> isles = new ArrayList<>();
    private final Map<String, String> pictures = new ConcurrentHashMap<>();   // "<id>:top" -> the name in the player's game
    private final Set<String> asked = new HashSet<>();
    private List<Mark> marks = List.of();
    private View view;
    private Filter filter = Filter.ALL;
    private boolean side;
    @Nullable
    private String picked;
    private double meX, meZ, meTurn;
    private boolean here;

    private WorldMapPage(IslandService service, PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.service = service;
        this.player = player;
    }

    /** World thread. */
    public static void open(@Nonnull IslandService service, @Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        OpenPages.show(store, ref, new WorldMapPage(service, player));
    }

    private String t(String english) {
        return Fr.text(player, english);
    }

    // ------------------------------------------------------------------ what is there

    private void read(Ref<EntityStore> ref, Store<EntityStore> store) {
        isles.clear();
        String me = player.getUuid().toString();
        Set<String> friends = new HashSet<>(Friends.of(me));
        for (IslandPlot p : service.registry().allPlots()) {
            if (!p.built() || !IslandRegistry.countsForPlacement(p) || IslandRegistry.DELETING.contains(p.id()) || com.skyislands.portals.PortalService.isPortalIsland(p)) continue;
            Kind kind = Spots.isOn(Spots.Kind.LOBBY, p) ? Kind.LOBBY : Spots.isOn(Spots.Kind.MARKET, p) ? Kind.MARKET : Kind.ISLAND;
            if (kind == Kind.ISLAND && p.isStarter()) continue;   // the first lobby after an admin moved it: nobody's island
            IslandPictures.Box b = IslandPictures.box(p.id());
            double w = b == null ? p.islandWidth() : b.width(), d = b == null ? p.islandWidth() : b.depth();
            String name = kind == Kind.LOBBY ? t("Lobby") : kind == Kind.MARKET ? t("Market") : Visits.labelOr(p, p.ownerName().isEmpty() ? t("Island") : p.ownerName());
            isles.add(new Isle(p.id(), name, kind, b == null ? p.centerWorldX() : b.x(), b == null ? p.centerWorldZ() : b.z(), w, d, b == null ? p.islandWidth() * 0.3 : b.tall(),
                    me.equals(p.ownerUuid()), friends.contains(p.ownerUuid()), VoteService.votesFor(p.id())));
        }
        here = IslandService.isSkyWorld(store.getExternalData().getWorld());
        TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
        if (here && t != null) {
            meX = t.getPosition().x;
            meZ = t.getPosition().z;
            var look = com.hypixel.hytale.server.core.util.TargetUtil.getLook(ref, store).getDirection();
            meTurn = Math.atan2(look.x, -look.z);
        }
        List<Mark> out = new ArrayList<>();
        if (here) {
            out.add(new Mark("you", t("You"), meX, meZ));
            World w = store.getExternalData().getWorld();
            for (PlayerRef p : w.getPlayerRefs()) {
                if (!friends.contains(p.getUuid().toString()) || p.getReference() == null || p.getReference().getStore() != store) continue;
                TransformComponent f = store.getComponent(p.getReference(), TransformComponent.getComponentType());
                if (f != null) out.add(new Mark("player:" + p.getUuid(), p.getUsername(), f.getPosition().x, f.getPosition().z));
            }
        }
        marks = out;
    }

    private Isle isle(@Nullable String id) {
        for (Isle i : isles) if (i.id().equals(id)) return i;
        return null;
    }

    // ------------------------------------------------------------------ the page

    private static void bind(UIEventBuilder events, String selector, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector, new EventData().append(Data.KEY_ACTION, action), false);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        read(ref, store);
        if (view == null) view = MapPlan.keep(new View(here ? meX : 0, here ? meZ : 0, MapPlan.START), isles);
        cmd.append(UI + "WorldMapPage.ui");
        OpenPages.keys(cmd, events, player);
        Fr.ui(cmd, player, "#PageTitle.Text", "World map", "#PicTopText.Text", "Top", "#PicSideText.Text", "Side", "#Visit.Text", "Visit", "#OpenCard.Text", "Island Card",
                "#Mark.Text", "Mark on my compass", "#Unmark.Text", "Take the mark away");
        Fr.ui(cmd, player, "#Top.Text", "Top view", "#TopOn.Text", "Top view", "#Side.Text", "Side view", "#SideOn.Text", "Side view", "#All.Text", "All", "#AllOn.Text", "All",
                "#Friends.Text", "Friends", "#FriendsOn.Text", "Friends", "#Mine.Text", "My islands", "#MineOn.Text", "My islands", "#Best.Text", "Best voted", "#BestOn.Text", "Best voted");
        for (String[] b : new String[][]{{"#Top", "view:top"}, {"#Side", "view:side"}, {"#All", "filter:ALL"}, {"#Friends", "filter:FRIENDS"}, {"#Mine", "filter:MINE"}, {"#Best", "filter:BEST"}}) {
            bind(events, b[0], b[1]);
            bind(events, b[0] + "On", b[1]);
        }
        for (String[] b : new String[][]{{"#North", "pan:0:-1"}, {"#South", "pan:0:1"}, {"#West", "pan:-1:0"}, {"#East", "pan:1:0"}, {"#Closer", "zoom:-1"}, {"#Farther", "zoom:1"},
                {"#Visit", "visit"}, {"#OpenCard", "card"}, {"#Mark", "mark"}, {"#Unmark", "unmark"}}) bind(events, b[0], b[1]);
        com.skyislands.music.MusicPage.slider(events, "#Zoom", Data.KEY_ACTION, Data.KEY_NUM);
        isles.sort(java.util.Comparator.comparingDouble((Isle i) -> -i.width()).thenComparing(Isle::id));   // the same order as MapPlan: small ones in front
        for (int i = 0; i < isles.size(); i++) {
            cmd.append("#Isles", UI + "WorldMapIsle.ui");
            bind(events, "#Isles[" + i + "] #Pick", "pick:" + isles.get(i).id());
        }
        for (int i = 0; i < ARROWS; i++) {
            cmd.append("#Marks", UI + "WorldMapArrow.ui");
            bind(events, "#Marks[" + i + "] #Go", "go:" + i);
        }
        for (String f : FACTS) cmd.append("#Facts", UI + "WorldMapFact.ui");
        fill(cmd);
        fetch(ref, store);
    }

    static Anchor box(int left, int top, int width, int height) {
        Anchor a = new Anchor();
        a.setLeft(Value.of(left));
        a.setTop(Value.of(top));
        a.setWidth(Value.of(width));
        a.setHeight(Value.of(height));
        return a;
    }

    private List<MapPlan.Arrow> shown = List.of();

    /** Everything as it is now. No bindings here. */
    private void fill(UICommandBuilder cmd) {
        show(cmd, "Top", !side);
        show(cmd, "Side", side);
        show(cmd, "All", filter == Filter.ALL);
        show(cmd, "Friends", filter == Filter.FRIENDS);
        show(cmd, "Mine", filter == Filter.MINE);
        show(cmd, "Best", filter == Filter.BEST);
        List<Spot> spots = MapPlan.spots(isles, view, filter, side, picked);
        Map<String, Spot> by = new HashMap<>();
        for (Spot s : spots) by.put(s.isle().id(), s);
        for (int i = 0; i < isles.size(); i++) {
            String row = "#Isles[" + i + "]";
            Spot s = by.get(isles.get(i).id());
            cmd.set(row + ".Visible", s != null);
            if (s == null) continue;
            Anchor at = box(s.left(), s.top(), s.width(), s.height());
            cmd.setObject(row + " #Plain.Anchor", at);
            cmd.setObject(row + " #Picture.Anchor", at);
            cmd.setObject(row + " #Pick.Anchor", at);
            boolean lobby = s.isle().kind() == Kind.LOBBY;
            cmd.set(row + " #Ring.Visible", lobby);
            if (lobby) {
                int r = (int) (Math.max(s.width(), s.height()) * 1.5) + 12;
                cmd.setObject(row + " #Ring.Anchor", box(s.left() + s.width() / 2 - r / 2, s.top() + s.height() / 2 - r / 2, r, r));
            }
            boolean on = s.isle().id().equals(picked);
            cmd.set(row + " #Picked.Visible", on);
            if (on) cmd.setObject(row + " #Picked.Anchor", box(s.left() - 12, s.top() - 12, s.width() + 24, s.height() + 24));
            cmd.set(row + " #Name.Visible", s.name() != null);
            if (s.name() != null) {
                cmd.setObject(row + " #Name.Anchor", box(s.name().left(), s.name().top(), s.name().width(), 22));
                cmd.set(row + " #NameText.Text", s.isle().name());
            }
            String pic = pictures.get(s.isle().id() + (side ? ":side" : ":top"));
            cmd.set(row + " #Picture.Visible", pic != null);
            cmd.set(row + " #Plain.Visible", pic == null);
            if (pic != null) cmd.setObject(row + " #Picture.Background", new PatchStyle(Value.of(pic)));
        }
        arrows(cmd);
        int[] line = MapPlan.line(view, isles);
        cmd.set("#LineText.Text", number(line[0]) + " " + t("blocks"));
        Anchor bar = new Anchor();
        bar.setRight(Value.of(0));
        bar.setBottom(Value.of(2));
        bar.setWidth(Value.of(line[1]));
        bar.setHeight(Value.of(3));
        cmd.setObject("#LineBar.Anchor", bar);
        cmd.set("#Zoom.Value", 1f - view.step() / (float) (MapPlan.STEPS - 1));
        cmd.set("#ZoomText.Text", t(view.step() == MapPlan.STEPS - 1 ? "The whole world" : view.step() == 0 ? "Close by" : view.step() < 3 ? "Around here" : "Far away"));
        card(cmd);
    }

    private static void show(UICommandBuilder cmd, String id, boolean on) {
        cmd.set("#" + id + "On.Visible", on);
        cmd.set("#" + id + ".Visible", !on);
    }

    /** You, when you are on the map, then the arrows at its edge. */
    private void arrows(UICommandBuilder cmd) {
        int n = 0;
        int[] me = here ? MapPlan.point(meX, meZ, view, isles) : null;
        if (me != null) {
            arrow(cmd, n++, Math.floorMod((int) Math.round(Math.toDegrees(meTurn) / 45), 8), me[0] - 13, me[1] - 13, t("You"));
        }
        shown = MapPlan.arrows(isles, marks, view);
        for (MapPlan.Arrow a : shown) {
            if (n >= ARROWS) break;
            int left = Math.max(4, Math.min(MapPlan.WIDTH - 190, a.left() - 15));
            arrow(cmd, n++, a.way(), left, a.top() - 15, a.text() + "  " + number(a.blocks()));
        }
        for (; n < ARROWS; n++) cmd.set("#Marks[" + n + "].Visible", false);
    }

    private static void arrow(UICommandBuilder cmd, int i, int way, int left, int top, String text) {
        String row = "#Marks[" + i + "]";
        cmd.set(row + ".Visible", true);
        cmd.setObject(row + ".Anchor", box(left, top, 186, 30));
        cmd.setObject(row + " #Arrow.Background", new PatchStyle(Value.of(UI + "ClockArrow" + way + ".png")));
        cmd.set(row + " #Text.Text", text);
    }

    private void card(UICommandBuilder cmd) {
        Isle i = isle(picked);
        cmd.set("#CardFull.Visible", i != null);
        cmd.set("#CardEmpty.Visible", i == null);
        cmd.set("#CardEmpty.Text", t("Click an island to see it here. The arrows move the map, and + and - bring you closer or further away."));
        if (i == null) return;
        IslandPlot p = service.registry().findById(i.id()).orElse(null);
        if (p == null) return;
        boolean own = i.kind() == Kind.ISLAND;
        cmd.set("#IsleName.Text", i.name());
        cmd.set("#IsleOwner.Text", own ? t("by") + " " + p.ownerName() : t("Server island"));
        boolean on = own && Clock.online(p.ownerUuid());
        cmd.set("#IsleOnline.Text", own ? t(on ? "Online now" : "Not here now") : "");
        for (boolean s : new boolean[]{false, true}) {
            String pic = pictures.get(i.id() + (s ? ":side" : ":top")), at = s ? "#PicSide" : "#PicTop";
            cmd.set(at + ".Visible", pic != null);
            if (pic == null) continue;
            double w = i.width(), h = s ? i.tall() : i.depth(), k = Math.min(147 / w, 138 / h);
            int pw = Math.max(1, (int) (w * k)), ph = Math.max(1, (int) (h * k));
            cmd.setObject(at + ".Anchor", box(8 + (147 - pw) / 2, 8 + (138 - ph) / 2, pw, ph));
            cmd.setObject(at + ".Background", new PatchStyle(Value.of(pic)));
        }
        String biome = biome(p);
        String[] is = {biome, number((int) i.width()) + " " + t("blocks"), own ? String.valueOf(i.votes()) : "-", here ? number((int) Math.hypot(i.x() - meX, i.z() - meZ)) + " " + t("blocks") : "-"};
        for (int f = 0; f < FACTS.length; f++) {
            cmd.set("#Facts[" + f + "] #What.Text", t(FACTS[f]));
            cmd.set("#Facts[" + f + "] #Is.Text", is[f]);
        }
        cmd.set("#OpenCard.Visible", own);
        boolean marked = Compass.marked(player.getUuid(), i.id());
        cmd.set("#Mark.Visible", !marked);
        cmd.set("#Unmark.Visible", marked);
    }

    /** "Plains, snowy peaks": the words the creator uses, in the player's language. */
    private String biome(IslandPlot p) {
        var s = p.settingsOrDefault();
        String a = t(pretty(s.primaryBiome().name()));
        return s.secondaryBiome() == null ? a : a + ", " + t(pretty(s.secondaryBiome().name()));
    }

    /** EMERALD_FOREST is "Emerald forest", as in Visits.pretty: the French is there already. */
    private static String pretty(String name) {
        return name.charAt(0) + name.substring(1).toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
    }

    private String number(int n) {
        return String.format(Fr.isFrench(player) ? java.util.Locale.CANADA_FRENCH : java.util.Locale.ENGLISH, "%,d", n).replace('\u00A0', ' ').replace('\u202F', ' ');
    }

    // ------------------------------------------------------------------ pictures

    /** Asks for the pictures that are on the map now and not in the player's game yet, the picked one first. They come in groups: one update for each group. */
    private void fetch(Ref<EntityStore> ref, Store<EntityStore> store) {
        World w = store.getExternalData().getWorld();
        List<String> want = new ArrayList<>();
        if (picked != null) {
            want.add(picked + ":top");
            want.add(picked + ":side");
        }
        for (Spot s : MapPlan.spots(isles, view, filter, side, picked)) want.add(s.isle().id() + (side ? ":side" : ":top"));
        for (String key : want) {
            if (!asked.add(key)) continue;
            IslandPictures.show(player, key.substring(0, key.lastIndexOf(':')), key.endsWith(":side"), name -> {
                pictures.put(key, name);
                w.execute(() -> later(ref, store));
            });
        }
    }

    private long drawn;
    private boolean waiting;

    /** At most two updates a second for pictures: more would flash, and break a click that is on its way. */
    private void later(Ref<EntityStore> ref, Store<EntityStore> store) {
        long now = System.currentTimeMillis();
        if (waiting || !OpenPages.isOpen(player, this)) return;
        if (now - drawn < 500) {
            waiting = true;
            java.util.concurrent.CompletableFuture.delayedExecutor(500, java.util.concurrent.TimeUnit.MILLISECONDS).execute(() -> store.getExternalData().getWorld().execute(() -> {
                waiting = false;
                later(ref, store);
            }));
            return;
        }
        drawn = now;
        redraw();
    }

    private void redraw() {
        UICommandBuilder cmd = new UICommandBuilder();
        fill(cmd);
        sendUpdate(cmd, false);
    }

    // ------------------------------------------------------------------ clicks

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        if (OpenPages.nav(player, this, a)) return;
        String before = step();
        if (a.equals("slide")) return;
        if (a.equals("slid")) {
            if (data.num != null) view = MapPlan.keep(new View(view.x(), view.z(), Math.round((1 - Math.max(0, Math.min(1, data.num))) * (MapPlan.STEPS - 1))), isles);
        } else if (a.startsWith("zoom:")) zoom(a.endsWith("-1") ? -1 : 1);
        else if (a.startsWith("pan:")) {
            String[] n = a.split(":");
            if (n.length == 3) view = MapPlan.pan(view, n[1].equals("1") ? 1 : n[1].equals("-1") ? -1 : 0, n[2].equals("1") ? 1 : n[2].equals("-1") ? -1 : 0, isles);
        } else if (a.startsWith("view:")) side = a.endsWith("side");
        else if (a.startsWith("filter:")) {
            try {
                filter = Filter.valueOf(a.substring(7));
            } catch (IllegalArgumentException e) {
                return;
            }
        } else if (a.startsWith("pick:")) {
            if (isle(a.substring(5)) == null) return;
            picked = a.substring(5);
        } else if (a.startsWith("go:")) {
            int n = a.charAt(3) - '0' - (here && MapPlan.point(meX, meZ, view, isles) != null ? 1 : 0);
            if (n < 0 || n >= shown.size()) return;
            MapPlan.Arrow to = shown.get(n);
            Isle i = isle(to.id());
            if (i != null) view = MapPlan.keep(new View(i.x(), i.z(), view.step()), isles);
            for (Mark m : marks) if (m.id().equals(to.id())) view = MapPlan.keep(new View(m.x(), m.z(), view.step()), isles);
        } else if (a.equals("mark") || a.equals("unmark")) {
            Isle i = isle(picked);
            if (i == null) return;
            Compass.mark(player.getUuid(), a.equals("mark") ? i.id() : null, i.name(), i.x(), i.z());
        } else if (a.equals("card") || a.equals("visit")) {
            IslandPlot p = picked == null ? null : service.registry().findById(picked).orElse(null);
            if (p == null) return;
            if (a.equals("card")) IslandInfoPage.open(player, ref, store, p, isle(picked).name());   // what everybody may see; its owner changes it with /i card
            else visit(p);
            return;
        } else return;
        OpenPages.stepped(this, before);
        redraw();
        fetch(ref, store);
    }

    private void zoom(int by) {
        View v = new View(view.x(), view.z(), view.step() + by);
        Isle i = isle(picked);
        if (by < 0 && i != null) v = new View(i.x(), i.z(), v.step());   // closer: to the island that is picked
        view = MapPlan.keep(v, isles);
    }

    /** The same checks as IslandMapPage.onVisit. */
    private void visit(IslandPlot p) {
        if (Spots.isOn(Spots.Kind.LOBBY, p) || Spots.isOn(Spots.Kind.MARKET, p)) {
            OpenPages.run(player, player, this, Spots.isOn(Spots.Kind.LOBBY, p) ? "island lobby" : "island market");
            return;
        }
        String no = com.skyislands.moderation.VisitGuard.refuseVisit(player, p);
        OpenPages.close(player, this);
        if (no != null) player.sendMessage(Fr.raw(player, no));
        else service.teleportToIsland(player, p);
    }

    // ------------------------------------------------------------------ Back goes through the places inside the map

    @Nonnull
    @Override
    public String step() {
        return (side ? "side" : "top") + "|" + filter + "|" + (picked == null ? "" : picked);
    }

    @Override
    public void goTo(@Nonnull String step, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        String[] s = step.split("\\|", -1);
        side = s[0].equals("side");
        filter = Filter.valueOf(s[1]);
        picked = s[2].isEmpty() ? null : s[2];
        redraw();
    }
}
