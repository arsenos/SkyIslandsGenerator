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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

/**
 * Pull #31: where the lobby, the market and a new player's first landing are, when an admin picked the spot in the game
 * ({@code /iadmin set}). Kept in {@code spots.json}. Nothing picked = the spots the server always had. No island, stall or board is
 * moved or removed. Pull #58: an island that gets the lobby or the market becomes the server's.
 */
public final class Spots {

    public enum Kind {
        LOBBY, MARKET, LANDING;

        @Nonnull
        public String id() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Pull #58: who had the island before it became the server's, so Undo can give it back. */
    public record Was(String uuid, String name, List<String> trusted) {
    }

    /** The island it's on, the world, the exact place and the way the admin looked. {@code was} is null when the island was the server's already. */
    public record Spot(String island, String world, double x, double y, double z, float pitch, float yaw, @Nullable Was was) {
        public Spot(String island, String world, double x, double y, double z, float pitch, float yaw) {
            this(island, world, x, y, z, pitch, yaw, null);
        }

        private Spot with(@Nullable Was w) {
            return new Spot(island, world, x, y, z, pitch, yaw, w);
        }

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

    /** The name of the owner on an island the server took. */
    static final String SERVER_NAME = "The Floating Isles";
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
        centre();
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

    /** Pull #60: what we build around the lobby (boards, shrines, gate, waypoint board) still stands at the first one. True when the lobby is on another island now. */
    public static synchronized boolean lobbyMoved() {
        Spot s = SPOTS.get(Kind.LOBBY);
        return s != null && service != null && !s.island.equals(service.registry().starter().id());
    }

    /** Tells an admin so, after a command that builds there. Says nothing while the lobby is still the first one. */
    public static void warnOldLobby(@Nonnull com.hypixel.hytale.server.core.command.system.CommandContext ctx) {
        if (lobbyMoved()) ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, "[Sky Islands] Careful: this builds on the first lobby, not on the lobby you have now."));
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
        Map<Kind, Spot> next = new EnumMap<>(Kind.class);
        next.putAll(SPOTS);
        if (spot == null) next.remove(kind);
        else next.put(kind, spot);
        return replace(next);
    }

    private static boolean replace(Map<Kind, Spot> next) {
        Map<Kind, Spot> before = new EnumMap<>(Kind.class);
        before.putAll(SPOTS);
        SPOTS.clear();
        SPOTS.putAll(next);
        try {
            save();
            return true;
        } catch (IOException | RuntimeException e) {
            SPOTS.clear();
            SPOTS.putAll(before);
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] spots.json can't be saved");
            return false;
        }
    }

    /**
     * Pull #58: the lobby or the market goes here, and its island becomes the server's: the owner and the players they trusted lose it.
     * The lobby takes the landing of new players along, unless the landing is already on that island: then the arrival point
     * stays where it was picked, apart from the return-to-lobby point. For the landing alone nobody loses anything.
     * False = not saved, nothing changed.
     */
    static synchronized boolean move(@Nonnull IslandRegistry islands, @Nonnull Kind kind, @Nonnull Spot spot) {
        if (kind == Kind.LANDING) return set(kind, spot);
        IslandPlot plot = islands.findById(spot.island).orElse(null);
        if (plot == null) return false;
        Spot existing = SPOTS.get(kind);
        Was was = existing != null && existing.island.equals(spot.island) ? existing.was
                : plot.isStarter() ? wasOf(spot.island) : new Was(plot.ownerUuid(), plot.ownerName(), List.copyOf(plot.trustedPlayers()));
        Map<Kind, Spot> next = new EnumMap<>(Kind.class);
        next.putAll(SPOTS);
        next.put(kind, spot.with(was));
        Spot landing = SPOTS.get(Kind.LANDING);
        if (kind == Kind.LOBBY && (landing == null || !landing.island.equals(spot.island))) next.put(Kind.LANDING, spot);
        Spot left = SPOTS.get(kind);
        if (!replace(next)) return false;
        if (!plot.isStarter()) {
            islands.replace(plot.withOwner(IslandPlot.SYSTEM_OWNER, SERVER_NAME, Set.of()));
            LOG.at(Level.INFO).log("[SkyIslands] " + plot.id() + " is the server's now (" + kind.id() + "); it was " + plot.ownerName() + "'s, " + plot.ownerUuid());
        }
        if (left != null && left.was != null && !left.island.equals(spot.island)) {
            LOG.at(Level.INFO).log("[SkyIslands] The " + kind.id() + " left " + left.island + ", which stays the server's. It was " + left.was.name + "'s, " + left.was.uuid);
        }
        centre(islands);
        return true;
    }

    /** Pull #58: back to the usual spot. The island goes back to who had it, unless it still holds the other one. False = not saved, nothing changed. */
    static synchronized boolean undo(@Nonnull IslandRegistry islands, @Nonnull Kind kind) {
        Spot spot = SPOTS.get(kind);
        if (spot == null) return true;
        Was was = returnsTo(kind);
        Map<Kind, Spot> next = new EnumMap<>(Kind.class);
        next.putAll(SPOTS);
        next.remove(kind);
        Spot landing = next.get(Kind.LANDING);
        if (kind == Kind.LOBBY && landing != null && landing.island.equals(spot.island)) next.remove(Kind.LANDING);
        if (!replace(next)) return false;
        IslandPlot plot = islands.findById(spot.island).orElse(null);
        if (was != null && plot != null && plot.isStarter()) {
            islands.replace(plot.withOwner(was.uuid, was.name, was.trusted == null ? Set.of() : Set.copyOf(was.trusted)));
            LOG.at(Level.INFO).log("[SkyIslands] " + plot.id() + " is " + was.name + "'s again");
        }
        centre(islands);
        return true;
    }

    /** Who gets the island back when this one is undone, or null: nobody lost it, or it still holds the other one. */
    @Nullable
    static synchronized Was returnsTo(@Nonnull Kind kind) {
        Spot spot = SPOTS.get(kind);
        if (spot == null || kind == Kind.LANDING) return null;
        Spot other = SPOTS.get(kind == Kind.LOBBY ? Kind.MARKET : Kind.LOBBY);
        return other != null && other.island.equals(spot.island) ? null : spot.was;
    }

    @Nullable
    private static Was wasOf(String island) {
        for (Kind k : new Kind[]{Kind.LOBBY, Kind.MARKET}) {
            Spot s = SPOTS.get(k);
            if (s != null && s.was != null && s.island.equals(island)) return s.was;
        }
        return null;
    }

    private static void centre() {
        IslandService i = service;
        if (i != null) centre(i.registry());
    }

    private static void centre(IslandRegistry islands) {
        Spot s = picked(Kind.LOBBY);
        islands.centreOn(s != null && islands.findById(s.island).isPresent() ? s.island : IslandRegistry.STARTER_ID);
    }

    /** Pull #58: the island that is the lobby now, or null before the server is up. */
    @Nullable
    public static IslandPlot lobby() {
        IslandService i = service;
        if (i == null) return null;
        Spot s = get(Kind.LOBBY);
        IslandPlot p = s == null ? null : island(s);
        return p != null ? p : i.registry().starter();
    }

    /** Pull #59: the market island now, or null when there is none yet. */
    @Nullable
    public static IslandPlot market() {
        Spot s = get(Kind.MARKET);
        IslandPlot p = s == null ? null : island(s);
        if (p == null) p = HubService.tradingPlot();
        return p != null && p.built() ? p : null;
    }

    /** Pull #59 (Sam): the lobby and the market, on top of every admin's own islands. Both on one island: that island once. */
    @Nonnull
    public static java.util.List<IslandPlot> forAdmins(@Nonnull PlayerRef player) {
        java.util.List<IslandPlot> out = new java.util.ArrayList<>();
        if (!com.skyislands.protect.IslandProtection.isAdmin(player)) return out;
        for (IslandPlot p : new IslandPlot[]{lobby(), market()}) if (p != null && !out.contains(p)) out.add(p);
        return out;
    }

    /** Whether this is one of those two now: an admin can move them while a list is open. */
    @Nullable
    public static IslandPlot forAdmin(@Nonnull PlayerRef player, @Nonnull String island) {
        for (IslandPlot p : forAdmins(player)) if (p.id().equals(island)) return p;
        return null;
    }

    /** "Lobby" or "Market", in English. */
    @Nonnull
    public static String nameOf(@Nonnull IslandPlot plot) {
        return isOn(Kind.LOBBY, plot) ? "Lobby" : "Market";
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
