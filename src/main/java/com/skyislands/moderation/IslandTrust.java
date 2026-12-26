package com.skyislands.moderation;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.skyislands.grid.IslandPlot;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Trust levels on an island (Sam, batch 10: "visit, build, and chest only").
 * <ul>
 *   <li><b>visit</b>: may come over with /island visit even when the owner has closed the island to
 *       visitors (/island permissions visits off). No other rights.</li>
 *   <li><b>build</b>: today's trust. Stored as before in the island's {@code trustedPlayers}
 *       (islands.json), so every player trusted before keeps build rights, and opens every chest.</li>
 *   <li><b>chest</b>: may open only the chests the owner picked for them, nothing else. Picked by the
 *       owner opening the chests after {@code /island trust <player> chest} (see {@link #startPicking}).</li>
 * </ul>
 * visit and chest players live in trust-levels.json, NOT in trustedPlayers, so code that only knows
 * trustedPlayers treats them as ordinary visitors (the safe default). A player has one level per island.
 */
public final class IslandTrust {

    public enum Level {
        VISIT("visit"), BUILD("build"), CHEST("chest");

        public final String key;

        Level(String key) {
            this.key = key;
        }

        /** visit | build | chest (also chests, containers). Null if unknown. */
        @Nullable
        public static Level parse(@Nullable String s) {
            if (s == null) return null;
            return switch (com.skyislands.command.FrenchCommands.word(s).trim().toLowerCase(java.util.Locale.ROOT)) {
                case "visit", "visitor", "friend" -> VISIT;
                case "build", "builder", "full" -> BUILD;
                case "chest", "chests", "container", "containers" -> CHEST;
                default -> null;
            };
        }
    }

    /** How long the owner has to open the chests they want to share after /island trust ... chest. */
    public static final long PICK_MS = 60_000;

    private static Path file;
    /** islandId -> (uuid -> name) of visit-level players. */
    private static final Map<String, Map<String, String>> VISIT = new ConcurrentHashMap<>();
    /** islandId -> (uuid -> name) of chest-level players. */
    private static final Map<String, Map<String, String>> CHEST_NAMES = new ConcurrentHashMap<>();
    /** islandId -> (uuid -> chest positions "x,y,z") of chest-level players. */
    private static final Map<String, Map<String, Set<String>>> CHESTS = new ConcurrentHashMap<>();

    /** Owner uuid -> an open "pick chests for this player" session. */
    private static final Map<UUID, Pick> PICKING = new ConcurrentHashMap<>();

    /** An owner picking chests for a chest-level player. */
    public record Pick(String islandId, String uuid, String name, long until) {
    }

    private IslandTrust() {
    }

    static synchronized void load(@Nonnull Path dataDir) {
        file = dataDir.resolve("trust-levels.json");
        VISIT.clear();
        CHEST_NAMES.clear();
        CHESTS.clear();
        JsonObject root = ModIO.readObject(file);
        if (root == null) return;
        if (root.has("visit") && root.get("visit").isJsonObject()) {
            for (var island : root.getAsJsonObject("visit").entrySet()) {
                if (!island.getValue().isJsonObject()) continue;
                Map<String, String> m = new ConcurrentHashMap<>();
                for (var e : island.getValue().getAsJsonObject().entrySet()) {
                    m.put(e.getKey(), e.getValue().isJsonPrimitive() ? e.getValue().getAsString() : "");
                }
                if (!m.isEmpty()) VISIT.put(island.getKey(), m);
            }
        }
        if (root.has("chest") && root.get("chest").isJsonObject()) {
            for (var island : root.getAsJsonObject("chest").entrySet()) {
                if (!island.getValue().isJsonObject()) continue;
                Map<String, String> names = new ConcurrentHashMap<>();
                Map<String, Set<String>> chests = new ConcurrentHashMap<>();
                for (var e : island.getValue().getAsJsonObject().entrySet()) {
                    if (!e.getValue().isJsonObject()) continue;
                    JsonObject o = e.getValue().getAsJsonObject();
                    names.put(e.getKey(), o.has("name") ? o.get("name").getAsString() : "");
                    Set<String> set = ConcurrentHashMap.newKeySet();
                    if (o.has("chests") && o.get("chests").isJsonArray()) {
                        for (var c : o.getAsJsonArray("chests")) set.add(c.getAsString());
                    }
                    chests.put(e.getKey(), set);
                }
                if (!names.isEmpty()) {
                    CHEST_NAMES.put(island.getKey(), names);
                    CHESTS.put(island.getKey(), chests);
                }
            }
        }
    }

    private static void save() {
        ModIO.saveJsonAsync(file, () -> {
            JsonObject root = new JsonObject();
            JsonObject visit = new JsonObject();
            VISIT.forEach((id, m) -> {
                if (m.isEmpty()) return;
                JsonObject o = new JsonObject();
                m.forEach(o::addProperty);
                visit.add(id, o);
            });
            root.add("visit", visit);
            JsonObject chest = new JsonObject();
            CHEST_NAMES.forEach((id, names) -> {
                if (names.isEmpty()) return;
                JsonObject island = new JsonObject();
                Map<String, Set<String>> chests = CHESTS.getOrDefault(id, Map.of());
                names.forEach((uuid, name) -> {
                    JsonObject p = new JsonObject();
                    p.addProperty("name", name);
                    JsonArray arr = new JsonArray();
                    chests.getOrDefault(uuid, Set.of()).stream().sorted().forEach(arr::add);
                    p.add("chests", arr);
                    island.add(uuid, p);
                });
                chest.add(id, island);
            });
            root.add("chest", chest);
            return root;
        });
    }

    // ------------------------------------------------------------------ checks (for protection)

    /** Owner or build-trusted. Server islands (Starter Lobby, trading island, ...) have no members. */
    public static boolean canBuild(@Nullable IslandPlot plot, @Nonnull String uuid) {
        if (plot == null || plot.isStarter()) return false;
        return plot.ownerUuid().equals(uuid) || plot.trustedPlayers().contains(uuid);
    }

    /** May open the chest at x, y, z: build-level (or owner), or a chest-level player given that chest. */
    public static boolean canUseChest(@Nullable IslandPlot plot, @Nonnull String uuid, int x, int y, int z) {
        if (canBuild(plot, uuid)) return true;
        if (plot == null || plot.isStarter()) return false;
        Map<String, Set<String>> m = CHESTS.get(plot.id());
        Set<String> set = m == null ? null : m.get(uuid);
        return set != null && set.contains(key(x, y, z));
    }

    /** Build-level or above may open every container. Kept for callers of the first version. */
    public static boolean canUseContainers(@Nullable IslandPlot plot, @Nonnull String uuid) {
        return canBuild(plot, uuid);
    }

    /** May visit even when the island is closed to visitors: any trust level. */
    public static boolean canVisitClosed(@Nullable IslandPlot plot, @Nonnull String uuid) {
        if (canBuild(plot, uuid)) return true;
        if (plot == null) return false;
        Map<String, String> v = VISIT.get(plot.id());
        Map<String, String> c = CHEST_NAMES.get(plot.id());
        return (v != null && v.containsKey(uuid)) || (c != null && c.containsKey(uuid));
    }

    /** The player's level on this island, or null if they're only a visitor (the owner counts as BUILD). */
    @Nullable
    public static Level levelOf(@Nonnull IslandPlot plot, @Nonnull String uuid) {
        if (canBuild(plot, uuid)) return Level.BUILD;
        Map<String, String> c = CHEST_NAMES.get(plot.id());
        if (c != null && c.containsKey(uuid)) return Level.CHEST;
        Map<String, String> v = VISIT.get(plot.id());
        return v != null && v.containsKey(uuid) ? Level.VISIT : null;
    }

    // ------------------------------------------------------------------ changes

    public static void addVisit(@Nonnull String islandId, @Nonnull String uuid, @Nonnull String name) {
        removeChestPlayer(islandId, uuid);
        VISIT.computeIfAbsent(islandId, k -> new ConcurrentHashMap<>()).put(uuid, name);
        save();
    }

    /** Makes them a chest-level player (keeping chests already given). */
    public static void addChestPlayer(@Nonnull String islandId, @Nonnull String uuid, @Nonnull String name) {
        Map<String, String> v = VISIT.get(islandId);
        if (v != null) v.remove(uuid);
        CHEST_NAMES.computeIfAbsent(islandId, k -> new ConcurrentHashMap<>()).put(uuid, name);
        CHESTS.computeIfAbsent(islandId, k -> new ConcurrentHashMap<>()).computeIfAbsent(uuid, k -> ConcurrentHashMap.newKeySet());
        save();
    }

    /** Pull #47: gives this chest ({@code on}) or takes it; nothing happens when it is so already. */
    public static void setChest(@Nonnull String islandId, @Nonnull String uuid, int x, int y, int z, boolean on) {
        if (chestsOf(islandId, uuid).contains(key(x, y, z)) != on) toggleChest(islandId, uuid, x, y, z);
    }

    /** Gives or takes one chest; returns true if the player can now open it. */
    public static boolean toggleChest(@Nonnull String islandId, @Nonnull String uuid, int x, int y, int z) {
        Set<String> set = CHESTS.computeIfAbsent(islandId, k -> new ConcurrentHashMap<>())
                .computeIfAbsent(uuid, k -> ConcurrentHashMap.newKeySet());
        String k = key(x, y, z);
        boolean now;
        if (set.contains(k)) {
            set.remove(k);
            now = false;
        } else {
            set.add(k);
            now = true;
        }
        save();
        return now;
    }

    /** Removes any visit/chest level. Returns true if they had one. */
    public static boolean removeContainers(@Nonnull String islandId, @Nonnull String uuid) {
        boolean had = false;
        Map<String, String> v = VISIT.get(islandId);
        if (v != null && v.remove(uuid) != null) had = true;
        if (removeChestPlayer(islandId, uuid)) had = true;
        if (had) save();
        return had;
    }

    private static boolean removeChestPlayer(String islandId, String uuid) {
        Map<String, String> n = CHEST_NAMES.get(islandId);
        boolean had = n != null && n.remove(uuid) != null;
        Map<String, Set<String>> c = CHESTS.get(islandId);
        if (c != null) c.remove(uuid);
        return had;
    }

    /** Forget everything about an island (after it was deleted). */
    public static void forgetIsland(@Nonnull String islandId) {
        boolean a = VISIT.remove(islandId) != null;
        boolean b = CHEST_NAMES.remove(islandId) != null;
        CHESTS.remove(islandId);
        if (a || b) save();
    }

    /** uuid -> name of the visit- and chest-level players, sorted by name. */
    @Nonnull
    public static Map<String, String> containers(@Nonnull String islandId) {
        Map<String, String> all = new java.util.HashMap<>();
        all.putAll(VISIT.getOrDefault(islandId, Map.of()));
        all.putAll(CHEST_NAMES.getOrDefault(islandId, Map.of()));
        Map<String, String> out = new LinkedHashMap<>();
        all.entrySet().stream().sorted(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER))
                .forEach(e -> out.put(e.getKey(), e.getValue()));
        return out;
    }

    @Nonnull
    public static Map<String, String> visitPlayers(@Nonnull String islandId) {
        return new LinkedHashMap<>(VISIT.getOrDefault(islandId, Map.of()));
    }

    @Nonnull
    public static Map<String, String> chestPlayers(@Nonnull String islandId) {
        return new LinkedHashMap<>(CHEST_NAMES.getOrDefault(islandId, Map.of()));
    }

    /** Chest positions ("x,y,z") given to this chest-level player. */
    @Nonnull
    public static java.util.List<String> chestsOf(@Nonnull String islandId, @Nonnull String uuid) {
        return CHESTS.getOrDefault(islandId, Map.of()).getOrDefault(uuid, Set.of()).stream().sorted().toList();
    }

    /** UUID of a visit/chest-level player of this island by name (case-insensitive), or null. */
    @Nullable
    public static String findContainersUuidByName(@Nonnull String islandId, @Nonnull String name) {
        for (var e : containers(islandId).entrySet()) if (e.getValue().equalsIgnoreCase(name)) return e.getKey();
        return null;
    }

    // ------------------------------------------------------------------ picking chests

    /** The owner opens chests on their island for the next minute; each one opened is given/taken. */
    public static void startPicking(@Nonnull UUID owner, @Nonnull String islandId, @Nonnull String uuid, @Nonnull String name) {
        PICKING.put(owner, new Pick(islandId, uuid, name, System.currentTimeMillis() + PICK_MS));
    }

    /** The owner's open picking session, or null (expired ones are dropped). */
    @Nullable
    public static Pick picking(@Nonnull UUID owner) {
        Pick p = PICKING.get(owner);
        if (p != null && System.currentTimeMillis() > p.until()) {
            PICKING.remove(owner);
            return null;
        }
        return p;
    }

    public static void stopPicking(@Nonnull UUID owner) {
        PICKING.remove(owner);
    }

    static String key(int x, int y, int z) {
        return x + "," + y + "," + z;
    }
}
