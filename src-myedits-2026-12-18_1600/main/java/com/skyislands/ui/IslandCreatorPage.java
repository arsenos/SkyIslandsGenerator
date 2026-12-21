package com.skyislands.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.DropdownEntryInfo;
import com.hypixel.hytale.server.core.ui.LocalizableString;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.CuratedBiome;
import com.skyislands.grid.HydrologyMode;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandSettings;
import com.skyislands.grid.IslandSettings.Field;
import com.skyislands.grid.IslandShapePreset;
import com.skyislands.grid.SkyGrid;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The "island creator" menu: 4 tabs, one row per {@link Field} (slider or dropdown + its own
 * Randomize button), plus Randomize island / Create island / Cancel.
 *
 * All 4 tabs are built once; switching tabs only toggles #TabN.Visible, so row indices and event
 * bindings never change. Sliders are all 0..1 FloatSliders and the server maps them to the real range
 * (so we never need to change a slider's Min/Max from the server); the real value is shown in a label.
 * State lives here on the server ({@link #settings}).
 */
public final class IslandCreatorPage extends InteractiveCustomUIPage<IslandCreatorEventData> {

    static final String PAGE_UI = "Pages/SkyIslands/IslandCreatorPage.ui";
    static final String SLIDER_ROW_UI = "Pages/SkyIslands/SliderRow.ui";
    static final String DROPDOWN_ROW_UI = "Pages/SkyIslands/DropdownRow.ui";
    /** Tab buttons reuse the game's own UI gallery category button (and its two styles). */
    static final String TAB_BUTTON_UI = "Pages/UIGallery/CategoryButton.ui";
    private static final Value<String> TAB_STYLE = Value.ref(TAB_BUTTON_UI, "LabelStyle");
    private static final Value<String> TAB_SELECTED_STYLE = Value.ref(TAB_BUTTON_UI, "SelectedLabelStyle");

    static final String[] TAB_TITLES = {"Shape & Scale", "Terrain & Underground", "Biomes & Nature", "Surface"};
    private static final String SECONDARY_NONE = "NONE";
    private static final String PREFIX = "[Sky Islands] ";

    private enum Kind { SLIDER, DROPDOWN }

    /** One row of the menu. Order inside a tab = row index in #TabN. */
    private record Control(Field field, int tab, Kind kind, String label) {
    }

    private static final List<Control> CONTROLS = List.of(
            // Tab 1: Shape & Scale
            new Control(Field.WIDTH, 0, Kind.SLIDER, "Width"),
            new Control(Field.SHAPE, 0, Kind.DROPDOWN, "Shape"),
            new Control(Field.EDGE_JAGGEDNESS, 0, Kind.SLIDER, "Edge jaggedness"),
            new Control(Field.TOP_ELEVATION, 0, Kind.SLIDER, "Top elevation"),
            new Control(Field.UNDERSIDE_SPIRE_DEPTH, 0, Kind.SLIDER, "Underside spire depth"),
            new Control(Field.SATELLITES, 0, Kind.SLIDER, "Mini-islands around it"),
            // Tab 2: Terrain & Underground
            new Control(Field.ROUGHNESS, 1, Kind.SLIDER, "Roughness"),
            new Control(Field.TERRACING, 1, Kind.SLIDER, "Terracing"),
            new Control(Field.ARCHWAYS, 1, Kind.DROPDOWN, "Floating archways"),
            new Control(Field.CAVES, 1, Kind.DROPDOWN, "Caves"),
            // Tab 3: Biomes & Nature
            new Control(Field.PRIMARY_BIOME, 2, Kind.DROPDOWN, "Main biome"),
            new Control(Field.SECONDARY_BIOME, 2, Kind.DROPDOWN, "Second biome"),
            new Control(Field.BLEND_PATTERN, 2, Kind.DROPDOWN, "Biome mix pattern"),
            new Control(Field.TREE_DENSITY, 2, Kind.SLIDER, "Trees"),
            new Control(Field.FLORA_DENSITY, 2, Kind.SLIDER, "Grass and flowers"),
            new Control(Field.HANGING_FLORA, 2, Kind.DROPDOWN, "Hanging plants below"),
            // Tab 4: Surface
            new Control(Field.HYDROLOGY, 3, Kind.DROPDOWN, "Water / lava"),
            new Control(Field.BOULDER_DENSITY, 3, Kind.SLIDER, "Boulders"),
            new Control(Field.RUINS, 3, Kind.DROPDOWN, "Ruins"),
            new Control(Field.SPAWN_CLEARING, 3, Kind.DROPDOWN, "Spawn area"));

    private final IslandService service;
    private final int minWidth;
    private final int maxWidth;
    private IslandSettings settings;
    private int currentTab;
    private boolean created;

    public IslandCreatorPage(@Nonnull IslandService service, @Nonnull PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, IslandCreatorEventData.CODEC);
        this.service = service;
        this.minWidth = SkyGrid.MIN_ISLAND_WIDTH;
        this.maxWidth = Math.max(SkyGrid.MIN_ISLAND_WIDTH, IslandService.maxWidthFor(player));
        this.settings = IslandSettings.random(ThreadLocalRandom.current(), randomMinWidth(), randomMaxWidth());
    }

    /**
     * Opens the island creator for this player. Call from the world thread (e.g. a command's execute).
     * Checks the sky world and the island limit first and answers in chat instead of opening if needed.
     */
    public static void open(@Nonnull IslandService service, @Nonnull PlayerRef player,
                            @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull World world) {
        if (!IslandService.isSkyWorld(world)) {
            player.sendMessage(Message.raw(PREFIX + "Islands can only be created in the sky world."));
            return;
        }
        if (!service.canCreateAnother(player)) {
            player.sendMessage(Message.raw(PREFIX + limitText(service, player)));
            return;
        }
        Player p = store.getComponent(ref, Player.getComponentType());
        if (p == null) {
            return;
        }
        p.getPageManager().openCustomPage(ref, store, new IslandCreatorPage(service, player));
    }

    // ------------------------------------------------------------------ build

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        cmd.append(PAGE_UI);

        // Tab buttons (left column)
        cmd.clear("#TabList");
        for (int t = 0; t < TAB_TITLES.length; t++) {
            String sel = "#TabList[" + t + "]";
            cmd.append("#TabList", TAB_BUTTON_UI);
            cmd.set(sel + ".TextSpans", Message.raw(TAB_TITLES[t]));
            cmd.set(sel + ".Style", t == currentTab ? TAB_SELECTED_STYLE : TAB_STYLE);
            events.addEventBinding(CustomUIEventBindingType.Activating, sel,
                    EventData.of(IslandCreatorEventData.KEY_ACTION, "tab:" + t), false);
        }

        // Rows, all 4 tabs at once
        int[] nextIndex = new int[TAB_TITLES.length];
        for (Control c : CONTROLS) {
            String container = "#Tab" + c.tab();
            String row = container + "[" + nextIndex[c.tab()]++ + "]";
            if (c.kind() == Kind.SLIDER) {
                cmd.append(container, SLIDER_ROW_UI);
                events.addEventBinding(CustomUIEventBindingType.ValueChanged, row + " #Input",
                        new EventData().append(IslandCreatorEventData.KEY_FIELD, c.field().name())
                                .append(IslandCreatorEventData.KEY_NUM, row + " #Input.Value"), false);
            } else {
                cmd.append(container, DROPDOWN_ROW_UI);
                cmd.set(row + " #Input.Entries", entriesFor(c.field()));
                events.addEventBinding(CustomUIEventBindingType.ValueChanged, row + " #Input",
                        new EventData().append(IslandCreatorEventData.KEY_FIELD, c.field().name())
                                .append(IslandCreatorEventData.KEY_CHOICE, row + " #Input.Value"), false);
            }
            cmd.set(row + " #Label.Text", c.label());
            events.addEventBinding(CustomUIEventBindingType.Activating, row + " #Randomize",
                    EventData.of(IslandCreatorEventData.KEY_ACTION, "rand:" + c.field().name()), false);
            pushValue(cmd, c);
        }
        showTab(cmd, currentTab);

        events.addEventBinding(CustomUIEventBindingType.Activating, "#RandomizeAll",
                EventData.of(IslandCreatorEventData.KEY_ACTION, "randAll"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Create",
                EventData.of(IslandCreatorEventData.KEY_ACTION, "create"), false);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Cancel",
                EventData.of(IslandCreatorEventData.KEY_ACTION, "cancel"), false);
    }

    // ------------------------------------------------------------------ events

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
                                @Nonnull IslandCreatorEventData data) {
        if (created) {
            return;
        }
        if (data.field != null && (data.num != null || data.choice != null)) {
            onValueChanged(data);
            return;
        }
        String action = data.action;
        if (action == null) {
            return;
        }
        if (action.startsWith("tab:")) {
            int t = parseInt(action.substring(4));
            if (t >= 0 && t < TAB_TITLES.length && t != currentTab) {
                UICommandBuilder cmd = new UICommandBuilder();
                cmd.set("#TabList[" + currentTab + "].Style", TAB_STYLE);
                cmd.set("#TabList[" + t + "].Style", TAB_SELECTED_STYLE);
                currentTab = t;
                showTab(cmd, t);
                sendUpdate(cmd, false);
            }
        } else if (action.startsWith("rand:")) {
            Field f = parseField(action.substring(5));
            if (f != null) {
                IslandSettings before = settings;
                settings = settings.randomize(f, ThreadLocalRandom.current(), randomMinWidth(), randomMaxWidth());
                UICommandBuilder cmd = new UICommandBuilder();
                pushChanged(cmd, before);
                clearStatus(cmd);
                sendUpdate(cmd, false);
            }
        } else if (action.equals("randAll")) {
            settings = IslandSettings.random(ThreadLocalRandom.current(), randomMinWidth(), randomMaxWidth());
            UICommandBuilder cmd = new UICommandBuilder();
            for (Control c : CONTROLS) {
                pushValue(cmd, c);
            }
            clearStatus(cmd);
            sendUpdate(cmd, false);
        } else if (action.equals("create")) {
            onCreate(store);
        } else if (action.equals("cancel")) {
            close();
        }
    }

    private void onValueChanged(IslandCreatorEventData data) {
        Field f = parseField(data.field);
        if (f == null) {
            return;
        }
        IslandSettings before = settings;
        IslandSettings.Builder b = settings.toBuilder();
        if (data.num != null) {
            applySlider(b, f, data.num);
        } else {
            applyChoice(b, f, data.choice);
        }
        settings = b.build().normalized();
        UICommandBuilder cmd = new UICommandBuilder();
        Control changed = control(f);
        if (changed != null && changed.kind() == Kind.SLIDER) {
            // Only the text: re-setting the slider while the player drags it would fight them.
            cmd.set(rowSelector(changed) + " #ValueLabel.Text", valueText(f));
        }
        // normalized() may have changed something else (e.g. second biome == main biome -> none)
        for (Control c : CONTROLS) {
            if (c.field() != f && !display(before, c.field()).equals(display(settings, c.field()))) {
                pushValue(cmd, c);
            }
        }
        sendUpdate(cmd, false);
    }

    private void onCreate(Store<EntityStore> store) {
        World world = store.getExternalData().getWorld();
        if (!IslandService.isSkyWorld(world)) {
            showStatus("Islands can only be created in the sky world.");
            return;
        }
        if (!service.canCreateAnother(playerRef)) {
            String text = limitText(service, playerRef);
            showStatus(text);
            playerRef.sendMessage(Message.raw(PREFIX + text));
            return;
        }
        created = true;
        IslandPlot plot = service.createIsland(playerRef, world, settings, true);
        close();
        playerRef.sendMessage(Message.raw(PREFIX + "Claimed a " + plot.islandWidth() + "-block-wide spot at "
                + plot.centerWorldX() + ", " + plot.centerWorldZ() + ". You'll be teleported when it's built."));
    }

    private static String limitText(IslandService service, PlayerRef player) {
        return "You already have the maximum of " + service.limits().limitFor(player.getUuid().toString())
                + " islands. Use /island home <number> to visit them, or ask an admin for more.";
    }

    // ------------------------------------------------------------------ UI helpers

    private void showTab(UICommandBuilder cmd, int tab) {
        for (int t = 0; t < TAB_TITLES.length; t++) {
            cmd.set("#Tab" + t + ".Visible", t == tab);
        }
        cmd.set("#CategoryTitle.Text", TAB_TITLES[tab]);
    }

    private void showStatus(String text) {
        UICommandBuilder cmd = new UICommandBuilder();
        cmd.set("#StatusText.Text", text);
        cmd.set("#StatusText.Style.TextColor", "#e74c3c");
        cmd.set("#StatusText.Visible", true);
        sendUpdate(cmd, false);
    }

    private static void clearStatus(UICommandBuilder cmd) {
        cmd.set("#StatusText.Visible", false);
    }

    /** Pushes every control whose shown value differs from {@code before}. */
    private void pushChanged(UICommandBuilder cmd, IslandSettings before) {
        for (Control c : CONTROLS) {
            if (!display(before, c.field()).equals(display(settings, c.field()))) {
                pushValue(cmd, c);
            }
        }
    }

    /** Sets the control (slider position + label, or dropdown value) from {@link #settings}. */
    private void pushValue(UICommandBuilder cmd, Control c) {
        String row = rowSelector(c);
        if (c.kind() == Kind.SLIDER) {
            cmd.set(row + " #Input.Value", (float) sliderPos(c.field()));
            cmd.set(row + " #ValueLabel.Text", valueText(c.field()));
        } else {
            cmd.set(row + " #Input.Value", choiceValue(settings, c.field()));
        }
    }

    private static String rowSelector(Control c) {
        int index = 0;
        for (Control o : CONTROLS) {
            if (o == c) {
                break;
            }
            if (o.tab() == c.tab()) {
                index++;
            }
        }
        return "#Tab" + c.tab() + "[" + index + "]";
    }

    private static Control control(Field f) {
        for (Control c : CONTROLS) {
            if (c.field() == f) {
                return c;
            }
        }
        return null;
    }

    /** Comparable "what the UI shows" for a field. */
    private String display(IslandSettings s, Field f) {
        Control c = control(f);
        return c != null && c.kind() == Kind.DROPDOWN ? choiceValue(s, f) : String.valueOf(numeric(s, f));
    }

    // ------------------------------------------------------------------ sliders (0..1 <-> real range)

    private double numeric(IslandSettings s, Field f) {
        return switch (f) {
            case WIDTH -> s.width();
            case EDGE_JAGGEDNESS -> s.edgeJaggedness();
            case TOP_ELEVATION -> s.topElevationY();
            case UNDERSIDE_SPIRE_DEPTH -> s.undersideSpireDepth();
            case SATELLITES -> s.satelliteCount();
            case ROUGHNESS -> s.roughness();
            case TERRACING -> s.terracing();
            case TREE_DENSITY -> s.treeDensity();
            case FLORA_DENSITY -> s.floraDensity();
            case BOULDER_DENSITY -> s.boulderDensity();
            default -> 0;
        };
    }

    private double rangeMin(Field f) {
        return switch (f) {
            case WIDTH -> minWidth;
            case TOP_ELEVATION -> IslandSettings.ELEVATION_MIN;
            case ROUGHNESS -> IslandSettings.MIN_ROUGHNESS;
            default -> 0;
        };
    }

    private double rangeMax(Field f) {
        return switch (f) {
            case WIDTH -> maxWidth;
            case TOP_ELEVATION -> IslandSettings.ELEVATION_MAX;
            case SATELLITES -> IslandSettings.MAX_SATELLITES;
            default -> 1;
        };
    }

    private double sliderPos(Field f) {
        double min = rangeMin(f), max = rangeMax(f);
        return max <= min ? 0 : Math.clamp((numeric(settings, f) - min) / (max - min), 0.0, 1.0);
    }

    private void applySlider(IslandSettings.Builder b, Field f, float pos) {
        double p = Float.isNaN(pos) ? 0.5 : Math.clamp(pos, 0.0, 1.0);
        double raw = rangeMin(f) + p * (rangeMax(f) - rangeMin(f));
        double r2 = Math.round(raw * 100) / 100.0;
        switch (f) {
            case WIDTH -> b.width = Math.clamp(minWidth + 10 * (int) Math.round((raw - minWidth) / 10.0), minWidth, maxWidth);
            case TOP_ELEVATION -> b.topElevationY = (int) Math.round(raw);
            case SATELLITES -> b.satelliteCount = (int) Math.round(raw);
            case EDGE_JAGGEDNESS -> b.edgeJaggedness = r2;
            case UNDERSIDE_SPIRE_DEPTH -> b.undersideSpireDepth = r2;
            case ROUGHNESS -> b.roughness = r2;
            case TERRACING -> b.terracing = r2;
            case TREE_DENSITY -> b.treeDensity = r2;
            case FLORA_DENSITY -> b.floraDensity = r2;
            case BOULDER_DENSITY -> b.boulderDensity = r2;
            default -> { }
        }
    }

    private String valueText(Field f) {
        return switch (f) {
            case WIDTH -> settings.width() + " blocks";
            case TOP_ELEVATION -> "Y " + settings.topElevationY();
            case SATELLITES -> settings.satelliteCount() == 0 ? "None" : String.valueOf(settings.satelliteCount());
            default -> Math.round(numeric(settings, f) * 100) + "%";
        };
    }

    // ------------------------------------------------------------------ dropdowns

    private static String choiceValue(IslandSettings s, Field f) {
        return switch (f) {
            case SHAPE -> s.shape().name();
            case ARCHWAYS -> s.archways().name();
            case CAVES -> s.caves().name();
            case PRIMARY_BIOME -> s.primaryBiome().name();
            case SECONDARY_BIOME -> s.secondaryBiome() == null ? SECONDARY_NONE : s.secondaryBiome().name();
            case BLEND_PATTERN -> s.blendPattern().name();
            case HANGING_FLORA -> s.hangingFlora().name();
            case HYDROLOGY -> s.hydrology().name();
            case RUINS -> s.ruins().name();
            case SPAWN_CLEARING -> s.spawnClearing().name();
            default -> "";
        };
    }

    private static void applyChoice(IslandSettings.Builder b, Field f, String v) {
        if (v == null) {
            return;
        }
        try {
            switch (f) {
                case SHAPE -> b.shape = IslandShapePreset.valueOf(v);
                case ARCHWAYS -> b.archways = IslandSettings.Archways.valueOf(v);
                case CAVES -> b.caves = IslandSettings.Caves.valueOf(v);
                case PRIMARY_BIOME -> b.primaryBiome = CuratedBiome.valueOf(v);
                case SECONDARY_BIOME -> b.secondaryBiome = SECONDARY_NONE.equals(v) ? null : CuratedBiome.valueOf(v);
                case BLEND_PATTERN -> b.blendPattern = IslandSettings.BlendPattern.valueOf(v);
                case HANGING_FLORA -> b.hangingFlora = IslandSettings.HangingFlora.valueOf(v);
                case HYDROLOGY -> b.hydrology = HydrologyMode.valueOf(v);
                case RUINS -> b.ruins = IslandSettings.Ruins.valueOf(v);
                case SPAWN_CLEARING -> b.spawnClearing = IslandSettings.SpawnClearing.valueOf(v);
                default -> { }
            }
        } catch (IllegalArgumentException ignored) {
            // unknown value from the client: keep the old one
        }
    }

    private static List<DropdownEntryInfo> entriesFor(Field f) {
        List<DropdownEntryInfo> list = new ArrayList<>();
        switch (f) {
            case SHAPE -> {
                add(list, IslandShapePreset.ROUND, "Round");
                add(list, IslandShapePreset.CRESCENT_MOON, "Crescent moon");
                add(list, IslandShapePreset.ARCHIPELAGO_CLUSTER, "Cluster of islets");
                add(list, IslandShapePreset.SHATTERED_CANYON, "Shattered canyon");
            }
            case ARCHWAYS -> {
                add(list, IslandSettings.Archways.NONE, "None");
                add(list, IslandSettings.Archways.OCCASIONAL, "A few");
                add(list, IslandSettings.Archways.MANY, "Many");
            }
            case CAVES -> {
                add(list, IslandSettings.Caves.NONE, "None");
                add(list, IslandSettings.Caves.SPARSE_CAVERNS, "A few caverns");
                add(list, IslandSettings.Caves.SWISS_CHEESE_HOLLOW, "Swiss cheese");
            }
            case PRIMARY_BIOME -> {
                for (CuratedBiome b : CuratedBiome.values()) add(list, b, biomeName(b));
            }
            case SECONDARY_BIOME -> {
                list.add(entry(SECONDARY_NONE, "None"));
                for (CuratedBiome b : CuratedBiome.values()) add(list, b, biomeName(b));
            }
            case BLEND_PATTERN -> {
                add(list, IslandSettings.BlendPattern.MOUNTAIN_PEAKS, "On the peaks");
                add(list, IslandSettings.BlendPattern.OUTER_RING, "Outer ring");
                add(list, IslandSettings.BlendPattern.PATCHY_POCKETS, "Patches");
                add(list, IslandSettings.BlendPattern.SPLIT_HALF, "Half and half");
            }
            case HANGING_FLORA -> {
                add(list, IslandSettings.HangingFlora.NONE, "None");
                add(list, IslandSettings.HangingFlora.SPARSE_VINES, "A few vines");
                add(list, IslandSettings.HangingFlora.LUSH_ROOTS_AND_SPORES, "Lush roots");
            }
            case HYDROLOGY -> {
                add(list, HydrologyMode.NONE, "None");
                add(list, HydrologyMode.SMALL_PONDS, "Small ponds");
                add(list, HydrologyMode.CENTRAL_CROSSING_RIVER, "River through the middle");
                add(list, HydrologyMode.SIDE_CROSSING_RIVER, "River on one side");
                add(list, HydrologyMode.CENTRAL_LAGOON_LAKE, "Lake in the middle");
                add(list, HydrologyMode.HALF_OCEAN_EDGE, "Sea on one edge");
            }
            case RUINS -> {
                add(list, IslandSettings.Ruins.NONE, "None");
                add(list, IslandSettings.Ruins.WEATHERED_PILLARS, "Old pillars");
                add(list, IslandSettings.Ruins.OVERGROWN_RUINS, "Overgrown ruins");
            }
            case SPAWN_CLEARING -> {
                add(list, IslandSettings.SpawnClearing.NATURAL, "Natural");
                add(list, IslandSettings.SpawnClearing.FLAT_30_BLOCK_PLAZA, "Flat 30-block plaza");
            }
            default -> { }
        }
        return list;
    }

    private static void add(List<DropdownEntryInfo> list, Enum<?> value, String text) {
        list.add(entry(value.name(), text));
    }

    private static DropdownEntryInfo entry(String value, String text) {
        return new DropdownEntryInfo(LocalizableString.fromString(text), value);
    }

    private static String biomeName(CuratedBiome b) {
        String s = b.name().toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    // ------------------------------------------------------------------ misc

    /** Opening / "Randomize" width range: the config's random range, clamped to what this player may build. */
    private int randomMinWidth() {
        return Math.clamp(SkyGrid.RANDOM_WIDTH_MIN, minWidth, maxWidth);
    }

    private int randomMaxWidth() {
        return Math.clamp(SkyGrid.RANDOM_WIDTH_MAX, randomMinWidth(), maxWidth);
    }

    private static Field parseField(String name) {
        try {
            return name == null ? null : Field.valueOf(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
