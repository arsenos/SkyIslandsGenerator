package com.skyislands.hub;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistry;
import com.skyislands.worldgen.ShaperCache;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;

/**
 * Pull #31: where the lobby, the market and a new player's first landing are, when an admin picked the spot in the game
 * ({@code /iadmin set}). Kept in {@code spots.json}. Nothing picked = the spots the server always had. Only where players go changes:
 * no island, stall or board is moved or removed.
 */
public final class Spots {

    public enum Kind {
        LOBBY, MARKET, LANDING;

        @Nonnull
        public String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** The island it's on, the world, the exact place and the way the admin looked. */
    public record Spot(String island, String world, double x, double y, double z, float pitch, float yaw) {
        @Nonnull
        public Transform transform() {
            return new Transform(new Vector3d(x, y, z), new Rotation3f(pitch, yaw, 0f));
        }

        @Nonnull
        public double[] at() {
            return new double[]{x, y, z};
        }

        private boolean good() {
            return island != null && world != null && Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z) && Float.isFinite(pitch) && Float.isFinite(yaw);
        }
    }

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Map<Kind, Spot> SPOTS = new EnumMap<>(Kind.class);
    private static Path file;
    private static volatile IslandService service;

    private Spots() {
    }

    /** Before the worlds load: the lobby is also where players come back to life. */
    public static void install(@Nonnull Path dataDir, @Nonnull IslandService islands) {
        service = islands;
        load(dataDir.resolve("spots.json"));
    }

    static synchronized void load(@Nonnull Path from) {
        file = from;
        SPOTS.clear();
        if (!Files.exists(from)) return;
        try {
            Map<String, Spot> read = GSON.fromJson(Files.readString(from), new TypeToken<LinkedHashMap<String, Spot>>() {
            }.getType());
            if (read != null) for (Kind k : Kind.values()) {
                Spot s = read.get(k.id());
                if (s != null && s.good()) SPOTS.put(k, s);
            }
            LOG.at(Level.INFO).log("[SkyIslands] Spots picked in the game: " + SPOTS.keySet());
        } catch (IOException | RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] spots.json can't be read; the lobby, market and landing are at their usual spots.");
        }
    }

    private static void save() throws IOException {
        Map<String, Spot> out = new LinkedHashMap<>();
        SPOTS.forEach((k, s) -> out.put(k.id(), s));
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, GSON.toJson(out), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }

    /** False when it couldn't be saved; then nothing has changed. {@code null} = back to the usual spot. */
    static synchronized boolean set(@Nonnull Kind kind, @Nullable Spot spot) {
        Spot before = spot == null ? SPOTS.remove(kind) : SPOTS.put(kind, spot);
        try {
            save();
            return true;
        } catch (IOException | RuntimeException e) {
            if (before == null) SPOTS.remove(kind);
            else SPOTS.put(kind, before);
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] spots.json can't be saved");
            return false;
        }
    }

    /** What was picked, whether or not its island is still there. */
    @Nullable
    static synchronized Spot picked(@Nonnull Kind kind) {
        return SPOTS.get(kind);
    }

    /** The picked spot, or null for the usual one: also when its island was deleted since. */
    @Nullable
    public static Spot get(@Nonnull Kind kind) {
        Spot s = picked(kind);
        return s == null || island(s) == null ? null : s;
    }

    @Nullable
    static IslandPlot island(@Nonnull Spot s) {
        IslandService i = service;
        return i == null || IslandRegistry.DELETING.contains(s.island) ? null : i.registry().findById(s.island).orElse(null);
    }

    /** Whether this island holds the lobby or the market now: the picked one, or the usual one when none was picked. */
    public static boolean isOn(@Nonnull Kind kind, @Nonnull IslandPlot plot) {
        Spot s = get(kind);
        if (s != null) return s.island.equals(plot.id());
        return switch (kind) {
            case MARKET -> plot.id().equals("hub-trading");
            default -> IslandRegistry.STARTER_ID.equals(plot.id());
        };
    }

    /** Which spot is on this island, or null: an island that holds one can't be deleted. */
    @Nullable
    public static synchronized Kind heldBy(@Nonnull String island) {
        for (Map.Entry<Kind, Spot> e : SPOTS.entrySet()) if (e.getValue().island.equals(island)) return e.getKey();
        return null;
    }

    /** {x, y, z} of the lobby or the market, for the map and distances; null when there is no market yet. */
    @Nullable
    public static double[] at(@Nonnull Kind kind) {
        Spot s = get(kind);
        if (s != null) return s.at();
        IslandService i = service;
        IslandPlot usual = i == null ? null : kind == Kind.MARKET ? HubService.tradingPlot() : i.registry().starter();
        return usual == null ? null : ShaperCache.get(usual).spawnPoint();
    }

    /** Sends the player to the picked spot. False when there is none or its world isn't loaded: then the caller uses the usual one. */
    public static boolean send(@Nonnull Kind kind, @Nonnull PlayerRef player) {
        Spot s = get(kind);
        World w = s == null ? null : Universe.get().getWorld(s.world);
        if (w == null) return false;
        IslandService.teleport(player, w, s.transform());
        return true;
    }

    /** Back to the lobby, wherever it is now. Any thread. */
    public static void toLobby(@Nonnull IslandService islands, @Nonnull PlayerRef player) {
        if (!send(Kind.LOBBY, player)) islands.teleportToIsland(player, islands.registry().starter());
    }
}
