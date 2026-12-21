package com.skyislands.protect;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistry;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;

/**
 * Island partners (Sam, batch 10): two neighbouring islands whose owners both agreed share the strip of
 * open sky between their protected squares. Both owners and their build-trusted players may build there;
 * everyone else (except admins) may not, like anywhere outside a claim.
 * <p>
 * Neighbours: the two protected squares face each other side by side (their x or z ranges overlap) with at
 * most {@link #MAX_GAP} blocks of sky between them, and no other island's protected square in that strip.
 * The strip is the part of the gap where the two squares face each other, at every height.
 * <p>
 * Ending a partnership: whatever was built in the strip stays, but from then on only admins can change it
 * (it's open sky again). Requests expire after {@link #REQUEST_MS}.
 */
public final class Partners {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** Widest gap two protected squares may have and still partner up. */
    public static final int MAX_GAP = 400;
    public static final long REQUEST_MS = 120_000;

    /** A partnership between two islands (by id). */
    public record Pair(String a, String b, long since) {
        boolean has(String id) {
            return a.equals(id) || b.equals(id);
        }

        String other(String id) {
            return a.equals(id) ? b : a;
        }
    }

    /** A pending request from one owner (fromIsland) to another owner's island (toIsland). */
    public record Request(UUID from, String fromName, String fromIsland, String toIsland, long until) {
    }

    private static final List<Pair> PAIRS = new CopyOnWriteArrayList<>();
    /** target owner uuid -> (sender uuid -> request). */
    private static final Map<UUID, Map<UUID, Request>> REQUESTS = new ConcurrentHashMap<>();
    private static volatile IslandRegistry registry;
    private static Path file;

    private Partners() {
    }

    /** Call once at startup (before players join). Errors are logged; partnerships then start empty. */
    public static void load(@Nonnull Path dataDir, @Nonnull IslandRegistry reg) {
        registry = reg;
        file = dataDir.resolve("partners.json");
        PAIRS.clear();
        try {
            if (Files.exists(file)) {
                JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                if (root.has("pairs")) {
                    for (var e : root.getAsJsonArray("pairs")) {
                        JsonObject o = e.getAsJsonObject();
                        PAIRS.add(new Pair(o.get("a").getAsString(), o.get("b").getAsString(),
                                o.has("since") ? o.get("since").getAsLong() : 0L));
                    }
                }
            }
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read partners.json; no island partners loaded.");
        }
    }

    private static synchronized void save() {
        if (file == null) return;
        JsonObject root = new JsonObject();
        JsonArray arr = new JsonArray();
        for (Pair p : PAIRS) {
            JsonObject o = new JsonObject();
            o.addProperty("a", p.a());
            o.addProperty("b", p.b());
            o.addProperty("since", p.since());
            arr.add(o);
        }
        root.add("pairs", arr);
        String json = GSON.toJson(root);
        Thread t = new Thread(() -> {
            try {
                Files.createDirectories(file.getParent());
                Path tmp = file.resolveSibling("partners.json.tmp");
                Files.writeString(tmp, json, StandardCharsets.UTF_8);
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save partners.json");
            }
        }, "SkyIslands-partners-save");
        t.setDaemon(true);
        t.start();
    }

    // ------------------------------------------------------------------ geometry

    /** The shared strip between two islands' protected squares {minX, minZ, maxX, maxZ}, or null if not neighbours. */
    @Nullable
    public static int[] strip(@Nonnull IslandPlot a, @Nonnull IslandPlot b) {
        int[] p = IslandProtection.claimBounds(a), q = IslandProtection.claimBounds(b);
        int[] s = null;
        int ox0 = Math.max(p[0], q[0]), ox1 = Math.min(p[2], q[2]);
        int oz0 = Math.max(p[1], q[1]), oz1 = Math.min(p[3], q[3]);
        if (ox0 <= ox1) {
            if (p[3] < q[1]) s = new int[]{ox0, p[3] + 1, ox1, q[1] - 1};
            else if (q[3] < p[1]) s = new int[]{ox0, q[3] + 1, ox1, p[1] - 1};
        } else if (oz0 <= oz1) {
            if (p[2] < q[0]) s = new int[]{p[2] + 1, oz0, q[0] - 1, oz1};
            else if (q[2] < p[0]) s = new int[]{q[2] + 1, oz0, p[0] - 1, oz1};
        }
        if (s == null || s[0] > s[2] || s[1] > s[3]) return null;
        // the gap is the strip's width in the direction the two squares face each other
        int across = (ox0 <= ox1) ? s[3] - s[1] + 1 : s[2] - s[0] + 1;
        if (across > MAX_GAP) return null;
        IslandRegistry reg = registry;
        if (reg != null) {
            for (IslandPlot o : reg.allPlots()) {
                if (o.id().equals(a.id()) || o.id().equals(b.id())) continue;
                int[] c = IslandProtection.claimBounds(o);
                if (c[0] <= s[2] && c[2] >= s[0] && c[1] <= s[3] && c[3] >= s[1]) return null; // another island in between
            }
        }
        return s;
    }

    /** True if x, z is in a partner strip and the player may build on one of its two islands. */
    public static boolean canBuildInStrip(@Nonnull PlayerRef player, int x, int z) {
        Pair p = pairAt(x, z);
        if (p == null) return false;
        IslandRegistry reg = registry;
        if (reg == null) return false;
        IslandPlot a = reg.findById(p.a()).orElse(null), b = reg.findById(p.b()).orElse(null);
        return (a != null && IslandProtection.canBuild(player, a)) || (b != null && IslandProtection.canBuild(player, b));
    }

    /** The partnership whose strip holds x, z, or null. */
    @Nullable
    public static Pair pairAt(int x, int z) {
        IslandRegistry reg = registry;
        if (reg == null || PAIRS.isEmpty()) return null;
        for (Pair p : PAIRS) {
            IslandPlot a = reg.findById(p.a()).orElse(null), b = reg.findById(p.b()).orElse(null);
            if (a == null || b == null) continue;
            int[] s = strip(a, b);
            if (s != null && x >= s[0] && x <= s[2] && z >= s[1] && z <= s[3]) return p;
        }
        return null;
    }

    // ------------------------------------------------------------------ partnerships and requests

    public static boolean arePartners(@Nonnull String islandA, @Nonnull String islandB) {
        for (Pair p : PAIRS) if (p.has(islandA) && p.has(islandB)) return true;
        return false;
    }

    @Nonnull
    public static List<String> partnersOf(@Nonnull String islandId) {
        List<String> out = new ArrayList<>();
        for (Pair p : PAIRS) if (p.has(islandId)) out.add(p.other(islandId));
        return out;
    }

    public static void add(@Nonnull String a, @Nonnull String b) {
        if (arePartners(a, b)) return;
        PAIRS.add(new Pair(a, b, System.currentTimeMillis()));
        save();
        // batch 11: Good Neighbour for both owners (a and b are island ids)
        for (String id : new String[]{a, b}) {
            IslandRegistry r = registry;
            if (r == null) continue;
            r.allPlots().stream().filter(p -> p.id().equals(id)).findFirst().ifPresent(p ->
                    com.skyislands.social.Achievements.grant(p.ownerUuid(), com.skyislands.social.Achievements.GOOD_NEIGHBOUR));
        }
    }

    public static boolean remove(@Nonnull String a, @Nonnull String b) {
        boolean removed = PAIRS.removeIf(p -> p.has(a) && p.has(b));
        if (removed) save();
        return removed;
    }

    /** Forget an island (deleted). */
    public static void forgetIsland(@Nonnull String id) {
        if (PAIRS.removeIf(p -> p.has(id))) save();
    }

    public static void putRequest(@Nonnull UUID target, @Nonnull Request r) {
        REQUESTS.computeIfAbsent(target, k -> new ConcurrentHashMap<>()).put(r.from(), r);
    }

    /** Pending, unexpired requests to this owner, oldest first. */
    @Nonnull
    public static List<Request> requestsTo(@Nonnull UUID target) {
        Map<UUID, Request> m = REQUESTS.get(target);
        if (m == null) return List.of();
        long now = System.currentTimeMillis();
        m.values().removeIf(r -> r.until() < now);
        return m.values().stream().sorted((x, y) -> Long.compare(x.until(), y.until())).toList();
    }

    @Nullable
    public static Request takeRequest(@Nonnull UUID target, @Nullable String fromName) {
        List<Request> list = requestsTo(target);
        Request pick = null;
        for (Request r : list) {
            if (fromName == null || r.fromName().equalsIgnoreCase(fromName)) {
                pick = r;
                break;
            }
        }
        if (pick != null) REQUESTS.get(target).remove(pick.from());
        return pick;
    }
}
