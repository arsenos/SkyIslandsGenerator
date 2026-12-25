package com.skyislands.checklist;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import org.joml.Vector3d;
import org.joml.Vector3i;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;

import javax.annotation.Nonnull;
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
 * The Testing Checklist (/testlist, admins only): the tests of testing-checklist.json, with OK, X, "Get it" and
 * "Take me there". An X saves the test and the picked reasons, and writes the report file (see ChecklistReport).
 * English only: a staff tool.
 */
public final class ChecklistPage extends InteractiveCustomUIPage<ChecklistPage.Data> {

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

    /** What the client sends back. */
    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        String action;

        public Data() {
        }
    }

    private final PlayerRef player;
    private final Path dataDir;
    private final ChecklistData data;
    private final ChecklistProgress progress;
    private String category;
    private boolean onlyLeft;
    /** The test whose X is open, so its reasons can be picked. */
    private String xTest;
    private String status = "";

    private ChecklistPage(PlayerRef player, Path dataDir, ChecklistData data, ChecklistProgress progress) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
        this.dataDir = dataDir;
        this.data = data;
        this.progress = progress;
        if (!data.categories().isEmpty()) this.category = data.categories().get(0).id;
    }

    /** World thread. Opens the checklist for this player. */
    public static void open(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
                            @Nonnull Path dataDir, @Nonnull ChecklistData data, @Nonnull ChecklistProgress progress) {
        try {
            Player p = store.getComponent(ref, Player.getComponentType());
            if (p == null) return;
            p.getPageManager().openCustomPage(ref, store, new ChecklistPage(player, dataDir, data, progress));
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
        fill(cmd, events);
    }

    // ------------------------------------------------------------------ drawing

    private void fill(UICommandBuilder cmd, UIEventBuilder events) {
        List<String> all = data.tests().stream().map(t -> t.id).toList();
        int[] c = progress.counts(all);
        cmd.set("#Count.Text", c[0] + " good, " + c[1] + " with an X, " + c[2] + " left");
        cmd.set("#OnlyLeft.Text", onlyLeft ? "Show all" : "Only what's left");
        bind(events, "#OnlyLeft", "only");
        bind(events, "#Close", "close");
        cmd.set("#StatusText.Text", status);

        // Left column: one button per group, with its progress.
        cmd.clear("#Cats");
        List<ChecklistData.Category> cats = data.categories();
        for (int i = 0; i < cats.size(); i++) {
            ChecklistData.Category cat = cats.get(i);
            List<ChecklistData.Test> tests = data.inCategory(cat.id);
            List<String> ids = tests.stream().map(t -> t.id).toList();
            int[] k = progress.counts(ids);
            String row = "#Cats[" + i + "] #Cat";
            cmd.append("#Cats", CAT_UI);
            cmd.set(row + ".Text", (k[1] > 0 ? "X  " : "") + cat.title + "  (" + k[0] + " of " + tests.size()
                    + (k[1] > 0 ? ", " + k[1] + " X" : "") + ")");
            bind(events, row, "cat:" + cat.id);
        }

        // Right column: the tests of the chosen group.
        ChecklistData.Category current = categoryOf(category);
        cmd.set("#CatTitle.Text", current == null ? "" : current.title);
        cmd.clear("#Rows");
        List<ChecklistData.Test> shown = current == null ? List.of() : data.inCategory(current.id);
        int n = 0;
        for (ChecklistData.Test t : shown) {
            ChecklistProgress.Entry e = progress.get(t.id);
            String state = e == null ? null : e.state;
            if (onlyLeft && ChecklistProgress.OK.equals(state)) continue;
            String row = "#Rows[" + n + "]";
            cmd.append("#Rows", ROW_UI);
            cmd.set(row + " #Mark.Text", ChecklistProgress.OK.equals(state) ? "OK" : ChecklistProgress.BAD.equals(state) ? "X" : "");
            cmd.set(row + " #Name.Text", t.name + "   (pull #" + t.pull + ", " + t.version + ")");
            cmd.set(row + " #Expect.Text", t.expect + (t.guess ? "  Claude couldn't check this in Hytale's files, so it's more likely to fail." : ""));
            bind(events, row + " #Tick", "ok:" + t.id);
            bind(events, row + " #Bad", "bad:" + t.id);
            cmd.set(row + " #Give.Visible", t.give != null);
            if (t.give != null) bind(events, row + " #Give", "give:" + t.id);
            cmd.set(row + " #Go.Visible", t.go != null);
            if (t.go != null) bind(events, row + " #Go", "go:" + t.id);
            n++;
        }
        if (n == 0) {
            cmd.set("#CatTitle.Text", (current == null ? "" : current.title) + (onlyLeft ? "  (all done here)" : ""));
        }

        // The reasons, after an X.
        ChecklistProgress.Entry x = xTest == null ? null : progress.get(xTest);
        boolean open = x != null && ChecklistProgress.BAD.equals(x.state);
        cmd.set("#Reasons.Visible", open);
        if (open) {
            ChecklistData.Test t = data.test(xTest);
            cmd.set("#ReasonsTitle.Text", "What's wrong with it?  (" + (t == null ? xTest : t.name) + ")");
            int i = 1;
            for (Map.Entry<String, String> r : REASONS.entrySet()) {
                boolean picked = x.reasons.contains(r.getKey());
                cmd.set("#R" + i + ".Text", (picked ? "> " : "") + r.getValue());
                bind(events, "#R" + i, "reason:" + r.getKey());
                i++;
            }
        }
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
        String a = d.action == null ? "" : d.action;
        status = "";
        try {
            if (a.equals("close")) {
                close();
                return;
            } else if (a.equals("only")) {
                onlyLeft = !onlyLeft;
            } else if (a.startsWith("cat:")) {
                category = a.substring(4);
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
                ChecklistData.Test t = data.test(a.substring(3));
                if (t != null && t.go != null) {
                    CommandManager.get().handleCommand(player, t.go);
                    status = "Ran /" + t.go + ".";
                }
            } else {
                return;
            }
        } catch (java.io.IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Testing Checklist: could not save");
            status = "Could not save the checklist. The log has why.";
        }
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        fill(cmd, events);
        sendUpdate(cmd, events, false);
    }

    /** Gives one item to the tester (inventory full: says so, gives nothing). */
    private String give(Ref<EntityStore> ref, Store<EntityStore> store, ChecklistData.Test t) {
        if (t == null || t.give == null) return "";
        try {
            if (Item.getAssetMap() != null && Item.getAssetMap().getAsset(t.give) == null) {
                return "The item " + t.give + " isn't in the game. Tell Claude.";
            }
            var tx = Player.giveItem(new ItemStack(t.give, 1), ref, store);
            if (tx == null || !tx.succeeded()) return "Your inventory is full. Make room, then press Get it again.";
            return "Got " + t.give + ".";
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Testing Checklist: Get it failed for " + t.give);
            return "Could not give " + t.give + ". The log has why.";
        }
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
        s.heldItem = heldItem(ref, store);
        s.position = position();
        s.lookedAt = lookedAt(ref, store);
        s.recentErrors = ErrorTail.recent();
        try {
            ChecklistReport.write(dataDir, t, s);
        } catch (java.io.IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Testing Checklist: could not write the report for " + testId);
            status = "Could not write the report file. The log has why.";
        }
    }

    private String heldItem(Ref<EntityStore> ref, Store<EntityStore> store) {
        try {
            ItemStack s = InventoryComponent.getItemInHand(store, ref);
            if (s == null || s.isEmpty()) return "nothing";
            return s.getItemId() + " x" + s.getQuantity();
        } catch (RuntimeException | LinkageError e) {
            return "could not read";
        }
    }

    private String lookedAt(Ref<EntityStore> ref, Store<EntityStore> store) {
        try {
            Vector3i b = TargetUtil.getTargetBlock(ref, REACH, store);
            if (b == null) return "nothing within " + (int) REACH + " blocks";
            return "block " + b.x + " " + b.y + " " + b.z + " (the block's name is not read yet)";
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

    private static String now() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }
}
