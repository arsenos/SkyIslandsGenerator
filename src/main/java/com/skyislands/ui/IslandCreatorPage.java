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
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The "island creator" menu: one scrolling page in 4 sections, one row per {@link Field} (slider or dropdown + its own
 * Randomize button), plus Randomize island / Create island / Cancel.
 *
 * All 4 tabs are built once; switching tabs only toggles #TabN.Visible, so row indices and event
 * bindings never change. Sliders are all 0..1 FloatSliders and the server maps them to the real range
 * (so we never need to change a slider's Min/Max from the server); the real value is shown in a label.
 * State lives here on the server ({@link #settings}).
 *
 * Every row has a "?" button right after its name. Clicking it shows that row's #HelpBox (text from
 * {@link #HELP}) under the name; clicking it again, or another row's "?", hides it (one open at a time).
 */
public final class IslandCreatorPage extends InteractiveCustomUIPage<IslandCreatorEventData> {

    static final String PAGE_UI = "Pages/SkyIslands/IslandCreatorPage.ui";
    static final String SLIDER_ROW_UI = "Pages/SkyIslands/SliderRow.ui";
    static final String DROPDOWN_ROW_UI = "Pages/SkyIslands/DropdownRow.ui";
    static final String SECTION_UI = "Pages/SkyIslands/SectionHeader.ui";

    static final String[] TAB_TITLES = {"Shape & Scale", "Terrain & Underground", "Biomes & Nature", "Surface"};
    private static final String SECONDARY_NONE = "NONE";
    private static final String HOLES_ON = "ON";
    private static final String HOLES_OFF = "OFF";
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
            new Control(Field.MOUNTAIN_HEIGHT, 0, Kind.SLIDER, "Mountains"),
            new Control(Field.SATELLITES, 0, Kind.SLIDER, "Mini-islands around it"),
            // Tab 2: Terrain & Underground
            new Control(Field.ROUGHNESS, 1, Kind.SLIDER, "Roughness"),
            new Control(Field.TERRACING, 1, Kind.SLIDER, "Terracing"),
            new Control(Field.ARCHWAYS, 1, Kind.DROPDOWN, "Floating archways"),
            new Control(Field.CAVES, 1, Kind.DROPDOWN, "Caves"),
            new Control(Field.UNDERSIDE_HOLES, 1, Kind.DROPDOWN, "Underside holes"),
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

    /**
     * The "?" text of each control, keyed by the control's field. Plain English for players: what it does
     * and what low/high (or each choice) looks like. Shown in the names column, so keep it short.
     */
    static final Map<Field, String> HELP = Map.ofEntries(
            // Shape & Scale
            Map.entry(Field.WIDTH, "How wide the island is, in blocks. Low makes a small island, high a huge one."),
            Map.entry(Field.SHAPE, "The island's outline seen from above: round, a crescent moon, a cluster of many small islands close together, or cut by deep canyons."),
            Map.entry(Field.EDGE_JAGGEDNESS, "How ragged the coastline is. Low gives smooth rounded edges, high gives rough, broken edges."),
            Map.entry(Field.TOP_ELEVATION, "How high in the sky the island's ground sits. Low is closer to the clouds, high is closer to the top of the world."),
            Map.entry(Field.UNDERSIDE_SPIRE_DEPTH, "The cone of rock hanging under the whole island. Low makes it shallow, high makes it hang deep."),
            Map.entry(Field.MOUNTAIN_HEIGHT, "Big mountains on top of the island. Low gives none, high gives tall, steep peaks."),
            Map.entry(Field.SATELLITES, "Small floating islands around the main one. Low gives none or a few, high gives up to 50."),
            // Terrain & Underground
            Map.entry(Field.ROUGHNESS, "How hilly the ground is. Low is gentle and smooth, high is bumpy with steep hills and ridges."),
            Map.entry(Field.TERRACING, "Turns slopes into flat steps. Low keeps natural slopes, high makes clear stair-like terraces."),
            Map.entry(Field.ARCHWAYS, "Natural stone arches floating near the island: none, a few, or many."),
            Map.entry(Field.CAVES, "Caves inside the island: none, a few big caverns, or Swiss cheese (full of tunnels)."),
            Map.entry(Field.UNDERSIDE_HOLES, "When on, caves break through the bottom, so you can see holes from below. Off keeps the underside closed."),
            // Biomes & Nature
            Map.entry(Field.PRIMARY_BIOME, "The island's main biome: its ground blocks, trees and plants. Volcanic uses lava instead of water."),
            Map.entry(Field.SECONDARY_BIOME, "An optional second biome mixed into the main one. None keeps one biome everywhere."),
            Map.entry(Field.BLEND_PATTERN, "Where the second biome goes: on the highest ground, around the outer ring, in patches, or on one half. Pick a second biome first."),
            Map.entry(Field.TREE_DENSITY, "How many trees grow. Low gives a few scattered trees, high gives a thick forest."),
            Map.entry(Field.FLORA_DENSITY, "How much grass and flowers cover the ground. Low is mostly bare, high is lush."),
            Map.entry(Field.HANGING_FLORA, "Plants dangling under the island: none, a few vines, or lush roots and spores."),
            // Surface
            Map.entry(Field.HYDROLOGY, "Water on the island (lava on volcanic islands): none, ponds, a river, a lake in the middle, or sea on one edge."),
            Map.entry(Field.BOULDER_DENSITY, "How many big rocks lie on the ground. Low gives almost none, high gives lots."),
            Map.entry(Field.RUINS, "Old structures on the island: none, weathered pillars, or overgrown ruins."),
            Map.entry(Field.SPAWN_CLEARING, "Where you arrive. Natural keeps the terrain as is, the plaza flattens a 30-block area to build on."));

    /** Batch 13 (item 33): PvP picked on this page, applied to the island when it's created. Off by default. */
    private boolean pvp;
    private static final Map<java.util.UUID, Boolean> PENDING_PVP = new java.util.concurrent.ConcurrentHashMap<>();

    /** Called by IslandService right after a new island is registered: sets its PvP flag from the menu. */
    public static void applyPendingPvp(@Nonnull PlayerRef player, @javax.annotation.Nullable IslandPlot plot) {
        Boolean on = PENDING_PVP.remove(player.getUuid());
        if (plot == null) return;
        com.skyislands.protect.IslandFlags.get().set(plot.id(), com.skyislands.protect.IslandFlags.Flag.PVP, Boolean.TRUE.equals(on));
    }

    private final IslandService service;
    private final int minWidth;
    private final int maxWidth;
    private IslandSettings settings;
    private boolean created;
    /** Set when copying an island by its code: the new island reuses this seed. */
    private Long chosenSeed;
    private String copiedCode;
    /** Pull #17: why the last copy isn't an exact one, or null. */
    private String copyNote;
    /** Map square picked before designing (from /island map); the map opens on it. */
    private int[] presetCell;
    /** Control whose "?" help is open (null = none). Only one at a time. */
    private Field openHelp;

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
        open(service, player, ref, store, world, null);
    }

    /** Same, preloaded with an existing island's settings and seed when {@code copy} is given. */
    public static void open(@Nonnull IslandService service, @Nonnull PlayerRef player,
                            @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull World world,
                            @javax.annotation.Nullable IslandPlot copy) {
        if (!IslandService.isSkyWorld(world)) {
            player.sendMessage(com.skyislands.social.Fr.raw(player, PREFIX + "Islands can only be created in the sky world."));
            return;
        }
        if (!service.canCreateAnother(player)) {
            player.sendMessage(com.skyislands.social.Fr.raw(player, PREFIX + limitText(service, player)));
            return;
        }
        // Pull #17: making an island needs a licence. /island create says how to use it; with the licence already in
        // hand (or for a copy by code, which a right click can't carry) the menu opens directly.
        String noLicence = com.skyislands.licence.IslandLicences.missingReason(service, player);
        if (noLicence == null && copy == null && !com.skyislands.licence.IslandLicences.inHand(player)) {
            noLicence = "Take your Island licence in your hand and right click to make your island.";
        }
        if (noLicence != null) {
            player.sendMessage(com.skyislands.social.Fr.raw(player, PREFIX + noLicence));
            return;
        }
        Player p = store.getComponent(ref, Player.getComponentType());
        if (p == null) {
            return;
        }
        IslandCreatorPage page = new IslandCreatorPage(service, player);
        if (copy != null) {
            page.copyOf(copy);
        }
        p.getPageManager().openCustomPage(ref, store, page);
    }

    /** Pull #17: the page for a right click with a licence in hand, or null (with the reason in chat). World thread. */
    @javax.annotation.Nullable
    public static IslandCreatorPage forLicence(@Nonnull IslandService service, @Nonnull PlayerRef player) {
        Ref<EntityStore> ref = player.getReference();
        if (ref == null || !ref.isValid()) return null;
        String problem = !IslandService.isSkyWorld(ref.getStore().getExternalData().getWorld())
                ? "Islands can only be created in the sky world."
                : service.canCreateAnother(player) ? null : limitText(service, player);
        if (problem != null) {
            player.sendMessage(com.skyislands.social.Fr.raw(player, PREFIX + problem));
            return null;
        }
        return new IslandCreatorPage(service, player);
    }

    // ------------------------------------------------------------------ build

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        cmd.append(PAGE_UI);
        openHelp = null; // every #HelpBox starts hidden
        // Pull #15 (item 21): the whole creator in French for French players
        com.skyislands.social.Fr.ui(cmd, playerRef, "#PageTitle.Text", "Island Creator",
                "#RandomizeAll.Text", "Randomize island", "#Cancel.Text", "Cancel", "#Create.Text", "Next: pick a spot");

        // One single scrolling page: a header per section, then its rows.
        cmd.clear("#Rows");
        int lastTab = -1;
        for (Control c : CONTROLS) {
            if (c.tab() != lastTab) {
                lastTab = c.tab();
                cmd.append("#Rows", SECTION_UI);
                cmd.set("#Rows[" + headerIndex(lastTab) + "].Text", t(TAB_TITLES[lastTab]));
            }
            String container = "#Rows";
            String row = rowSelector(c);
            if (c.kind() == Kind.SLIDER) {
                cmd.append(container, SLIDER_ROW_UI);
                events.addEventBinding(CustomUIEventBindingType.ValueChanged, row + " #Input",
                        new EventData().append(IslandCreatorEventData.KEY_FIELD, c.field().name())
                                .append(IslandCreatorEventData.KEY_NUM, row + " #Input.Value"), false);
                // Like the game's own pages: apply for real when the mouse is released.
                events.addEventBinding(CustomUIEventBindingType.MouseButtonReleased, row + " #Input",
                        new EventData().append(IslandCreatorEventData.KEY_FIELD, c.field().name())
                                .append(IslandCreatorEventData.KEY_ACTION, "release")
                                .append(IslandCreatorEventData.KEY_NUM, row + " #Input.Value"), false);
                events.addEventBinding(CustomUIEventBindingType.Activating, row + " #Minus",
                        EventData.of(IslandCreatorEventData.KEY_ACTION, "step:-:" + c.field().name()), false);
                events.addEventBinding(CustomUIEventBindingType.Activating, row + " #Plus",
                        EventData.of(IslandCreatorEventData.KEY_ACTION, "step:+:" + c.field().name()), false);
            } else {
                cmd.append(container, DROPDOWN_ROW_UI);
                cmd.set(row + " #Input.Entries", entriesFor(c.field()));
                events.addEventBinding(CustomUIEventBindingType.ValueChanged, row + " #Input",
                        new EventData().append(IslandCreatorEventData.KEY_FIELD, c.field().name())
                                .append(IslandCreatorEventData.KEY_CHOICE, row + " #Input.Value"), false);
            }
            cmd.set(row + " #Label.Text", t(c.label()));
            com.skyislands.social.Fr.ui(cmd, playerRef, row + " #Randomize.Text", "Randomize");
            String help = HELP.get(c.field());
            if (help != null) {
                cmd.set(row + " #HelpText.Text", t(help));
                cmd.set(row + " #Help.Visible", true);
                events.addEventBinding(CustomUIEventBindingType.Activating, row + " #Help",
                        EventData.of(IslandCreatorEventData.KEY_ACTION, "help:" + c.field().name()), false);
            }
            events.addEventBinding(CustomUIEventBindingType.Activating, row + " #Randomize",
                    EventData.of(IslandCreatorEventData.KEY_ACTION, "rand:" + c.field().name()), false);
            pushValue(cmd, c);
        }
        pushCopyInfo(cmd);

        // Pull #17: copy an island's settings by its code, and the licence line
        com.skyislands.social.Fr.ui(cmd, playerRef, "#CodeLabel.Text", "Copy an island", "#CodeHint.Text",
                "Type an island's 6-character code.", "#CopyCode.Text", "Copy");
        events.addEventBinding(CustomUIEventBindingType.Activating, "#CopyCode",
                new EventData().append(IslandCreatorEventData.KEY_ACTION, "copy")
                        .append(IslandCreatorEventData.KEY_CODE, "#CodeInput.Value"), false);
        cmd.set("#LicenceInfo.Text", com.skyislands.licence.IslandLicences.menuLine(service, playerRef));

        events.addEventBinding(CustomUIEventBindingType.Activating, "#Pvp",
                EventData.of(IslandCreatorEventData.KEY_ACTION, "pvp"), false);
        pushPvp(cmd);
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
            onValueChanged(data, "release".equals(data.action) || data.choice != null);
            return;
        }
        String action = data.action;
        if (action == null) {
            return;
        }
        if (action.startsWith("step:") && action.length() > 7) {
            stepSlider(parseField(action.substring(7)), action.charAt(5) == '-' ? -1 : 1);
        } else if (action.equals("copy")) {
            copyByCode(data.code);
        } else if (action.startsWith("help:")) {
            toggleHelp(parseField(action.substring(5)));
        } else if (action.startsWith("rand:")) {
            Field f = parseField(action.substring(5));
            if (f != null) {
                IslandSettings before = settings;
                settings = settings.randomize(f, ThreadLocalRandom.current(), randomMinWidth(), randomMaxWidth());
                UICommandBuilder cmd = new UICommandBuilder();
                dropCopy(cmd);
                chosenSeed = null; // randomizing always means a new seed
                pushChanged(cmd, before);
                clearStatus(cmd);
                sendUpdate(cmd, false);
            }
        } else if (action.equals("randAll")) {
            // every control gets a value different from what it shows now
            settings = settings.rerollAll(ThreadLocalRandom.current(), randomMinWidth(), randomMaxWidth());
            UICommandBuilder cmd = new UICommandBuilder();
            dropCopy(cmd);
            chosenSeed = null; // randomizing always means a new seed
            for (Control c : CONTROLS) {
                pushValue(cmd, c);
            }
            clearStatus(cmd);
            sendUpdate(cmd, false);
        } else if (action.equals("pvp")) {
            pvp = !pvp;
            UICommandBuilder cmd = new UICommandBuilder();
            pushPvp(cmd);
            sendUpdate(cmd, false);
        } else if (action.equals("create")) {
            onCreate(ref, store);
        } else if (action.equals("cancel")) {
            close();
        }
    }

    private void onValueChanged(IslandCreatorEventData data, boolean commit) {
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
        // Pull #17: any change ends the copy, also while the slider is still moving. It used to be checked only when the
        // mouse was released, against the value the drag had already set, so a dragged slider kept the old code and
        // seed: two different islands with the same code.
        if (!display(before, f).equals(display(settings, f))) {
            dropCopy(cmd);
        }
        if (commit && f == Field.BLEND_PATTERN && settings.secondaryBiome() == null) {
            cmd.set("#StatusText.Text", t("Pick a second biome too, or the mix pattern has nothing to mix."));
            cmd.set("#StatusText.Style.TextColor", "#d9898f");
            cmd.set("#StatusText.Visible", true);
        } else if (commit) {
            clearStatus(cmd);
        }
        Control changed = control(f);
        if (changed != null && changed.kind() == Kind.SLIDER) {
            // Only the text: re-setting the slider while the player drags it would fight them.
            cmd.set(rowSelector(changed) + " #ValueLabel.Text", valueText(f));
        }
        // normalized() may have changed something else (e.g. second biome == main biome -> none).
        // Only after the drag ends, so nothing redraws while the player is still sliding.
        if (commit) {
            for (Control c : CONTROLS) {
                if (c.field() != f && !display(before, c.field()).equals(display(settings, c.field()))) {
                    pushValue(cmd, c);
                }
            }
        }
        sendUpdate(cmd, false);
    }

    /** Pull #17: the - and + buttons beside a slider. Width moves by 10 blocks, counts by 1, the rest by 1%. */
    private void stepSlider(Field f, int dir) {
        Control c = f == null ? null : control(f);
        if (c == null || c.kind() != Kind.SLIDER) {
            return;
        }
        double step = switch (f) {
            case WIDTH -> 10;
            case TOP_ELEVATION, SATELLITES -> 1;
            default -> 0.01;
        };
        double min = rangeMin(f), max = rangeMax(f);
        if (max <= min) {
            return;
        }
        double want = Math.clamp(numeric(settings, f) + dir * step, min, max);
        IslandSettings before = settings;
        IslandSettings.Builder b = settings.toBuilder();
        applySlider(b, f, (float) ((want - min) / (max - min)));
        settings = b.build().normalized();
        if (display(before, f).equals(display(settings, f))) {
            return;
        }
        UICommandBuilder cmd = new UICommandBuilder();
        dropCopy(cmd);
        pushChanged(cmd, before);
        clearStatus(cmd);
        sendUpdate(cmd, false);
    }

    /** Pull #17: the "Copy an island" box at the top of the menu, same result as /island copy. */
    private void copyByCode(String typed) {
        String code = typed == null ? "" : typed.trim();
        if (code.isEmpty()) {
            showStatus("Type an island's 6-character code first.");
            return;
        }
        IslandPlot source = com.skyislands.grid.IslandCodes.find(service.registry(), code);
        if (source == null) {
            showStatus("No island has the code " + (code.length() > 12 ? code.substring(0, 12) : code) + ".");
            return;
        }
        copyOf(source);
        UICommandBuilder cmd = new UICommandBuilder();
        for (Control c : CONTROLS) {
            pushValue(cmd, c);
        }
        pushCopyInfo(cmd);
        if (copyNote != null) {
            cmd.set("#StatusText.Text", t(copyNote));
            cmd.set("#StatusText.Style.TextColor", "#d9898f");
            cmd.set("#StatusText.Visible", true);
        } else {
            clearStatus(cmd);
        }
        sendUpdate(cmd, false);
    }

    private void onCreate(Ref<EntityStore> ref, Store<EntityStore> store) {
        World world = store.getExternalData().getWorld();
        if (!IslandService.isSkyWorld(world)) {
            showStatus("Islands can only be created in the sky world.");
            return;
        }
        if (!service.canCreateAnother(playerRef)) {
            String text = limitText(service, playerRef);
            showStatus(text);
            playerRef.sendMessage(com.skyislands.social.Fr.raw(playerRef, PREFIX + text));
            return;
        }
        String noLicence = com.skyislands.licence.IslandLicences.missingReason(service, playerRef);
        if (noLicence != null) {
            showStatus(noLicence);
            return;
        }
        // Next step: the map, where the player picks the spot (and can still change the width).
        PENDING_PVP.put(playerRef.getUuid(), pvp);
        created = true;
        IslandMapPage.show(store, ref, new IslandMapPage(service, playerRef, settings, chosenSeed, copiedCode,
                true, presetCell));
    }

    /** Restores the menu's state when coming back from the map (or from /island map with a picked spot). */
    IslandCreatorPage withState(@Nonnull IslandSettings s, Long seed, String code, int[] cell) {
        IslandSettings.Builder b = s.normalized().toBuilder();
        b.width = Math.clamp(b.width, minWidth, maxWidth);
        settings = b.build().normalized();
        chosenSeed = seed;
        copiedCode = code;
        presetCell = cell;
        return this;
    }

    /** "?" clicked: open that control's help, or close it if it was the open one. Any other open help closes. */
    private void toggleHelp(Field f) {
        Control c = f == null ? null : control(f);
        if (c == null || !HELP.containsKey(f)) {
            return;
        }
        UICommandBuilder cmd = new UICommandBuilder();
        if (openHelp != null) {
            Control open = control(openHelp);
            if (open != null) {
                cmd.set(rowSelector(open) + " #HelpBox.Visible", false);
            }
        }
        if (f == openHelp) {
            openHelp = null;
        } else {
            openHelp = f;
            cmd.set(rowSelector(c) + " #HelpBox.Visible", true);
        }
        sendUpdate(cmd, false);
    }

    private static String limitText(IslandService service, PlayerRef player) {
        String reason = service.createBlockedReason(player);
        return reason != null ? reason : "You can't create another island right now.";
    }

    // ------------------------------------------------------------------ UI helpers

    /**
     * Preloads an existing island's settings, seed and terrain version (from its code), so Create makes an identical
     * copy. Pull #17: when an exact copy isn't possible (wider than this player may build, or made before the
     * creator menu existed), the settings are still copied but the new island gets its own seed and code.
     */
    public IslandCreatorPage copyOf(@Nonnull IslandPlot source) {
        IslandSettings.Builder b = source.settingsOrDefault().normalized().toBuilder();
        int wide = b.width;
        b.width = Math.clamp(b.width, minWidth, maxWidth);
        boolean exact = b.width == wide && source.settings() != null;
        b.terrainMillis = exact ? source.terrainMillis() : 0;
        settings = b.build().normalized();
        chosenSeed = exact ? source.seed() : null;
        copiedCode = exact ? com.skyislands.grid.IslandCodes.of(source) : null;
        copyNote = exact ? null : source.settings() == null
                ? "That island is from before this menu, so only its size and biome were copied."
                : "That island is wider than you can build. Its settings were copied, but yours will look different.";
        return this;
    }

    private void pushPvp(UICommandBuilder cmd) {
        cmd.set("#PvpValue.Text", t(pvp ? "(ON)" : "(OFF)"));
        cmd.set("#PvpLabel.Text", com.skyislands.social.Fr.text(playerRef, "PvP on this island"));
        cmd.set("#PvpHint1.Text", com.skyislands.social.Fr.text(playerRef, "Can players hurt each other here?"));
        cmd.set("#PvpHint2.Text", com.skyislands.social.Fr.text(playerRef, "You can change it later in /i permissions."));
        cmd.set("#Pvp.Text", com.skyislands.social.Fr.text(playerRef, pvp ? "Turn PvP off" : "Turn PvP on"));
    }

    private void pushCopyInfo(UICommandBuilder cmd) {
        if (copiedCode != null) {
            cmd.set("#CopyInfo.Text", t("Copying island " + copiedCode + ". Changing a setting makes it a new island."));
        }
        cmd.set("#CopyInfo.Visible", copiedCode != null);
    }

    /** Any change by the player means it's no longer an exact copy: use a fresh random seed again. */
    private void dropCopy(UICommandBuilder cmd) {
        if (copiedCode == null) return;
        copiedCode = null;
        chosenSeed = null;
        settings = newestTerrain(settings);
        pushCopyInfo(cmd);
    }

    /** Pull #17: no longer a copy, so the island is built with the newest terrain again. */
    static IslandSettings newestTerrain(IslandSettings s) {
        if (s.terrainMillis() == 0) return s;
        IslandSettings.Builder b = s.toBuilder();
        b.terrainMillis = 0;
        return b.build();
    }

    /** Pull #15 (item 21): the text in the player's language. */
    private String t(String english) {
        return com.skyislands.social.Fr.text(playerRef, english);
    }

    private void showStatus(String text) {
        UICommandBuilder cmd = new UICommandBuilder();
        cmd.set("#StatusText.Text", t(text));
        cmd.set("#StatusText.Style.TextColor", "#d9898f");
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

    /** Index in #Rows: every control plus one header before each section. */
    private static String rowSelector(Control c) {
        int index = 0;
        int lastTab = -1;
        for (Control o : CONTROLS) {
            if (o.tab() != lastTab) {
                lastTab = o.tab();
                index++;
            }
            if (o == c) {
                break;
            }
            index++;
        }
        return "#Rows[" + index + "]";
    }

    private static int headerIndex(int tab) {
        int index = 0;
        int lastTab = -1;
        for (Control o : CONTROLS) {
            if (o.tab() != lastTab) {
                if (o.tab() == tab) return index;
                lastTab = o.tab();
                index++;
            }
            index++;
        }
        return index;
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
            case MOUNTAIN_HEIGHT -> s.mountainHeight();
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
            case MOUNTAIN_HEIGHT -> b.mountainHeight = r2;
            default -> { }
        }
    }

    private String valueText(Field f) {
        return switch (f) {
            case WIDTH -> settings.width() + " / " + maxWidth;
            case TOP_ELEVATION -> "Y " + settings.topElevationY();
            case SATELLITES -> settings.satelliteCount() == 0 ? t("None") : String.valueOf(settings.satelliteCount());
            case MOUNTAIN_HEIGHT -> settings.mountainHeight() <= 0 ? t("None") : Math.round(settings.mountainHeight() * 100) + "%";
            default -> Math.round(numeric(settings, f) * 100) + "%";
        };
    }

    // ------------------------------------------------------------------ dropdowns

    private static String choiceValue(IslandSettings s, Field f) {
        return switch (f) {
            case SHAPE -> s.shape().name();
            case ARCHWAYS -> s.archways().name();
            case CAVES -> s.caves().name();
            case UNDERSIDE_HOLES -> s.undersideHoles() ? HOLES_ON : HOLES_OFF;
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
                case CAVES -> {
                    b.caves = IslandSettings.Caves.valueOf(v);
                    // Swiss cheese is all about the holes: picking it opens the underside (can be switched off again)
                    if (b.caves == IslandSettings.Caves.SWISS_CHEESE_HOLLOW) b.undersideHoles = true;
                }
                case UNDERSIDE_HOLES -> b.undersideHoles = HOLES_ON.equals(v);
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

    private List<DropdownEntryInfo> entriesFor(Field f) {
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
            case UNDERSIDE_HOLES -> {
                list.add(entry(HOLES_OFF, "Off (closed underside)"));
                list.add(entry(HOLES_ON, "On (caves open underneath)"));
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

    private void add(List<DropdownEntryInfo> list, Enum<?> value, String text) {
        list.add(entry(value.name(), text));
    }

    private DropdownEntryInfo entry(String value, String text) {
        return new DropdownEntryInfo(LocalizableString.fromString(t(text)), value);   // Pull #15 (item 21)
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

