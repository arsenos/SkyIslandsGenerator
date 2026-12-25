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
 * The "island creator" menu: one scrolling page in 8 sections, one row per {@link Field} (slider or dropdown + its own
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

    static final String[] TAB_TITLES = {"Spawn area", "Shape & Scale", "Mountains", "Terrain & Underground", "Biomes & Nature",
            "Water & lava", "Boulders", "Ruins & structures"};
    private static final String SECONDARY_NONE = "NONE";
    private static final String HOLES_ON = "ON";
    private static final String HOLES_OFF = "OFF";
    private static final String PREFIX = "[Sky Islands] ";

    private enum Kind { SLIDER, DROPDOWN }

    /** One row of the menu. Order inside a tab = row index in #TabN. */
    private record Control(Field field, int tab, Kind kind, String label) {
    }

    private static final List<Control> CONTROLS = List.of(
            // Section 1: Spawn area (first since Pull #21)
            new Control(Field.SPAWN_CLEARING, 0, Kind.DROPDOWN, "Spawn area style"),
            new Control(Field.SPAWN_PLACE, 0, Kind.DROPDOWN, "Spawn area place"),
            new Control(Field.SPAWN_SIZE, 0, Kind.SLIDER, "Spawn area size"),
            // Section 2: Shape & Scale
            new Control(Field.WIDTH, 1, Kind.SLIDER, "Width"),
            new Control(Field.SHAPE, 1, Kind.DROPDOWN, "Shape"),
            new Control(Field.EDGE_JAGGEDNESS, 1, Kind.SLIDER, "Edge jaggedness"),
            new Control(Field.TOP_ELEVATION, 1, Kind.SLIDER, "Top elevation"),
            new Control(Field.UNDERSIDE_SPIRE_DEPTH, 1, Kind.SLIDER, "Underside spire depth"),
            new Control(Field.SATELLITES, 1, Kind.SLIDER, "Mini-islands around it"),
            // Section 3: Mountains (Pull #18)
            new Control(Field.MOUNTAIN_HEIGHT, 2, Kind.SLIDER, "Mountain height"),
            new Control(Field.MOUNTAIN_COUNT, 2, Kind.SLIDER, "How many mountains"),
            new Control(Field.MOUNTAIN_LAYOUT, 2, Kind.DROPDOWN, "Mountain layout"),
            new Control(Field.MOUNTAIN_SIZE, 2, Kind.SLIDER, "Mountain width"),
            new Control(Field.MOUNTAIN_SHAPE, 2, Kind.DROPDOWN, "Mountain shape"),
            new Control(Field.MOUNTAIN_RUGGEDNESS, 2, Kind.SLIDER, "Mountain ruggedness"),
            // Section 4: Terrain & Underground
            new Control(Field.ROUGHNESS, 3, Kind.SLIDER, "Roughness"),
            new Control(Field.TERRACING, 3, Kind.SLIDER, "Terracing"),
            new Control(Field.RAVINE_COUNT, 3, Kind.SLIDER, "Ravines"),
            new Control(Field.RAVINE_STYLE, 3, Kind.DROPDOWN, "Ravine style"),
            new Control(Field.RAVINE_WIDTH, 3, Kind.SLIDER, "Ravine width"),
            new Control(Field.RAVINE_DEPTH, 3, Kind.SLIDER, "Ravine depth"),
            new Control(Field.ARCHWAYS, 3, Kind.DROPDOWN, "Floating archways"),
            new Control(Field.CAVES, 3, Kind.DROPDOWN, "Caves"),
            new Control(Field.CAVE_ENTRANCES, 3, Kind.SLIDER, "Cave entrances"),
            new Control(Field.UNDERSIDE_HOLES, 3, Kind.DROPDOWN, "Underside holes"),
            // Section 5: Biomes & Nature
            new Control(Field.PRIMARY_BIOME, 4, Kind.DROPDOWN, "Main biome"),
            new Control(Field.SECONDARY_BIOME, 4, Kind.DROPDOWN, "Second biome"),
            new Control(Field.BLEND_PATTERN, 4, Kind.DROPDOWN, "Biome mix pattern"),
            new Control(Field.BLEND_AMOUNT, 4, Kind.SLIDER, "Second biome amount"),
            new Control(Field.TREE_DENSITY, 4, Kind.SLIDER, "Trees"),
            new Control(Field.FLORA_DENSITY, 4, Kind.SLIDER, "Grass"),
            new Control(Field.FLOWER_DENSITY, 4, Kind.SLIDER, "Flowers"),
            new Control(Field.HANGING_FLORA, 4, Kind.DROPDOWN, "Hanging plants below"),
            new Control(Field.HANGING_AMOUNT, 4, Kind.SLIDER, "Hanging amount"),
            new Control(Field.HANGING_LENGTH, 4, Kind.SLIDER, "Hanging length"),
            new Control(Field.HANGING_PLACEMENT, 4, Kind.DROPDOWN, "Hanging where"),
            // Section 6: Water & lava (Pull #19)
            new Control(Field.WATER_KIND, 5, Kind.DROPDOWN, "What it's made of"),
            new Control(Field.RIVER_COUNT, 5, Kind.SLIDER, "Rivers"),
            new Control(Field.RIVER_SHAPE, 5, Kind.DROPDOWN, "River shape"),
            new Control(Field.RIVER_SPOTS, 5, Kind.DROPDOWN, "River places"),   // Pull #21
            new Control(Field.RIVER_WIDTH, 5, Kind.SLIDER, "River width"),
            new Control(Field.RIVER_PLACE, 5, Kind.SLIDER, "River distance from middle"),
            new Control(Field.RIVER_MOUTH, 5, Kind.SLIDER, "River width at the edge"),
            new Control(Field.LAKE_COUNT, 5, Kind.SLIDER, "Lakes"),
            new Control(Field.LAKE_SIZE, 5, Kind.SLIDER, "Lake size"),
            new Control(Field.LAKE_SHAPE, 5, Kind.DROPDOWN, "Lake shape"),
            new Control(Field.LAKE_PLACE, 5, Kind.DROPDOWN, "Lake places"),
            new Control(Field.POND_COUNT, 5, Kind.SLIDER, "Ponds"),
            new Control(Field.POND_SIZE, 5, Kind.SLIDER, "Pond size"),
            new Control(Field.POND_PLACE, 5, Kind.DROPDOWN, "Pond places"),   // Pull #21
            new Control(Field.SEA_AMOUNT, 5, Kind.SLIDER, "Sea: how much of the edge"),
            new Control(Field.SEA_REACH, 5, Kind.SLIDER, "Sea: how far inland"),
            new Control(Field.SEA_STYLE, 5, Kind.DROPDOWN, "Sea places"),
            // Section 7: Boulders
            new Control(Field.BOULDER_DENSITY, 6, Kind.SLIDER, "Boulder amount"),
            new Control(Field.BOULDER_SIZE, 6, Kind.SLIDER, "Boulder size"),
            new Control(Field.BOULDER_STYLE, 6, Kind.DROPDOWN, "Boulder style"),
            new Control(Field.BOULDER_PLACEMENT, 6, Kind.DROPDOWN, "Boulder places"),
            // Section 8: Ruins & structures (Pull #19, "Ruins" was in Surface)
            new Control(Field.RUINS, 7, Kind.DROPDOWN, "First kind"),
            new Control(Field.RUINS_2, 7, Kind.DROPDOWN, "Second kind"),
            new Control(Field.RUIN_AMOUNT, 7, Kind.SLIDER, "Structure amount"),
            new Control(Field.RUIN_DECAY, 7, Kind.SLIDER, "How broken they are"));

    /**
     * The "?" text of each control, keyed by the control's field. Plain English for players: what it does
     * and what low/high (or each choice) looks like. Shown in the names column, so keep it short.
     */
    static final Map<Field, String> HELP = Map.ofEntries(
            // Pull #21
            Map.entry(Field.RIVER_SPOTS, "Which way the rivers run: any direction, north to south, east to west, side by side, crossing in the middle, or down from the mountains."),
            Map.entry(Field.POND_PLACE, "Where the ponds are: all over, around the spawn area, in groups, near the edge, near rivers and lakes, or at the foot of the mountains."),
            // Shape & Scale
            Map.entry(Field.WIDTH, "How wide the island is, in blocks. Low makes a small island, high a huge one."),
            Map.entry(Field.SHAPE, "The island's outline seen from above: round, a crescent moon, a cluster of many small islands close together, or cut by deep canyons."),
            Map.entry(Field.EDGE_JAGGEDNESS, "How ragged the coastline is. Low gives smooth rounded edges, high gives rough, broken edges."),
            Map.entry(Field.TOP_ELEVATION, "How high in the sky the island's ground sits. Low is closer to the clouds, high is closer to the top of the world."),
            Map.entry(Field.UNDERSIDE_SPIRE_DEPTH, "The cone of rock hanging under the whole island. Low makes it shallow, high makes it hang deep."),
            Map.entry(Field.MOUNTAIN_HEIGHT, "How tall the mountains are. At the very left there are none. A narrow mountain can't get as tall as a wide one."),
            Map.entry(Field.SATELLITES, "Small floating islands around the main one. Low gives none or a few, high gives up to 50."),
            // Mountains
            Map.entry(Field.MOUNTAIN_COUNT, "How many mountains stand on the island, from 1 to 12. On a cluster of islets, each islet holds one at most."),
            Map.entry(Field.MOUNTAIN_LAYOUT, "Where the mountains stand: spread out, one in the middle, in a cluster, in a ring or half a ring, in a row, on the side you pick, one big with small ones around, or from tall to low. Water in the same place cuts into them."),
            Map.entry(Field.MOUNTAIN_SIZE, "How wide each mountain is. Low gives thin peaks, high gives broad ones. Many mountains are each a bit narrower."),
            Map.entry(Field.MOUNTAIN_SHAPE, "The form of the mountains: natural peaks, sharp needles, round tops, flat tops, a crater on top, or big steps."),
            Map.entry(Field.MOUNTAIN_RUGGEDNESS, "How much ridges and gullies cut into the mountains. Low is smooth, high is rugged."),
            // Terrain & Underground
            Map.entry(Field.ROUGHNESS, "How hilly the ground is. Low is gentle and smooth, high is bumpy with steep hills and ridges."),
            Map.entry(Field.TERRACING, "Turns slopes into flat steps. Low keeps natural slopes, high makes clear stair-like terraces."),
            Map.entry(Field.ARCHWAYS, "Natural stone arches floating near the island: none, a few, or many."),
            Map.entry(Field.CAVES, "Caves inside the island: none, a few big caverns, or Swiss cheese (full of tunnels)."),
Map.entry(Field.RAVINE_COUNT, "How many ravines cut into the ground, from none to 8. They stop before water and before the spawn area."),
            Map.entry(Field.RAVINE_STYLE, "How the ravines run: winding, straight, forked, out from the middle, or a net of canyons."),
            Map.entry(Field.RAVINE_WIDTH, "How wide the ravines are, in blocks, from 4 to 40."),
            Map.entry(Field.RAVINE_DEPTH, "How deep the ravines go. Low is a shallow ditch, high goes nearly through the island."),
            Map.entry(Field.CAVE_ENTRANCES, "How many cave mouths you can walk into from the surface, from none to 12. With caves off, each leads to a small cave of its own."),
            Map.entry(Field.UNDERSIDE_HOLES, "When on, caves break through the bottom, so you can see holes from below. Off keeps the underside closed."),
            // Biomes & Nature
            Map.entry(Field.PRIMARY_BIOME, "The island's main biome: its ground blocks, trees and plants."),
            Map.entry(Field.SECONDARY_BIOME, "An optional second biome mixed into the main one. None keeps one biome everywhere."),
            Map.entry(Field.BLEND_PATTERN, "Where the second biome goes, like on the highest ground, around the coast, in stripes, in a spiral or beside the water. Pick a second biome first."),
            Map.entry(Field.BLEND_AMOUNT, "How much of the island the second biome covers, from 5% to 95%."),
            Map.entry(Field.TREE_DENSITY, "How many trees grow. Low gives a few scattered trees, high gives a thick forest."),
            Map.entry(Field.FLORA_DENSITY, "How much grass covers the ground. It grows in fields, tall in the middle and short around them. Low is mostly bare, high is lush."),
            Map.entry(Field.HANGING_FLORA, "What hangs under the island: nothing, plants, crystals, icicles or stone spikes. Mixed uses all the plants."),
            Map.entry(Field.FLOWER_DENSITY, "How many flower patches grow. Each patch has its own colour. Snow, sand and ash have no flowers."),
            Map.entry(Field.HANGING_AMOUNT, "How many hang there. Low gives a few, high gives a thick curtain."),
            Map.entry(Field.HANGING_LENGTH, "How long the longest ones are, in blocks, from 1 to 40."),
            Map.entry(Field.HANGING_PLACEMENT, "Where they hang: under the rim, under the whole island, in long rows like curtains, or only under the middle."),
            // Surface
            Map.entry(Field.WATER_KIND, "What fills the rivers, lakes, ponds and sea. The biome's own is water, or lava on volcanic islands. Frozen has ice on top."),
            Map.entry(Field.RIVER_COUNT, "How many rivers cross the island, from none to 5. Rivers, lakes, ponds and sea can all be used together."),
            Map.entry(Field.RIVER_SHAPE, "How the rivers run: soft bends, straight, winding, forked, in braids, from a spring, or in a ring that never leaves the island."),
            Map.entry(Field.RIVER_WIDTH, "How wide the rivers are, in blocks, from 3 to 40. Small islands get narrower ones."),
            Map.entry(Field.RIVER_PLACE, "Where the rivers run. Low is through the middle, high is close to the side. The exact spot is different on every new island."),
            Map.entry(Field.RIVER_MOUTH, "How much of the island's edge a river takes. Low keeps it narrow, high opens it into a wide waterfall."),
            Map.entry(Field.LAKE_COUNT, "How many lakes there are, from none to 6. Lakes that touch become one."),
            Map.entry(Field.LAKE_SIZE, "How big the lakes are. Many lakes are each a bit smaller."),
            Map.entry(Field.LAKE_SHAPE, "The outline of the lakes: natural, round, long, curved, with long arms, with an islet in it, or a different one each time."),
            Map.entry(Field.LAKE_PLACE, "Where the lakes are: near the middle, spread out, on the side you pick, near the edge, up high, in mountain craters, at the foot of mountains, along the rivers, or in a ring."),
            Map.entry(Field.POND_COUNT, "How many small ponds there are, from none to 30. Fewer fit on a small or steep island."),
            Map.entry(Field.POND_SIZE, "How big the ponds are. Low gives puddles, high gives pools you can swim in."),
            Map.entry(Field.SEA_AMOUNT, "How much of the island's edge is sea. At the very left there is none, at the very right it goes all the way around."),
            Map.entry(Field.SEA_REACH, "How far the sea comes in from the edge. Low is a thin strip, high leaves only the heart of the island dry."),
            Map.entry(Field.SEA_STYLE, "Where the sea is: in one piece on one side, on two sides, or in several bays."),
            Map.entry(Field.BOULDER_DENSITY, "How many boulders lie on the ground. Low gives almost none, high gives lots."),
            Map.entry(Field.RUINS, "Old structures on the island, like watchtowers, temples, a village or a crashed sky ship. A mix uses all of them."),
            Map.entry(Field.RUINS_2, "A second kind of structure, beside the first one."),
            Map.entry(Field.RUIN_AMOUNT, "How many structures there are. Low gives one or two, high gives many. Bigger islands hold more."),
            Map.entry(Field.RUIN_DECAY, "How broken the structures are. Low is nearly whole, high is mostly rubble."),
            Map.entry(Field.BOULDER_SIZE, "How big the boulders are. Low gives small rocks, high gives some as big as a house."),
            Map.entry(Field.BOULDER_STYLE, "The look of the boulders: round, mossy, pointed, stacked, flat slabs, split in two, or a mix of all."),
            Map.entry(Field.BOULDER_PLACEMENT, "Where the boulders lie: all over, in groups, at the foot of the mountains, or along the coast."),
            // Spawn area
            Map.entry(Field.SPAWN_CLEARING, "What the place where you arrive looks like. Natural keeps the terrain as is. The others make flat ground to build on."),
            Map.entry(Field.SPAWN_PLACE, "Where you arrive: near the middle, on the highest ground, at the edge, beside water, or somewhere random."),
            Map.entry(Field.SPAWN_SIZE, "How wide the flat ground is, in blocks, from 10 to 60. Small islands get a smaller one."));

    /** Batch 13 (item 33): PvP picked on this page, applied to the island when it's created. Off by default. */
    private boolean pvp;
    private static final Map<java.util.UUID, Boolean> PENDING_PVP = new java.util.concurrent.ConcurrentHashMap<>();

    /** Called by IslandService right after a new island is registered: sets its PvP flag from the menu. */
    public static void applyPendingPvp(@Nonnull PlayerRef player, @javax.annotation.Nullable IslandPlot plot) {
        Boolean on = PENDING_PVP.remove(player.getUuid());
        if (plot == null) return;
        com.skyislands.protect.IslandFlags.get().set(plot.id(), com.skyislands.protect.IslandFlags.Flag.PVP, Boolean.TRUE.equals(on));
    }

    /** Pull #21: a new island is being started from the map, so an earlier PvP choice doesn't count any more. */
    static void forgetPendingPvp(@Nonnull PlayerRef player) {
        PENDING_PVP.remove(player.getUuid());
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
        // Pull #21: the same calm settings every time (it used to be a random island); Randomize still rolls a new one
        this.settings = IslandSettings.creatorDefaults(minWidth, maxWidth);
    }

    /**
     * Opens the island creator for this player. Call from the world thread (e.g. a command's execute).
     * Checks the sky world and the island limit first and answers in chat instead of opening if needed.
     */
    public static void open(@Nonnull IslandService service, @Nonnull PlayerRef player,
                            @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull World world) {
        open(service, player, ref, store, world, null);
    }

    /**
     * Pull #21: the "Create my island" button of the Welcome page. The licence only has to be somewhere in the
     * inventory: a button can't be pressed with the licence in hand, so it used to answer with a refusal in chat.
     */
    public static void openFromButton(@Nonnull IslandService service, @Nonnull PlayerRef player,
                                      @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull World world) {
        String no = com.skyislands.licence.IslandLicences.missingReason(service, player);
        if (no != null) {
            player.sendMessage(com.skyislands.social.Fr.raw(player, PREFIX + no));
            return;
        }
        IslandCreatorPage page = forLicence(service, player);
        Player p = store.getComponent(ref, Player.getComponentType());
        if (page != null && p != null) p.getPageManager().openCustomPage(ref, store, page);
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
                "#RandomizeAll.Text", "Randomize island", "#Cancel.Text", "Cancel", "#Create.Text", "Next: pick a spot",
                "#LastIsland.Text", "Use my last island");   // Pull #21
        events.addEventBinding(CustomUIEventBindingType.Activating, "#LastIsland",
                EventData.of(IslandCreatorEventData.KEY_ACTION, "last"), false);

        // One single scrolling page: a header per section, then its rows.
        cmd.clear("#Rows");
        int lastTab = -1;
        for (Control c : CONTROLS) {
            if (c.tab() != lastTab) {
                lastTab = c.tab();
                cmd.append("#Rows", SECTION_UI);
                String header = "#Rows[" + headerIndex(lastTab) + "]";
                cmd.set(header + " #Title.Text", t(TAB_TITLES[lastTab]));
                // Pull #22: one Randomize button per section
                com.skyislands.social.Fr.ui(cmd, playerRef, header + " #RandomizeSection.Text", "Randomize this section");
                events.addEventBinding(CustomUIEventBindingType.Activating, header + " #RandomizeSection",
                        EventData.of(IslandCreatorEventData.KEY_ACTION, "randTab:" + lastTab), false);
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
        events.addEventBinding(CustomUIEventBindingType.Activating, "#PvpRed",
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
        } else if (action.equals("last")) {
            copyLast();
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
        } else if (action.startsWith("randTab:")) {
            // Pull #22: only this section's settings, each to a value different from what it shows now
            List<Field> fields = fieldsOf(action.substring(8));
            if (!fields.isEmpty()) {
                IslandSettings before = settings;
                settings = settings.reroll(fields, ThreadLocalRandom.current(), randomMinWidth(), randomMaxWidth());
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
        if (commit) {
            pushHint(cmd, f);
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
            case TOP_ELEVATION, SATELLITES, MOUNTAIN_COUNT, RAVINE_COUNT, RAVINE_WIDTH, CAVE_ENTRANCES, HANGING_LENGTH,
                    SPAWN_SIZE, RIVER_COUNT, RIVER_WIDTH, LAKE_COUNT, POND_COUNT -> 1;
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
        pushHint(cmd, f);
        sendUpdate(cmd, false);
    }

    /** Says so under the menu when the control that was just changed has no effect yet, or clears that line. */
    private void pushHint(UICommandBuilder cmd, Field f) {
        String hint = hint(f);
        if (hint == null) {
            clearStatus(cmd);
            return;
        }
        cmd.set("#StatusText.Text", t(hint));
        cmd.set("#StatusText.Style.TextColor", "#FF9BA9");
        cmd.set("#StatusText.Visible", true);
    }

    private String hint(Field f) {
        IslandSettings s = settings;
        boolean islets = s.shape() == IslandShapePreset.ARCHIPELAGO_CLUSTER;
        boolean ring = s.riverShape() == IslandSettings.RiverShape.LOOP;
        return switch (f) {
            case BLEND_PATTERN, BLEND_AMOUNT -> s.secondaryBiome() == null
                    ? "Pick a second biome too, or the mix pattern has nothing to mix."
                    : s.blendPattern() == IslandSettings.BlendPattern.BESIDE_WATER && !hasWater()
                    ? "There is no water on this island, so the second biome follows the edge." : null;
            case WATER_KIND -> hasWater() ? null : "Add rivers, lakes, ponds or sea too, or there is nothing to fill.";
            case RIVER_SHAPE, RIVER_WIDTH, RIVER_PLACE, RIVER_MOUTH, RIVER_SPOTS -> s.riverCount() == 0
                    ? "Raise the number of rivers too, or there are none."
                    : f == Field.RIVER_MOUTH && ring ? "A ring river never reaches the edge, so this has no effect."
                    : f != Field.RIVER_SPOTS || s.riverSpots() == IslandSettings.RiverSpots.ANY ? null
                    : ring ? "A ring river goes around the middle, so this has no effect."
                    : islets ? "On a cluster of islets the rivers find their own way, so this has no effect."
                    : s.works(s.riverSpots()) ? null
                    : s.riverSpots() == IslandSettings.RiverSpots.CROSSING ? "You need at least 2 rivers for them to cross."
                    : "Raise the mountain height too, or the rivers run in any direction.";
            case LAKE_SIZE, LAKE_SHAPE, LAKE_PLACE -> s.lakeCount() == 0
                    ? "Raise the number of lakes too, or there are none."
                    : f != Field.LAKE_PLACE ? null
                    : s.lakePlace() == IslandSettings.LakePlace.CRATERS
                    ? (s.works(s.lakePlace()) ? "Each mountain holds one lake at most."
                    : "Pick mountains with a crater on top too, or the lakes are all over.")
                    : s.works(s.lakePlace()) ? null
                    : s.lakePlace() == IslandSettings.LakePlace.ALONG_RIVERS ? "Raise the number of rivers too, or the lakes are all over."
                    : "Raise the mountain height too, or the lakes are all over.";
            case POND_SIZE, POND_PLACE -> s.pondCount() == 0
                    ? "Raise the number of ponds too, or there are none."
                    : f != Field.POND_PLACE || s.works(s.pondPlace()) ? null
                    : s.pondPlace() == IslandSettings.PondPlace.AROUND_SPAWN ? "With the spawn area beside water, the ponds are all over."
                    : s.pondPlace() == IslandSettings.PondPlace.NEAR_WATER ? "Add a river or a lake too, or the ponds are all over."
                    : "Raise the mountain height too, or the ponds are all over.";
            case SEA_REACH, SEA_STYLE -> s.seaAmount() <= 0 ? "Raise how much of the edge is sea too, or there is none."
                    : f == Field.SEA_STYLE && s.seaAmount() >= 0.99 ? "The sea goes all the way around, so this has no effect." : null;
            case RUIN_AMOUNT, RUIN_DECAY -> s.ruins() == IslandSettings.Ruins.NONE && s.ruins2() == IslandSettings.Ruins.NONE
                    ? "Pick a kind of structure too, or there are none." : null;
            case RUINS, RUINS_2 -> s.ruins() != IslandSettings.Ruins.NONE && s.ruins() == s.ruins2()
                    ? "Both kinds are the same, so the second one adds nothing new." : null;
            case MOUNTAIN_COUNT, MOUNTAIN_LAYOUT, MOUNTAIN_SIZE, MOUNTAIN_SHAPE, MOUNTAIN_RUGGEDNESS ->
                    !s.hasMountains() ? "Raise the mountain height too, or there are no mountains." : null;
            case RAVINE_STYLE, RAVINE_WIDTH, RAVINE_DEPTH ->
                    s.ravineCount() == 0 ? "Raise the number of ravines too, or there are none." : null;
            case CAVE_ENTRANCES -> s.caveEntrances() > 0 && (islets || s.seaAmount() > 0.5)
                    ? "Little solid ground here: there may be fewer cave entrances than you asked for." : null;
            case UNDERSIDE_HOLES -> s.undersideHoles() && s.caves() == IslandSettings.Caves.NONE
                    ? "Turn caves on too, or there is nothing to open underneath." : null;
            case BOULDER_SIZE, BOULDER_STYLE, BOULDER_PLACEMENT -> s.boulderDensity() <= 0
                    ? "Raise the boulder amount too, or there are none."
                    : f == Field.BOULDER_PLACEMENT && s.boulderPlacement() == IslandSettings.BoulderPlacement.NEAR_MOUNTAINS && !s.hasMountains()
                    ? "There are no mountains, so the boulders lie all over." : null;
            case HANGING_AMOUNT, HANGING_LENGTH, HANGING_PLACEMENT ->
                    s.hangingFlora() == IslandSettings.HangingFlora.NONE ? "Pick a hanging plant too, or nothing hangs there." : null;
            case SPAWN_SIZE -> s.spawnClearing() == IslandSettings.SpawnClearing.NATURAL
                    ? "The natural spawn area has no size. Pick another style to use this." : null;
            case SPAWN_PLACE -> s.spawnPlace() == IslandSettings.SpawnPlace.WATERSIDE && !hasWater()
                    ? "There is no water on this island, so you arrive near the middle." : null;
            case FLOWER_DENSITY -> s.secondaryBiome() == null && noFlowers(s.primaryBiome())
                    ? "This biome has no flowers." : null;
            case FLORA_DENSITY -> s.secondaryBiome() == null && noGrass(s.primaryBiome())
                    ? "This biome has no grass." : null;
            default -> null;
        };
    }

    /** Pull #21: the biomes where nothing green grows on the ground. */
    private static boolean noGrass(CuratedBiome b) {
        return b == CuratedBiome.GLACIER || b == CuratedBiome.CHARRED_FOREST || b == CuratedBiome.VOLCANIC_DEVASTATED;
    }

    private boolean hasWater() {
        return settings.riverCount() + settings.lakeCount() + settings.pondCount() > 0 || settings.seaAmount() > 0;
    }

    private static boolean noFlowers(CuratedBiome b) {
        return b == CuratedBiome.BADLANDS || b == CuratedBiome.GLACIER || b == CuratedBiome.CHARRED_FOREST || b == CuratedBiome.PETRIFIED_FOREST
                || b == CuratedBiome.FROZEN_TUNDRA || b == CuratedBiome.DESERT_OASIS || b == CuratedBiome.VOLCANIC_DEVASTATED;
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
        showCopy();
    }

    /** Pull #21: "Use my last island", the exact same island again (settings and terrain), also when it's deleted by now. */
    private void copyLast() {
        com.skyislands.grid.LastIslands.Last last = service.lastIslandOf(playerRef);
        if (last == null) {
            showStatus("You haven't made an island yet.");
            return;
        }
        copyFrom(last.settings(), last.seed(), last.terrainMillis(), last.code());
        showCopy();
    }

    /** Shows the copied settings on every control, and what couldn't be copied. */
    private void showCopy() {
        UICommandBuilder cmd = new UICommandBuilder();
        for (Control c : CONTROLS) {
            pushValue(cmd, c);
        }
        pushCopyInfo(cmd);
        if (copyNote != null) {
            cmd.set("#StatusText.Text", t(copyNote));
            cmd.set("#StatusText.Style.TextColor", "#FF9BA9");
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
        // Pull #21: coming back from the map used to switch PvP off again (openBrowse clears it for a new island)
        pvp = Boolean.TRUE.equals(PENDING_PVP.get(playerRef.getUuid()));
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
        copyFrom(source.settingsOrDefault().normalized(), source.seed(), source.settings() == null ? -1 : source.terrainMillis(),
                com.skyislands.grid.IslandCodes.of(source));
        return this;
    }

    /** {@code terrainMillis} -1 = an island from before this menu. */
    private void copyFrom(IslandSettings from, long seed, long terrainMillis, String code) {
        IslandSettings.Builder b = from.toBuilder();
        int wide = b.width;
        b.width = Math.clamp(b.width, minWidth, maxWidth);
        boolean known = terrainMillis >= 0;
        boolean exact = b.width == wide && known;
        b.terrainMillis = exact ? terrainMillis : 0;
        if (!exact) b.hydrology = HydrologyMode.NONE;   // its rivers and lakes are in the Pull #19 settings now
        settings = b.build().normalized();
        chosenSeed = exact ? seed : null;
        copiedCode = exact ? code : null;
        copyNote = exact ? null : !known
                ? "That island is from before this menu, so only its size and biome were copied."
                : "That island is wider than you can build. Its settings were copied, but yours will look different.";
    }

    private void pushPvp(UICommandBuilder cmd) {
        cmd.set("#PvpValue.Text", t(pvp ? "(ON)" : "(OFF)"));
        cmd.set("#PvpLabel.Text", com.skyislands.social.Fr.text(playerRef, "PvP on this island"));
        cmd.set("#PvpHint1.Text", com.skyislands.social.Fr.text(playerRef, "Can players hurt each other here?"));
        cmd.set("#PvpHint2.Text", com.skyislands.social.Fr.text(playerRef, "You can change it later in /i permissions."));
        cmd.set("#Pvp.Text", com.skyislands.social.Fr.text(playerRef, "Turn PvP off"));
        cmd.set("#PvpRed.Text", com.skyislands.social.Fr.text(playerRef, "Turn PvP on"));
        cmd.set("#Pvp.Visible", pvp);
        cmd.set("#PvpRed.Visible", !pvp);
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
        b.hydrology = HydrologyMode.NONE;   // the same water is in the Pull #19 settings (normalized() filled them in)
        return b.build();
    }

    /** Pull #15 (item 21): the text in the player's language. */
    private String t(String english) {
        return com.skyislands.social.Fr.text(playerRef, english);
    }

    private void showStatus(String text) {
        UICommandBuilder cmd = new UICommandBuilder();
        cmd.set("#StatusText.Text", t(text));
        cmd.set("#StatusText.Style.TextColor", "#FF9BA9");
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

    /** Pull #22: the settings of one section, by its number as the button sends it; empty when it isn't one. */
    private static List<Field> fieldsOf(String tab) {
        List<Field> out = new ArrayList<>();
        for (Control c : CONTROLS) if (String.valueOf(c.tab()).equals(tab)) out.add(c.field());
        return out;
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
            case MOUNTAIN_COUNT -> s.mountainCount();
            case MOUNTAIN_SIZE -> s.mountainSize();
            case MOUNTAIN_RUGGEDNESS -> s.mountainRuggedness();
            case RAVINE_COUNT -> s.ravineCount();
            case RAVINE_WIDTH -> s.ravineWidth();
            case RAVINE_DEPTH -> s.ravineDepth();
            case CAVE_ENTRANCES -> s.caveEntrances();
            case FLOWER_DENSITY -> s.flowerDensity();
            case HANGING_AMOUNT -> s.hangingAmount();
            case HANGING_LENGTH -> s.hangingLength();
            case BOULDER_SIZE -> s.boulderSize();
            case SPAWN_SIZE -> s.spawnSize();
            case RIVER_COUNT -> s.riverCount();
            case RIVER_WIDTH -> s.riverWidth();
            case RIVER_PLACE -> s.riverPlace();
            case RIVER_MOUTH -> s.riverMouth();
            case LAKE_COUNT -> s.lakeCount();
            case LAKE_SIZE -> s.lakeSize();
            case POND_COUNT -> s.pondCount();
            case POND_SIZE -> s.pondSize();
            case SEA_AMOUNT -> s.seaAmount();
            case SEA_REACH -> s.seaReach();
            case BLEND_AMOUNT -> s.blendAmount();
            case RUIN_AMOUNT -> s.ruinAmount();
            case RUIN_DECAY -> s.ruinDecay();
            default -> 0;
        };
    }

    private double rangeMin(Field f) {
        return switch (f) {
            case WIDTH -> minWidth;
            case TOP_ELEVATION -> IslandSettings.ELEVATION_MIN;
            case ROUGHNESS -> IslandSettings.MIN_ROUGHNESS;
            case MOUNTAIN_COUNT -> 1;
            case RAVINE_WIDTH -> IslandSettings.MIN_RAVINE_WIDTH;
            case HANGING_LENGTH -> IslandSettings.MIN_HANGING_LENGTH;
            case SPAWN_SIZE -> IslandSettings.MIN_SPAWN_SIZE;
            case RIVER_WIDTH -> IslandSettings.MIN_RIVER_WIDTH;
            case BLEND_AMOUNT -> IslandSettings.MIN_BLEND;
            default -> 0;
        };
    }

    private double rangeMax(Field f) {
        return switch (f) {
            case WIDTH -> maxWidth;
            case TOP_ELEVATION -> IslandSettings.ELEVATION_MAX;
            case SATELLITES -> IslandSettings.MAX_SATELLITES;
            case MOUNTAIN_COUNT -> IslandSettings.MAX_MOUNTAINS;
            case RAVINE_COUNT -> IslandSettings.MAX_RAVINES;
            case RAVINE_WIDTH -> IslandSettings.MAX_RAVINE_WIDTH;
            case CAVE_ENTRANCES -> IslandSettings.MAX_CAVE_ENTRANCES;
            case HANGING_LENGTH -> IslandSettings.MAX_HANGING_LENGTH;
            case SPAWN_SIZE -> IslandSettings.MAX_SPAWN_SIZE;
            case RIVER_COUNT -> IslandSettings.MAX_RIVERS;
            case RIVER_WIDTH -> IslandSettings.MAX_RIVER_WIDTH;
            case LAKE_COUNT -> IslandSettings.MAX_LAKES;
            case POND_COUNT -> IslandSettings.MAX_PONDS;
            case BLEND_AMOUNT -> 1 - IslandSettings.MIN_BLEND;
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
            case MOUNTAIN_COUNT -> IslandSettings.setMountainCount(b, (int) Math.round(raw));
            case MOUNTAIN_SIZE -> b.mountainSize = r2;
            case MOUNTAIN_RUGGEDNESS -> b.mountainRuggedness = r2;
            case RAVINE_COUNT -> b.ravineCount = (int) Math.round(raw);
            case RAVINE_WIDTH -> b.ravineWidth = (int) Math.round(raw);
            case RAVINE_DEPTH -> b.ravineDepth = r2;
            case CAVE_ENTRANCES -> b.caveEntrances = (int) Math.round(raw);
            case FLOWER_DENSITY -> b.flowerDensity = r2;
            case HANGING_AMOUNT -> b.hangingAmount = r2;
            case HANGING_LENGTH -> b.hangingLength = (int) Math.round(raw);
            case BOULDER_SIZE -> b.boulderSize = r2;
            case SPAWN_SIZE -> b.spawnSize = (int) Math.round(raw);
            case RIVER_COUNT -> b.riverCount = (int) Math.round(raw);
            case RIVER_WIDTH -> b.riverWidth = (int) Math.round(raw);
            case RIVER_PLACE -> b.riverPlace = r2;
            case RIVER_MOUTH -> b.riverMouth = r2;
            case LAKE_COUNT -> b.lakeCount = (int) Math.round(raw);
            case LAKE_SIZE -> b.lakeSize = r2;
            case POND_COUNT -> b.pondCount = (int) Math.round(raw);
            case POND_SIZE -> b.pondSize = r2;
            case SEA_AMOUNT -> b.seaAmount = r2;
            case SEA_REACH -> b.seaReach = r2;
            case BLEND_AMOUNT -> b.blendAmount = r2;
            case RUIN_AMOUNT -> b.ruinAmount = r2;
            case RUIN_DECAY -> b.ruinDecay = r2;
            default -> { }
        }
    }

    private String valueText(Field f) {
        return switch (f) {
            case WIDTH -> settings.width() + " / " + maxWidth;
            case TOP_ELEVATION -> "Y " + settings.topElevationY();
            case SATELLITES -> settings.satelliteCount() == 0 ? t("None") : String.valueOf(settings.satelliteCount());
            case MOUNTAIN_HEIGHT -> settings.mountainHeight() <= 0 ? t("None") : Math.round(settings.mountainHeight() * 100) + "%";
            case MOUNTAIN_COUNT -> String.valueOf(settings.mountainCount());
            case RAVINE_COUNT -> settings.ravineCount() == 0 ? t("None") : String.valueOf(settings.ravineCount());
            case CAVE_ENTRANCES -> settings.caveEntrances() == 0 ? t("None") : String.valueOf(settings.caveEntrances());
            case RIVER_COUNT, LAKE_COUNT, POND_COUNT -> numeric(settings, f) == 0 ? t("None") : String.valueOf((int) numeric(settings, f));
            case SEA_AMOUNT -> settings.seaAmount() <= 0 ? t("None") : Math.round(settings.seaAmount() * 100) + "%";
            case RAVINE_WIDTH, HANGING_LENGTH, SPAWN_SIZE, RIVER_WIDTH -> (int) numeric(settings, f) + " " + t(numeric(settings, f) == 1 ? "block" : "blocks");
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
            case WATER_KIND -> s.waterKind().name();
            case RIVER_SHAPE -> s.riverShape().name();
            case LAKE_SHAPE -> s.lakeShape().name();
            case LAKE_PLACE -> s.lakePlace().name();
            case SEA_STYLE -> s.seaStyle().name();
            case RIVER_SPOTS -> s.riverSpots().name();
            case POND_PLACE -> s.pondPlace().name();
            case RUINS_2 -> s.ruins2().name();
            case RUINS -> s.ruins().name();
            case SPAWN_CLEARING -> s.spawnClearing().name();
            case MOUNTAIN_LAYOUT -> s.mountainLayout().name();
            case MOUNTAIN_SHAPE -> s.mountainShape().name();
            case RAVINE_STYLE -> s.ravineStyle().name();
            case BOULDER_STYLE -> s.boulderStyle().name();
            case BOULDER_PLACEMENT -> s.boulderPlacement().name();
            case HANGING_PLACEMENT -> s.hangingPlacement().name();
            case SPAWN_PLACE -> s.spawnPlace().name();
            default -> "";
        };
    }

    private static void applyChoice(IslandSettings.Builder b, Field f, String v) {
        if (v == null) {
            return;
        }
        try {
            switch (f) {
                case SHAPE -> IslandSettings.setShape(b, IslandShapePreset.valueOf(v));   // the canyon shape brings its canyons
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
                case WATER_KIND -> b.waterKind = IslandSettings.WaterKind.valueOf(v);
                case RIVER_SHAPE -> b.riverShape = IslandSettings.RiverShape.valueOf(v);
                case LAKE_SHAPE -> b.lakeShape = IslandSettings.LakeShape.valueOf(v);
                case LAKE_PLACE -> b.lakePlace = IslandSettings.LakePlace.valueOf(v);
                case SEA_STYLE -> b.seaStyle = IslandSettings.SeaStyle.valueOf(v);
                case RIVER_SPOTS -> b.riverSpots = IslandSettings.RiverSpots.valueOf(v);
                case POND_PLACE -> b.pondPlace = IslandSettings.PondPlace.valueOf(v);
                case RUINS_2 -> b.ruins2 = IslandSettings.Ruins.valueOf(v);
                case RUINS -> b.ruins = IslandSettings.Ruins.valueOf(v);
                case SPAWN_CLEARING -> b.spawnClearing = IslandSettings.SpawnClearing.valueOf(v);
                case MOUNTAIN_LAYOUT -> IslandSettings.setLayout(b, IslandSettings.MountainLayout.valueOf(v));   // and a count that fits it
                case MOUNTAIN_SHAPE -> b.mountainShape = IslandSettings.MountainShape.valueOf(v);
                case RAVINE_STYLE -> b.ravineStyle = IslandSettings.RavineStyle.valueOf(v);
                case BOULDER_STYLE -> b.boulderStyle = IslandSettings.BoulderStyle.valueOf(v);
                case BOULDER_PLACEMENT -> b.boulderPlacement = IslandSettings.BoulderPlacement.valueOf(v);
                case HANGING_PLACEMENT -> b.hangingPlacement = IslandSettings.HangingPlacement.valueOf(v);
                case SPAWN_PLACE -> b.spawnPlace = IslandSettings.SpawnPlace.valueOf(v);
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
                add(list, IslandSettings.BlendPattern.LOW_GROUND, "On low ground");
                add(list, IslandSettings.BlendPattern.MIDDLE, "In the middle");
                add(list, IslandSettings.BlendPattern.STRIPES, "Stripes");
                add(list, IslandSettings.BlendPattern.RINGS, "Rings");
                add(list, IslandSettings.BlendPattern.SPIRAL, "Spiral");
                add(list, IslandSettings.BlendPattern.WEDGES, "Pie slices");
                add(list, IslandSettings.BlendPattern.FADE, "Fades from one side");
                add(list, IslandSettings.BlendPattern.ROUND_SPOTS, "Round spots");
                add(list, IslandSettings.BlendPattern.VEINS, "Winding veins");
                add(list, IslandSettings.BlendPattern.BESIDE_WATER, "Along the water");
            }
            case HANGING_FLORA -> {
                add(list, IslandSettings.HangingFlora.NONE, "None");
                add(list, IslandSettings.HangingFlora.SPARSE_VINES, "Vines");
                add(list, IslandSettings.HangingFlora.LUSH_ROOTS_AND_SPORES, "Lush roots");
                add(list, IslandSettings.HangingFlora.LEAFY_GARLANDS, "Leafy garlands");
                add(list, IslandSettings.HangingFlora.FLOWERING_VINES, "Vines with flowers");
                add(list, IslandSettings.HangingFlora.GLOWING_VINES, "Vines with glowing tips");
                add(list, IslandSettings.HangingFlora.CRYSTALS, "Crystals");
                add(list, IslandSettings.HangingFlora.ICICLES, "Icicles");
                add(list, IslandSettings.HangingFlora.STONE_SPIKES, "Stone spikes");
                add(list, IslandSettings.HangingFlora.MIXED, "Mixed plants");
            }
            case HANGING_PLACEMENT -> {
                add(list, IslandSettings.HangingPlacement.RIM, "Under the rim");
                add(list, IslandSettings.HangingPlacement.EVERYWHERE, "Under the whole island");
                add(list, IslandSettings.HangingPlacement.CURTAINS, "In long curtains");
                add(list, IslandSettings.HangingPlacement.MIDDLE, "Only under the middle");
            }
            case MOUNTAIN_LAYOUT -> {
                add(list, IslandSettings.MountainLayout.SCATTERED, "Spread out");
                add(list, IslandSettings.MountainLayout.ONE_CENTER, "One in the middle");
                add(list, IslandSettings.MountainLayout.CLUSTER_CENTER, "Cluster in the middle");
                add(list, IslandSettings.MountainLayout.CLUSTER_SIDE, "Cluster on one side");
                add(list, IslandSettings.MountainLayout.RING, "Ring around the middle");
                add(list, IslandSettings.MountainLayout.RANGE_CENTER, "Row through the middle");
                add(list, IslandSettings.MountainLayout.RANGE_SIDE, "Row along one side");
                add(list, IslandSettings.MountainLayout.TWO_SIDES, "On two sides");
                // Pull #21
                add(list, IslandSettings.MountainLayout.NORTH_SIDE, "On the north side");
                add(list, IslandSettings.MountainLayout.EAST_SIDE, "On the east side");
                add(list, IslandSettings.MountainLayout.SOUTH_SIDE, "On the south side");
                add(list, IslandSettings.MountainLayout.WEST_SIDE, "On the west side");
                add(list, IslandSettings.MountainLayout.HALF_RING, "Half ring");
                add(list, IslandSettings.MountainLayout.BIG_AND_SMALL, "One big, small ones around");
                add(list, IslandSettings.MountainLayout.TALL_TO_LOW, "Tall on one side, low on the other");
            }
            case MOUNTAIN_SHAPE -> {
                add(list, IslandSettings.MountainShape.NATURAL, "Natural peaks");
                add(list, IslandSettings.MountainShape.SHARP, "Sharp needles");
                add(list, IslandSettings.MountainShape.ROUNDED, "Round tops");
                add(list, IslandSettings.MountainShape.FLAT_TOP, "Flat tops");
                add(list, IslandSettings.MountainShape.CRATER, "Crater on top");
                add(list, IslandSettings.MountainShape.STEPPED, "Big steps");
            }
            case RAVINE_STYLE -> {
                add(list, IslandSettings.RavineStyle.WINDING, "Winding");
                add(list, IslandSettings.RavineStyle.STRAIGHT, "Straight");
                add(list, IslandSettings.RavineStyle.FORKED, "Forked");
                add(list, IslandSettings.RavineStyle.FROM_MIDDLE, "Out from the middle");
                add(list, IslandSettings.RavineStyle.NETWORK, "Net of canyons");
            }
            case BOULDER_STYLE -> {
                add(list, IslandSettings.BoulderStyle.ROUNDED, "Round rocks");
                add(list, IslandSettings.BoulderStyle.MOSSY, "Mossy rocks");
                add(list, IslandSettings.BoulderStyle.POINTED, "Pointed rocks");
                add(list, IslandSettings.BoulderStyle.STACKED, "Stacked rocks");
                add(list, IslandSettings.BoulderStyle.SLABS, "Flat slabs");
                add(list, IslandSettings.BoulderStyle.SPLIT, "Split in two");
                add(list, IslandSettings.BoulderStyle.MIXED, "A mix of all");
            }
            case BOULDER_PLACEMENT -> {
                add(list, IslandSettings.BoulderPlacement.SCATTERED, "All over");
                add(list, IslandSettings.BoulderPlacement.GROUPS, "In groups");
                add(list, IslandSettings.BoulderPlacement.NEAR_MOUNTAINS, "At the foot of mountains");
                add(list, IslandSettings.BoulderPlacement.COAST, "Along the coast");
            }
            case SPAWN_PLACE -> {
                add(list, IslandSettings.SpawnPlace.MIDDLE, "Near the middle");
                add(list, IslandSettings.SpawnPlace.HIGHEST_POINT, "Highest ground");
                add(list, IslandSettings.SpawnPlace.CLIFF_EDGE, "At the edge");
                add(list, IslandSettings.SpawnPlace.WATERSIDE, "Beside water");
                add(list, IslandSettings.SpawnPlace.RANDOM, "Random place");
            }
            case WATER_KIND -> {
                add(list, IslandSettings.WaterKind.BIOME, "The biome's own");
                add(list, IslandSettings.WaterKind.WATER, "Water");
                add(list, IslandSettings.WaterKind.FROZEN, "Frozen water");
                add(list, IslandSettings.WaterKind.LAVA, "Lava");
                add(list, IslandSettings.WaterKind.WATER_LAVA_PONDS, "Water, with lava ponds");
                add(list, IslandSettings.WaterKind.LAVA_WATER_PONDS, "Lava, with water ponds");
                add(list, IslandSettings.WaterKind.TAR, "Tar");
                add(list, IslandSettings.WaterKind.SLIME, "Slime");
            }
            case RIVER_SHAPE -> {
                add(list, IslandSettings.RiverShape.GENTLE, "Soft bends");
                add(list, IslandSettings.RiverShape.STRAIGHT, "Straight river");
                add(list, IslandSettings.RiverShape.WINDING, "Winding river");
                add(list, IslandSettings.RiverShape.FORKED, "Splits in two");
                add(list, IslandSettings.RiverShape.BRAIDED, "Braided");
                add(list, IslandSettings.RiverShape.FROM_SPRING, "From a spring to the edge");
                add(list, IslandSettings.RiverShape.LOOP, "Ring around the middle");
                add(list, IslandSettings.RiverShape.RANDOM, "A different one each");
            }
            case LAKE_SHAPE -> {
                add(list, IslandSettings.LakeShape.NATURAL, "Natural shore");
                add(list, IslandSettings.LakeShape.ROUND, "Round shore");
                add(list, IslandSettings.LakeShape.LONG, "Long");
                add(list, IslandSettings.LakeShape.CURVED, "Curved");
                add(list, IslandSettings.LakeShape.FINGERS, "With long arms");
                add(list, IslandSettings.LakeShape.WITH_ISLET, "With an islet");
                add(list, IslandSettings.LakeShape.RANDOM, "A different one each");
            }
            case LAKE_PLACE -> {
                add(list, IslandSettings.LakePlace.MIDDLE, "Near the middle");
                add(list, IslandSettings.LakePlace.SCATTERED, "All over");
                add(list, IslandSettings.LakePlace.ONE_SIDE, "On one side");
                add(list, IslandSettings.LakePlace.NEAR_EDGE, "Near the edge");
                add(list, IslandSettings.LakePlace.HIGH_GROUND, "On high ground");
                // Pull #21
                add(list, IslandSettings.LakePlace.NORTH_SIDE, "On the north side");
                add(list, IslandSettings.LakePlace.EAST_SIDE, "On the east side");
                add(list, IslandSettings.LakePlace.SOUTH_SIDE, "On the south side");
                add(list, IslandSettings.LakePlace.WEST_SIDE, "On the west side");
                add(list, IslandSettings.LakePlace.CRATERS, "In mountain craters");
                add(list, IslandSettings.LakePlace.MOUNTAIN_FOOT, "At the foot of mountains");
                add(list, IslandSettings.LakePlace.ALONG_RIVERS, "Along the rivers");
                add(list, IslandSettings.LakePlace.RING, "Ring around the middle");
            }
            case RIVER_SPOTS -> {
                add(list, IslandSettings.RiverSpots.ANY, "Any direction");
                add(list, IslandSettings.RiverSpots.NORTH_SOUTH, "North to south");
                add(list, IslandSettings.RiverSpots.EAST_WEST, "East to west");
                add(list, IslandSettings.RiverSpots.SIDE_BY_SIDE, "Side by side");
                add(list, IslandSettings.RiverSpots.CROSSING, "Crossing in the middle");
                add(list, IslandSettings.RiverSpots.FROM_MOUNTAINS, "Down from the mountains");
            }
            case POND_PLACE -> {
                add(list, IslandSettings.PondPlace.ALL_OVER, "All over");
                add(list, IslandSettings.PondPlace.AROUND_SPAWN, "Around the spawn area");
                add(list, IslandSettings.PondPlace.GROUPS, "In groups");
                add(list, IslandSettings.PondPlace.NEAR_EDGE, "Near the edge");
                add(list, IslandSettings.PondPlace.NEAR_WATER, "Near rivers and lakes");
                add(list, IslandSettings.PondPlace.MOUNTAIN_FOOT, "At the foot of mountains");
            }
            case SEA_STYLE -> {
                add(list, IslandSettings.SeaStyle.ONE_SIDE, "On one side");
                add(list, IslandSettings.SeaStyle.TWO_SIDES, "On two sides");
                add(list, IslandSettings.SeaStyle.BAYS, "Several bays");
            }
            case RUINS, RUINS_2 -> {
                add(list, IslandSettings.Ruins.NONE, "None");
                add(list, IslandSettings.Ruins.WEATHERED_PILLARS, "Old pillars");
                add(list, IslandSettings.Ruins.OVERGROWN_RUINS, "Overgrown ruins");
                add(list, IslandSettings.Ruins.WATCHTOWERS, "Watchtowers");
                add(list, IslandSettings.Ruins.TEMPLES, "Temples");
                add(list, IslandSettings.Ruins.PYRAMIDS, "Pyramids");
                add(list, IslandSettings.Ruins.VILLAGE, "Abandoned village");
                add(list, IslandSettings.Ruins.GRAVEYARDS, "Graveyards");
                add(list, IslandSettings.Ruins.OLD_BRIDGES, "Old stone bridges");
                add(list, IslandSettings.Ruins.ARENAS, "Arenas");
                add(list, IslandSettings.Ruins.STONE_GATES, "Stone gates");
                add(list, IslandSettings.Ruins.GIANT_HEADS, "Giant stone heads");
                add(list, IslandSettings.Ruins.OBELISKS, "Crystal obelisks");
                add(list, IslandSettings.Ruins.SKY_SHIPS, "Crashed sky ships");
                add(list, IslandSettings.Ruins.SKELETONS, "Giant skeletons");
                add(list, IslandSettings.Ruins.CLOCKWORK_TOWERS, "Clockwork towers");
                add(list, IslandSettings.Ruins.GIANT_GEARS, "Giant gears");
                add(list, IslandSettings.Ruins.MIXED, "A mix of all");
            }
            case SPAWN_CLEARING -> {
                add(list, IslandSettings.SpawnClearing.NATURAL, "Natural");
                add(list, IslandSettings.SpawnClearing.FLAT_30_BLOCK_PLAZA, "Paved plaza");
                add(list, IslandSettings.SpawnClearing.GRASSY_CLEARING, "Flat grass");
                add(list, IslandSettings.SpawnClearing.FLOWER_GARDEN, "Flower garden");
                add(list, IslandSettings.SpawnClearing.STONE_CIRCLE, "Stone circle");
                add(list, IslandSettings.SpawnClearing.RUINED_COURT, "Ruined courtyard");
                add(list, IslandSettings.SpawnClearing.TREE_RING, "Ring of trees");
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

