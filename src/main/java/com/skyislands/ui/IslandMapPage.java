package com.skyislands.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandCodes;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistry;
import com.skyislands.grid.IslandSettings;
import com.skyislands.grid.SkyGrid;
import com.skyislands.protect.IslandProtection;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * The island map: a 49 x 49 grid of squares. Each square is 10 to 400 blocks wide (zoom; opens at 50). Islands are
 * drawn as the circle of squares their footprint covers. Clicking a square picks exactly its centre as the new
 * island's centre (Pull #17: it used to snap to the 100-block tiles, so the X landed on a square nearby). Colours:
 * <ul>
 *   <li>red = no-build zone: inside an existing island's own square (centre +- SkyGrid.reach) grown by the
 *       buffer. Nothing new may ever cover these squares, whatever its width.</li>
 *   <li>slate blue = protected area: inside an island's claim, exactly {@link IslandProtection#claimBounds}
 *       (only the owner, trusted players and admins build there). Always lies inside the red zone.</li>
 *   <li>teal = open sky outside every no-build zone.</li>
 * </ul>
 * The pick (bright square + its dim footprint) is drawn gold when an island of the chosen width fits there, and
 * red when its footprint touches a red square or the registry's placement check refuses the spot ("Too close to
 * another island"); "Build here" is then disabled and refused.
 *
 * The squares are created once in build(); panning / zoom / width changes only re-send what changed.
 */
public final class IslandMapPage extends InteractiveCustomUIPage<IslandMapEventData> {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();

    static final String PAGE_UI = "Pages/SkyIslands/IslandMapPage.ui";
    static final String CELL_UI = "Pages/SkyIslands/MapCell.ui";
    static final String LEGEND_UI = "Pages/SkyIslands/LegendItem.ui";
    private static final String PREFIX = "[Sky Islands] ";

    static final int GRID = 49;
    static final int HALF = GRID / 2;
    /** Pan step in squares (about half the view). */
    static final int PAN = HALF;
    static final int CELL_PX = 10;
    /** Blocks per square, most zoomed-in first. */
    static final int[] ZOOMS = {10, 25, 50, 75, 100, 200, 400};
    /** Zoom the map opens at: 50 blocks per square, about 2,450 blocks across. */
    static final int DEFAULT_ZOOM_IDX = 2;

    // Colours
    static final String C_FREE = "#3f7f78";
    /** No-build zone: an existing island's square grown by the buffer. */
    static final String C_BLOCKED = "#6b3940";
    static final String C_OUTSIDE = "#05070a";
    static final String C_LOBBY = "#f2ede0";
    static final String C_MINE = "#3f7fd8";
    static final String C_OTHER = "#5d6573";
    static final String C_SELECTED = "#e0b84a";
    static final String C_FOOTPRINT = "#8a7840";
    /** The pick and its footprint when it is too close to another island (can't build there). */
    static final String C_BAD_PICK = "#e0524a";
    static final String C_BAD_FOOTPRINT = "#b8463f";
    /** Where a refused pick's square really overlaps a no-build zone (even a sliver smaller than a map square). */
    static final String C_CLASH = "#ff2f2f";
    static final String C_TRADING = "#d98a3a";
    static final String C_PORTAL = "#9a63d6";
    /** Protected area: inside an island's claim (IslandProtection.claimBounds) but not the island itself. */
    static final String C_PROTECTED = "#2f4170";

    private static final String[][] LEGEND = {
            {C_FREE, "Open sky"},
            {C_PROTECTED, "Protected area (owner builds only)"},
            {C_BLOCKED, "No-build zone around islands"},
            {C_SELECTED, "Your pick (dim gold: its size)"},
            {C_BAD_PICK, "Red pick: too close, can't build"},
            {C_CLASH, "! where the pick runs into a no-build zone"},
            {C_MINE, "Your islands, numbered"},
            {C_OTHER, "Other players' islands"},
            {C_LOBBY, "Starter lobby (L)"},
            {C_TRADING, "Market island (T)"},
            {"#0d1322", "@ marks where you stand"},
    };

    /** Legend lines about picking a spot: not on the map to look around. */
    private static final List<String> PICK_COLORS = List.of(C_SELECTED, C_BAD_PICK, C_CLASH);
    /** What the keys of the map to look around may ask. Anything else belongs to picking a spot. */
    private static final List<String> LOOK_ACTIONS = List.of("visit", "pan:N", "pan:S", "pan:W", "pan:E", "zoom:in", "zoom:out", "me", "lobby", "back");

    private final IslandService service;
    private final int minWidth;
    private final int maxWidth;
    /** True when opened from the creator (Build creates the island). False for /island map: only to look around (Pull #29). */
    private final boolean fromCreator;
    private IslandSettings settings;
    private Long chosenSeed;
    private String copiedCode;

    /** Index into ZOOMS. */
    private int zoomIdx = DEFAULT_ZOOM_IDX;
    /** World block at the centre of the middle square (a multiple of the zoom). */
    private int viewX, viewZ;
    /** Picked island centre in world blocks (the centre of the clicked square), or null. */
    private Integer selX, selZ;
    /** Pull #29: on the map to look around, the island that was clicked. */
    private IslandPlot looked;
    /** Where the player stands (world blocks), for the "@" marker. */
    private int meX = Integer.MIN_VALUE, meZ = Integer.MIN_VALUE;
    /** Pull #21: the spots the "Closest free spot" button showed so far, for the width in autoWidth. */
    private final List<int[]> autoShown = new ArrayList<>();
    private int autoWidth;
    private boolean done;
    /** "Build here" was pressed: the page asks "Would you like to watch the island being built?". */
    private boolean askingWatch;
    /** The red warning before it is up. */
    private boolean askingLicence;

    private final String[] shownColor = new String[GRID * GRID];
    private final String[] shownMark = new String[GRID * GRID];
    private final String[] shownInk = new String[GRID * GRID];

    /**
     * @param preselected a previously picked island centre in world blocks {x, z} (as returned by
     *                    {@link #selected()} and passed round through IslandCreatorPage.withState), or null
     */
    IslandMapPage(@Nonnull IslandService service, @Nonnull PlayerRef player, @Nonnull IslandSettings settings,
                  @Nullable Long chosenSeed, @Nullable String copiedCode, boolean fromCreator,
                  @Nullable int[] preselected) {
        super(player, CustomPageLifetime.CanDismiss, IslandMapEventData.CODEC);
        this.service = service;
        this.minWidth = SkyGrid.MIN_ISLAND_WIDTH;
        this.maxWidth = Math.max(SkyGrid.MIN_ISLAND_WIDTH, IslandService.maxWidthFor(player));
        IslandSettings.Builder b = settings.normalized().toBuilder();
        b.width = Math.clamp(b.width, minWidth, maxWidth);
        this.settings = b.build().normalized();
        this.chosenSeed = chosenSeed;
        this.copiedCode = copiedCode;
        this.fromCreator = fromCreator;
        if (preselected != null && preselected.length >= 2) {
            selX = preselected[0];
            selZ = preselected[1];
            viewX = snapTo(selX, zoom());
            viewZ = snapTo(selZ, zoom());
        }
    }

    /** /island map: only to look around. Islands are made from the creator, which opens this page with its width and build keys. */
    public static void openBrowse(@Nonnull IslandService service, @Nonnull PlayerRef player,
                                  @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull World world) {
        if (!IslandService.isSkyWorld(world)) {
            player.sendMessage(com.skyislands.social.Fr.raw(player, PREFIX + "The island map only works in the sky world."));
            return;
        }
        // Pull #21: the creator's own starting settings here too, not a random island
        IslandSettings s = IslandSettings.creatorDefaults(SkyGrid.MIN_ISLAND_WIDTH, IslandService.maxWidthFor(player));
        show(store, ref, new IslandMapPage(service, player, s, null, null, false, null));
        com.skyislands.social.Checklist.tick(player, com.skyislands.social.Checklist.MAP);   // batch 11
    }

    /** Opens any custom page for this player (also used by the market's shop page). */
    public static void show(Store<EntityStore> store, Ref<EntityStore> ref, InteractiveCustomUIPage<?> page) {
        OpenPages.show(store, ref, page);
    }

    // ------------------------------------------------------------------ build

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        readPlayerPos(ref, store);
        if (selX == null && meX != Integer.MIN_VALUE) {
            viewX = clampView(snapTo(meX, zoom()));
            viewZ = clampView(snapTo(meZ, zoom()));
        }
        cmd.append(PAGE_UI);
        // Pull #15 (item 21): the map page in French for French players
        // Pull #31: set for everyone, or an English player reads the creator's title on the map of the menu
        cmd.set("#PageTitle.Text", t(fromCreator ? "Choose your island's spot" : "Island map"));
        cmd.set("#PickPlate #Title.Text", t(fromCreator ? "Your pick" : "Clicked island"));
        com.skyislands.social.Fr.ui(cmd, playerRef,
                "#ZoomIn.Text", "Zoom in", "#ZoomOut.Text", "Zoom out", "#PanNorth.Text", "North", "#PanSouth.Text", "South",
                "#PanWest.Text", "W", "#PanEast.Text", "E", "#LegendPlate #Title.Text", "Legend",
                "#CenterMe.Text", "Centre on me", "#CenterLobby.Text", "Centre on lobby", "#AutoPlace.Text", "Closest free spot",
                "#WatchNo.Text", "No, just build it", "#WatchYes.Text", "Yes, watch it build");

        // Width slider (re-uses the creator's slider row).
        cmd.clear("#WidthRow");
        cmd.append("#WidthRow", IslandCreatorPage.SLIDER_ROW_UI);
        String w = "#WidthRow[0]";
        cmd.set(w + " #Label.Text", t("Island width"));
        com.skyislands.social.Fr.ui(cmd, playerRef, w + " #Randomize.Text", "Randomize");
        events.addEventBinding(CustomUIEventBindingType.ValueChanged, w + " #Input",
                new EventData().append(IslandMapEventData.KEY_ACTION, "width")
                        .append(IslandMapEventData.KEY_NUM, w + " #Input.Value"), false);
        events.addEventBinding(CustomUIEventBindingType.MouseButtonReleased, w + " #Input",
                new EventData().append(IslandMapEventData.KEY_ACTION, "widthRelease")
                        .append(IslandMapEventData.KEY_NUM, w + " #Input.Value"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, w + " #Randomize",
                EventData.of(IslandMapEventData.KEY_ACTION, "randWidth"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, w + " #Minus",
                EventData.of(IslandMapEventData.KEY_ACTION, "widthMinus"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, w + " #Plus",
                EventData.of(IslandMapEventData.KEY_ACTION, "widthPlus"), false);
        cmd.set(w + " #Input.Value", (float) sliderPos());
        cmd.set(w + " #ValueLabel.Text", widthText());

        // Legend
        cmd.clear("#Legend");
        int line = 0;
        for (String[] l : LEGEND) {
            if (!fromCreator && PICK_COLORS.contains(l[0])) continue;
            cmd.append("#Legend", LEGEND_UI);
            cmd.setObject("#Legend[" + line + "] #Swatch.Background", patch(l[0]));
            cmd.set("#Legend[" + line + "] #Text.Text", t(l[1]));
            line++;
        }

        // The grid: GRID rows, each with GRID squares.
        cmd.clear("#Map");
        for (int r = 0; r < GRID; r++) {
            cmd.appendInline("#Map", "Group { LayoutMode: Left; Anchor: (Height: " + CELL_PX + "); }");
            for (int c = 0; c < GRID; c++) {
                cmd.append("#Map[" + r + "]", CELL_UI);
                events.addEventBinding(CustomUIEventBindingType.Activating, cellSel(r, c),
                        EventData.of(IslandMapEventData.KEY_CELL, r + "," + c), false);
            }
        }
        Arrays.fill(shownColor, null);
        Arrays.fill(shownMark, null);
        Arrays.fill(shownInk, null);
        pushCells(cmd);

        bind(events, "#PanNorth", "pan:N");
        bind(events, "#PanSouth", "pan:S");
        bind(events, "#PanWest", "pan:W");
        bind(events, "#PanEast", "pan:E");
        bind(events, "#ZoomIn", "zoom:in");
        bind(events, "#ZoomOut", "zoom:out");
        bind(events, "#CenterMe", "me");
        bind(events, "#CenterLobby", "lobby");
        bind(events, "#Back", "back");
        OpenPages.closeKey(events);
        done = false;   // Back can bring this map again
        askingWatch = false;
        askingLicence = false;
        bind(events, "#AutoPlace", "auto");
        bind(events, "#Build", "build");
        bind(events, "#WatchYes", "watchYes");
        bind(events, "#WatchNo", "watchNo");

        bind(events, "#Visit", "visit");
        cmd.set("#AutoPlace.Visible", fromCreator);
        cmd.set("#Back.Text", t(fromCreator ? "Back to creator" : "Back"));
        cmd.set("#Build.Text", t("Build here"));
        cmd.set("#Build.Visible", fromCreator);
        cmd.set("#WidthRow.Visible", fromCreator);
        pushInfo(cmd);
    }

    private static void bind(UIEventBuilder events, String sel, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, sel,
                EventData.of(IslandMapEventData.KEY_ACTION, action), false);
    }

    // ------------------------------------------------------------------ events

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
                                @Nonnull IslandMapEventData data) {
        if (done) {
            return;
        }
        String a = data.action;
        if ("close".equals(a)) {   // the X; a pick that wasn't answered is dropped
            OpenPages.close(playerRef, this);
            return;
        }
        if (askingLicence) {   // the red window is up: only its Yes and No count
            if (!Ask.YES.equals(a) && !Ask.NO.equals(a)) {
                return;
            }
            askingLicence = false;
            UICommandBuilder shut = new UICommandBuilder();
            Ask.hide(shut);
            sendUpdate(shut, false);
            if (Ask.YES.equals(a)) {
                askWatch();
            }
            return;
        }
        if (askingWatch) {
            if ("watchYes".equals(a) || "watchNo".equals(a)) {
                onWatchAnswer(store, "watchYes".equals(a));
                return;
            }
            // anything else (a new pick, width, pan, Back...) drops the question and goes back to the map
            if (data.cell == null && a == null) {
                return;
            }
            UICommandBuilder cmd = new UICommandBuilder();
            endWatchQuestion(cmd);
            sendUpdate(cmd, false);
            if ("back".equals(a)) {
                return;
            }
        }
        if (data.cell != null) {
            onCellClicked(data.cell);
            return;
        }
        if (a == null || !fromCreator && !LOOK_ACTIONS.contains(a)) {
            return;
        }
        int step = PAN * zoom();
        switch (a) {
            case "width", "widthRelease" -> {
                if (data.num != null) {
                    onWidth(data.num);
                }
            }
            // Pull #17: exactly 10 blocks at a time
            case "widthMinus" -> stepWidth(-10);
            case "widthPlus" -> stepWidth(10);
            case "randWidth" -> {
                int lo = Math.clamp(SkyGrid.RANDOM_WIDTH_MIN, minWidth, maxWidth);
                int hi = Math.clamp(SkyGrid.RANDOM_WIDTH_MAX, lo, maxWidth);
                setWidth(lo + 10 * ThreadLocalRandom.current().nextInt((hi - lo) / 10 + 1), true);
            }
            case "pan:N" -> moveView(viewX, viewZ - step);
            case "pan:S" -> moveView(viewX, viewZ + step);
            case "pan:W" -> moveView(viewX - step, viewZ);
            case "pan:E" -> moveView(viewX + step, viewZ);
            case "zoom:in" -> setZoom(zoomIdx - 1);
            case "zoom:out" -> setZoom(zoomIdx + 1);
            case "me" -> {
                readPlayerPos(ref, store);
                if (meX != Integer.MIN_VALUE) {
                    moveView(meX, meZ);
                }
            }
            case "lobby" -> moveView(0, 0);
            case "back" -> onBack(ref, store);
            case "visit" -> onVisit();
            case "auto" -> onAuto(ref, store);
            case "build" -> onBuild(ref, store);
            default -> { }   // watchYes / watchNo outside the question: ignore
        }
    }

    private void onCellClicked(String cell) {
        int comma = cell.indexOf(',');
        if (comma < 0) return;
        int r, c;
        try {
            r = Integer.parseInt(cell.substring(0, comma));
            c = Integer.parseInt(cell.substring(comma + 1));
        } catch (NumberFormatException e) {
            return;
        }
        if (r < 0 || r >= GRID || c < 0 || c >= GRID) return;
        if (!fromCreator) {
            looked = islandIn(r, c);
            UICommandBuilder cmd = new UICommandBuilder();
            pushInfo(cmd);
            sendUpdate(cmd, false);
            return;
        }
        selX = squareX(c);
        selZ = squareZ(r);
        UICommandBuilder cmd = new UICommandBuilder();
        pushCells(cmd);
        pushInfo(cmd);
        cmd.set("#StatusText.Visible", false);
        sendUpdate(cmd, false);
    }

    private void onWidth(float pos) {
        double p = Float.isNaN(pos) ? 0.5 : Math.clamp(pos, 0.0, 1.0);
        double raw = minWidth + p * (maxWidth - minWidth);
        setWidth(Math.clamp(minWidth + 10 * (int) Math.round((raw - minWidth) / 10.0), minWidth, maxWidth), false);
    }

    private void stepWidth(int by) {
        int width = Math.clamp(settings.width() + by, minWidth, maxWidth);
        if (width != settings.width()) setWidth(width, true);
    }

    private void setWidth(int width, boolean moveSlider) {
        if (width == settings.width() && !moveSlider) {
            return;
        }
        IslandSettings.Builder b = settings.toBuilder();
        b.width = width;
        settings = b.build().normalized();
        if (copiedCode != null) {
            // A different width makes a different island: it is no longer an exact copy.
            copiedCode = null;
            chosenSeed = null;
            settings = IslandCreatorPage.newestTerrain(settings);
        }
        UICommandBuilder cmd = new UICommandBuilder();
        if (moveSlider) {
            cmd.set("#WidthRow[0] #Input.Value", (float) sliderPos());
        }
        cmd.set("#WidthRow[0] #ValueLabel.Text", widthText());
        pushCells(cmd);
        pushInfo(cmd);
        sendUpdate(cmd, false);
    }

    /** Centres the view on this world position (snapped to the current zoom). */
    private void moveView(int wx, int wz) {
        int nx = clampView(snapTo(wx, zoom()));
        int nz = clampView(snapTo(wz, zoom()));
        if (nx == viewX && nz == viewZ) return;
        viewX = nx;
        viewZ = nz;
        UICommandBuilder cmd = new UICommandBuilder();
        pushCells(cmd);
        pushInfo(cmd);
        sendUpdate(cmd, false);
    }

    private void setZoom(int idx) {
        idx = Math.clamp(idx, 0, ZOOMS.length - 1);
        if (idx == zoomIdx) return;
        // Zoom around the pick when it is on screen, otherwise around the current centre.
        int ax = viewX, az = viewZ;
        if (selX != null && inView(selX, selZ)) {
            ax = selX;
            az = selZ;
        }
        zoomIdx = idx;
        viewX = clampView(snapTo(ax, zoom()));
        viewZ = clampView(snapTo(az, zoom()));
        UICommandBuilder cmd = new UICommandBuilder();
        pushCells(cmd);
        pushInfo(cmd);
        sendUpdate(cmd, false);
    }

    /** Pull #31: Visit on the clicked island, as if the command was typed, so every rule of a visit counts. */
    private void onVisit() {
        IslandPlot p = looked;
        if (p == null || isPortal(p)) return;
        boolean lobby = isLobby(p), market = isTrading(p);
        if (!p.isStarter() && !lobby && !market && !com.skyislands.moderation.VisitGuard.isOpenTo(playerRef, p)) return;
        done = true;
        if (lobby || market) {
            OpenPages.run(playerRef, playerRef, this, lobby ? "island lobby" : "island market");
            return;
        }
        if (p.isStarter()) {   // the first lobby or market, after an admin moved it
            OpenPages.close(playerRef, this);
            service.teleportToIsland(playerRef, p);
            return;
        }
        String no = com.skyislands.moderation.VisitGuard.refuseVisit(playerRef, p);
        OpenPages.close(playerRef, this);
        if (no != null) playerRef.sendMessage(com.skyislands.social.Fr.raw(playerRef, no));
        else service.teleportToIsland(playerRef, p);
    }

    /** How far the clicked island is, with its arrow. */
    private void pushWay(UICommandBuilder cmd, @Nullable IslandPlot p) {
        boolean show = p != null && meX != Integer.MIN_VALUE;
        cmd.set("#Way.Visible", show);
        int arrow = show ? com.skyislands.util.Where.arrow(meX, meZ, p.centerWorldX(), p.centerWorldZ()) : -1;
        for (int i = 0; i < 8; i++) cmd.set("#Arrow" + i + ".Visible", i == arrow);
        if (show) {
            String far = t(com.skyislands.util.Where.of(meX, meZ, p.centerWorldX(), p.centerWorldZ()));
            cmd.set("#WayText.Text", far.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + far.substring(1));
        }
    }

    private void onBack(Ref<EntityStore> ref, Store<EntityStore> store) {
        if (!fromCreator) {
            OpenPages.back(playerRef, this);
            return;
        }
        done = true;
        IslandCreatorPage page = new IslandCreatorPage(service, playerRef)
                .withState(settings, chosenSeed, copiedCode, selected());
        OpenPages.showBefore(store, ref, page);
    }

    /**
     * "Closest free spot": finds the spot the auto-placer would claim (same spiral from the lobby as
     * IslandRegistry.createAndRegisterPlot, through the public isCellFree check), picks it on the map, then goes
     * through "Build here" exactly (so the creator asks whether to watch it being built).
     */
    private void onAuto(Ref<EntityStore> ref, Store<EntityStore> store) {
        World world = store.getExternalData().getWorld();
        if (!checkCanCreate(world)) return;
        // Pull #14 (item 13): the same tight clockwise spiral from the lobby as /island create
        // Pull #21: every press shows the next closest one. A new width starts over from the closest.
        if (autoWidth != settings.width()) autoShown.clear();
        autoWidth = settings.width();
        int[] spot = service.registry().closestFreeSpot(settings.width(), autoShown);
        if (spot == null && !autoShown.isEmpty()) {
            autoShown.clear();   // all shown: back to the first one
            spot = service.registry().closestFreeSpot(settings.width(), autoShown);
        }
        if (spot == null) {
            showStatus("The sky is full: no room for a " + settings.width() + "-block island.");
            return;
        }
        autoShown.add(spot);
        selX = spot[0];
        selZ = spot[1];
        viewX = clampView(snapTo(selX, zoom()));
        viewZ = clampView(snapTo(selZ, zoom()));
        // Pull #15 (item 4): only pick the spot and show it. The Closest free spot button stays on screen (it used
        // to jump straight to the "watch it build?" question, which hides it), so the player can look, click it
        // again, or press Build here.
        UICommandBuilder cmd = new UICommandBuilder();
        if (askingWatch) endWatchQuestion(cmd);
        pushCells(cmd);
        pushInfo(cmd);
        cmd.set("#StatusText.Text", com.skyislands.social.Fr.text(playerRef, autoShown.size() == 1
                ? "Closest free spot picked. Press Build here to build there, or press Closest free spot again for the next one."
                : "Free spot number " + autoShown.size() + " picked. Press Build here to build there, or press Closest free spot again for the next one."));
        cmd.set("#StatusText.Visible", true);
        sendUpdate(cmd, false);
        LOG.at(Level.INFO).log("[SkyIslands] Closest free spot for " + playerRef.getUsername() + " (width " + settings.width()
                + "): " + selX + ", " + selZ);
    }

    private void onBuild(Ref<EntityStore> ref, Store<EntityStore> store) {
        if (selX == null) {
            showStatus("Click a teal square on the map first.");
            return;
        }
        if (pickRefused(noBuildZones(service.registry().allPlots()))) {
            showStatus("Too close to another island: a " + settings.width()
                    + "-block island can't go there. Move the pick or make it narrower.");
            return;
        }
        World world = store.getExternalData().getWorld();
        if (!checkCanCreate(world)) return;
        warn();   // Pull #33: the big red Yes or No first, then Sam's question of batch 8 (watch it being built?)
    }

    /** Pull #33: the big red warning before the build. Nothing is used until the island is really made. */
    private void warn() {
        int left = com.skyislands.licence.IslandLicences.left(service, playerRef);
        askingLicence = true;
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        Ask.show(cmd, events, playerRef, true, left < 0 ? "Build this island?" : "This uses 1 island licence", left < 0
                        ? "Your island will be built here. You have no island limit, so no licence is used. Would you like to proceed?"
                        : left == 1 ? "This is your last island licence. It is used as soon as your island is built here. If you delete the island later, the licence comes back. Would you like to proceed?"
                        : "You have " + left + " island licences, and " + (left - 1) + " after this one. It is used as soon as your island is built here. If you delete the island later, the licence comes back. Would you like to proceed?",
                "Yes", null, "No");
        cmd.set("#StatusText.Visible", false);
        sendUpdate(cmd, events, false);
    }

    /** Swaps the Build buttons for the "watch it build?" answer buttons and puts the question in the info box. */
    private void askWatch() {
        askingWatch = true;
        UICommandBuilder cmd = new UICommandBuilder();
        cmd.set("#WatchYes.Text", t("Yes, watch it build"));
        cmd.set("#WatchNo.Text", t("No, just build it"));
        cmd.set("#InfoTitle.Text", L("Watch it being built?", "La regarder se construire ?"));
        cmd.set("#Info.Text", L("Yes: you float high above this spot while it's built. You can't move, but you can "
                + "look around and watch your island appear. You're set down on it when it's done (/island lobby "
                + "stops watching). No: it's built as usual and you're teleported there when it's ready. "
                + "Click another square or press Back to change the spot.",
                "Oui : tu flottes haut au-dessus de cet endroit pendant la construction. Tu ne peux pas bouger, mais tu "
                + "peux regarder autour de toi et voir ton île apparaître. Tu es déposé dessus quand elle est prête "
                + "(/island lobby arrête de regarder). Non : elle est construite comme d'habitude et tu es téléporté "
                + "quand elle est prête. Clique une autre case ou appuie sur Retour pour changer d'endroit."));
        cmd.set("#BuildButtons.Visible", false);
        cmd.set("#WatchButtons.Visible", true);
        cmd.set("#Back.Text", L("Back to the map", "Retour à la carte"));
        cmd.set("#StatusText.Text", L("Would you like to watch the island being built?", "Veux-tu regarder l'île se construire ?"));
        cmd.set("#StatusText.Visible", true);
        sendUpdate(cmd, false);
    }

    /** Back to the normal map footer and pick info (does not send). */
    private void endWatchQuestion(UICommandBuilder cmd) {
        askingLicence = false;
        askingWatch = false;
        cmd.set("#WatchButtons.Visible", false);
        cmd.set("#BuildButtons.Visible", true);
        cmd.set("#Back.Text", t(fromCreator ? "Back to creator" : "Back"));
        cmd.set("#StatusText.Visible", false);
        pushInfo(cmd);
    }

    /** "Yes, watch it build" / "No, just build it": claims the pick and starts the build exactly as before. */
    private void onWatchAnswer(Store<EntityStore> store, boolean watch) {
        World world = store.getExternalData().getWorld();
        String problem = null;
        if (selX == null || pickRefused(noBuildZones(service.registry().allPlots()))) {
            problem = "Someone just took that spot. Pick another one.";
        } else if (!IslandService.isSkyWorld(world)) {
            problem = "Islands can only be created in the sky world.";
        } else {
            problem = service.createBlockedReason(playerRef);
            if (problem == null) problem = com.skyislands.licence.IslandLicences.missingReason(service, playerRef);
        }
        IslandPlot plot = problem == null ? createAtPick(world) : null;
        if (plot == null) {
            UICommandBuilder cmd = new UICommandBuilder();
            endWatchQuestion(cmd);
            pushCells(cmd);
            pushInfo(cmd);
            cmd.set("#StatusText.Text", t(problem != null ? problem : "Someone just took that spot. Pick another one."));
            cmd.set("#StatusText.Visible", true);
            sendUpdate(cmd, false);
            return;
        }
        done = true;
        askingWatch = false;
        close();
        boolean watching = false;
        if (watch) {
            try {
                watching = com.skyislands.build.BuildSpectator.watch(playerRef, world, plot);
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Watch-it-build failed for " + playerRef.getUsername());
            }
            if (!watching) {
                playerRef.sendMessage(com.skyislands.social.Fr.raw(playerRef, PREFIX + "Couldn't lift you up to watch, sorry."));
            }
        }
        announce(plot, watching);
    }

    /**
     * Claims the picked block position (same steps as IslandService.createIslandAt, which only takes
     * 500-block cells) and queues the build through the service. Null if the spot was taken meanwhile.
     */
    @Nullable
    private IslandPlot createAtPick(World world) {
        String owner = playerRef.getUuid().toString();
        IslandSettings.Builder b = settings.normalized().toBuilder();
        b.width = Math.clamp(b.width, SkyGrid.MIN_ISLAND_WIDTH, IslandService.maxWidthFor(playerRef));
        IslandSettings s = b.build();
        long seed = chosenSeed != null ? chosenSeed : ThreadLocalRandom.current().nextLong();
        String id = "island-" + owner.substring(0, 8) + "-" + Long.toString(System.currentTimeMillis(), 36);
        IslandPlot plot = service.registry().createAndRegisterPlotAtBlock(id, owner, playerRef.getUsername(), seed,
                s, selX, selZ);
        if (plot == null) {
            return null;
        }
        LOG.at(Level.INFO).log("[SkyIslands] " + playerRef.getUsername() + " picked " + id + " at "
                + plot.centerWorldX() + ", " + plot.centerWorldZ() + " on the map, settings " + s);
        service.islandMade(playerRef, plot);   // Pull #21: the wait, the PvP choice and "Use my last island"
        com.skyislands.licence.IslandLicences.refresh(service, playerRef);   // Pull #17: the licence is used up here
        service.resumeBuildIfNeeded(world, plot, true);
        return plot;
    }

    private boolean checkCanCreate(World world) {
        if (!IslandService.isSkyWorld(world)) {
            showStatus("Islands can only be created in the sky world.");
            return false;
        }
        String blocked = service.createBlockedReason(playerRef);
        if (blocked == null) blocked = com.skyislands.licence.IslandLicences.missingReason(service, playerRef);
        if (blocked != null) {
            showStatus(blocked);
            return false;
        }
        return true;
    }

    private void announce(IslandPlot plot, boolean watching) {
        playerRef.sendMessage(com.skyislands.social.Fr.raw(playerRef, PREFIX + "Claimed a " + plot.islandWidth() + "-block-wide spot for your island."));
        // Pull #21: a line of its own, because the two glued together had no French
        if (!watching) playerRef.sendMessage(com.skyislands.social.Fr.raw(playerRef, PREFIX + "You'll be teleported when it's built."));
        playerRef.sendMessage(com.skyislands.social.Fr.raw(playerRef, PREFIX + "Island code: " + IslandCodes.of(plot)
                + " (others can copy it with /island copy " + IslandCodes.of(plot) + ")"));
    }

    private void showStatus(String text) {
        UICommandBuilder cmd = new UICommandBuilder();
        cmd.set("#StatusText.Text", t(text));
        cmd.set("#StatusText.Visible", true);
        sendUpdate(cmd, false);
    }

    // ------------------------------------------------------------------ geometry

    private int zoom() {
        return ZOOMS[zoomIdx];
    }

    /** World X at the centre of map column c. */
    private int squareX(int c) {
        return viewX + (c - HALF) * zoom();
    }

    /** World Z at the centre of map row r. */
    private int squareZ(int r) {
        return viewZ + (r - HALF) * zoom();
    }

    /** Map column containing world X (may be outside 0..GRID-1). */
    private int colOf(double wx) {
        return (int) Math.floor((wx - viewX + zoom() / 2.0) / zoom()) + HALF;
    }

    /** Map row containing world Z (may be outside 0..GRID-1). */
    private int rowOf(double wz) {
        return (int) Math.floor((wz - viewZ + zoom() / 2.0) / zoom()) + HALF;
    }

    private boolean inView(int wx, int wz) {
        int c = colOf(wx), r = rowOf(wz);
        return c >= 0 && c < GRID && r >= 0 && r < GRID;
    }

    private static int snapTo(int v, int step) {
        return Math.floorDiv(v + step / 2, step) * step;
    }

    private static int clampView(int v) {
        return Math.clamp(v, SkyGrid.MIN_COORD, SkyGrid.MAX_COORD);
    }

    // ------------------------------------------------------------------ drawing

    private static String cellSel(int r, int c) {
        return "#Map[" + r + "][" + c + "]";
    }

    private static PatchStyle patch(String color) {
        return new PatchStyle().setColor(Value.of(color));
    }

    /** Re-colours every square whose colour or mark changed since the last push. */
    private void pushCells(UICommandBuilder cmd) {
        IslandRegistry reg = service.registry();
        String me = playerRef.getUuid().toString();
        List<IslandPlot> mine = reg.findAllByOwner(me);
        int width = settings.width();
        int zoom = zoom();
        int n = GRID * GRID;

        // Islands: every square whose centre lies within width/2 of the island centre, plus its centre square.
        IslandPlot[] hit = new IslandPlot[n];
        double[] hitD = new double[n];
        Arrays.fill(hitD, Double.MAX_VALUE);
        List<IslandPlot> centred = new ArrayList<>();
        List<Integer> centreIdx = new ArrayList<>();
        double viewReach = (HALF + 1) * (double) zoom;
        for (IslandPlot p : reg.allPlots()) {
            if (hidden(p)) continue;
            int px = p.centerWorldX(), pz = p.centerWorldZ();
            double radius = p.islandWidth() / 2.0;
            if (Math.abs(px - viewX) > viewReach + radius || Math.abs(pz - viewZ) > viewReach + radius) continue;
            int c0 = Math.max(0, colOf(px - radius)), c1 = Math.min(GRID - 1, colOf(px + radius));
            int r0 = Math.max(0, rowOf(pz - radius)), r1 = Math.min(GRID - 1, rowOf(pz + radius));
            for (int r = r0; r <= r1; r++) {
                for (int c = c0; c <= c1; c++) {
                    double d = Math.hypot(squareX(c) - px, squareZ(r) - pz);
                    int i = r * GRID + c;
                    if (d <= radius && d < hitD[i]) {
                        hit[i] = p;
                        hitD[i] = d;
                    }
                }
            }
            int cc = colOf(px), rc = rowOf(pz);
            if (cc >= 0 && cc < GRID && rc >= 0 && rc < GRID) {
                int i = rc * GRID + cc;
                double d = Math.hypot(squareX(cc) - px, squareZ(rc) - pz);
                if (hit[i] == null || d < hitD[i] || hit[i] == p) {
                    hit[i] = p;
                    hitD[i] = Math.min(d, hitD[i]);
                }
                centred.add(p);
                centreIdx.add(i);
            }
        }
        String[] islandMark = new String[n];
        for (int k = 0; k < centred.size(); k++) {
            IslandPlot p = centred.get(k);
            int i = centreIdx.get(k);
            if (hit[i] != p) continue;
            if (isPortal(p)) {
                islandMark[i] = "P";
            } else if (isTrading(p)) {
                islandMark[i] = "T";
            } else if (isLobby(p)) {
                islandMark[i] = "L";
            } else if (p.isStarter()) {
                // the first lobby or market: no letter, nobody is sent there any more
            } else if (p.ownerUuid().equals(me)) {
                islandMark[i] = String.valueOf(mine.indexOf(p) + 1);
            } else if (!p.ownerName().isEmpty()) {
                islandMark[i] = p.ownerName().substring(0, 1).toUpperCase();
            }
        }

        // No-build zones: each island's own square (centre +- reach) grown by the buffer, the same boxes the
        // placement check uses. A square is red when its centre is strictly inside one.
        boolean[] noBuild = noBuildZones(reg.allPlots());
        // Protected areas: the exact claim rectangles the protection uses (same function, can't drift).
        boolean[] protectedArea = protectedAreas(reg.allPlots());

        // The pick: its centre and the square a new island of this width would cover. Drawn red
        // when it touches a red square or the placement check refuses it.
        int selIdx = pickIndex();
        int ax = 0, az = 0;
        double selRadius = SkyGrid.reach(width);
        if (selX != null) {
            ax = selX;
            az = selZ;
        }
        boolean badPick = pickRefused(noBuild);
        // Exactly where a refused pick overlaps: the overlap of its square (centre +- reach) with each no-build
        // zone square (island centre +- reach + buffer), the same boxes the placement check compares. Every map
        // square that covers any part of an overlap is marked, so even a corner overlap of a few blocks shows.
        List<int[]> clash = badPick && selX != null ? clashRects(reg.allPlots(), ax, az, width) : List.of();
        int meIdx = meX != Integer.MIN_VALUE && inView(meX, meZ) ? rowOf(meZ) * GRID + colOf(meX) : -1;

        for (int r = 0; r < GRID; r++) {
            for (int c = 0; c < GRID; c++) {
                int i = r * GRID + c;
                int wx = squareX(c), wz = squareZ(r);
                String color;
                String mark = "";
                IslandPlot h = hit[i];
                if (Math.abs(wx) > SkyGrid.MAX_COORD || Math.abs(wz) > SkyGrid.MAX_COORD) {
                    color = C_OUTSIDE;
                } else if (h != null) {
                    color = islandColor(h, me);
                    if (islandMark[i] != null) mark = islandMark[i];
                } else if (i == selIdx) {
                    color = badPick ? C_BAD_PICK : C_SELECTED;
                } else if (protectedArea[i]) {
                    // Priority: island > pick > clash "!" (applied below) > protected > no-build > pick footprint
                    // > open sky. A claim always sits inside its island's no-build zone (claim = reach + 0..16,
                    // zone = reach + buffer), so protected wins over red: red then reads as "nobody may start
                    // a new island here" and slate as "and this part is someone's island land". Like red, it is
                    // drawn over the dim footprint, and the clash "!" still shows on top of it.
                    color = C_PROTECTED;
                } else if (noBuild[i]) {
                    // drawn over the footprint so a blocked pick shows where it runs into the zone
                    color = C_BLOCKED;
                } else if (selX != null && Math.abs(wx - ax) <= selRadius && Math.abs(wz - az) <= selRadius) {
                    // square footprint, the same shape the registry's placement check uses
                    color = badPick ? C_BAD_FOOTPRINT : C_FOOTPRINT;
                } else {
                    color = C_FREE;
                }
                if (h == null && !clash.isEmpty() && !color.equals(C_OUTSIDE) && coversClash(wx, wz, clash)) {
                    color = C_CLASH;
                    mark = "!";
                }
                if (i == selIdx) {
                    mark = "X";
                }
                if (i == meIdx) {
                    // "@" always shows where you stand; next to the island number / L / X when there is one
                    mark = mark.length() == 1 ? mark + "@" : "@";
                }
                if (!color.equals(shownColor[i])) {
                    cmd.setObject(cellSel(r, c) + " #Fill.Background", patch(color));
                    shownColor[i] = color;
                }
                // dark letters on the light cells (lobby, pick), ivory on the rest
                String ink = (color.equals(C_LOBBY) || color.equals(C_SELECTED) || color.equals(C_TRADING))
                        ? "#141a2a" : "#ffffff";
                if (!ink.equals(shownInk[i])) {
                    cmd.set(cellSel(r, c) + " #Mark.Style.TextColor", ink);
                    shownInk[i] = ink;
                }
                if (!mark.equals(shownMark[i])) {
                    cmd.set(cellSel(r, c) + " #Mark.Text", mark);
                    shownMark[i] = mark;
                }
            }
        }
        cmd.set("#ViewLabel.Text", L("North is at the top", "Le nord est en haut"));
        cmd.set("#ScaleLabel.Text", L("1 square = " + zoom + " blocks", "1 case = " + zoom + " blocs"));
        cmd.set("#ZoomIn.Disabled", zoomIdx == 0);
        cmd.set("#ZoomOut.Disabled", zoomIdx == ZOOMS.length - 1);
    }

    /**
     * Squares (index r * GRID + c) whose centre lies strictly inside some island's no-build zone:
     * |x - cx| < reach(width) + buffer and |z - cz| < reach(width) + buffer. Only the islands the placement
     * check counts (see {@link #hidden}).
     */
    private boolean[] noBuildZones(List<IslandPlot> plots) {
        boolean[] out = new boolean[GRID * GRID];
        int zoom = zoom();
        int buffer = Math.max(0, SkyGrid.BUFFER_BLOCKS_PER_SIDE);
        double viewReach = (HALF + 1) * (double) zoom;
        for (IslandPlot p : plots) {
            if (hidden(p)) continue;
            int px = p.centerWorldX(), pz = p.centerWorldZ();
            double zone = SkyGrid.reach(p.islandWidth()) + buffer;
            if (Math.abs(px - viewX) > viewReach + zone || Math.abs(pz - viewZ) > viewReach + zone) continue;
            int c0 = Math.max(0, colOf(px - zone)), c1 = Math.min(GRID - 1, colOf(px + zone));
            int r0 = Math.max(0, rowOf(pz - zone)), r1 = Math.min(GRID - 1, rowOf(pz + zone));
            for (int r = r0; r <= r1; r++) {
                if (Math.abs(squareZ(r) - pz) >= zone) continue;
                for (int c = c0; c <= c1; c++) {
                    if (Math.abs(squareX(c) - px) < zone) {
                        out[r * GRID + c] = true;
                    }
                }
            }
        }
        return out;
    }

    /**
     * Squares (index r * GRID + c) whose centre lies inside some island's claim rectangle, inclusive, exactly
     * {@link IslandProtection#claimBounds}. Same islands the protection checks (current sky world only).
     */
    private boolean[] protectedAreas(List<IslandPlot> plots) {
        boolean[] out = new boolean[GRID * GRID];
        int zoom = zoom();
        double viewReach = (HALF + 1) * (double) zoom;
        for (IslandPlot p : plots) {
            if (!com.skyislands.grid.Realms.current(p)) continue;
            int[] b = IslandProtection.claimBounds(p);
            if (b[2] < viewX - viewReach || b[0] > viewX + viewReach
                    || b[3] < viewZ - viewReach || b[1] > viewZ + viewReach) continue;
            int c0 = Math.max(0, colOf(b[0])), c1 = Math.min(GRID - 1, colOf(b[2]));
            int r0 = Math.max(0, rowOf(b[1])), r1 = Math.min(GRID - 1, rowOf(b[3]));
            for (int r = r0; r <= r1; r++) {
                int wz = squareZ(r);
                if (wz < b[1] || wz > b[3]) continue;
                for (int c = c0; c <= c1; c++) {
                    int wx = squareX(c);
                    if (wx >= b[0] && wx <= b[2]) out[r * GRID + c] = true;
                }
            }
        }
        return out;
    }

    /** Map index of the pick's centre square, or -1 when there is no pick or it is off screen. */
    private int pickIndex() {
        if (selX == null) return -1;
        return inView(selX, selZ) ? rowOf(selZ) * GRID + colOf(selX) : -1;
    }

    /**
     * True when the picked island's footprint (its centre square plus every square within reach(width) of the
     * centre, as drawn) covers a red no-build square on screen.
     */
    private boolean footprintHitsRed(boolean[] noBuild) {
        if (selX == null) return false;
        int width = settings.width();
        int ax = selX, az = selZ;
        double radius = SkyGrid.reach(width);
        int selIdx = pickIndex();
        if (selIdx >= 0 && noBuild[selIdx]) return true;
        int c0 = Math.max(0, colOf(ax - radius)), c1 = Math.min(GRID - 1, colOf(ax + radius));
        int r0 = Math.max(0, rowOf(az - radius)), r1 = Math.min(GRID - 1, rowOf(az + radius));
        for (int r = r0; r <= r1; r++) {
            if (Math.abs(squareZ(r) - az) > radius) continue;
            for (int c = c0; c <= c1; c++) {
                if (noBuild[r * GRID + c] && Math.abs(squareX(c) - ax) <= radius) return true;
            }
        }
        return false;
    }

    /**
     * True when "Build here" must refuse the pick: the server-side placement check refuses it, or its drawn
     * footprint touches a red square. The red outline uses exactly this, so the map and the check agree.
     */
    private boolean pickRefused(boolean[] noBuild) {
        if (selX == null) return false;
        return !service.registry().isSpotFree(selX, selZ, settings.width()) || footprintHitsRed(noBuild);
    }

    /**
     * The overlaps (minX, maxX, minZ, maxZ) between a pick's square (centre ax/az +- reach(width)) and each
     * island's no-build square (its centre +- reach + buffer). Same boxes as IslandRegistry.footprintsClash.
     */
    private static List<int[]> clashRects(List<IslandPlot> plots, int ax, int az, int width) {
        List<int[]> out = new java.util.ArrayList<>();
        int ra = SkyGrid.reach(width);
        int buffer = Math.max(0, SkyGrid.BUFFER_BLOCKS_PER_SIDE);
        for (IslandPlot p : plots) {
            int zb = SkyGrid.reach(p.islandWidth()) + buffer;
            int bx = p.centerWorldX(), bz = p.centerWorldZ();
            int minX = Math.max(ax - ra, bx - zb), maxX = Math.min(ax + ra, bx + zb);
            int minZ = Math.max(az - ra, bz - zb), maxZ = Math.min(az + ra, bz + zb);
            if (minX < maxX && minZ < maxZ) out.add(new int[]{minX, maxX, minZ, maxZ});
        }
        return out;
    }

    /** True if the map square centred on wx/wz covers any part of one of the overlaps. */
    private boolean coversClash(int wx, int wz, List<int[]> clash) {
        double h = zoom() / 2.0;
        for (int[] r : clash) {
            if (wx + h > r[0] && wx - h < r[1] && wz + h > r[2] && wz - h < r[3]) return true;
        }
        return false;
    }

    /** True if this world point is inside {@code p}'s no-build zone (its square grown by the buffer). */
    private static boolean inNoBuildZone(IslandPlot p, int wx, int wz) {
        double zone = SkyGrid.reach(p.islandWidth()) + Math.max(0, SkyGrid.BUFFER_BLOCKS_PER_SIDE);
        return Math.abs(wx - p.centerWorldX()) < zone && Math.abs(wz - p.centerWorldZ()) < zone;
    }

    /**
     * Islands not drawn on the map: exactly the ones the placement check ignores (being deleted, or in an
     * old sky world). Everything that can turn a square red is drawn, portal and trading islands included.
     */
    private static boolean hidden(IslandPlot p) {
        return !IslandRegistry.countsForPlacement(p);
    }

    private static boolean isPortal(IslandPlot p) {
        return com.skyislands.portals.PortalService.isPortalIsland(p);
    }

    private static boolean isTrading(IslandPlot p) {
        return com.skyislands.hub.Spots.isOn(com.skyislands.hub.Spots.Kind.MARKET, p);   // Pull #31: an admin can move it
    }

    private static boolean isLobby(IslandPlot p) {
        return com.skyislands.hub.Spots.isOn(com.skyislands.hub.Spots.Kind.LOBBY, p);
    }

    private static String islandColor(IslandPlot p, String me) {
        if (isPortal(p)) return C_PORTAL;
        if (isLobby(p)) return C_LOBBY;
        if (isTrading(p)) return C_TRADING;
        return p.ownerUuid().equals(me) ? C_MINE : C_OTHER;
    }

    /** "the starter lobby", "Southern Gate (portal island)", "your island #2", "Bob's island". */
    private String describe(IslandPlot p) {
        if (isPortal(p)) return p.ownerName() + L(" (portal island)", " (île du portail)");
        if (isLobby(p)) return L("the starter lobby", "l'île de départ");
        if (isTrading(p)) return L("the market island", "l'île du marché");
        if (p.isStarter()) return p.id().startsWith("hub-") ? L("the first market", "le premier marché") : L("the first lobby", "le premier lobby");
        String me = playerRef.getUuid().toString();
        if (p.ownerUuid().equals(me)) {
            int n = service.registry().findAllByOwner(me).indexOf(p) + 1;
            return n > 0 ? L("your island #" + n, "ton île n°" + n) : L("your island", "ton île");
        }
        String who = p.ownerName().isEmpty() ? L("another player", "un autre joueur") : p.ownerName();
        return com.skyislands.social.Visits.labelOr(p, L(who + "'s island", "l'île " + com.skyislands.social.Fr.of(who)));
    }

    /** The island covering this point, if any (closest centre wins). */
    @Nullable
    private static IslandPlot plotAt(List<IslandPlot> plots, int wx, int wz) {
        IslandPlot best = null;
        double bestD = Double.MAX_VALUE;
        for (IslandPlot p : plots) {
            if (hidden(p)) continue;
            double d = Math.hypot(wx - p.centerWorldX(), wz - p.centerWorldZ());
            if (d < p.islandWidth() / 2.0 && d < bestD) {
                best = p;
                bestD = d;
            }
        }
        return best;
    }

    /** Pull #29: the island on this square. Zoomed out, an island can be smaller than a square: then the one whose centre is in it. */
    @Nullable
    private IslandPlot islandIn(int r, int c) {
        List<IslandPlot> plots = service.registry().allPlots();
        IslandPlot p = plotAt(plots, squareX(c), squareZ(r));
        if (p != null) return p;
        for (IslandPlot o : plots) {
            if (!hidden(o) && colOf(o.centerWorldX()) == c && rowOf(o.centerWorldZ()) == r) return o;
        }
        return null;
    }

    /** Pull #29: the map to look around says what was clicked: the island, its owner, and how far it is. */
    private void pushLooked(UICommandBuilder cmd) {
        IslandPlot p = looked;
        pushWay(cmd, p);
        cmd.set("#Visit.Visible", p != null && !isPortal(p));
        if (p != null) {   // gray when the owner lets nobody in
            boolean open = p.isStarter() || isLobby(p) || isTrading(p) || com.skyislands.moderation.VisitGuard.isOpenTo(playerRef, p);
            cmd.set("#Visit.Text", t(open ? "Visit" : "Closed to visitors"));
            cmd.set("#Visit.Disabled", !open);
        }
        if (p == null) {
            cmd.set("#InfoTitle.Text", L("Open sky", "Ciel libre"));
            cmd.set("#Info.Text", L("Click an island to see whose it is and how far away it is.", "Clique une île pour voir à qui elle est et à quelle distance."));
            return;
        }
        String name = describe(p);
        StringBuilder info = new StringBuilder();
        if (!p.isStarter() && !isPortal(p) && !p.ownerName().isEmpty()) info.append(L("Owner: ", "Propriétaire : ")).append(p.ownerName()).append(". ");
        info.append(L(p.islandWidth() + " blocks wide.", p.islandWidth() + " blocs de large."));
        cmd.set("#InfoTitle.Text", name.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + name.substring(1));
        cmd.set("#Info.Text", info.toString());
    }

    private void pushInfo(UICommandBuilder cmd) {
        if (!fromCreator) {
            pushLooked(cmd);
            return;
        }
        boolean canBuild = false;
        String title;
        String info;
        int buf = SkyGrid.BUFFER_BLOCKS_PER_SIDE;
        if (selX == null) {
            title = L("No spot picked yet", "Aucun endroit choisi");
            info = L("Click a teal square to pick where your island goes (change its width above). Red is the "
                    + "no-build zone: islands always keep at least " + buf
                    + " blocks of open sky between their edges. If your pick turns red, it's too close to "
                    + "another island: move it or make it narrower.",
                    "Clique une case turquoise pour choisir où va ton île (change sa largeur au-dessus). Le rouge est "
                    + "la zone interdite : les îles gardent toujours au moins " + buf + " blocs de ciel libre entre "
                    + "leurs bords. Si ton choix devient rouge, il est trop près d'une autre île : déplace-le ou "
                    + "rends l'île plus étroite.");
        } else {
            int width = settings.width();
            int ax = selX, az = selZ;
            title = L("Your pick", "Ton choix");   // Pull #31: no coordinates
            String tooClose = L("Too close to another island", "Trop près d'une autre île");
            String spot = L("This spot", "Cet endroit");
            IslandRegistry reg = service.registry();
            IslandPlot hit = plotAt(reg.allPlots(), selX, selZ);
            boolean refused = pickRefused(noBuildZones(reg.allPlots()));
            if (Math.abs(selX) > SkyGrid.MAX_COORD || Math.abs(selZ) > SkyGrid.MAX_COORD) {
                info = L("That's past the edge of the sky.", "C'est au-delà du bord du ciel.");
            } else if (hit != null && hit.isStarter()) {
                String d = describe(hit);
                title = tooClose;
                info = L(spot + " is on " + d + ". Pick another spot.", spot + " est sur " + d + ". Choisis un autre endroit.");
            } else if (hit != null) {
                String d = describe(hit);
                title = tooClose;
                // Pull #17: the code is only for the island's owner (this line used to show it to everyone)
                String code = hit.ownerUuid().equals(playerRef.getUuid().toString()) ? ", code " + IslandCodes.of(hit) : "";
                info = L(spot + " is on " + d + ": " + hit.islandWidth() + " blocks wide" + code
                        + ". Pick another spot.", spot + " est sur " + d + " : " + hit.islandWidth() + " blocs de large" + code
                        + ". Choisis un autre endroit.");
            } else if (!refused) {
                canBuild = true;
                int dist = (int) Math.round(Math.hypot(ax, az));
                info = L("Free! A " + width + "-block-wide island fits here (dim gold squares show its size). "
                        + dist + " blocks from the lobby. Press \"Build here\".",
                        "Libre ! Une île de " + width + " blocs de large tient ici (les cases dorées pâles montrent sa taille). "
                        + dist + " blocs de l'île de départ. Appuie sur « Construire ici ».");
            } else {
                IslandPlot blocker = reg.blockerAt(selX, selZ, width);
                if (blocker == null && reg.isSpotFree(selX, selZ, width)) {
                    // the placement check passes but the drawn footprint touches red: refuse to match the map
                    title = tooClose;
                    info = L(spot + ": the red outline runs into a no-build zone. Move the pick or make the island narrower.",
                            spot + " : le contour rouge touche une zone interdite. Déplace ton choix ou rends l'île plus étroite.");
                } else if (blocker == null) {
                    info = L("Too close to the edge of the sky for a " + width + "-block island. Pick another spot.",
                            "Trop près du bord du ciel pour une île de " + width + " blocs. Choisis un autre endroit.");
                } else {
                    title = tooClose;
                    int gap = Math.max(Math.abs(ax - blocker.centerWorldX()), Math.abs(az - blocker.centerWorldZ()))
                            - SkyGrid.reach(width) - SkyGrid.reach(blocker.islandWidth());
                    String where = describe(blocker);
                    String gapText = L((gap <= 0 ? "no gap (they would overlap)" : "only " + gap + " blocks")
                                    + " between their edges; " + buf + " are needed.",
                            (gap <= 0 ? "aucun espace (elles se chevaucheraient)" : "seulement " + gap + " blocs")
                                    + " entre leurs bords ; il en faut " + buf + ".");
                    if (inNoBuildZone(blocker, selX, selZ)) {
                        info = L(spot + " is in the no-build zone around " + where + ": a " + width
                                        + "-block island here would leave " + gapText + " Pick another spot.",
                                spot + " est dans la zone interdite autour de " + where + " : une île de " + width
                                        + " blocs ici laisserait " + gapText + " Choisis un autre endroit.");
                    } else {
                        info = L(spot + ": a " + width + "-block island here would reach toward " + where + " and leave "
                                        + gapText + " Make it narrower with the slider, or move the pick.",
                                spot + " : une île de " + width + " blocs ici s'approcherait de " + where + " et laisserait "
                                        + gapText + " Rends-la plus étroite avec le curseur, ou déplace ton choix.");
                    }
                }
            }
        }
        if (copiedCode != null) {
            info += L(" Copying island " + copiedCode + ".", " Copie de l'île " + copiedCode + ".");
        }
        cmd.set("#InfoTitle.Text", title);
        cmd.set("#Info.Text", info);
        cmd.set("#Build.Disabled", !canBuild);
    }

    // ------------------------------------------------------------------ helpers

    /** The picked island centre in world blocks {x, z}, or null. */
    @Nullable
    private int[] selected() {
        return selX == null ? null : new int[]{selX, selZ};
    }

    private void readPlayerPos(Ref<EntityStore> ref, Store<EntityStore> store) {
        try {
            TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
            if (t != null) {
                meX = (int) Math.floor(t.getPosition().x);
                meZ = (int) Math.floor(t.getPosition().z);
            }
        } catch (Throwable ignored) {
            // position is only used for the "@" marker
        }
    }

    private double sliderPos() {
        return maxWidth <= minWidth ? 0 : Math.clamp((settings.width() - minWidth) / (double) (maxWidth - minWidth), 0.0, 1.0);
    }

    private String widthText() {
        return settings.width() + " / " + maxWidth;
    }

    /** Pull #15 (item 21): French for French players. */
    private boolean fr() {
        return com.skyislands.social.Fr.isFrench(playerRef);
    }

    private String L(String en, String fr) {
        return fr() ? com.skyislands.command.FrenchCommands.in(fr) : en;
    }

    private String t(String english) {
        return com.skyislands.social.Fr.text(playerRef, english);
    }
}
