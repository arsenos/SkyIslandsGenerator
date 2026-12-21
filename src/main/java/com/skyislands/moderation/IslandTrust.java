package com.skyislands.moderation;

import com.google.gson.JsonObject;
import com.skyislands.grid.IslandPlot;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Trust levels on an island.
 * <ul>
 *   <li><b>build</b>: today's trust. Stored as before in the island's {@code trustedPlayers}
 *       (islands.json), so every player trusted before this feature keeps build rights.</li>
 *   <li><b>containers</b>: may open chests and doors but not build. Kept in trust-levels.json
 *       ({@code {"<islandId>": {"<uuid>": "<last known name>"}}}), NOT in trustedPlayers, so code
 *       that only knows trustedPlayers treats them as ordinary visitors (the safe default).</li>
 * </ul>
 * A player is in at most one of the two lists; {@code /island trust} moves them between them.
 *
 * <p>Protection code should call {@link #canBuild} and {@link #canUseContainers}.
 */
public final class IslandTrust {

    public enum Level {
        BUILD("build"), CONTAINERS("containers");

        public final String key;

        Level(String key) {
            this.key = key;
        }

        /** build | containers (also chests, chest, container, doors). Null if unknown. */
        @Nullable
        public static Level parse(@Nullable String s) {
            if (s == null) return null;
            return switch (s.trim().toLowerCase(java.util.Locale.ROOT)) {
                case "build", "builder", "full" -> BUILD;
                case "containers", "container", "chests", "chest", "doors" -> CONTAINERS;
                default -> null;
            };
        }
    }

    private static Path file;
    /** islandId -> (uuid -> name) of containers-level players. */
    private static final Map<String, Map<String, String>> CONTAINERS = new ConcurrentHashMap<>();

    private IslandTrust() {
    }

    static synchronized void load(@Nonnull Path dataDir) {
        file = dataDir.resolve("trust-levels.json");
        CONTAINERS.clear();
        JsonObject root = ModIO.readObject(file);
        if (root == null) return;
        for (var island : root.entrySet()) {
            if (!island.getValue().isJsonObject()) continue;
            Map<String, String> m = new ConcurrentHashMap<>();
            for (var e : island.getValue().getAsJsonObject().entrySet()) {
                m.put(e.getKey(), e.getValue().isJsonPrimitive() ? e.getValue().getAsString() : "");
            }
            if (!m.isEmpty()) CONTAINERS.put(island.getKey(), m);
        }
    }

    private static void save() {
        ModIO.saveJsonAsync(file, () -> {
            JsonObject root = new JsonObject();
            CONTAINERS.forEach((id, m) -> {
                if (m.isEmpty()) return;
                JsonObject o = new JsonObject();
                m.forEach(o::addProperty);
                root.add(id, o);
            });
            return root;
        });
    }

    // ------------------------------------------------------------------ checks (for protection)

    /** Owner or build-trusted. Server islands (Starter Lobby, trading island, ...) have no members. */
    public static boolean canBuild(@Nullable IslandPlot plot, @Nonnull String uuid) {
        if (plot == null || plot.isStarter()) return false;
        return plot.ownerUuid().equals(uuid) || plot.trustedPlayers().contains(uuid);
    }

    /** Owner, build-trusted or containers-trusted: may open chests, barrels and doors. */
    public static boolean canUseContainers(@Nullable IslandPlot plot, @Nonnull String uuid) {
        if (canBuild(plot, uuid)) return true;
        if (plot == null || plot.isStarter()) return false;
        Map<String, String> m = CONTAINERS.get(plot.id());
        return m != null && m.containsKey(uuid);
    }

    /** The player's level on this island, or null if they're only a visitor (the owner counts as BUILD). */
    @Nullable
    public static Level levelOf(@Nonnull IslandPlot plot, @Nonnull String uuid) {
        if (canBuild(plot, uuid)) return Level.BUILD;
        Map<String, String> m = CONTAINERS.get(plot.id());
        return m != null && m.containsKey(uuid) ? Level.CONTAINERS : null;
    }

    // ------------------------------------------------------------------ changes

    /** Adds or renames a containers-level player. */
    public static void addContainers(@Nonnull String islandId, @Nonnull String uuid, @Nonnull String name) {
        CONTAINERS.computeIfAbsent(islandId, k -> new ConcurrentHashMap<>()).put(uuid, name);
        save();
    }

    /** Returns true if they were containers-trusted. */
    public static boolean removeContainers(@Nonnull String islandId, @Nonnull String uuid) {
        Map<String, String> m = CONTAINERS.get(islandId);
        if (m == null || m.remove(uuid) == null) return false;
        if (m.isEmpty()) CONTAINERS.remove(islandId);
        save();
        return true;
    }

    /** Forget everything about an island (after it was deleted). */
    public static void forgetIsland(@Nonnull String islandId) {
        if (CONTAINERS.remove(islandId) != null) save();
    }

    /** uuid -> name of the containers-level players, sorted by name. */
    @Nonnull
    public static Map<String, String> containers(@Nonnull String islandId) {
        Map<String, String> m = CONTAINERS.get(islandId);
        Map<String, String> out = new LinkedHashMap<>();
        if (m == null) return out;
        m.entrySet().stream().sorted(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER))
                .forEach(e -> out.put(e.getKey(), e.getValue()));
        return out;
    }

    /** UUID of a containers-level player of this island by name (case-insensitive), or null. */
    @Nullable
    public static String findContainersUuidByName(@Nonnull String islandId, @Nonnull String name) {
        Map<String, String> m = CONTAINERS.get(islandId);
        if (m == null) return null;
        for (var e : m.entrySet()) if (e.getValue().equalsIgnoreCase(name)) return e.getKey();
        return null;
    }
}
