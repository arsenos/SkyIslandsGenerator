package com.skyislands.moderation;

import com.google.gson.JsonObject;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.protect.IslandProtection;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Per-island bans (/island ban, /island unban), saved in island-bans.json as
 * {@code {"<islandId>": {"<uuid>": "<name>"}}}. A banned player can't /island visit that island
 * ({@link VisitGuard}), and every 2 seconds anyone banned who is inside that island's claim is sent
 * to the Starter Lobby. Admins are never sent away.
 */
public final class IslandBans {

    private static final long CHECK_SECONDS = 2;
    /** Don't re-send the same player while their teleport is still happening. */
    private static final long RESEND_MS = 5_000;

    private static Path file;
    private static IslandService service;
    private static IslandProtection protection;
    private static ScheduledExecutorService ticker;
    private static final Map<String, Map<String, String>> BANS = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_SENT = new ConcurrentHashMap<>();

    private IslandBans() {
    }

    static synchronized void install(@Nonnull Path dataDir, @Nonnull IslandService s) {
        service = s;
        protection = new IslandProtection(s.registry());
        file = dataDir.resolve("island-bans.json");
        BANS.clear();
        JsonObject root = ModIO.readObject(file);
        if (root != null) {
            for (var island : root.entrySet()) {
                if (!island.getValue().isJsonObject()) continue;
                Map<String, String> m = new ConcurrentHashMap<>();
                for (var e : island.getValue().getAsJsonObject().entrySet()) {
                    m.put(e.getKey(), e.getValue().isJsonPrimitive() ? e.getValue().getAsString() : "");
                }
                if (!m.isEmpty()) BANS.put(island.getKey(), m);
            }
        }
        if (ticker == null) {
            ticker = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "SkyIslands-IslandBans");
                t.setDaemon(true);
                return t;
            });
            ticker.scheduleWithFixedDelay(IslandBans::tick, 5, CHECK_SECONDS, TimeUnit.SECONDS);
        }
    }

    static synchronized void stop() {
        if (ticker != null) {
            ticker.shutdownNow();
            ticker = null;
        }
    }

    private static void save() {
        ModIO.saveJsonAsync(file, () -> {
            JsonObject root = new JsonObject();
            BANS.forEach((id, m) -> {
                if (m.isEmpty()) return;
                JsonObject o = new JsonObject();
                m.forEach(o::addProperty);
                root.add(id, o);
            });
            return root;
        });
    }

    // ------------------------------------------------------------------ data

    public static boolean isBanned(@Nonnull IslandPlot plot, @Nonnull String uuid) {
        if (plot.isStarter()) return false;   // Pull #58: the lobby and the market are for everybody, also when a player's bans came with the island
        Map<String, String> m = BANS.get(plot.id());
        return m != null && m.containsKey(uuid);
    }

    public static void ban(@Nonnull String islandId, @Nonnull String uuid, @Nonnull String name) {
        BANS.computeIfAbsent(islandId, k -> new ConcurrentHashMap<>()).put(uuid, name);
        save();
    }

    /** Returns true if they were banned. */
    public static boolean unban(@Nonnull String islandId, @Nonnull String uuid) {
        Map<String, String> m = BANS.get(islandId);
        if (m == null || m.remove(uuid) == null) return false;
        if (m.isEmpty()) BANS.remove(islandId);
        save();
        return true;
    }

    /** uuid -> name, sorted by name. */
    @Nonnull
    public static Map<String, String> bans(@Nonnull String islandId) {
        Map<String, String> m = BANS.get(islandId);
        Map<String, String> out = new LinkedHashMap<>();
        if (m == null) return out;
        m.entrySet().stream().sorted(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER))
                .forEach(e -> out.put(e.getKey(), e.getValue()));
        return out;
    }

    @Nullable
    public static String findBannedUuidByName(@Nonnull String islandId, @Nonnull String name) {
        Map<String, String> m = BANS.get(islandId);
        if (m == null) return null;
        for (var e : m.entrySet()) if (e.getValue().equalsIgnoreCase(name)) return e.getKey();
        return null;
    }

    // ------------------------------------------------------------------ sending away

    /** Sends a player to the Starter Lobby with a message. Safe from any thread. */
    public static void sendToLobby(@Nonnull PlayerRef player, @Nonnull String message) {
        IslandService s = service;
        if (s == null) return;
        LAST_SENT.put(player.getUuid(), System.currentTimeMillis());
        player.sendMessage(com.skyislands.social.Fr.raw(player, ModIO.PREFIX + message).color(com.skyislands.social.Tone.NO.hex));
        // Pull #31: the lobby can be on an island they are banned from; then the first lobby
        com.skyislands.hub.Spots.Spot lobby = com.skyislands.hub.Spots.get(com.skyislands.hub.Spots.Kind.LOBBY);
        IslandPlot there = lobby == null ? null : s.registry().findById(lobby.island()).orElse(null);
        if (there != null && isBanned(there, player.getUuid().toString())) s.teleportToIsland(player, s.registry().starter());
        else com.skyislands.hub.Spots.toLobby(s, player);
    }

    /** True if the player stands inside this island's claim (in a sky world). */
    public static boolean isInside(@Nonnull PlayerRef player, @Nonnull IslandPlot plot) {
        try {
            if (!IslandService.isSkyWorld(Universe.get().getWorld(player.getWorldUuid()))) return false;
            Vector3d pos = player.getTransform().getPosition();
            return IslandProtection.inClaim(plot, (int) Math.floor(pos.x), (int) Math.floor(pos.z));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static void tick() {
        try {
            if (BANS.isEmpty() || protection == null) return;
            for (World world : Universe.get().getWorlds().values()) {
                if (!IslandService.isSkyWorld(world) || world.getPlayerCount() == 0) continue;
                world.execute(() -> {
                    try {
                        check(world);
                    } catch (RuntimeException e) {
                        ModIO.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Ban check failed");
                    }
                });
            }
        } catch (RuntimeException e) {
            ModIO.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Ban check failed");
        }
    }

    /** Runs on the world thread. */
    private static void check(World world) {
        long now = System.currentTimeMillis();
        for (PlayerRef pr : world.getPlayerRefs()) {
            Long last = LAST_SENT.get(pr.getUuid());
            if (last != null && now - last < RESEND_MS) continue;
            Vector3d pos;
            try {
                pos = pr.getTransform().getPosition();
            } catch (RuntimeException e) {
                continue;
            }
            IslandPlot plot = protection.plotAt((int) Math.floor(pos.x), (int) Math.floor(pos.z));
            if (plot == null || !isBanned(plot, pr.getUuid().toString())) continue;
            if (IslandProtection.isAdmin(pr)) continue;
            String whose = plot.ownerName().isEmpty() ? "this island" : plot.ownerName() + "'s island";
            sendToLobby(pr, "You are banned from " + whose + ".");
        }
    }
}
