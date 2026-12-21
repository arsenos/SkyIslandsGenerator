package com.skyislands.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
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
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The island map: a 21 x 21 grid of squares, one per possible island centre (SkyGrid.PLACEMENT_STEP blocks
 * apart, the same spots the automatic placement tries). Green = an island of the chosen width fits there.
 * The player picks a square and presses "Build here"; a width slider at the top re-colours the map live.
 *
 * The squares are created once in build(); panning / width changes only re-send the colours that changed.
 */
public final class IslandMapPage extends InteractiveCustomUIPage<IslandMapEventData> {

    static final String PAGE_UI = "Pages/SkyIslands/IslandMapPage.ui";
    static final String CELL_UI = "Pages/SkyIslands/MapCell.ui";
    static final String LEGEND_UI = "Pages/SkyIslands/LegendItem.ui";
    private static final String PREFIX = "[Sky Islands] ";

    static final int GRID = 21;
    static final int HALF = GRID / 2;
    static final int PAN = 10;
    static final int STEP = SkyGrid.PLACEMENT_STEP;

    // Colours
    static final String C_FREE = "#2f9e57";
    static final String C_BLOCKED = "#5c1e22";
    static final String C_OUTSIDE = "#05070a";
    static final String C_LOBBY = "#d4a017";
    static final String C_MINE = "#2f6fd6";
    static final String C_OTHER = "#7f8c8d";
    static final String C_SELECTED = "#f1c40f";
    static final String C_FOOTPRINT = "#9be7b4";

    private static final String[][] LEGEND = {
            {C_FREE, "Free: an island this wide fits here"},
            {C_BLOCKED, "Too close to another island"},
            {C_SELECTED, "Your pick (light green: its size)"},
            {C_MINE, "Your islands (numbered)"},
            {C_OTHER, "Other players' islands"},
            {C_LOBBY, "Starter lobby (L)"},
            {"#ffffff", "@ = where you are now"},
    };

    private final IslandService service;
    private final int minWidth;
    private final int maxWidth;
    /** True when opened from the creator (Build creates the island). False for /island map (browse). */
    private final boolean fromCreator;
    private IslandSettings settings;
    private Long chosenSeed;
    private String copiedCode;

    private int viewX, viewZ;
    private Integer selX, selZ;
    private int meX = Integer.MIN_VALUE, meZ = Integer.MIN_VALUE;
    private boolean done;

    private final String[] shownColor = new String[GRID * GRID];
    private final String[] shownMark = new String[GRID * GRID];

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
        if (preselected != null) {
            selX = preselected[0];
            selZ = preselected[1];
            viewX = selX;
            viewZ = selZ;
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
        readPlayerCell(ref, store);
        if (selX == null && meX != Integer.MIN_VALUE) {
            viewX = meX;
            viewZ = meZ;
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
            cmd.appendInline("#Map", "Group { LayoutMode: Left; Anchor: (Height: 24); }");
            for (int c = 0; c < GRID; c++) {
                cmd.append("#Map[" + r + "]", CELL_UI);
                events.addEventBinding(CustomUIEventBindingType.Activating, cellSel(r, c),
                        EventData.of(IslandMapEventData.KEY_CELL, r + "," + c), false);
            }
        }
        java.util.Arrays.fill(shownColor, null);
        java.util.Arrays.fill(shownMark, null);
        pushCells(cmd);

        bind(events, "#PanNorth", "pan:N");
        bind(events, "#PanSouth", "pan:S");
        bind(events, "#PanWest", "pan:W");
        bind(events, "#PanEast", "pan:E");
        bind(events, "#CenterMe", "me");
        bind(events, "#CenterLobby", "lobby");
        bind(events, "#Back", "back");
        bind(events, "#AutoPlace", "auto");
        bind(events, "#Build", "build");

        cmd.set("#AutoPlace.Visible", fromCreator);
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
        if (data.cell != null) {
            onCellClicked(data.cell);
            return;
        }
        String a = data.action;
        if (a == null) {
            return;
        }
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
            case "pan:N" -> pan(0, -PAN);
            case "pan:S" -> pan(0, PAN);
            case "pan:W" -> pan(-PAN, 0);
            case "pan:E" -> pan(PAN, 0);
            case "me" -> {
                readPlayerCell(ref, store);
                if (meX != Integer.MIN_VALUE) {
                    pan(meX - viewX, meZ - viewZ);
                }
            }
            case "lobby" -> pan(-viewX, -viewZ);
            case "back" -> onBack(ref, store);
            case "auto" -> onAuto(store);
            case "build" -> onBuild(ref, store);
            default -> { }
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
        selX = viewX - HALF + c;
        selZ = viewZ - HALF + r;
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

    private void pan(int dx, int dz) {
        if (dx == 0 && dz == 0) return;
        int limit = SkyGrid.MAX_COORD / STEP;
        viewX = Math.clamp(viewX + dx, -limit, limit);
        viewZ = Math.clamp(viewZ + dz, -limit, limit);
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
        announce(plot);
    }

    private void onBuild(Ref<EntityStore> ref, Store<EntityStore> store) {
        if (selX == null) {
            showStatus("Click a green square on the map first.");
            return;
        }
        if (!service.registry().isCellFree(selX, selZ, settings.width())) {
            showStatus("That spot is not free for a " + settings.width() + "-block island. Pick a green square.");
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
        IslandPlot plot = service.createIslandAt(playerRef, world, settings, true, chosenSeed, selX, selZ);
        if (plot == null) {
            UICommandBuilder cmd = new UICommandBuilder();
            pushCells(cmd);
            pushInfo(cmd);
            cmd.set("#StatusText.Text", "Someone just took that spot. Pick another green square.");
            cmd.set("#StatusText.Visible", true);
            sendUpdate(cmd, false);
            return;
        }
        done = true;
        close();
        announce(plot);
    }

    private boolean checkCanCreate(World world) {
        if (!IslandService.isSkyWorld(world)) {
            showStatus("Islands can only be created in the sky world.");
            return false;
        }
        if (!service.canCreateAnother(playerRef)) {
            showStatus("You already have the maximum of " + service.limits().limitFor(playerRef.getUuid().toString())
                    + " islands.");
            return false;
        }
        return true;
    }

    private void announce(IslandPlot plot) {
        playerRef.sendMessage(Message.raw(PREFIX + "Claimed a " + plot.islandWidth() + "-block-wide spot at "
                + plot.centerWorldX() + ", " + plot.centerWorldZ() + ". You'll be teleported when it's built."));
        playerRef.sendMessage(Message.raw(PREFIX + "Island code: " + IslandCodes.of(plot)
                + " (others can copy it with /island copy " + IslandCodes.of(plot) + ")"));
    }

    private void showStatus(String text) {
        UICommandBuilder cmd = new UICommandBuilder();
        cmd.set("#StatusText.Text", text);
        cmd.set("#StatusText.Visible", true);
        sendUpdate(cmd, false);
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
        List<IslandPlot> plots = reg.allPlots().stream().filter(p -> !IslandRegistry.DELETING.contains(p.id())).toList();
        List<IslandPlot> mine = reg.findAllByOwner(playerRef.getUuid().toString());
        String me = playerRef.getUuid().toString();
        int width = settings.width();
        double footprint = width / 2.0;

        for (int r = 0; r < GRID; r++) {
            for (int c = 0; c < GRID; c++) {
                int cx = viewX - HALF + c, cz = viewZ - HALF + r;
                int wx = cx * STEP, wz = cz * STEP;
                String color;
                String mark = "";
                IslandPlot hit = plotAt(plots, wx, wz);
                if (Math.abs(wx) > SkyGrid.MAX_COORD || Math.abs(wz) > SkyGrid.MAX_COORD) {
                    color = C_OUTSIDE;
                } else if (hit != null) {
                    boolean centre = nearestCell(hit.centerWorldX()) == cx && nearestCell(hit.centerWorldZ()) == cz;
                    if (hit.isStarter()) {
                        color = C_LOBBY;
                        if (centre) mark = "L";
                    } else if (hit.ownerUuid().equals(me)) {
                        color = C_MINE;
                        if (centre) mark = String.valueOf(mine.indexOf(hit) + 1);
                    } else {
                        color = C_OTHER;
                        if (centre && !hit.ownerName().isEmpty()) mark = hit.ownerName().substring(0, 1).toUpperCase();
                    }
                } else if (selX != null && cx == selX && cz == selZ) {
                    color = C_SELECTED;
                    mark = "X";
                } else if (selX != null && Math.hypot((cx - selX) * (double) STEP, (cz - selZ) * (double) STEP) <= footprint) {
                    color = C_FOOTPRINT;
                } else {
                    color = reg.isCellFree(cx, cz, width) ? C_FREE : C_BLOCKED;
                }
                if (selX != null && cx == selX && cz == selZ && hit != null) {
                    mark = "X";
                }
                if (mark.isEmpty() && cx == meX && cz == meZ) {
                    mark = "@";
                }
                int i = r * GRID + c;
                if (!color.equals(shownColor[i])) {
                    cmd.setObject(cellSel(r, c) + " #Fill.Background", patch(color));
                    shownColor[i] = color;
                }
                if (!mark.equals(shownMark[i])) {
                    cmd.set(cellSel(r, c) + " #Mark.Text", mark);
                    shownMark[i] = mark;
                }
            }
        }
        cmd.set("#ViewLabel.Text", "Map centre " + viewX * STEP + ", " + viewZ * STEP + "  (each square = "
                + STEP + " blocks, north is up)");
    }

    /** The island covering this point, if any (lobby wins, then the closest centre). */
    @Nullable
    private static IslandPlot plotAt(List<IslandPlot> plots, int wx, int wz) {
        IslandPlot best = null;
        double bestD = Double.MAX_VALUE;
        for (IslandPlot p : plots) {
            double d = Math.hypot(wx - p.centerWorldX(), wz - p.centerWorldZ());
            double reach = Math.max(p.islandWidth() / 2.0, STEP / 2.0);
            if (d < reach && d < bestD) {
                best = p;
                bestD = d;
            }
        }
        return best;
    }

    private static int nearestCell(int world) {
        return Math.round(world / (float) STEP);
    }

    private void pushInfo(UICommandBuilder cmd) {
        boolean canBuild = false;
        String title;
        String info;
        if (selX == null) {
            title = "No spot picked yet";
            info = "Click a green square to pick where your island goes. Change the width above: the green squares "
                    + "update to show where an island that size fits. Each island keeps "
                    + SkyGrid.BUFFER_BLOCKS_PER_SIDE + " blocks of empty sky around it.";
        } else {
            int wx = selX * STEP, wz = selZ * STEP;
            title = "Spot " + wx + ", " + wz;
            IslandRegistry reg = service.registry();
            IslandPlot hit = plotAt(reg.allPlots(), wx, wz);
            if (Math.abs(wx) > SkyGrid.MAX_COORD || Math.abs(wz) > SkyGrid.MAX_COORD) {
                info = "That's past the edge of the sky.";
            } else if (hit != null && hit.isStarter()) {
                info = "That's the starter lobby. Pick a green square.";
            } else if (hit != null) {
                info = (hit.ownerUuid().equals(playerRef.getUuid().toString()) ? "Your island" : hit.ownerName() + "'s island")
                        + ": " + hit.islandWidth() + " blocks wide, code " + IslandCodes.of(hit) + ". Pick a green square.";
            } else if (reg.isCellFree(selX, selZ, settings.width())) {
                canBuild = true;
                int dist = (int) Math.round(Math.hypot(wx, wz));
                info = "Free! A " + settings.width() + "-block-wide island fits here (light green squares show its size). "
                        + dist + " blocks from the lobby. Press \"" + (fromCreator ? "Build here" : "Design island here")
                        + "\".";
            } else {
                info = "Too close to another island (or the edge) for a " + settings.width()
                        + "-block island. Make it narrower with the slider, or pick a green square.";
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

    @Nullable
    private int[] selected() {
        return selX == null ? null : new int[]{selX, selZ};
    }

    private void readPlayerCell(Ref<EntityStore> ref, Store<EntityStore> store) {
        try {
            TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
            if (t != null) {
                meX = nearestCell((int) Math.floor(t.getPosition().x));
                meZ = nearestCell((int) Math.floor(t.getPosition().z));
            }
        } catch (Throwable ignored) {
            // position is only used for the "@" marker
        }
    }

    private double sliderPos() {
        return maxWidth <= minWidth ? 0 : Math.clamp((settings.width() - minWidth) / (double) (maxWidth - minWidth), 0.0, 1.0);
    }

    private String widthText() {
        return settings.width() + " blocks";
    }
}
