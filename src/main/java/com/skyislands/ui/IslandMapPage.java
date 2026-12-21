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

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/**
 * The island map: a 41 x 41 grid of squares. Each square is 25 to 400 blocks wide (zoom; opens at 75). Islands are
 * drawn as the circle of squares their footprint covers. Clicking a square picks its centre (snapped to the
 * 100-block tile grid) as the new island's centre. Square colours:
 * <ul>
 *   <li>red = no-build zone: inside an existing island's own square (centre +- SkyGrid.reach) grown by the
 *       buffer. Nothing new may ever cover these squares, whatever its width.</li>
 *   <li>teal = an island of the chosen width may be centred here (exactly the registry's placement check).</li>
 *   <li>slate = outside every no-build zone, but an island this wide centred here would reach into one (or
 *       past the edge of the sky). A narrower island may fit.</li>
 * </ul>
 * Because the placement check is the same box test, a valid pick's dim-gold footprint never covers red.
 *
 * The squares are created once in build(); panning / zoom / width changes only re-send what changed.
 */
public final class IslandMapPage extends InteractiveCustomUIPage<IslandMapEventData> {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();

    static final String PAGE_UI = "Pages/SkyIslands/IslandMapPage.ui";
    static final String CELL_UI = "Pages/SkyIslands/MapCell.ui";
    static final String LEGEND_UI = "Pages/SkyIslands/LegendItem.ui";
    private static final String PREFIX = "[Sky Islands] ";

    static final int GRID = 41;
    static final int HALF = GRID / 2;
    /** Pan step in squares (about half the view). */
    static final int PAN = HALF;
    static final int CELL_PX = 12;
    /** Blocks per square, most zoomed-in first. */
    static final int[] ZOOMS = {25, 50, 75, 100, 200, 400};
    /** Zoom the map opens at: 75 blocks per square, about 3,000 blocks across. */
    static final int DEFAULT_ZOOM_IDX = 2;
    static final int TILE = SkyGrid.TILE_SIZE;

    // Colours
    static final String C_FREE = "#3f7f78";
    /** No-build zone: an existing island's square grown by the buffer. */
    static final String C_BLOCKED = "#6b3940";
    /** Not in any no-build zone, but no room to centre an island of the chosen width here. */
    static final String C_NO_ROOM = "#2a3448";
    static final String C_OUTSIDE = "#05070a";
    static final String C_LOBBY = "#f2ede0";
    static final String C_MINE = "#3f7fd8";
    static final String C_OTHER = "#5d6573";
    static final String C_SELECTED = "#e0b84a";
    static final String C_FOOTPRINT = "#8a7840";
    static final String C_TRADING = "#d98a3a";
    static final String C_PORTAL = "#9a63d6";

    private static final String[][] LEGEND = {
            {C_FREE, "Free for this width"},
            {C_BLOCKED, "No-build zone around islands"},
            {C_NO_ROOM, "Not enough room for this width"},
            {C_SELECTED, "Your pick (dim gold: its size)"},
            {C_MINE, "Your islands, numbered"},
            {C_OTHER, "Other players' islands"},
            {C_LOBBY, "Starter lobby (L)"},
            {C_TRADING, "Trading island (T)"},
            {C_PORTAL, "Portal islands (P)"},
            {"#0d1322", "@ marks where you stand"},
    };

    private final IslandService service;
    private final int minWidth;
    private final int maxWidth;
    /** True when opened from the creator (Build creates the island). False for /island map (browse). */
    private final boolean fromCreator;
    private IslandSettings settings;
    private Long chosenSeed;
    private String copiedCode;

    /** Index into ZOOMS. */
    private int zoomIdx = DEFAULT_ZOOM_IDX;
    /** World block at the centre of the middle square (a multiple of the zoom). */
    private int viewX, viewZ;
    /** Picked island centre in world blocks (multiple of TILE_SIZE), or null. */
    private Integer selX, selZ;
    /** Where the player stands (world blocks), for the "@" marker. */
    private int meX = Integer.MIN_VALUE, meZ = Integer.MIN_VALUE;
    private boolean done;
    /** "Build here" was pressed: the page asks "Would you like to watch the island being built?". */
    private boolean askingWatch;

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
            selX = snapTile(preselected[0]);
            selZ = snapTile(preselected[1]);
            viewX = snapTo(selX, zoom());
            viewZ = snapTo(selZ, zoom());
        }
    }

    /** /island map: browse the sky and pick a spot, then design the island. */
    public static void openBrowse(@Nonnull IslandService service, @Nonnull PlayerRef player,
                                  @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull World world) {
        if (!IslandService.isSkyWorld(world)) {
            player.sendMessage(Message.raw(PREFIX + "The island map only works in the sky world."));
            return;
        }
        IslandSettings s = IslandSettings.random(ThreadLocalRandom.current(),
                Math.clamp(SkyGrid.RANDOM_WIDTH_MIN, SkyGrid.MIN_ISLAND_WIDTH, IslandService.maxWidthFor(player)),
                Math.clamp(SkyGrid.RANDOM_WIDTH_MAX, SkyGrid.MIN_ISLAND_WIDTH, IslandService.maxWidthFor(player)));
        show(store, ref, new IslandMapPage(service, player, s, null, null, false, null));
    }

    static void show(Store<EntityStore> store, Ref<EntityStore> ref, InteractiveCustomUIPage<?> page) {
        Player p = store.getComponent(ref, Player.getComponentType());
        if (p != null) {
            p.getPageManager().openCustomPage(ref, store, page);
        }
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

        // Width slider (re-uses the creator's slider row).
        cmd.clear("#WidthRow");
        cmd.append("#WidthRow", IslandCreatorPage.SLIDER_ROW_UI);
        String w = "#WidthRow[0]";
        cmd.set(w + " #Label.Text", "Island width");
        events.addEventBinding(CustomUIEventBindingType.ValueChanged, w + " #Input",
                new EventData().append(IslandMapEventData.KEY_ACTION, "width")
                        .append(IslandMapEventData.KEY_NUM, w + " #Input.Value"), false);
        events.addEventBinding(CustomUIEventBindingType.MouseButtonReleased, w + " #Input",
                new EventData().append(IslandMapEventData.KEY_ACTION, "widthRelease")
                        .append(IslandMapEventData.KEY_NUM, w + " #Input.Value"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, w + " #Randomize",
                EventData.of(IslandMapEventData.KEY_ACTION, "randWidth"), false);
        cmd.set(w + " #Input.Value", (float) sliderPos());
        cmd.set(w + " #ValueLabel.Text", widthText());

        // Legend
        cmd.clear("#Legend");
        for (int i = 0; i < LEGEND.length; i++) {
            cmd.append("#Legend", LEGEND_UI);
            cmd.setObject("#Legend[" + i + "] #Swatch.Background", patch(LEGEND[i][0]));
            cmd.set("#Legend[" + i + "] #Text.Text", LEGEND[i][1]);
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
        bind(events, "#AutoPlace", "auto");
        bind(events, "#Build", "build");
        bind(events, "#WatchYes", "watchYes");
        bind(events, "#WatchNo", "watchNo");

        cmd.set("#AutoPlaceBox.Visible", fromCreator);
        cmd.set("#Back.Text", fromCreator ? "Back to creator" : "Close");
        cmd.set("#Build.Text", fromCreator ? "Build here" : "Design island here");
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
        if (a == null) {
            return;
        }
        int step = PAN * zoom();
        switch (a) {
            case "width", "widthRelease" -> {
                if (data.num != null) {
                    onWidth(data.num);
                }
            }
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
            case "auto" -> onAuto(store);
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
        selX = snapTile(squareX(c));
        selZ = snapTile(squareZ(r));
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

    private void onBack(Ref<EntityStore> ref, Store<EntityStore> store) {
        if (!fromCreator) {
            close();
            return;
        }
        done = true;
        IslandCreatorPage page = new IslandCreatorPage(service, playerRef)
                .withState(settings, chosenSeed, copiedCode, selected());
        show(store, ref, page);
    }

    private void onAuto(Store<EntityStore> store) {
        World world = store.getExternalData().getWorld();
        if (!checkCanCreate(world)) return;
        done = true;
        IslandPlot plot = service.createIsland(playerRef, world, settings, true, chosenSeed);
        close();
        announce(plot, false);
    }

    private void onBuild(Ref<EntityStore> ref, Store<EntityStore> store) {
        if (selX == null) {
            showStatus("Click a teal square on the map first.");
            return;
        }
        if (!service.registry().isSpotFree(selX, selZ, settings.width())) {
            showStatus("That spot is not free for a " + settings.width() + "-block island. Pick a teal square.");
            return;
        }
        World world = store.getExternalData().getWorld();
        if (!checkCanCreate(world)) return;
        if (!fromCreator) {
            // Browse mode: go design the island, it will be built on this spot.
            done = true;
            IslandCreatorPage page = new IslandCreatorPage(service, playerRef)
                    .withState(settings, null, null, selected());
            show(store, ref, page);
            return;
        }
        // Sam (batch 8): ask first whether they want to watch it being built.
        askWatch();
    }

    /** Swaps the Build buttons for the "watch it build?" answer buttons and puts the question in the info box. */
    private void askWatch() {
        askingWatch = true;
        UICommandBuilder cmd = new UICommandBuilder();
        cmd.set("#InfoTitle.Text", "Watch it being built?");
        cmd.set("#Info.Text", "Yes: you float high above this spot while it's built. You can't move, but you can "
                + "look around and watch your island appear. You're set down on it when it's done (/island lobby "
                + "stops watching). No: it's built as usual and you're teleported there when it's ready. "
                + "Click another square or press Back to change the spot.");
        cmd.set("#BuildButtons.Visible", false);
        cmd.set("#WatchButtons.Visible", true);
        cmd.set("#Back.Text", "Back to the map");
        cmd.set("#StatusText.Text", "Would you like to watch the island being built?");
        cmd.set("#StatusText.Visible", true);
        sendUpdate(cmd, false);
    }

    /** Back to the normal map footer and pick info (does not send). */
    private void endWatchQuestion(UICommandBuilder cmd) {
        askingWatch = false;
        cmd.set("#WatchButtons.Visible", false);
        cmd.set("#BuildButtons.Visible", true);
        cmd.set("#Back.Text", fromCreator ? "Back to creator" : "Close");
        cmd.set("#StatusText.Visible", false);
        pushInfo(cmd);
    }

    /** "Yes, watch it build" / "No, just build it": claims the pick and starts the build exactly as before. */
    private void onWatchAnswer(Store<EntityStore> store, boolean watch) {
        World world = store.getExternalData().getWorld();
        String problem = null;
        if (selX == null || !service.registry().isSpotFree(selX, selZ, settings.width())) {
            problem = "Someone just took that spot. Pick another teal square.";
        } else if (!IslandService.isSkyWorld(world)) {
            problem = "Islands can only be created in the sky world.";
        } else {
            problem = service.createBlockedReason(playerRef);
        }
        IslandPlot plot = problem == null ? createAtPick(world) : null;
        if (plot == null) {
            UICommandBuilder cmd = new UICommandBuilder();
            endWatchQuestion(cmd);
            pushCells(cmd);
            pushInfo(cmd);
            cmd.set("#StatusText.Text", problem != null ? problem : "Someone just took that spot. Pick another teal square.");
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
                playerRef.sendMessage(Message.raw(PREFIX + "Couldn't lift you up to watch, sorry."));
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
        service.resumeBuildIfNeeded(world, plot, true);
        return plot;
    }

    private boolean checkCanCreate(World world) {
        if (!IslandService.isSkyWorld(world)) {
            showStatus("Islands can only be created in the sky world.");
            return false;
        }
        String blocked = service.createBlockedReason(playerRef);
        if (blocked != null) {
            showStatus(blocked);
            return false;
        }
        return true;
    }

    private void announce(IslandPlot plot, boolean watching) {
        playerRef.sendMessage(Message.raw(PREFIX + "Claimed a " + plot.islandWidth() + "-block-wide spot at "
                + plot.centerWorldX() + ", " + plot.centerWorldZ() + "."
                + (watching ? "" : " You'll be teleported when it's built.")));
        playerRef.sendMessage(Message.raw(PREFIX + "Island code: " + IslandCodes.of(plot)
                + " (others can copy it with /island copy " + IslandCodes.of(plot) + ")"));
    }

    private void showStatus(String text) {
        UICommandBuilder cmd = new UICommandBuilder();
        cmd.set("#StatusText.Text", text);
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

    private static int snapTile(int v) {
        return snapTo(v, TILE);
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

        // Free-space check for the whole view in one registry call (same rule as creation).
        int[] colSpot = new int[GRID];
        int[] rowSpot = new int[GRID];
        for (int i = 0; i < GRID; i++) {
            colSpot[i] = snapTile(squareX(i));
            rowSpot[i] = snapTile(squareZ(i));
        }
        boolean[][] free = reg.freeSpots(colSpot, rowSpot, width);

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
            } else if (p.isStarter()) {
                islandMark[i] = "L";
            } else if (p.ownerUuid().equals(me)) {
                islandMark[i] = String.valueOf(mine.indexOf(p) + 1);
            } else if (!p.ownerName().isEmpty()) {
                islandMark[i] = p.ownerName().substring(0, 1).toUpperCase();
            }
        }

        // No-build zones: each island's own square (centre +- reach) grown by the buffer, the same boxes the
        // placement check uses. A square is red when its centre is strictly inside one, so a pick that passes
        // the check (its footprint reaches at most reach(width) from its centre) can never cover a red square.
        boolean[] noBuild = noBuildZones(reg.allPlots());

        // The pick: real (tile-aligned) centre and the circle a new island of this width would cover.
        int selIdx = -1;
        int ax = 0, az = 0;
        double selRadius = SkyGrid.reach(width);
        if (selX != null) {
            ax = IslandRegistry.alignedCenter(selX, width);
            az = IslandRegistry.alignedCenter(selZ, width);
            if (inView(ax, az)) selIdx = rowOf(az) * GRID + colOf(ax);
        }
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
                    color = C_SELECTED;
                } else if (noBuild[i]) {
                    // drawn over the footprint so a blocked pick shows where it runs into the zone
                    color = C_BLOCKED;
                } else if (selX != null && Math.abs(wx - ax) <= selRadius && Math.abs(wz - az) <= selRadius) {
                    // square footprint, the same shape the registry's placement check uses
                    color = C_FOOTPRINT;
                } else {
                    color = free[r][c] ? C_FREE : C_NO_ROOM;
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
        cmd.set("#ViewLabel.Text", "Map centre " + viewX + ", " + viewZ + "  (north is up)");
        cmd.set("#ScaleLabel.Text", "1 square = " + zoom + " blocks");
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
        return p.isStarter() && p.id().startsWith("hub-");
    }

    private static String islandColor(IslandPlot p, String me) {
        if (isPortal(p)) return C_PORTAL;
        if (isTrading(p)) return C_TRADING;
        if (p.isStarter()) return C_LOBBY;
        return p.ownerUuid().equals(me) ? C_MINE : C_OTHER;
    }

    /** "the starter lobby", "Southern Gate (portal island)", "your island #2", "Bob's island". */
    private String describe(IslandPlot p) {
        if (isPortal(p)) return p.ownerName() + " (portal island)";
        if (isTrading(p)) return "the trading island";
        if (p.isStarter()) return "the starter lobby";
        String me = playerRef.getUuid().toString();
        if (p.ownerUuid().equals(me)) {
            int n = service.registry().findAllByOwner(me).indexOf(p) + 1;
            return n > 0 ? "your island #" + n : "your island";
        }
        return (p.ownerName().isEmpty() ? "another player" : p.ownerName()) + "'s island";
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

    private void pushInfo(UICommandBuilder cmd) {
        boolean canBuild = false;
        String title;
        String info;
        if (selX == null) {
            title = "No spot picked yet";
            info = "Click a teal square to pick where your island goes. Change the width above: the teal squares "
                    + "update to show where an island that size fits. Red is the no-build zone: islands always keep "
                    + "at least " + SkyGrid.BUFFER_BLOCKS_PER_SIDE + " blocks of open sky between their edges. "
                    + "Slate squares are open sky, but too close to an island for this width.";
        } else {
            int width = settings.width();
            int ax = IslandRegistry.alignedCenter(selX, width), az = IslandRegistry.alignedCenter(selZ, width);
            title = "Spot " + ax + ", " + az;
            IslandRegistry reg = service.registry();
            IslandPlot hit = plotAt(reg.allPlots(), selX, selZ);
            if (Math.abs(selX) > SkyGrid.MAX_COORD || Math.abs(selZ) > SkyGrid.MAX_COORD) {
                info = "That's past the edge of the sky.";
            } else if (hit != null && hit.isStarter()) {
                String d = describe(hit);
                info = "That's " + d + ". Pick a teal square.";
            } else if (hit != null) {
                String d = describe(hit);
                info = Character.toUpperCase(d.charAt(0)) + d.substring(1)
                        + ": " + hit.islandWidth() + " blocks wide, code " + IslandCodes.of(hit) + ". Pick a teal square.";
            } else if (reg.isSpotFree(selX, selZ, width)) {
                canBuild = true;
                int dist = (int) Math.round(Math.hypot(ax, az));
                info = "Free! A " + width + "-block-wide island fits here (dim gold squares show its size). "
                        + dist + " blocks from the lobby. Press \"" + (fromCreator ? "Build here" : "Design island here")
                        + "\".";
            } else {
                IslandPlot blocker = reg.blockerAt(selX, selZ, width);
                if (blocker == null) {
                    info = "Too close to the edge of the sky for a " + width + "-block island. Pick a teal square.";
                } else {
                    int gap = Math.max(Math.abs(ax - blocker.centerWorldX()), Math.abs(az - blocker.centerWorldZ()))
                            - SkyGrid.reach(width) - SkyGrid.reach(blocker.islandWidth());
                    String where = describe(blocker) + " at " + blocker.centerWorldX() + ", " + blocker.centerWorldZ();
                    String gapText = (gap <= 0 ? "no gap (they would overlap)" : "only " + gap + " blocks")
                            + " between their edges; " + SkyGrid.BUFFER_BLOCKS_PER_SIDE + " are needed.";
                    if (inNoBuildZone(blocker, selX, selZ)) {
                        info = "That's in the no-build zone around " + where + " (red): a " + width
                                + "-block island here would leave " + gapText + " Pick a teal square.";
                    } else {
                        info = "Not enough room for a " + width + "-block island here: it would reach toward "
                                + where + " and leave " + gapText
                                + " Make it narrower with the slider, or pick a teal square.";
                    }
                }
            }
        }
        if (copiedCode != null) {
            info += " Copying island " + copiedCode + ".";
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
        return settings.width() + " / " + maxWidth + " max";
    }
}
