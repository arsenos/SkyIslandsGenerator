package com.skyislands.checklist;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.ui.DropdownEntryInfo;
import com.hypixel.hytale.server.core.ui.LocalizableString;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.skyislands.licence.IslandLicences;
import com.skyislands.portals.PortalFrames;
import com.skyislands.protect.IslandProtection;
import com.skyislands.ui.Clock;
import org.joml.Vector3d;
import org.joml.Vector3i;

import javax.annotation.Nonnull;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;

/**
 * The Testing Checklist (/testlist, admins only): the built-in tests and the ones added in the game, with OK, X,
 * "Get it", "Take me there", "Add a test", Edit and Delete. An X saves the test and the picked reasons, and writes the
 * report file (see ChecklistReport). English only: a staff tool.
 */
public final class ChecklistPage extends InteractiveCustomUIPage<ChecklistPage.Data> implements com.skyislands.ui.OpenPages.Steps {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    static final String PAGE_UI = "Pages/SkyIslands/Checklist.ui";
    static final String ROW_UI = "Pages/SkyIslands/ChecklistRow.ui";
    static final String CAT_UI = "Pages/SkyIslands/ChecklistCat.ui";
    private static final double REACH = 6.0;

    /** The "What's wrong with it?" choices, in the order of the buttons R1 to R6. */
    static final Map<String, String> REASONS = new LinkedHashMap<>();
    static {
        REASONS.put("looks", "Looks wrong");
        REASONS.put("broken", "Doesn't work");
        REASONS.put("place", "Wrong size or place");
        REASONS.put("sound", "Sound is off");
        REASONS.put("lag", "Lag or crash");
        REASONS.put("fun", "Not fun or confusing");
    }

    /** What the client sends back. The form fields come along on the form's own buttons. */
    public static final class Data {
        static final String KEY_ACTION = "Action";
        static final String KEY_NAME = "@Name";
        static final String KEY_EXPECT = "@Expect";
        static final String KEY_GROUP = "@Group";
        static final String KEY_NEW_GROUP = "@NewGroup";
        static final String KEY_NOTE = "@Note";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .append(new KeyedCodec<>(KEY_NAME, Codec.STRING), (d, v) -> d.name = v, d -> d.name).add()
                .append(new KeyedCodec<>(KEY_EXPECT, Codec.STRING), (d, v) -> d.expect = v, d -> d.expect).add()
                .append(new KeyedCodec<>(KEY_GROUP, Codec.STRING), (d, v) -> d.group = v, d -> d.group).add()
                .append(new KeyedCodec<>(KEY_NEW_GROUP, Codec.STRING), (d, v) -> d.newGroup = v, d -> d.newGroup).add()
                .append(new KeyedCodec<>(KEY_NOTE, Codec.STRING), (d, v) -> d.note = v, d -> d.note).add()
                .build();
        String action;
        String name;
        String expect;
        String group;
        String newGroup;
        String note;

        public Data() {
        }
    }

    private final PlayerRef player;
    private final Path dataDir;
    private final ChecklistData builtIn;
    private final CustomTests custom;
    private final ChecklistProgress progress;
    private ChecklistData data;
    private String category;
    private boolean onlyLeft;
    /** The test whose X is open, so its reasons can be picked. */
    private String xTest;
    /** What is in the box under the reasons but isn't saved yet; null when it shows what is saved. */
    private String typed;
    private String status = "";
    /** The "Test ... Delete again" step: the id of the test whose Delete was pressed once. */
    private String sureDelete;

    // The add/edit form
    private boolean formOpen;
    private String formEditing;
    private boolean formSaveItem = true;
    private boolean formSavePlace = true;
    private String formName = "";
    private String formExpect = "";
    private String formGroup = "";
    private String formNewGroup = "";

    private ChecklistPage(PlayerRef player, Path dataDir, ChecklistData builtIn, CustomTests custom, ChecklistProgress progress) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
        this.dataDir = dataDir;
        this.builtIn = builtIn;
        this.custom = custom;
        this.progress = progress;
        this.data = builtIn;
        if (!builtIn.categories().isEmpty()) this.category = builtIn.categories().get(0).id;
    }

    /** World thread. Opens the checklist for this player. */
    public static void open(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
                            @Nonnull Path dataDir, @Nonnull ChecklistData builtIn, @Nonnull CustomTests custom,
                            @Nonnull ChecklistProgress progress) {
        try {
            Player p = store.getComponent(ref, Player.getComponentType());
            if (p == null) return;
            com.skyislands.ui.OpenPages.show(store, ref, new ChecklistPage(player, dataDir, builtIn, custom, progress));
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not open the Testing Checklist for " + player.getUsername());
            player.sendMessage(com.skyislands.social.Fr.raw(player, "[SkyIslands] The Testing Checklist could not be opened. The log has why."));
        }
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        cmd.append(PAGE_UI);
        cmd.set("#Version.Text", "Version " + com.skyislands.SkyIslandsPlugin.VERSION);
        refresh();
        fill(ref, store, cmd, events);
    }

    @Override
    public String step() {
        return formOpen ? "form" : onlyLeft + ":" + category;
    }

    @Override
    public void goTo(@Nonnull String step, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        formOpen = false;
        onlyLeft = step.startsWith("true:");
        category = step.substring(step.indexOf(':') + 1);
        redraw(ref, store);
    }

    private void redraw(Ref<EntityStore> ref, Store<EntityStore> store) {
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        fill(ref, store, cmd, events);
        sendUpdate(cmd, events, false);
    }

    /** Rebuilds the test list from the built-in tests and the ones added in the game. Keeps the old list if it is broken. */
    private void refresh() {
        try {
            data = ChecklistData.merged(builtIn, custom.categories(), custom.tests());
        } catch (IllegalArgumentException e) {
            data = builtIn;
            status = "The tests added in the game have a problem, so only the built-in tests show: " + e.getMessage();
        }
    }

    // ------------------------------------------------------------------ drawing

    private void fill(Ref<EntityStore> ref, Store<EntityStore> store, UICommandBuilder cmd, UIEventBuilder events) {
        List<String> all = data.tests().stream().map(t -> t.id).toList();
        int[] c = progress.counts(all);
        cmd.set("#Count.Text", c[0] + " good, " + c[1] + " with an X, " + c[2] + " left");
        cmd.set("#Progress #Bar.Value", all.isEmpty() ? 0f : c[0] / (float) all.size());
        cmd.set("#Looking.Text", "You look at: " + lookedAt(ref, store));
        cmd.set("#OnlyLeft.Visible", !onlyLeft);
        cmd.set("#OnlyLeftOn.Visible", onlyLeft);
        bind(events, "#OnlyLeft", "only");
        bind(events, "#OnlyLeftOn", "only");
        bind(events, "#Add", "add");
        cmd.set("#Add.Visible", !formOpen);
        com.skyislands.ui.OpenPages.keys(cmd, events, player);
        cmd.set("#StatusText.Text", status);

        // Left column: one button per group, with its progress.
        cmd.clear("#Cats");
        List<ChecklistData.Category> cats = data.categories();
        for (int i = 0; i < cats.size(); i++) {
            ChecklistData.Category cat = cats.get(i);
            List<ChecklistData.Test> tests = data.inCategory(cat.id);
            List<String> ids = tests.stream().map(t -> t.id).toList();
            int[] k = progress.counts(ids);
            String row = "#Cats[" + i + "]";
            cmd.append("#Cats", CAT_UI);
            boolean picked = !formOpen && cat.id.equals(category);
            Clock.tab(cmd, row + " #Cat", cat.title, picked);
            bind(events, row + (picked ? " #CatOn" : " #Cat"), "cat:" + cat.id);
            boolean done = k[0] == tests.size();
            String num = k[1] > 0 ? " #NumBad" : done ? " #NumDone" : " #Num";
            cmd.set(row + num + ".Text", k[1] > 0 ? k[1] + " X" : k[0] + " / " + tests.size());
            cmd.set(row + num + ".Visible", true);
        }

        // The form, or the tests of the chosen group.
        cmd.set("#Form.Visible", formOpen);
        cmd.set("#RowsArea.Visible", !formOpen);
        ChecklistData.Category current = categoryOf(category);
        cmd.set("#CatPlate #Title.Text", formOpen ? formEditing == null ? "Add a test" : "Change this test"
                : current == null ? "" : current.title);
        if (formOpen) {
            fillForm(ref, store, cmd, events);
        } else {
            fillRows(ref, cmd, events, current);
        }

        // The reasons, after an X (not while the form is open).
        ChecklistProgress.Entry x = xTest == null ? null : progress.get(xTest);
        boolean open = !formOpen && x != null && ChecklistProgress.BAD.equals(x.state);
        cmd.set("#Reasons.Visible", open);
        if (open) {
            ChecklistData.Test t = data.test(xTest);
            cmd.set("#ReasonsTitle.Text", "What's wrong with it?  (" + (t == null ? xTest : t.name) + ")");
            int i = 1;
            for (Map.Entry<String, String> r : REASONS.entrySet()) {
                boolean picked = x.reasons.contains(r.getKey());
                Clock.tab(cmd, "#R" + i, r.getValue(), picked);
                bindNote(events, "#R" + i + (picked ? "On" : ""), "reason:" + r.getKey());
                i++;
            }
            // Pull #35: their own words (Sam)
            cmd.set("#Note.Value", typed != null ? typed : x.note == null ? "" : x.note);
            bindNote(events, "#NoteSave", "note");
        }
    }

    private void fillRows(Ref<EntityStore> ref, UICommandBuilder cmd, UIEventBuilder events, ChecklistData.Category current) {
        cmd.clear("#Rows");
        List<ChecklistData.Test> shown = current == null ? List.of() : data.inCategory(current.id);
        int n = 0;
        for (ChecklistData.Test t : shown) {
            ChecklistProgress.Entry e = progress.get(t.id);
            String state = e == null ? null : e.state;
            if (onlyLeft && ChecklistProgress.OK.equals(state)) continue;
            String row = "#Rows[" + n + "]";
            cmd.append("#Rows", ROW_UI);
            if (ChecklistProgress.OK.equals(state)) cmd.set(row + " #GemOk.Visible", true);
            if (ChecklistProgress.BAD.equals(state)) cmd.set(row + " #GemBad.Visible", true);
            cmd.set(row + " #From.Text", t.own() ? "added in game" : "pull #" + t.pull + ", " + t.version);
            cmd.set(row + " #Name.Text", t.name);
            cmd.set(row + " #Expect.Text", t.expect + (t.guess ? "  Claude couldn't check this in Hytale's files, so it's more likely to fail." : ""));
            String said = state != null && state.equals(ChecklistProgress.BAD) ? said(e) : "";
            cmd.set(row + " #Said.Text", said);
            cmd.set(row + " #Said.Visible", !said.isEmpty());
            bind(events, row + " #Tick", "ok:" + t.id);
            bind(events, row + " #Bad", "bad:" + t.id);
            List<ChecklistData.Give> gives = t.gives();
            cmd.set(row + " #Give.Visible", !gives.isEmpty());
            cmd.set(row + " #ItemBox.Visible", !gives.isEmpty());
            if (!gives.isEmpty()) {
                bind(events, row + " #Give", "give:" + t.id);
                cmd.set(row + " #Icon.ItemId", Clock.item(gives.get(0).item()));
                cmd.set(row + " #ItemName.Text", itemNames(gives));
            }
            boolean canGo = t.go != null || t.place != null;
            cmd.set(row + " #Go.Visible", canGo);
            if (canGo) bind(events, row + " #Go", "go:" + t.id);
            cmd.set(row + " #Edit.Visible", t.own());
            cmd.set(row + " #Del.Visible", t.own());
            if (t.own()) {
                bind(events, row + " #Edit", "edit:" + t.id);
                bind(events, row + " #Del", "del:" + t.id);
                cmd.set(row + " #Del.Text", t.id.equals(sureDelete) ? "Sure?" : "Delete");
            }
            n++;
        }
        if (n == 0) cmd.set("#CatPlate #Title.Text", (current == null ? "" : current.title) + (onlyLeft ? "  (all done here)" : ""));
    }

    /** Under a test with an X: what was picked and written. */
    private static String said(ChecklistProgress.Entry e) {
        String picked = String.join(", ", e.reasons.stream().map(k -> REASONS.getOrDefault(k, k)).toList());
        return picked + (!picked.isEmpty() && e.note != null ? ": " : "") + (e.note == null ? "" : e.note);
    }

    private void fillForm(Ref<EntityStore> ref, Store<EntityStore> store, UICommandBuilder cmd, UIEventBuilder events) {
        cmd.set("#Form #Name.Value", formName);
        cmd.set("#Form #Expect.Value", formExpect);
        cmd.set("#NewGroup.Value", formNewGroup);
        List<DropdownEntryInfo> groups = new ArrayList<>();
        for (ChecklistData.Category c : data.categories()) {
            groups.add(new DropdownEntryInfo(LocalizableString.fromString(c.title), c.id));
        }
        cmd.set("#Group.Entries", groups);
        cmd.set("#Group.Value", formGroup);
        // The hand and the place are read now, and again at Save.
        String held = heldItem(ref, store);
        boolean hasHeld = !"nothing".equals(held) && !held.startsWith("could not");
        cmd.set("#ItemLine.Visible", hasHeld);
        cmd.set("#ItemText.Text", "Save the item in my hand (" + held + ")");
        cmd.set("#PlaceText.Text", "Save this place (" + position() + ")");
        Clock.tab(cmd, "#SaveItem", formSaveItem ? "Yes" : "No", formSaveItem);
        Clock.tab(cmd, "#SavePlace", formSavePlace ? "Yes" : "No", formSavePlace);
        cmd.set("#FormHint.Text", "Saving the hand gives the item with Get it. Saving the place makes Take me there go here, in this world only.");
        cmd.set("#FormSave.Text", formEditing == null ? "Add it" : "Save changes");
        bindForm(events, "#SaveItem" + (formSaveItem ? "On" : ""), "tog:item");
        bindForm(events, "#SavePlace" + (formSavePlace ? "On" : ""), "tog:place");
        bindForm(events, "#FormSave", "save");
        bind(events, "#FormCancel", "formcancel");
    }

    /** A button under an X: the words in the box come along. */
    private static void bindNote(UIEventBuilder events, String selector, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector, new EventData()
                .append(Data.KEY_NOTE, "#Reasons #Note.Value").append(Data.KEY_ACTION, action), false);
    }

    /** A button of the form: what is typed comes along. */
    private static void bindForm(UIEventBuilder events, String selector, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector, new EventData()
                .append(Data.KEY_NAME, "#Form #Name.Value")
                .append(Data.KEY_EXPECT, "#Form #Expect.Value")
                .append(Data.KEY_GROUP, "#Form #Group.Value")
                .append(Data.KEY_NEW_GROUP, "#Form #NewGroup.Value")
                .append(Data.KEY_ACTION, action), false);
    }

    /** "2 x Bread, Cow Egg", each name in the tester's own language. */
    private String itemNames(List<ChecklistData.Give> gives) {
        List<String> parts = new ArrayList<>();
        for (ChecklistData.Give g : gives) parts.add((g.amount() > 1 ? g.amount() + " x " : "") + Clock.name(player, g.item(), g.item()));
        return String.join(", ", parts);
    }

    private ChecklistData.Category categoryOf(String id) {
        for (ChecklistData.Category c : data.categories()) if (c.id.equals(id)) return c;
        return null;
    }

    private static void bind(UIEventBuilder events, String selector, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector,
                new EventData().append(Data.KEY_ACTION, action), false);
    }

    // ------------------------------------------------------------------ clicks

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data d) {
        if (!IslandProtection.isAdmin(player)) {
            close();
            return;
        }
        String a = d.action == null ? "" : d.action;
        refresh();
        status = "";
        String was = step();
        typed = a.startsWith("reason:") ? d.note : null;
        if (!a.startsWith("del:")) sureDelete = null;
        try {
            if (com.skyislands.ui.OpenPages.nav(player, this, a)) return; else if (a.equals("only")) {
                onlyLeft = !onlyLeft;
            } else if (a.startsWith("cat:")) {
                category = a.substring(4);
                formOpen = false;
            } else if (a.equals("add")) {
                openForm(null);
            } else if (a.startsWith("edit:")) {
                ChecklistData.Test t = custom.find(a.substring(5));
                if (t != null) openForm(t);
            } else if (a.startsWith("del:")) {
                String id = a.substring(4);
                if (custom.find(id) == null) {
                    status = "";
                } else if (!id.equals(sureDelete)) {
                    sureDelete = id;
                    status = "Press Delete again to remove it.";
                } else {
                    custom.remove(id);
                    progress.clear(id);
                    if (id.equals(xTest)) xTest = null;
                    sureDelete = null;
                    refresh();
                    status = "Removed.";
                }
            } else if (a.equals("tog:item")) {
                readForm(d);
                formSaveItem = !formSaveItem;
            } else if (a.equals("tog:place")) {
                readForm(d);
                formSavePlace = !formSavePlace;
            } else if (a.equals("save")) {
                readForm(d);
                saveForm(ref, store);
            } else if (a.equals("formcancel")) {
                formOpen = false;
            } else if (a.startsWith("ok:")) {
                String id = a.substring(3);
                ChecklistProgress.Entry e = progress.get(id);
                if (e != null && ChecklistProgress.OK.equals(e.state)) {
                    progress.clear(id);
                    status = "Cleared. It's not done again.";
                } else {
                    progress.mark(id, ChecklistProgress.OK, now());
                    status = "Ticked. Saved.";
                }
                if (id.equals(xTest)) xTest = null;
            } else if (a.startsWith("bad:")) {
                String id = a.substring(4);
                ChecklistProgress.Entry e = progress.get(id);
                if (e != null && ChecklistProgress.BAD.equals(e.state)) {
                    progress.clear(id);
                    xTest = null;
                    status = "X cleared.";
                } else {
                    progress.mark(id, ChecklistProgress.BAD, now());
                    xTest = id;
                    writeReport(ref, store, id, List.of());
                    status = "X saved, with a report file. Pick what's wrong below, if you like.";
                }
            } else if (a.equals("note")) {
                if (xTest != null && progress.note(xTest, d.note, now())) {
                    writeReport(ref, store, xTest, progress.get(xTest).reasons);
                    status = progress.get(xTest).note == null ? "Your words are taken off the report." : "Your words are saved in the report.";
                }
            } else if (a.startsWith("reason:")) {
                String key = a.substring(7);
                ChecklistProgress.Entry e = xTest == null ? null : progress.get(xTest);
                if (e != null && ChecklistProgress.BAD.equals(e.state)) {
                    List<String> keys = new ArrayList<>(e.reasons);
                    if (keys.contains(key)) keys.remove(key);
                    else keys.add(key);
                    progress.reasons(xTest, keys, now());
                    writeReport(ref, store, xTest, keys);
                    status = "Reasons saved in the report.";
                }
            } else if (a.startsWith("give:")) {
                status = give(ref, store, data.test(a.substring(5)));
            } else if (a.startsWith("go:")) {
                status = go(ref, store, data.test(a.substring(3)));
            } else {
                return;
            }
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Testing Checklist: could not save");
            status = "Could not save the checklist. The log has why.";
        } catch (IllegalArgumentException e) {
            status = e.getMessage();
        }
        if (!was.equals("form")) com.skyislands.ui.OpenPages.stepped(this, was);   // Back never opens the form again
        redraw(ref, store);
    }

    private void openForm(ChecklistData.Test t) {
        formOpen = true;
        formEditing = t == null ? null : t.id;
        formName = t == null ? "" : t.name;
        formExpect = t == null ? "" : t.expect;
        formGroup = t == null ? (category == null ? "" : category) : t.category;
        formNewGroup = "";
        formSaveItem = t == null || t.give != null;
        formSavePlace = t == null || t.place != null;
        status = "";
    }

    private void readForm(Data d) {
        formName = d.name == null ? "" : d.name;
        formExpect = d.expect == null ? "" : d.expect;
        formGroup = d.group == null ? "" : d.group;
        formNewGroup = d.newGroup == null ? "" : d.newGroup;
    }

    /** Saves the form: a new test, or the changed one. Errors stay on the form, with what was typed. */
    private void saveForm(Ref<EntityStore> ref, Store<EntityStore> store) throws IOException {
        CustomTests.Input in = new CustomTests.Input();
        in.name = formName;
        in.expect = formExpect;
        in.group = formGroup;
        in.newGroup = formNewGroup;
        in.give = formSaveItem ? heldItemId(ref, store) : null;
        in.place = formSavePlace ? placeNow(store) : null;
        in.addedBy = player.getUsername();
        ChecklistData.Test saved = formEditing == null ? custom.add(in, now()) : custom.edit(formEditing, in);
        formOpen = false;
        formEditing = null;
        refresh();
        category = saved.category;
        status = "Saved: " + saved.name + ".";
    }

    /** Gives the test's items to the tester. Says which one didn't fit; an item that doesn't exist is never guessed. */
    private String give(Ref<EntityStore> ref, Store<EntityStore> store, ChecklistData.Test t) {
        if (t == null || t.gives().isEmpty()) return "";
        List<String> got = new ArrayList<>();
        for (ChecklistData.Give g : t.gives()) {
            if (IslandLicences.ITEM.equals(g.item())) return IslandLicences.forTester(player);   // a loose one is taken back
            try {
                if (Item.getAssetMap() != null && Item.getAssetMap().getAsset(g.item()) == null) {
                    return "The item " + g.item() + " isn't in the game. Tell Claude.";
                }
                var tx = Player.giveItem(new ItemStack(g.item(), g.amount()), ref, store);
                if (tx == null || !tx.succeeded()) {
                    return (got.isEmpty() ? "" : "Got " + String.join(", ", got) + ". ") + "Your inventory is full. Make room, then press Get it again.";
                }
                got.add(g.amount() > 1 ? g.item() + " x" + g.amount() : g.item());
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Testing Checklist: Get it failed for " + g.item());
                return "Could not give " + g.item() + ". The log has why.";
            }
        }
        return "Got " + String.join(", ", got) + ".";
    }

    /** "Take me there": runs the test's command, or teleports to its saved place in the same world. */
    private String go(Ref<EntityStore> ref, Store<EntityStore> store, ChecklistData.Test t) {
        if (t == null) return "";
        if (t.place != null) {
            World world = store.getExternalData().getWorld();
            if (world == null || t.place.world == null || !t.place.world.equals(world.getName())) {
                return "That place is in another world. Go there yourself, then try again.";
            }
            try {
                store.putComponent(ref, Teleport.getComponentType(),
                        Teleport.createForPlayer(world, new Transform(new Vector3d(t.place.x, t.place.y, t.place.z), new Rotation3f())));
                return "Took you to the saved place.";
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Testing Checklist: could not teleport for " + t.id);
                return "Could not take you there. The log has why.";
            }
        }
        if (t.go != null) {
            CommandManager.get().handleCommand(player, t.go);
            return "Ran /" + t.go + ".";
        }
        return "";
    }

    /** Writes the report of an X: what the game shows about the tester at that moment (no chat, no other players). */
    private void writeReport(Ref<EntityStore> ref, Store<EntityStore> store, String testId, List<String> reasons) {
        ChecklistData.Test t = data.test(testId);
        if (t == null) return;
        ChecklistReport.Snapshot s = new ChecklistReport.Snapshot();
        s.time = now();
        s.version = com.skyislands.SkyIslandsPlugin.VERSION;
        s.player = player.getUsername();
        s.reasons = new ArrayList<>(reasons.stream().map(k -> REASONS.getOrDefault(k, k)).toList());
        ChecklistProgress.Entry entry = progress.get(testId);
        s.note = entry == null ? null : entry.note;
        s.heldItem = heldItem(ref, store);
        s.position = position();
        s.lookedAt = lookedAt(ref, store);
        s.recentErrors = ErrorTail.recent();
        try {
            ChecklistReport.write(dataDir, t, s);
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Testing Checklist: could not write the report for " + testId);
            status = "Could not write the report file. The log has why.";
        }
    }

    /** The item in the hand as "id xN", or "nothing". */
    private String heldItem(Ref<EntityStore> ref, Store<EntityStore> store) {
        try {
            ItemStack s = InventoryComponent.getItemInHand(store, ref);
            if (s == null || s.isEmpty()) return "nothing";
            return s.getItemId() + " x" + s.getQuantity();
        } catch (RuntimeException | LinkageError e) {
            return "could not read";
        }
    }

    /** The item id in the hand, or null when there is none. */
    private String heldItemId(Ref<EntityStore> ref, Store<EntityStore> store) {
        try {
            ItemStack s = InventoryComponent.getItemInHand(store, ref);
            return s == null || s.isEmpty() ? null : s.getItemId();
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    private String lookedAt(Ref<EntityStore> ref, Store<EntityStore> store) {
        try {
            Vector3i b = TargetUtil.getTargetBlock(ref, REACH, store);
            if (b == null) return "nothing within " + (int) REACH + " blocks";
            World world = store.getExternalData().getWorld();
            int id = PortalFrames.blockAt(world.getChunkStore(), b.x, b.y, b.z);
            BlockType type = id < 0 ? null : BlockType.getAssetMap().getAsset(id);
            return (type == null ? "a block that could not be read" : type.getId()) + " (" + b.x + " " + b.y + " " + b.z + ")";
        } catch (RuntimeException | LinkageError e) {
            return "could not read";
        }
    }

    private String position() {
        try {
            Vector3d p = player.getTransform().getPosition();
            return String.format(Locale.ROOT, "%.1f %.1f %.1f", p.x, p.y, p.z);
        } catch (RuntimeException | LinkageError e) {
            return "could not read";
        }
    }

    /** The place where the tester stands, in this world. Null when it can't be read. */
    private ChecklistData.Place placeNow(Store<EntityStore> store) {
        try {
            World world = store.getExternalData().getWorld();
            Vector3d p = player.getTransform().getPosition();
            ChecklistData.Place place = new ChecklistData.Place();
            place.world = world == null ? "" : world.getName();
            place.x = p.x;
            place.y = p.y;
            place.z = p.z;
            return place;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    private static String now() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }
}
