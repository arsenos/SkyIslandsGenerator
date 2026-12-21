package com.skyislands.portals;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.spawn.ISpawnProvider;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.skyislands.IslandService;
import com.skyislands.grid.CuratedBiome;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistry;
import com.skyislands.grid.IslandSettings;
import com.skyislands.grid.SkyGrid;
import com.skyislands.worldgen.ShaperCache;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Weekly portals. Two gates (A and B) stand on small unclaimed portal islands far out in the sky.
 * Stepping into a gate sends the player to that gate's own survival world (SkyPortal_A / SkyPortal_B,
 * vanilla generator); a return gate at the survival world's spawn leads back to the portal island.
 * The first player each week to step into a gate is announced server-wide and a shortcut gate
 * appears on the Starter Lobby. Every week (default Monday 00:00 UTC) everyone in the portal worlds
 * is brought back to the lobby, both worlds are deleted and recreated with new seeds, and the
 * portal islands are replaced.
 * <p>
 * One daemon scheduler ticks every 250 ms: player positions are checked on each world's own
 * thread; building, world management and the reset run as small steps that never block. State is
 * kept in portals.json in the plugin data folder.
 */
public final class PortalService {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final String PREFIX = "[Sky Islands] ";
    private static final String ANNOUNCE_COLOR = "#d9b65c";

    public static final String WORLD_A = "SkyPortal_A";
    public static final String WORLD_B = "SkyPortal_B";
    private static final String PLOT_PREFIX = "portal-";

    private static final long TICK_MS = 250L;
    private static final long MAINTAIN_MS = 2_000L;
    private static final long STARTUP_GRACE_MS = 30_000L;
    private static final long ENTRY_COOLDOWN_MS = 5_000L;
    private static final long WORLD_RETRY_MS = 60_000L;
    private static final long EVACUATE_WAIT_MS = 20_000L;
    private static final long WORLD_OP_TIMEOUT_MS = 180_000L;

    static final Object LOCK = new Object();

    private static IslandService service;
    private static Path file;
    private static volatile PortalState state = new PortalState();
    private static ScheduledExecutorService scheduler;
    private static long installedAt;
    private static long hostSeenAt;
    private static long lastMaintain;
    private static long warned10For;
    private static long warned1For;
    private static volatile Reset reset;

    private static final Map<UUID, Long> COOLDOWN = new ConcurrentHashMap<>();
    /** World name -> when its position check was posted (cleared when it ran; expires so a dead world can't block). */
    private static final Map<String, Long> CHECK_PENDING = new ConcurrentHashMap<>();
    /** World names with a load/create in flight. */
    private static final Set<String> WORLD_OPS = ConcurrentHashMap.newKeySet();
    private static final Map<String, Long> WORLD_RETRY_AT = new ConcurrentHashMap<>();
    private static final Map<String, Long> PLACE_RETRY_AT = new ConcurrentHashMap<>();
    /** Build/lookup jobs posted to a world thread and not finished yet ("frame:A", "spawn:B", ...). */
    private static final Map<String, Long> JOBS = new ConcurrentHashMap<>();

    private PortalService() {
    }

    // ------------------------------------------------------------------ public API (shared with BossLoot / PortalHints)

    /** One of this week's portals. x/y/z is the gate in hostWorld (the island centre until the gate is built). */
    public record ActivePortal(String key, String gateName, String survivalWorld, String hostWorld,
                               int x, int y, int z, String biome, boolean found, String finder) {
    }

    /** This week's portals (empty before the first setup or while the system is disabled). */
    @Nonnull
    public static List<ActivePortal> active() {
        PortalState s = state;
        List<ActivePortal> out = new ArrayList<>(2);
        synchronized (LOCK) {
            if (!s.enabled || s.weekIndex <= 0) return out;
            for (PortalState.Portal p : s.portals) {
                if (p.plotId == null) continue;
                out.add(new ActivePortal(p.key, p.gateName, p.survivalWorld, s.hostWorld, p.x, p.y, p.z,
                        p.biome, p.found, p.finder));
            }
        }
        return out;
    }

    /** Changes at each weekly reset (0 before the first setup). */
    public static long weekIndex() {
        return state.weekIndex;
    }

    /** Server-wide chat line in the house style. Safe from any thread. */
    public static void announce(@Nonnull String text) {
        try {
            Universe.get().sendMessage(Message.raw(PREFIX + text).color(ANNOUNCE_COLOR));
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Announcement failed: " + text);
        }
        LOG.at(Level.INFO).log("[SkyIslands] Announced: " + text);
    }

    public static boolean isPortalWorld(@Nullable String worldName) {
        return worldName != null && (worldName.equalsIgnoreCase(WORLD_A) || worldName.equalsIgnoreCase(WORLD_B));
    }

    /** True for the registry plots that are portal islands. */
    public static boolean isPortalIsland(@Nullable IslandPlot plot) {
        return plot != null && plot.id().startsWith(PLOT_PREFIX);
    }

    // ------------------------------------------------------------------ lifecycle

    public static void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService islandService) {
        stop();
        service = islandService;
        file = plugin.getDataDirectory().resolve("portals.json");
        PortalState loaded = PortalState.load(file);
        synchronized (LOCK) {
            state = loaded;
            state.save(file); // writes the settings block on first run
        }
        installedAt = System.currentTimeMillis();
        hostSeenAt = 0L;
        reset = null;
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Portals");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(PortalService::tick, 5_000L, TICK_MS, TimeUnit.MILLISECONDS);
        LOG.at(Level.INFO).log("[SkyIslands] Weekly portals " + (loaded.enabled ? "enabled" : "disabled")
                + ": week " + loaded.weekIndex + ", next reset " + formatTime(loaded.nextResetMillis) + ".");
    }

    public static void stop() {
        ScheduledExecutorService s = scheduler;
        scheduler = null;
        if (s != null) s.shutdownNow();
        if (file != null) save();
    }

    private static void save() {
        Path f = file;
        if (f == null) return;
        synchronized (LOCK) {
            state.save(f);
        }
    }

    // ------------------------------------------------------------------ admin API

    @Nonnull
    public static List<String> status() {
        List<String> out = new ArrayList<>();
        PortalState s = state;
        long now = System.currentTimeMillis();
        synchronized (LOCK) {
            out.add("Weekly portals: " + (s.enabled ? "enabled" : "disabled") + ", week " + s.weekIndex
                    + ", next reset " + formatTime(s.nextResetMillis)
                    + (s.nextResetMillis > now ? " (in " + formatDuration(s.nextResetMillis - now) + ")" : "")
                    + ". Host world: " + (s.hostWorld == null ? "-" : s.hostWorld) + ".");
            Reset r = reset;
            if (r != null) out.add("A " + (r.worlds ? "reset" : "re-placement") + " is in progress (step " + r.phase + ").");
            if (s.portals.isEmpty()) out.add("No portals yet.");
            for (PortalState.Portal p : s.portals) {
                World sw = Universe.get().getWorld(p.survivalWorld);
                out.add(p.key + ": " + p.gateName + " (" + p.biome + ") at " + p.x + ", " + p.y + ", " + p.z
                        + (p.frameBuilt ? "" : " [gate not built yet]")
                        + "; world " + p.survivalWorld + " " + (sw != null ? "loaded, " + sw.getPlayerCount() + " player(s)" : "not loaded")
                        + ", seed " + p.seed + (p.returnBuilt ? "" : " [return gate pending]")
                        + "; " + (p.found ? "found by " + p.finder + (p.shortcutBuilt ? ", lobby shortcut built" : ", shortcut pending")
                        : "not found yet") + ".");
            }
        }
        return out;
    }

    /** Starts a full reset now (worlds recreated, islands replaced). */
    @Nonnull
    public static String resetNow() {
        if (scheduler == null) return "The portal service is not running.";
        if (!state.enabled) return "Weekly portals are disabled in portals.json.";
        synchronized (LOCK) {
            if (reset != null) return "A reset is already in progress.";
            reset = new Reset(true, true);
        }
        return "Resetting the portals now: players in the portal worlds go back to the lobby, both worlds are recreated and two new portal islands are placed.";
    }

    /** Replaces only the portal islands (worlds kept). */
    @Nonnull
    public static String placeNow() {
        if (scheduler == null) return "The portal service is not running.";
        if (!state.enabled) return "Weekly portals are disabled in portals.json.";
        synchronized (LOCK) {
            if (reset != null) return "A reset is already in progress.";
            reset = new Reset(false, false);
        }
        return "Placing two new portal islands. The old ones are removed; the survival worlds are kept.";
    }

    /** Sends an admin to portal A or B's island. Returns a message for the admin. */
    @Nonnull
    public static String teleportTo(@Nonnull PlayerRef player, @Nonnull String key) {
        PortalState.Portal p;
        synchronized (LOCK) {
            p = state.portal(key.trim());
        }
        if (p == null || p.plotId == null) return "There is no portal " + key.toUpperCase(Locale.ROOT) + " this week.";
        World host = hostWorld();
        World here = IslandService.skyWorldFor(player);
        if (here != null && com.skyislands.hub.WorldSetup.isPresent(here.getName(), p.plotId)) host = here;
        if (host == null) return "The sky world is not loaded.";
        COOLDOWN.put(player.getUuid(), System.currentTimeMillis() + ENTRY_COOLDOWN_MS);
        IslandService.teleport(player, host, arrivalOf(p));
        return "Sending you to the " + p.gateName + " (" + p.key + ") at " + p.x + ", " + p.y + ", " + p.z + ".";
    }

    // ------------------------------------------------------------------ scheduler

    private static void tick() {
        try {
            PortalState s = state;
            if (!s.enabled || service == null) return;
            long now = System.currentTimeMillis();
            World host = hostWorld();
            if (host == null) return;
            if (hostSeenAt == 0L) hostSeenAt = now;
            if (now - hostSeenAt < STARTUP_GRACE_MS || now - installedAt < STARTUP_GRACE_MS) return;

            Reset r = reset;
            if (r == null && (s.weekIndex <= 0 || now >= s.nextResetMillis)) {
                synchronized (LOCK) {
                    if (reset == null) reset = new Reset(true, s.weekIndex > 0);
                    r = reset;
                }
            }
            if (r != null) {
                advanceReset(r, host, now);
            } else {
                warnings(s, now);
                if (now - lastMaintain >= MAINTAIN_MS) {
                    lastMaintain = now;
                    maintain(host, now);
                }
            }
            detect(host, now);
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Portal tick failed");
        }
    }

    private static void warnings(PortalState s, long now) {
        long next = s.nextResetMillis;
        long left = next - now;
        if (left <= 10 * 60_000L && left > 60_000L && warned10For != next) {
            warned10For = next;
            long mins = Math.max(2, (left + 59_999L) / 60_000L);
            announce("The gates will close in " + mins + " minutes. Everyone beyond them will be brought back to the Starter Lobby, with their belongings.");
        }
        if (left <= 60_000L && left > 0 && warned1For != next) {
            warned1For = next;
            warned10For = next;
            announce("The gates will close in 1 minute.");
        }
    }

    /** The sky world holding the portal islands: the remembered one, else the default world, else the first sky world. */
    @Nullable
    static World hostWorld() {
        String remembered = state.hostWorld;
        if (remembered != null) {   // stay on the same host while it is a loaded world of the current realm
            World w = Universe.get().getWorld(remembered);
            if (w != null && w.isAlive() && com.skyislands.grid.Realms.CURRENT.equals(IslandService.realmOf(w))) return w;
        }
        World cur = IslandService.currentSkyWorld();
        if (cur != null) return cur;   // the new SkyIslands world hosts the gates
        String name = state.hostWorld;
        if (name != null) {
            World w = Universe.get().getWorld(name);
            if (IslandService.isSkyWorld(w)) return w;
        }
        World d = Universe.get().getDefaultWorld();
        if (IslandService.isSkyWorld(d)) return d;
        World best = null;
        for (World w : Universe.get().getWorlds().values()) {
            if (IslandService.isSkyWorld(w) && (best == null || w.getName().compareToIgnoreCase(best.getName()) < 0)) {
                best = w;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ weekly reset

    private static final class Reset {
        final boolean worlds;      // recreate the survival worlds (false = islands only)
        final boolean evacuate;    // false on the very first setup
        int phase;                 // 0 evacuate, 1 wait, 2 removing worlds, 3 creating worlds, 4 place islands
        long phaseStarted;
        final List<CompletableFuture<?>> futures = new ArrayList<>();
        final Map<String, Long> newSeeds = new HashMap<>();
        List<PortalState.Portal> old = List.of();

        Reset(boolean worlds, boolean evacuate) {
            this.worlds = worlds;
            this.evacuate = evacuate;
        }
    }

    private static void advanceReset(Reset r, World host, long now) {
        switch (r.phase) {
            case 0 -> {
                synchronized (LOCK) {
                    r.old = new ArrayList<>(state.portals);
                }
                if (r.evacuate && r.worlds) {
                    announce("The gates have closed. Everyone beyond them is being brought back to the Starter Lobby.");
                }
                evacuate(r, host);
                r.phase = 1;
                r.phaseStarted = now;
            }
            case 1 -> {
                if (!r.worlds) {
                    r.phase = 4;
                    return;
                }
                boolean empty = true;
                for (String name : new String[]{WORLD_A, WORLD_B}) {
                    World w = Universe.get().getWorld(name);
                    if (w != null && w.getPlayerCount() > 0) empty = false;
                }
                if (!empty && now - r.phaseStarted < EVACUATE_WAIT_MS) {
                    if (now - r.phaseStarted > 5_000L) evacuate(r, host); // stragglers
                    return;
                }
                for (String name : new String[]{WORLD_A, WORLD_B}) {
                    if (Universe.get().getWorld(name) == null) continue;
                    try {
                        CompletableFuture<Boolean> f = Universe.get().removeWorldAsync(name);
                        r.futures.add(f.whenComplete((ok, err) -> {
                            if (err != null) LOG.at(Level.WARNING).withCause(err).log("[SkyIslands] Removing " + name + " failed");
                            else LOG.at(Level.INFO).log("[SkyIslands] Removed portal world " + name + " (" + ok + ")");
                        }));
                    } catch (RuntimeException e) {
                        LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not remove " + name);
                    }
                }
                r.phase = 2;
                r.phaseStarted = now;
            }
            case 2 -> {
                if (!allDone(r) && now - r.phaseStarted < WORLD_OP_TIMEOUT_MS) return;
                r.futures.clear();
                World hostNow = host;
                for (String name : new String[]{WORLD_A, WORLD_B}) {
                    if (Universe.get().getWorld(name) != null) {
                        LOG.at(Level.SEVERE).log("[SkyIslands] " + name + " could not be unloaded; it is kept for another week.");
                        continue;
                    }
                    if (!PortalWorlds.deleteFolder(name)) {
                        LOG.at(Level.SEVERE).log("[SkyIslands] The old folder of " + name + " is still there; not recreating it now.");
                        continue;
                    }
                    long seed = ThreadLocalRandom.current().nextLong();
                    r.newSeeds.put(name, seed);
                    WORLD_OPS.add(name);
                    try {
                        r.futures.add(PortalWorlds.create(name, seed, hostNow).whenComplete((w, err) -> {
                            WORLD_OPS.remove(name);
                            if (err != null) {
                                WORLD_RETRY_AT.put(name, System.currentTimeMillis() + WORLD_RETRY_MS);
                                LOG.at(Level.SEVERE).withCause(err).log("[SkyIslands] Creating " + name + " failed; retrying later.");
                            } else {
                                LOG.at(Level.INFO).log("[SkyIslands] Portal world " + name + " is ready.");
                            }
                        }));
                    } catch (RuntimeException e) {
                        WORLD_OPS.remove(name);
                        LOG.at(Level.SEVERE).withCause(e).log("[SkyIslands] Could not create " + name);
                    }
                }
                r.phase = 3;
                r.phaseStarted = now;
            }
            case 3 -> {
                if (!allDone(r) && now - r.phaseStarted < WORLD_OP_TIMEOUT_MS) return;
                r.futures.clear();
                r.phase = 4;
            }
            default -> {
                finishReset(r, host, now);
                synchronized (LOCK) {
                    reset = null;
                }
            }
        }
    }

    private static boolean allDone(Reset r) {
        for (CompletableFuture<?> f : r.futures) {
            if (!f.isDone()) return false;
        }
        return true;
    }

    /** Sends everyone in the portal worlds and on the old portal islands to the lobby; removes the lobby shortcuts. */
    private static void evacuate(Reset r, World host) {
        if (r.worlds) {
            for (String name : new String[]{WORLD_A, WORLD_B}) {
                World w = Universe.get().getWorld(name);
                if (w == null || w.getPlayerCount() <= 0) continue;
                postToWorld(w, () -> {
                    for (PlayerRef pr : new ArrayList<>(w.getPlayerRefs())) {
                        World back = skyWorldFor(pr, null);   // the sky world they came from
                        sendToLobby(pr, back != null ? back : host);
                    }
                });
            }
        }
        List<IslandPlot> oldPlots = new ArrayList<>();
        for (PortalState.Portal p : r.old) {
            if (p.plotId != null) service.registry().findById(p.plotId).ifPresent(oldPlots::add);
        }
        List<PortalState.Portal> shortcuts = new ArrayList<>();
        for (PortalState.Portal p : r.old) {
            if (p.shortcutBuilt) shortcuts.add(p);
        }
        // the other sky worlds: same evacuation of the old portal islands, and their shortcut copies go
        for (World w : otherSkyWorlds(host)) {
            postToWorld(w, () -> {
                for (PlayerRef pr : new ArrayList<>(w.getPlayerRefs())) {
                    Vector3d pos = positionOf(pr);
                    if (pos == null) continue;
                    for (IslandPlot plot : oldPlots) {
                        double rad = plot.islandWidth() / 2.0 + 40;
                        if (Math.hypot(pos.x - plot.centerWorldX(), pos.z - plot.centerWorldZ()) <= rad) {
                            sendToLobby(pr, w);
                            break;
                        }
                    }
                }
                ChunkStore cs = w.getChunkStore();
                String wn = w.getName().toLowerCase(Locale.ROOT);
                for (PortalState.Portal p : r.old) {
                    if (!p.shortcutIn(wn)) continue;
                    if (PortalFrames.clear(cs, p.shortcutX, p.shortcutY, p.shortcutZ)) {
                        synchronized (LOCK) {
                            p.shortcutWorlds.remove(wn);
                        }
                    }
                }
            });
        }
        postToWorld(host, () -> {
            if (!oldPlots.isEmpty()) {
                for (PlayerRef pr : new ArrayList<>(host.getPlayerRefs())) {
                    Vector3d pos = positionOf(pr);
                    if (pos == null) continue;
                    for (IslandPlot plot : oldPlots) {
                        double rad = plot.islandWidth() / 2.0 + 40;
                        if (Math.hypot(pos.x - plot.centerWorldX(), pos.z - plot.centerWorldZ()) <= rad) {
                            sendToLobby(pr, host);
                            break;
                        }
                    }
                }
            }
            ChunkStore cs = host.getChunkStore();
            for (PortalState.Portal p : shortcuts) {
                if (PortalFrames.clear(cs, p.shortcutX, p.shortcutY, p.shortcutZ)) {
                    synchronized (LOCK) {
                        p.shortcutBuilt = false;
                    }
                }
            }
        });
    }

    private static void finishReset(Reset r, World host, long now) {
        IslandRegistry reg = service.registry();
        for (PortalState.Portal p : r.old) {
            if (p.plotId != null && p.shortcutBuilt) {
                LOG.at(Level.WARNING).log("[SkyIslands] The lobby shortcut to the old " + p.gateName + " at "
                        + p.shortcutX + ", " + p.shortcutY + ", " + p.shortcutZ + " could not be removed (chunk not loaded).");
            }
        }
        // Remove every existing portal island: the old ones, plus any orphan left in islands.json when
        // portals.json was deleted or edited by hand (blocks cleared; the registry entry goes when done).
        for (IslandPlot plot : reg.allPlots()) {
            if (!isPortalIsland(plot) || IslandRegistry.DELETING.contains(plot.id())) continue;
            IslandRegistry.DELETING.add(plot.id());
            com.skyislands.hub.WorldSetup.clearElsewhere(plot, host);   // its copies in the other sky worlds
            final String hostName = host.getName();
            service.builder().enqueueClear(host, plot, done -> {
                com.skyislands.hub.WorldSetup.forget(hostName, done.id());
                reg.remove(done.id());
                ShaperCache.forget(done.id());
                LOG.at(Level.INFO).log("[SkyIslands] Removed old portal island " + done.id());
            });
        }
        List<PortalState.Portal> fresh = new ArrayList<>();
        long week;
        synchronized (LOCK) {
            week = state.weekIndex + 1;
        }
        String firstCardinal = null;
        for (String key : new String[]{"A", "B"}) {
            String world = key.equals("A") ? WORLD_A : WORLD_B;
            PortalState.Portal p = new PortalState.Portal();
            p.key = key;
            p.survivalWorld = world;
            Long seed = r.newSeeds.get(world);
            if (seed == null) {
                PortalState.Portal prev = null;
                for (PortalState.Portal o : r.old) if (o.key.equals(key)) prev = o;
                if (prev != null && Universe.get().getWorld(world) != null) {
                    // world kept: keep what we know about it
                    seed = prev.seed;
                    p.spawnKnown = prev.spawnKnown;
                    p.spawnX = prev.spawnX;
                    p.spawnY = prev.spawnY;
                    p.spawnZ = prev.spawnZ;
                    p.returnBuilt = prev.returnBuilt;
                    p.returnX = prev.returnX;
                    p.returnY = prev.returnY;
                    p.returnZ = prev.returnZ;
                } else {
                    seed = ThreadLocalRandom.current().nextLong();
                }
            }
            p.seed = seed;
            String cardinal = placeIsland(p, host, firstCardinal, week);
            if (cardinal == null) {
                LOG.at(Level.SEVERE).log("[SkyIslands] No free spot found for portal island " + key + "; will retry.");
            } else if (firstCardinal == null) {
                firstCardinal = cardinal;
            }
            fresh.add(p);
        }
        synchronized (LOCK) {
            state.portals = fresh;
            state.weekIndex = week;
            state.hostWorld = host.getName();
            state.nextResetMillis = state.computeNextReset(now);
            state.save(file);
        }
        JOBS.clear();
        LOG.at(Level.INFO).log("[SkyIslands] Portals week " + week + " set up; next reset " + formatTime(state.nextResetMillis) + ".");
        if (r.worlds) {
            announce("Two new gates have opened somewhere in the sky. The shrines of the Starter Lobby may know where.");
        }
    }

    // ------------------------------------------------------------------ placement

    /**
     * Claims a free map cell for portal p's island and queues its build. The island is
     * minDistance..maxDistance blocks from the nearest other (non-portal) island, at a random spot.
     * Returns the compass direction from the lobby ("N", "E", "S", "W"), or null if nothing fit.
     */
    @Nullable
    private static String placeIsland(PortalState.Portal p, World host, @Nullable String avoidCardinal, long week) {
        IslandRegistry reg = service.registry();
        IslandPlot lobby = reg.starter();
        List<IslandPlot> others = new ArrayList<>();
        for (IslandPlot o : reg.allPlots()) {
            if (!isPortalIsland(o) && !IslandRegistry.DELETING.contains(o.id())) others.add(o);
        }
        if (others.isEmpty()) others.add(lobby);
        PortalState s = state;
        Random rnd = ThreadLocalRandom.current();
        int width = s.minWidth + 10 * rnd.nextInt(Math.max(0, (s.maxWidth - s.minWidth) / 10) + 1);
        for (int pass = 0; pass < 3; pass++) {
            int minD = pass == 0 ? s.minDistance : (pass == 1 ? s.minDistance * 2 / 3 : s.minDistance / 2);
            int maxD = pass == 0 ? s.maxDistance : s.maxDistance * (pass + 1);
            boolean avoid = avoidCardinal != null && pass < 2;
            for (int tries = 0; tries < 2500; tries++) {
                IslandPlot anchor = others.get(rnd.nextInt(others.size()));
                double ang = rnd.nextDouble() * Math.PI * 2;
                double d = minD + rnd.nextDouble() * (maxD - minD);
                int cellX = (int) Math.round((anchor.centerWorldX() + Math.cos(ang) * d) / SkyGrid.PLACEMENT_STEP);
                int cellZ = (int) Math.round((anchor.centerWorldZ() + Math.sin(ang) * d) / SkyGrid.PLACEMENT_STEP);
                double cx = (double) cellX * SkyGrid.PLACEMENT_STEP;
                double cz = (double) cellZ * SkyGrid.PLACEMENT_STEP;
                double nearest = Double.MAX_VALUE;
                for (IslandPlot o : others) {
                    nearest = Math.min(nearest, Math.hypot(cx - o.centerWorldX(), cz - o.centerWorldZ()));
                }
                if (nearest < minD || nearest > maxD) continue;
                String card = cardinal(cx - lobby.centerWorldX(), cz - lobby.centerWorldZ());
                if (avoid && card.equals(avoidCardinal)) continue;
                if (!reg.isCellFree(cellX, cellZ, width)) continue;

                CuratedBiome biome = CuratedBiome.values()[rnd.nextInt(CuratedBiome.values().length)];
                int topY = IslandSettings.ELEVATION_MIN
                        + rnd.nextInt(Math.max(1, IslandSettings.ELEVATION_MAX - IslandSettings.ELEVATION_MIN + 1));
                IslandSettings.Builder b = IslandSettings.defaults(width, biome, topY).toBuilder();
                b.spawnClearing = IslandSettings.SpawnClearing.FLAT_30_BLOCK_PLAZA;
                b.ruins = IslandSettings.Ruins.WEATHERED_PILLARS;
                b.satelliteCount = rnd.nextInt(3);
                b.treeDensity = 0.3;
                b.mountainHeight = 0.0;
                IslandSettings settings = b.build().normalized();
                String gate = gateName(card);
                String id = PLOT_PREFIX + p.key.toLowerCase(Locale.ROOT) + "-w" + week + "-"
                        + Long.toString(System.currentTimeMillis(), 36);
                IslandPlot plot = reg.createAndRegisterPlotAt(id, IslandPlot.SYSTEM_OWNER, gate, rnd.nextLong(),
                        settings, cellX, cellZ);
                if (plot == null) continue;
                synchronized (LOCK) {
                    p.plotId = plot.id();
                    p.gateName = gate;
                    p.biome = biome.name();
                    p.x = plot.centerWorldX();
                    p.y = plot.topElevationY();
                    p.z = plot.centerWorldZ();
                    p.frameBuilt = false;
                }
                service.builder().enqueue(host, plot, done -> {
                    com.skyislands.hub.WorldSetup.markPresent(host, done.id());
                    reg.replace(done.withBuilt(true));
                });
                LOG.at(Level.INFO).log("[SkyIslands] Portal island " + p.key + " (" + gate + ", " + biome + ", "
                        + width + " wide) placed at " + plot.centerWorldX() + ", " + plot.centerWorldZ()
                        + ", " + (int) nearest + " blocks from the nearest island.");
                return card;
            }
        }
        return null;
    }

    /** "N", "E", "S" or "W" for a direction (north is -Z, east is +X). */
    static String cardinal(double dx, double dz) {
        double bearing = Math.toDegrees(Math.atan2(dx, -dz));
        if (bearing < 0) bearing += 360;
        return new String[]{"N", "E", "S", "W"}[(int) Math.round(bearing / 90.0) % 4];
    }

    private static String gateName(String cardinal) {
        return switch (cardinal) {
            case "N" -> "Northern Gate";
            case "E" -> "Eastern Gate";
            case "S" -> "Southern Gate";
            default -> "Western Gate";
        };
    }

    // ------------------------------------------------------------------ upkeep (every 2 s)

    private static void maintain(World host, long now) {
        List<PortalState.Portal> list;
        synchronized (LOCK) {
            list = new ArrayList<>(state.portals);
        }
        IslandRegistry reg = service.registry();
        String firstCardinal = null;
        for (PortalState.Portal p : list) {
            ensureWorld(p, host, now);
            IslandPlot plot = p.plotId == null ? null : reg.findById(p.plotId).orElse(null);
            if (plot == null) {
                // never placed (no room last time) or removed by hand: place it again, at most once a minute
                Long retry = PLACE_RETRY_AT.get(p.key);
                if (retry != null && now < retry) continue;
                PLACE_RETRY_AT.put(p.key, now + 60_000L);
                String card = placeIsland(p, host, firstCardinal, state.weekIndex);
                if (card != null) {
                    firstCardinal = card;
                    save();
                }
                continue;
            }
            if (firstCardinal == null) {
                IslandPlot lobby = reg.starter();
                firstCardinal = cardinal(plot.centerWorldX() - lobby.centerWorldX(), plot.centerWorldZ() - lobby.centerWorldZ());
            }
            if (!plot.built()) {
                if (!service.builder().isQueued(plot.id())) {
                    service.builder().enqueue(host, plot, done -> {
                        com.skyislands.hub.WorldSetup.markPresent(host, done.id());
                        reg.replace(done.withBuilt(true));
                    });
                }
            } else if (!p.frameBuilt) {
                buildGate(host, p, plot);
            } else {
                copyToOtherWorlds(host, p, plot);
            }
            World sw = Universe.get().getWorld(p.survivalWorld);
            if (sw != null) {
                if (!p.spawnKnown) findSpawn(sw, p);
                else if (!p.returnBuilt) buildReturnGate(sw, p);
            }
            if (p.found && !p.shortcutBuilt && p.frameBuilt) buildShortcut(host, p);
        }
    }

    private static void ensureWorld(PortalState.Portal p, World host, long now) {
        String name = p.survivalWorld;
        if (Universe.get().getWorld(name) != null || WORLD_OPS.contains(name)) return;
        Long retry = WORLD_RETRY_AT.get(name);
        if (retry != null && now < retry) return;
        if (p.seed == 0L) {
            synchronized (LOCK) {
                p.seed = ThreadLocalRandom.current().nextLong();
            }
            save();
        }
        WORLD_OPS.add(name);
        CompletableFuture<World> f;
        boolean loading;
        try {
            loading = Universe.get().isWorldLoadable(name);
            f = loading ? Universe.get().loadWorld(name) : PortalWorlds.create(name, p.seed, host);
        } catch (RuntimeException e) {
            WORLD_OPS.remove(name);
            WORLD_RETRY_AT.put(name, now + WORLD_RETRY_MS);
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not start portal world " + name + "; retrying in a minute.");
            return;
        }
        if (!loading) {
            synchronized (LOCK) {
                p.spawnKnown = false;
                p.returnBuilt = false;
            }
        }
        f.whenComplete((w, err) -> {
            WORLD_OPS.remove(name);
            if (w != null) {
                try {
                    w.getWorldConfig().setDeleteOnRemove(false);   // worlds made by older builds had true
                } catch (RuntimeException ignored) {
                    // keep going
                }
            }
            if (err != null) {
                WORLD_RETRY_AT.put(name, System.currentTimeMillis() + WORLD_RETRY_MS);
                LOG.at(Level.WARNING).withCause(err).log("[SkyIslands] Starting portal world " + name + " failed; retrying in a minute.");
            } else {
                LOG.at(Level.INFO).log("[SkyIslands] Portal world " + name + (loading ? " loaded." : " created."));
            }
        });
    }

    /** Gate on the portal island, 3 blocks north of the island's spawn point (on its plaza). */
    private static void buildGate(World host, PortalState.Portal p, IslandPlot plot) {
        String job = "frame:" + p.key;
        if (!claim(job)) return;
        if (!postToWorld(host, () -> {
            try {
                double[] sp = ShaperCache.get(plot).spawnPoint();
                int cx = (int) Math.floor(sp[0]);
                int cz = (int) Math.floor(sp[2]) - 3;
                int hint = (int) Math.floor(sp[1]);
                ChunkStore cs = host.getChunkStore();
                int floor = PortalFrames.floorFor(cs, cx, cz, hint + 15, hint - 25);
                if (floor == PortalFrames.UNLOADED) return;
                if (floor == PortalFrames.NONE) floor = hint - 2;
                if (!PortalFrames.build(cs, cx, floor, cz)) return;
                if (!isCurrent(p)) return;
                synchronized (LOCK) {
                    p.x = cx;
                    p.y = floor;
                    p.z = cz;
                    p.frameBuilt = true;
                }
                save();
                LOG.at(Level.INFO).log("[SkyIslands] " + p.gateName + " (" + p.key + ") built at " + cx + ", " + floor + ", " + cz);
            } finally {
                JOBS.remove(job);
            }
        })) JOBS.remove(job);
    }

    private static void findSpawn(World sw, PortalState.Portal p) {
        String job = "spawn:" + p.key;
        if (!claim(job)) return;
        if (!postToWorld(sw, () -> {
            CompletableFuture<Transform> f;
            try {
                ISpawnProvider sp = sw.getWorldConfig().getSpawnProvider();
                if (sp == null) {
                    JOBS.remove(job);
                    return;
                }
                f = sp.getSpawnPointAsync(sw, UUID.randomUUID());
                if (f == null) {
                    JOBS.remove(job);
                    return;
                }
            } catch (RuntimeException e) {
                JOBS.remove(job);
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Spawn lookup failed in " + sw.getName());
                return;
            }
            f.whenComplete((t, err) -> {
                JOBS.remove(job);
                if (err != null || t == null || t.getPosition() == null) {
                    if (err != null) LOG.at(Level.WARNING).withCause(err).log("[SkyIslands] Spawn lookup failed in " + sw.getName());
                    return;
                }
                if (!isCurrent(p)) return;
                Vector3d pos = t.getPosition();
                synchronized (LOCK) {
                    p.spawnX = pos.x;
                    p.spawnY = pos.y;
                    p.spawnZ = pos.z;
                    p.spawnKnown = true;
                    p.returnBuilt = false;
                }
                save();
                LOG.at(Level.INFO).log("[SkyIslands] " + sw.getName() + " spawn is at " + (int) pos.x + ", " + (int) pos.y + ", " + (int) pos.z);
            });
        })) JOBS.remove(job);
    }

    /** Return gate 6 blocks east of the survival world's spawn. */
    private static void buildReturnGate(World sw, PortalState.Portal p) {
        String job = "return:" + p.key;
        if (!claim(job)) return;
        if (!postToWorld(sw, () -> {
            try {
                int rx = (int) Math.floor(p.spawnX) + 6;
                int rz = (int) Math.floor(p.spawnZ);
                int hint = (int) Math.floor(p.spawnY);
                ChunkStore cs = sw.getChunkStore();
                int floor = PortalFrames.floorFor(cs, rx, rz, hint + 30, hint - 40);
                if (floor == PortalFrames.UNLOADED) return;
                if (floor == PortalFrames.NONE) floor = hint - 1;
                if (!PortalFrames.build(cs, rx, floor, rz)) return;
                if (!isCurrent(p)) return;
                synchronized (LOCK) {
                    p.returnX = rx;
                    p.returnY = floor;
                    p.returnZ = rz;
                    p.returnBuilt = true;
                }
                save();
                LOG.at(Level.INFO).log("[SkyIslands] Return gate in " + sw.getName() + " built at " + rx + ", " + floor + ", " + rz);
            } finally {
                JOBS.remove(job);
            }
        })) JOBS.remove(job);
    }

    /** Shortcut gate on the Starter Lobby: A on the east side, B on the west side. */
    private static void buildShortcut(World host, PortalState.Portal p) {
        String job = "shortcut:" + p.key;
        if (!claim(job)) return;
        if (!postToWorld(host, () -> {
            try {
                IslandPlot lobby = service.registry().starter();
                double ang = p.key.equals("A") ? 0.0 : Math.PI;
                double rad = lobby.islandWidth() * 0.22;
                int sx = lobby.centerWorldX() + (int) Math.round(Math.cos(ang) * rad);
                int sz = lobby.centerWorldZ() + (int) Math.round(Math.sin(ang) * rad);
                int top = lobby.topElevationY();
                ChunkStore cs = host.getChunkStore();
                int floor = PortalFrames.floorFor(cs, sx, sz, top + 30, top - 30);
                if (floor == PortalFrames.UNLOADED) return;
                if (floor == PortalFrames.NONE) floor = top;
                if (!PortalFrames.build(cs, sx, floor, sz)) return;
                if (!isCurrent(p)) {
                    PortalFrames.clear(cs, sx, floor, sz);
                    return;
                }
                synchronized (LOCK) {
                    p.shortcutX = sx;
                    p.shortcutY = floor;
                    p.shortcutZ = sz;
                    p.shortcutBuilt = true;
                }
                save();
                LOG.at(Level.INFO).log("[SkyIslands] Lobby shortcut to the " + p.gateName + " built at " + sx + ", " + floor + ", " + sz);
            } finally {
                JOBS.remove(job);
            }
        })) JOBS.remove(job);
    }

    /** Loaded sky worlds other than the host. */
    private static List<World> otherSkyWorlds(World host) {
        List<World> out = new ArrayList<>();
        for (World w : Universe.get().getWorlds().values()) {
            if (!IslandService.isSkyWorld(w) || !w.isAlive()) continue;
            if (host != null && w.getName().equalsIgnoreCase(host.getName())) continue;
            out.add(w);
        }
        return out;
    }

    /**
     * Every other sky world that holds this portal island (WorldSetup generated it there) gets the same
     * gate at the same spot, and, once the gate was found, the same lobby shortcut.
     */
    private static void copyToOtherWorlds(World host, PortalState.Portal p, IslandPlot plot) {
        String lobbyId = service.registry().starter().id();
        for (World w : otherSkyWorlds(host)) {
            String wn = w.getName();
            if (!p.frameIn(wn) && com.skyislands.hub.WorldSetup.isPresent(wn, plot.id())) {
                String job = "frame:" + p.key + ":" + wn.toLowerCase(Locale.ROOT);
                if (claim(job) && !postToWorld(w, () -> {
                    try {
                        if (!PortalFrames.build(w.getChunkStore(), p.x, p.y, p.z) || !isCurrent(p)) return;
                        synchronized (LOCK) {
                            if (p.frameWorlds == null) p.frameWorlds = new java.util.HashSet<>();
                            p.frameWorlds.add(wn.toLowerCase(Locale.ROOT));
                        }
                        save();
                        LOG.at(Level.INFO).log("[SkyIslands] " + p.gateName + " (" + p.key + ") copied into " + wn + " at " + p.x + ", " + p.y + ", " + p.z);
                    } finally {
                        JOBS.remove(job);
                    }
                })) JOBS.remove(job);
            }
            if (p.found && p.shortcutBuilt && !p.shortcutIn(wn) && com.skyislands.hub.WorldSetup.isPresent(wn, lobbyId)) {
                String job = "shortcut:" + p.key + ":" + wn.toLowerCase(Locale.ROOT);
                if (claim(job) && !postToWorld(w, () -> {
                    try {
                        if (!PortalFrames.build(w.getChunkStore(), p.shortcutX, p.shortcutY, p.shortcutZ)) return;
                        if (!isCurrent(p)) {
                            PortalFrames.clear(w.getChunkStore(), p.shortcutX, p.shortcutY, p.shortcutZ);
                            return;
                        }
                        synchronized (LOCK) {
                            if (p.shortcutWorlds == null) p.shortcutWorlds = new java.util.HashSet<>();
                            p.shortcutWorlds.add(wn.toLowerCase(Locale.ROOT));
                        }
                        save();
                        LOG.at(Level.INFO).log("[SkyIslands] Lobby shortcut to the " + p.gateName + " copied into " + wn);
                    } finally {
                        JOBS.remove(job);
                    }
                })) JOBS.remove(job);
            }
        }
    }

    /** True if players in this sky world can use portal p's gate there. */
    private static boolean frameUsable(PortalState.Portal p, World w, boolean isHost) {
        return p.frameBuilt && (isHost || p.frameIn(w.getName()));
    }

    private static boolean shortcutUsable(PortalState.Portal p, World w, boolean isHost) {
        return p.shortcutBuilt && (isHost || p.shortcutIn(w.getName()));
    }

    /** Sky world each player last left through a gate, so the way back leads to the same world. */
    private static final Map<UUID, String> ORIGIN = new ConcurrentHashMap<>();

    /** The sky world to send this player to for portal p: the one they came from if it holds the island, else the host. */
    @Nullable
    private static World skyWorldFor(PlayerRef pr, @Nullable PortalState.Portal p) {
        String o = ORIGIN.get(pr.getUuid());
        if (o != null) {
            World w = Universe.get().getWorld(o);
            if (IslandService.isSkyWorld(w) && w.isAlive()
                    && (p == null || p.plotId == null || com.skyislands.hub.WorldSetup.isPresent(w.getName(), p.plotId))) {
                return w;
            }
        }
        return hostWorld();
    }

    private static boolean isCurrent(PortalState.Portal p) {
        synchronized (LOCK) {
            for (PortalState.Portal q : state.portals) {
                if (q == p) return true;
            }
            return false;
        }
    }

    // ------------------------------------------------------------------ stepping into gates (world threads)

    private static void detect(World host, long now) {
        List<PortalState.Portal> list;
        synchronized (LOCK) {
            list = new ArrayList<>(state.portals);
        }
        if (list.isEmpty()) return;
        checkWorld(host, list, true);
        for (World w : otherSkyWorlds(host)) checkSkyWorld(w, list);
        for (String name : new String[]{WORLD_A, WORLD_B}) {
            World w = Universe.get().getWorld(name);
            if (w != null) checkWorld(w, list, false);
        }
    }

    /** A sky world other than the host: its copies of the gates and shortcuts. */
    private static void checkSkyWorld(World world, List<PortalState.Portal> list) {
        checkWorld(world, list, false, true);
    }

    private static void checkWorld(World world, List<PortalState.Portal> list, boolean isHost) {
        checkWorld(world, list, isHost, isHost);
    }

    private static void checkWorld(World world, List<PortalState.Portal> list, boolean isHost, boolean sky) {
        if (world.getPlayerCount() <= 0) return;
        String key = world.getName().toLowerCase(Locale.ROOT);
        long posted = System.currentTimeMillis();
        Long prev = CHECK_PENDING.putIfAbsent(key, posted);
        if (prev != null) {
            if (posted - prev < 5_000L) return; // previous check has not run yet
            CHECK_PENDING.put(key, posted);
        }
        if (!postToWorld(world, () -> {
            try {
                long now = System.currentTimeMillis();
                for (PlayerRef pr : new ArrayList<>(world.getPlayerRefs())) {
                    Long cd = COOLDOWN.get(pr.getUuid());
                    if (cd != null && now < cd) continue;
                    Vector3d pos = positionOf(pr);
                    if (pos == null) continue;
                    for (PortalState.Portal p : list) {
                        if (sky) {
                            if (frameUsable(p, world, isHost) && PortalFrames.inside(p.x, p.y, p.z, pos.x, pos.y, pos.z)) {
                                ORIGIN.put(pr.getUuid(), world.getName());
                                enterGate(pr, p, now);
                                break;
                            }
                            if (shortcutUsable(p, world, isHost) && PortalFrames.inside(p.shortcutX, p.shortcutY, p.shortcutZ, pos.x, pos.y, pos.z)) {
                                COOLDOWN.put(pr.getUuid(), now + ENTRY_COOLDOWN_MS);
                                ORIGIN.put(pr.getUuid(), world.getName());
                                sendToPortalIsland(pr, p);
                                break;
                            }
                        } else if (p.survivalWorld.equalsIgnoreCase(world.getName()) && p.returnBuilt
                                && PortalFrames.inside(p.returnX, p.returnY, p.returnZ, pos.x, pos.y, pos.z)) {
                            COOLDOWN.put(pr.getUuid(), now + ENTRY_COOLDOWN_MS);
                            sendToPortalIsland(pr, p);
                            break;
                        }
                    }
                }
            } catch (RuntimeException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Portal check failed in " + world.getName());
            } finally {
                CHECK_PENDING.remove(key);
            }
        })) CHECK_PENDING.remove(key);
    }

    /** Claims a world-thread job name; a claim older than a minute counts as lost (world gone) and is replaced. */
    private static boolean claim(String job) {
        long now = System.currentTimeMillis();
        Long prev = JOBS.putIfAbsent(job, now);
        if (prev == null) return true;
        if (now - prev > 60_000L) {
            JOBS.put(job, now);
            return true;
        }
        return false;
    }

    private static void enterGate(PlayerRef pr, PortalState.Portal p, long now) {
        COOLDOWN.put(pr.getUuid(), now + ENTRY_COOLDOWN_MS);
        World sw = Universe.get().getWorld(p.survivalWorld);
        if (sw == null || !p.spawnKnown || reset != null) {
            pr.sendMessage(Message.raw(PREFIX + "The gate is dormant. It will awaken shortly."));
            return;
        }
        discover(pr, p);
        IslandService.teleport(pr, sw, new Transform(p.spawnX, p.spawnY, p.spawnZ));
    }

    private static void discover(PlayerRef pr, PortalState.Portal p) {
        String gate;
        synchronized (LOCK) {
            if (p.found || !isCurrent(p)) return;
            p.found = true;
            p.finder = pr.getUsername();
            p.finderUuid = pr.getUuid().toString();
            p.foundAtMillis = System.currentTimeMillis();
            gate = p.gateName;
            state.save(file);
        }
        announce(pr.getUsername() + " has found the " + gate + ".");
    }

    private static void sendToPortalIsland(PlayerRef pr, PortalState.Portal p) {
        World host = skyWorldFor(pr, p);
        if (host == null || p.plotId == null) {
            pr.sendMessage(Message.raw(PREFIX + "The way back is closed for now."));
            return;
        }
        IslandService.teleport(pr, host, arrivalOf(p));
    }

    private static void sendToLobby(PlayerRef pr, World host) {
        try {
            COOLDOWN.put(pr.getUuid(), System.currentTimeMillis() + ENTRY_COOLDOWN_MS);
            double[] sp = ShaperCache.get(service.registry().starter()).spawnPoint();
            IslandService.teleport(pr, host, new Transform(sp[0], sp[1], sp[2]));
            pr.sendMessage(Message.raw(PREFIX + "The gates have closed. You have been brought back to the Starter Lobby."));
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not send " + pr.getUsername() + " to the lobby");
        }
    }

    /** Where players land on a portal island: 5 blocks south of the gate (the island spawn before it is built). */
    private static Transform arrivalOf(PortalState.Portal p) {
        if (p.frameBuilt) {
            return new Transform(p.x + 0.5, p.y + 1.5, p.z + 5.5);
        }
        IslandPlot plot = p.plotId == null ? null : service.registry().findById(p.plotId).orElse(null);
        if (plot != null) {
            double[] sp = ShaperCache.get(plot).spawnPoint();
            return new Transform(sp[0], sp[1], sp[2]);
        }
        return new Transform(p.x + 0.5, p.y + 3.0, p.z + 0.5);
    }

    // ------------------------------------------------------------------ helpers

    @Nullable
    private static Vector3d positionOf(PlayerRef pr) {
        try {
            Transform t = pr.getTransform();
            return t == null ? null : t.getPosition();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** world.execute that never throws; false if the task could not be posted. */
    private static boolean postToWorld(World world, Runnable task) {
        try {
            world.execute(() -> {
                try {
                    task.run();
                } catch (RuntimeException e) {
                    LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Portal task failed in " + world.getName());
                }
            });
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String formatTime(long millis) {
        if (millis <= 0) return "not scheduled";
        return DateTimeFormatter.ofPattern("EEE yyyy-MM-dd HH:mm 'UTC'", Locale.ROOT)
                .format(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC));
    }

    private static String formatDuration(long ms) {
        long m = ms / 60_000L;
        long d = m / (60 * 24);
        long h = (m / 60) % 24;
        long min = m % 60;
        return (d > 0 ? d + "d " : "") + (d > 0 || h > 0 ? h + "h " : "") + min + "m";
    }

}
