package com.skyislands.moderation;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistry;
import com.skyislands.portals.PortalFrames;
import com.skyislands.protect.IslandProtection;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Who broke or placed what on each island: a rolling log per island (last {@link #KEEP_DAYS} days, at
 * most {@link #MAX_PER_ISLAND} edits), kept in memory and in plugin-folder/grief-log/&lt;island&gt;.log
 * (one tab-separated line per edit, written in the background). Used by /island log and
 * /iadmin rollback.
 *
 * <p>Every entry keeps the block before and after the edit, so a rollback puts back "before" only
 * where the block is still "after" (nobody changed it since).
 *
 * <p>The break/place systems ({@link ModerationSystems}) don't trust event order: they note the block
 * at event time and re-read it a moment later on the world thread. Only real changes are logged, so a
 * break or place that protection (or anything else) cancelled never shows up.
 */
public final class GriefLog {

    public static final int KEEP_DAYS = 7;
    public static final int MAX_PER_ISLAND = 5000;
    public static final String AIR = "air";
    private static final long KEEP_MS = KEEP_DAYS * 86_400_000L;
    /** Rollback work per world-thread step, and the pause between steps. */
    private static final int ROLLBACK_STEP = 40;
    private static final long ROLLBACK_PAUSE_MS = 100;
    private static final int ROLLBACK_MAX = 20_000;

    /** One edit. before/after are block names ("air" for empty). */
    public record Entry(long time, String uuid, String name, String action, String before, String after,
                        int x, int y, int z, String world, int turn) {
        /** Pull #21: turn = how the block before the edit was turned (0 = its default way; also for older lines). */
        /** "broke Wood_Oak_Planks" / "placed Rock_Stone". */
        public String describe() {
            return switch (action) {
                case "break" -> "broke " + before;
                case "place" -> "placed " + after;
                default -> action + " " + (AIR.equals(after) ? before : after);
            };
        }
    }

    private static Path dir;
    private static IslandProtection protection;
    private static final Map<String, Deque<Entry>> LOGS = new ConcurrentHashMap<>();
    /** Lines in each island's file (to know when to compact it). */
    private static final Map<String, Integer> FILE_LINES = new ConcurrentHashMap<>();
    /** uuid -> latest name, and lower-case name -> uuid, from the log. */
    private static final Map<String, String> NAMES = new ConcurrentHashMap<>();
    private static final Map<String, String> BY_NAME = new ConcurrentHashMap<>();

    /** Edits waiting for their after-check on the world thread. */
    private record Pending(World world, String islandId, Entry entry, int beforeId) {
    }

    private static final ConcurrentLinkedQueue<Pending> PENDING = new ConcurrentLinkedQueue<>();
    private static ScheduledExecutorService ticker;

    private GriefLog() {
    }

    // ------------------------------------------------------------------ setup

    static synchronized void install(@Nonnull Path dataDir, @Nonnull IslandRegistry registry) {
        ChestSnapshots.load(dataDir.resolve("grief-log").resolve("chests.json"));
        dir = dataDir.resolve("grief-log");
        protection = new IslandProtection(registry);
        LOGS.clear();
        FILE_LINES.clear();
        loadAll();
        if (ticker == null) {
            ticker = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "SkyIslands-GriefLog");
                t.setDaemon(true);
                return t;
            });
            ticker.scheduleWithFixedDelay(GriefLog::flushPending, 1000, 250, TimeUnit.MILLISECONDS);
            ticker.scheduleWithFixedDelay(GriefLog::compactAll, 1, 1, TimeUnit.HOURS);
        }
    }

    static synchronized void stop() {
        if (ticker != null) {
            ticker.shutdownNow();
            ticker = null;
        }
    }

    private static void loadAll() {
        if (!Files.isDirectory(dir)) return;
        long cutoff = System.currentTimeMillis() - KEEP_MS;
        int total = 0;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.log")) {
            for (Path f : ds) {
                String id = null;
                Deque<Entry> q = new ArrayDeque<>();
                int lines = 0;
                for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                    lines++;
                    if (line.startsWith("#island\t")) {
                        id = line.substring(8).trim();
                        continue;
                    }
                    Entry e = parse(line);
                    if (e == null || e.time() < cutoff) continue;
                    q.addLast(e);
                    while (q.size() > MAX_PER_ISLAND) q.pollFirst();
                }
                if (id == null) {
                    String n = f.getFileName().toString();
                    id = n.substring(0, n.length() - 4);
                }
                for (Entry e : q) rememberName(e.uuid(), e.name());
                LOGS.put(id, q);
                FILE_LINES.put(id, lines);
                total += q.size();
                if (lines > q.size() + 1) rewrite(id); // drop old lines
            }
        } catch (IOException | RuntimeException e) {
            ModIO.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read the grief log; starting where it stopped.");
        }
        ModIO.LOG.at(Level.INFO).log("[SkyIslands] Grief log: " + total + " edit(s) on " + LOGS.size() + " island(s), last "
                + KEEP_DAYS + " days.");
    }

    @Nullable
    private static Entry parse(String line) {
        String[] p = line.split("\t", -1);
        if (p.length < 10) return null;
        int turn = 0;
        if (p.length > 10) {   // since Pull #21
            try {
                turn = Integer.parseInt(p[10].trim());
            } catch (NumberFormatException ignored) {
                // default way
            }
        }
        try {
            return new Entry(Long.parseLong(p[0]), p[1], p[2], p[3], p[4], p[5],
                    Integer.parseInt(p[6]), Integer.parseInt(p[7]), Integer.parseInt(p[8]), p[9], turn);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String clean(@Nullable String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    private static String line(Entry e) {
        return e.time() + "\t" + clean(e.uuid()) + "\t" + clean(e.name()) + "\t" + clean(e.action()) + "\t"
                + clean(e.before()) + "\t" + clean(e.after()) + "\t" + e.x() + "\t" + e.y() + "\t" + e.z() + "\t"
                + clean(e.world()) + "\t" + e.turn();
    }

    private static Path fileFor(String islandId) {
        return dir.resolve(islandId.replaceAll("[^A-Za-z0-9_.-]", "_") + ".log");
    }

    private static void rememberName(String uuid, String name) {
        if (uuid == null || uuid.isEmpty() || name == null || name.isEmpty()) return;
        String old = NAMES.put(uuid, name);
        if (old != null && !old.equalsIgnoreCase(name)) BY_NAME.remove(old.toLowerCase(java.util.Locale.ROOT), uuid);
        BY_NAME.put(name.toLowerCase(java.util.Locale.ROOT), uuid);
    }

    // ------------------------------------------------------------------ recording

    /**
     * Records an edit by a player at a block (looked up to its island; ignored in open sky). For
     * "break", blockId is the block that was broken (it becomes air); for "place", the block that was
     * placed (on air). Prefer {@link #record(PlayerRef, String, String, String, int, int, int)} for a
     * place when the replaced block is known (grass, water...), so a rollback can put it back.
     */
    public static void record(@Nonnull PlayerRef player, @Nonnull String action, @Nonnull String blockId,
                              int x, int y, int z) {
        boolean place = "place".equals(action);
        add(player, action, place ? AIR : blockId, place ? blockId : AIR, x, y, z);
    }

    /**
     * Same, with the block that was there before the edit. For "place": blockId = placed block,
     * previousBlockId = what it replaced. For "break": blockId = previousBlockId = the broken block.
     */
    public static void record(@Nonnull PlayerRef player, @Nonnull String action, @Nonnull String blockId,
                              @Nonnull String previousBlockId, int x, int y, int z) {
        add(player, action, previousBlockId, "place".equals(action) ? blockId : AIR, x, y, z);
    }

    private static void add(PlayerRef player, String action, String before, String after, int x, int y, int z) {
        if (protection == null) return;
        IslandPlot plot = protection.plotAt(x, z);
        if (plot == null) return;
        String world = "";
        try {
            World w = Universe.get().getWorld(player.getWorldUuid());
            if (w != null) world = w.getName();
        } catch (RuntimeException ignored) {
            // unknown world: rollback then only tries the current sky world
        }
        add(plot.id(), new Entry(System.currentTimeMillis(), player.getUuid().toString(), player.getUsername(),
                action, before, after, x, y, z, world, 0));
    }

    /**
     * Called by the systems on the world thread at event time: notes the block now and checks again a
     * moment later; logs only if it really changed.
     */
    static void noteEdit(@Nonnull World world, @Nonnull PlayerRef player, @Nonnull String action, int x, int y, int z) {
        if (protection == null) return;
        IslandPlot plot = protection.plotAt(x, z);
        if (plot == null) return;
        int beforeId = PortalFrames.blockAt(world.getChunkStore(), x, y, z);
        if (beforeId < 0) return;
        Entry e = new Entry(System.currentTimeMillis(), player.getUuid().toString(), player.getUsername(), action,
                nameOf(beforeId), "", x, y, z, world.getName(),
                beforeId == 0 ? 0 : PortalFrames.rotationAt(world.getChunkStore(), x, y, z));
        // batch 11: a container about to be broken: keep what's inside, so a rollback can put it back
        try {
            if (com.skyislands.market.ChestAccess.isContainerAt(world, x, y, z)) {
                var box = com.skyislands.market.ChestAccess.container(world, x, y, z);
                java.util.Map<String, Integer> items = box == null ? null : com.skyislands.market.ChestAccess.contents(box);
                if (items != null && !items.isEmpty()) ChestSnapshots.put(world.getName(), x, y, z, e.time(), items);
            }
        } catch (RuntimeException | LinkageError ex) {
            ModIO.LOG.at(Level.FINE).withCause(ex).log("[SkyIslands] Chest snapshot failed");
        }
        PENDING.add(new Pending(world, plot.id(), e, beforeId));
    }

    private static void flushPending() {
        try {
            if (PENDING.isEmpty()) return;
            Map<World, List<Pending>> byWorld = new HashMap<>();
            Pending p;
            int n = 0;
            while (n++ < 2000 && (p = PENDING.poll()) != null) {
                byWorld.computeIfAbsent(p.world(), k -> new ArrayList<>()).add(p);
            }
            byWorld.forEach((world, list) -> world.execute(() -> {
                for (Pending q : list) {
                    try {
                        Entry e = q.entry();
                        int after = PortalFrames.blockAt(world.getChunkStore(), e.x(), e.y(), e.z());
                        if (after < 0 || after == q.beforeId()) continue; // cancelled, or nothing changed
                        add(q.islandId(), new Entry(e.time(), e.uuid(), e.name(), e.action(), e.before(), nameOf(after),
                                e.x(), e.y(), e.z(), e.world(), e.turn()));
                    } catch (RuntimeException ex) {
                        ModIO.LOG.at(Level.FINE).withCause(ex).log("[SkyIslands] Grief log check failed");
                    }
                }
            }));
        } catch (RuntimeException e) {
            ModIO.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Grief log flush failed");
        }
    }

    private static void add(String islandId, Entry e) {
        com.skyislands.cards.Cards.blockChanged(islandId);   // Pull #60
        rememberName(e.uuid(), e.name());
        Deque<Entry> q = LOGS.computeIfAbsent(islandId, k -> new ArrayDeque<>());
        boolean newFile;
        synchronized (q) {
            q.addLast(e);
            long cutoff = e.time() - KEEP_MS;
            while (!q.isEmpty() && (q.size() > MAX_PER_ISLAND || q.peekFirst().time() < cutoff)) q.pollFirst();
        }
        int lines = FILE_LINES.merge(islandId, 1, Integer::sum);
        newFile = lines == 1;
        if (dir == null) return;
        if (newFile) {
            FILE_LINES.merge(islandId, 1, Integer::sum);
            ModIO.appendLinesAsync(fileFor(islandId), List.of("#island\t" + islandId, line(e)));
        } else if (lines > MAX_PER_ISLAND + MAX_PER_ISLAND / 4) {
            rewrite(islandId);
        } else {
            ModIO.appendLinesAsync(fileFor(islandId), List.of(line(e)));
        }
    }

    /** Rewrites an island's file from memory (drops old lines). Writing happens in the background. */
    private static void rewrite(String islandId) {
        Deque<Entry> q = LOGS.get(islandId);
        if (q == null || dir == null) return;
        List<String> lines = new ArrayList<>();
        lines.add("#island\t" + islandId);
        synchronized (q) {
            for (Entry e : q) lines.add(line(e));
        }
        FILE_LINES.put(islandId, lines.size());
        Path f = fileFor(islandId);
        String text = String.join("\n", lines) + "\n";
        ModIO.async(() -> ModIO.writeAtomic(f, text));
    }

    private static void compactAll() {
        try {
            long cutoff = System.currentTimeMillis() - KEEP_MS;
            for (String id : List.copyOf(LOGS.keySet())) {
                Deque<Entry> q = LOGS.get(id);
                if (q == null) continue;
                boolean dropped = false;
                synchronized (q) {
                    while (!q.isEmpty() && q.peekFirst().time() < cutoff) {
                        q.pollFirst();
                        dropped = true;
                    }
                }
                if (dropped) rewrite(id);
            }
        } catch (RuntimeException e) {
            ModIO.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Grief log compaction failed");
        }
    }

    // ------------------------------------------------------------------ block names

    @Nonnull
    static String nameOf(int id) {
        if (id == 0) return AIR;
        try {
            BlockType t = BlockType.getAssetMap().getAsset(id);
            if (t != null && t.getId() != null) return t.getId();
        } catch (RuntimeException ignored) {
            // fall through
        }
        return "#" + id;
    }

    /** Block id for a logged name, or -1 if this server doesn't know it. */
    static int idOf(@Nonnull String name) {
        if (AIR.equals(name)) return 0;
        if (name.startsWith("#")) {
            try {
                return Integer.parseInt(name.substring(1));
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        try {
            var map = BlockType.getAssetMap();
            return map == null ? -1 : map.getIndexOrDefault(name, -1);
        } catch (RuntimeException e) {
            return -1;
        }
    }

    // ------------------------------------------------------------------ queries

    /** Newest first. */
    @Nonnull
    public static List<Entry> forIsland(@Nonnull String islandId) {
        Deque<Entry> q = LOGS.get(islandId);
        if (q == null) return List.of();
        List<Entry> out;
        synchronized (q) {
            out = new ArrayList<>(q);
        }
        java.util.Collections.reverse(out);
        return out;
    }

    /** uuid of a player seen in the log by name, or null. */
    @Nullable
    public static String uuidByName(@Nonnull String name) {
        return BY_NAME.get(name.toLowerCase(java.util.Locale.ROOT));
    }

    @Nullable
    public static String nameOfPlayer(@Nonnull String uuid) {
        return NAMES.get(uuid);
    }

    /** This player's edits since the given time, on every island, newest first. */
    @Nonnull
    static List<Entry> editsBy(@Nonnull String uuid, long since) {
        List<Entry> out = new ArrayList<>();
        for (Deque<Entry> q : LOGS.values()) {
            synchronized (q) {
                Iterator<Entry> it = q.descendingIterator();
                while (it.hasNext()) {
                    Entry e = it.next();
                    if (e.time() < since) break;
                    if (e.uuid().equals(uuid)) out.add(e);
                }
            }
        }
        out.sort((a, b) -> Long.compare(b.time(), a.time()));
        return out;
    }

    // ------------------------------------------------------------------ rollback

    /**
     * Puts back this player's edits from the last {@code minutes} minutes, newest first, where the block
     * is still what they left. Runs on the sky world's thread in small steps; {@code report} gets
     * progress lines (called from background threads). Since batch 11 a broken container gets its items
     * back (ChestSnapshots); since Pull #21 blocks come back turned the way they were (edits logged since then).
     */
    static void rollback(@Nonnull String uuid, int minutes, @Nonnull Consumer<String> report) {
        World world = IslandService.currentSkyWorld();
        if (world == null) {
            report.accept("The sky world isn't loaded.");
            return;
        }
        List<Entry> all = editsBy(uuid, System.currentTimeMillis() - minutes * 60_000L);
        List<Entry> todo = new ArrayList<>();
        for (Entry e : all) {
            if (e.world().isEmpty() || e.world().equals(world.getName())) todo.add(e);
            if (todo.size() >= ROLLBACK_MAX) break;
        }
        if (todo.isEmpty()) {
            report.accept("No logged edits by that player in the last " + minutes + " minute(s).");
            return;
        }
        report.accept("Rolling back " + todo.size() + " edit(s)...");
        ScheduledExecutorService t = ticker;
        if (t == null) {
            report.accept("The grief log isn't running.");
            return;
        }
        int[] counts = new int[4]; // restored, changed since, unloaded, unknown block
        List<Entry> retry = new ArrayList<>();
        Runnable[] step = new Runnable[1];
        int[] index = {0};
        boolean[] retrying = {false};
        step[0] = () -> world.execute(() -> {
            List<Entry> list = retrying[0] ? retry : todo;
            int end = Math.min(list.size(), index[0] + ROLLBACK_STEP);
            List<Entry> again = new ArrayList<>();
            for (int i = index[0]; i < end; i++) {
                Entry e = list.get(i);
                try {
                    int after = idOf(e.after());
                    int before = idOf(e.before());
                    if (after < 0 || before < 0) {
                        counts[3]++;
                        continue;
                    }
                    var cs = world.getChunkStore();
                    int cur = PortalFrames.blockAt(cs, e.x(), e.y(), e.z());
                    if (cur < 0) {
                        if (retrying[0]) {
                            counts[2]++;
                        } else {
                            PortalFrames.ensureLoaded(cs, e.x(), e.y(), e.z(), e.x(), e.y(), e.z());
                            again.add(e);
                        }
                        continue;
                    }
                    if (cur != after) {
                        counts[1]++;
                        continue;
                    }
                    if (PortalFrames.setAtIndex(cs, e.x(), e.y(), e.z(), before, e.turn())) {
                        counts[0]++;
                        // batch 11: a container that was broken gets its items back (a moment later, once it exists)
                        var items = ChestSnapshots.take(world.getName(), e.x(), e.y(), e.z(), e.time());
                        if (items != null) t.schedule(() -> world.execute(() ->
                                ChestSnapshots.refill(world, e.x(), e.y(), e.z(), items)), 500, TimeUnit.MILLISECONDS);
                    } else {
                        counts[2]++;
                    }
                } catch (RuntimeException ex) {
                    counts[3]++;
                }
            }
            index[0] = end;
            synchronized (retry) {
                if (!retrying[0]) retry.addAll(again);
            }
            if (index[0] < list.size()) {
                t.schedule(step[0], ROLLBACK_PAUSE_MS, TimeUnit.MILLISECONDS);
            } else if (!retrying[0] && !retry.isEmpty()) {
                retrying[0] = true;
                index[0] = 0;
                t.schedule(step[0], 3, TimeUnit.SECONDS); // give unloaded chunks time to load
            } else {
                report.accept("Rollback done: " + counts[0] + " block(s) put back, " + counts[1]
                        + " skipped (changed since)" + (counts[2] > 0 ? ", " + counts[2] + " not loaded" : "")
                        + (counts[3] > 0 ? ", " + counts[3] + " unknown block(s)" : "") + ".");
                ModIO.LOG.at(Level.INFO).log("[SkyIslands] Rollback of " + uuid + " (" + minutes + " min): "
                        + counts[0] + " restored, " + counts[1] + " changed since, " + counts[2] + " unloaded, "
                        + counts[3] + " unknown.");
            }
        });
        t.schedule(step[0], 0, TimeUnit.MILLISECONDS);
    }
}
