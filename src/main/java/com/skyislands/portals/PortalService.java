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
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistry;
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
 * The weekly survival portal. One gate stands on the Starter Lobby at all times (east side) and leads
 * to the survival world SkyPortal_A (vanilla generator); a return gate next to that world's spawn leads
 * back to the lobby gate. The first player into the survival world each week is announced server-wide.
 * Every week (default Monday 00:00 UTC) everyone in the survival world is brought back to the lobby and
 * the world is deleted and recreated with a new seed (BossLoot then raises a new boss there).
 * <p>
 * Older builds had two worlds (A and B) whose gates stood on portal islands far out in the sky. An older
 * portals.json is converted once at startup: week and next reset are kept, the portal islands are removed
 * (same removal as the weekly reset used), the old lobby shortcut to B is taken down, and SkyPortal_B is
 * no longer loaded or used (its folder is left on disk; anyone found in it is sent to the lobby).
 * <p>
 * One daemon scheduler ticks every 250 ms: player positions are checked on each world's own
 * thread; building, world management and the reset run as small steps that never block. State is
 * kept in portals.json in the plugin data folder.
 */
public final class PortalService {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final String PREFIX = "[Sky Islands] ";
    private static final String ANNOUNCE_COLOR = com.skyislands.social.Tone.NEWS.hex;

    public static final String WORLD_A = "SkyPortal_A";
    /** Older layout's second world: never created, loaded or entered now. */
    public static final String WORLD_B = "SkyPortal_B";
    private static final String PLOT_PREFIX = "portal-";
    private static final String KEY = "A";
    private static final String GATE_NAME = "Survival Gate";
    /** The worlds the weekly reset recreates. */
    private static final String[] RESET_WORLDS = {WORLD_A};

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
    /** Build/lookup jobs posted to a world thread and not finished yet ("frame:A", "spawn:B", ...). */
    private static final Map<String, Long> JOBS = new ConcurrentHashMap<>();

    private PortalService() {
    }

    // ------------------------------------------------------------------ public API (shared with BossLoot / PortalHints)

    /**
     * This week's survival portal. x/y/z is the gate on the Starter Lobby in hostWorld (the lobby's
     * centre until the gate is built). biome is always null now (there are no portal islands).
     */
    public record ActivePortal(String key, String gateName, String survivalWorld, String hostWorld,
                               int x, int y, int z, String biome, boolean found, String finder) {
    }

    /** This week's survival portal, as a list of at most one (empty before the first setup or while disabled). */
    @Nonnull
    public static List<ActivePortal> active() {
        PortalState s = state;
        List<ActivePortal> out = new ArrayList<>(1);
        IslandPlot lobby = null;
        try {
            if (service != null) lobby = service.registry().starter();
        } catch (RuntimeException ignored) {
            // no lobby yet
        }
        synchronized (LOCK) {
            if (!s.enabled || s.weekIndex <= 0) return out;
            for (PortalState.Portal p : s.portals) {
                if (!KEY.equalsIgnoreCase(p.key)) continue;
                int x = p.shortcutX, y = p.shortcutY, z = p.shortcutZ;
                if (!p.shortcutBuilt) {
                    x = lobby == null ? 0 : lobby.centerWorldX();
                    y = lobby == null ? 0 : lobby.topElevationY();
                    z = lobby == null ? 0 : lobby.centerWorldZ();
                }
                out.add(new ActivePortal(p.key, p.gateName == null ? GATE_NAME : p.gateName, p.survivalWorld,
                        s.hostWorld, x, y, z, null, p.found, p.finder));
                break;
            }
        }
        return out;
    }

    /** Batch 11: when the survival world next resets (epoch ms), or 0 if unknown/disabled. */
    public static long nextResetMillis() {
        PortalState s = state;
        return s == null || !s.enabled ? 0L : s.nextResetMillis;
    }

    /** Changes at each weekly reset (0 before the first setup). */
    public static long weekIndex() {
        return state.weekIndex;
    }

    /** Server-wide chat line in the house style. Safe from any thread. */
    public static void announce(@Nonnull String text) {
        try {
            // each player gets the line in their own language
            for (com.hypixel.hytale.server.core.universe.PlayerRef p : Universe.get().getPlayers())
                p.sendMessage(com.skyislands.social.Fr.raw(p, PREFIX + text).color(ANNOUNCE_COLOR));
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Announcement failed: " + text);
        }
        LOG.at(Level.INFO).log("[SkyIslands] Announced: " + text);
    }

    /** SkyPortal_A, or the older SkyPortal_B (nobody is sent there now, but it may still be on disk). */
    public static boolean isPortalWorld(@Nullable String worldName) {
        return worldName != null && (worldName.equalsIgnoreCase(WORLD_A) || worldName.equalsIgnoreCase(WORLD_B));
    }

    /** True for the registry plots that are (older layout) portal islands. None are made now. */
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
            // Pull #15 (item 7): a return gate built before this pull may sit on top of the spawn ruin. Take it
            // down and build it again at the players' standing level beside the spawn.
            for (PortalState.Portal p : state.portals) {
                if (p.returnBuilt && p.returnGateVersion < RETURN_GATE_VERSION && p.survivalWorld != null) {
                    state.staleGates.add(new PortalState.StaleGate(p.survivalWorld.toLowerCase(Locale.ROOT), p.returnX, p.returnY, p.returnZ));
                    p.returnBuilt = false;
                    LOG.at(Level.INFO).log("[SkyIslands] Return gate at " + p.returnX + ", " + p.returnY + ", " + p.returnZ
                            + " in " + p.survivalWorld + " will be moved beside the spawn, at ground level.");
                }
            }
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
        if (!loaded.enabled) {
            LOG.at(Level.INFO).log("[SkyIslands] Survival portal disabled in portals.json.");
        } else {
            logSummary(loaded);
            if (loaded.layout < PortalState.LAYOUT_LOBBY && loaded.weekIndex > 0) {
                LOG.at(Level.INFO).log("[SkyIslands] portals.json is from the older two-gate layout; it will be converted"
                        + " about 30 s after the sky world is up (portal islands removed, SkyPortal_B no longer used,"
                        + " week and next reset kept).");
            }
        }
    }

    public static void stop() {
        ScheduledExecutorService s = scheduler;
        scheduler = null;
        if (s != null) s.shutdownNow();
        if (file != null) save();
    }

    private static void logSummary(PortalState s) {
        LOG.at(Level.INFO).log("[SkyIslands] Survival portal on the Starter Lobby: world " + WORLD_A + ", week "
                + s.weekIndex + ", next reset " + formatTime(s.nextResetMillis) + ".");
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
            out.add("Survival portal: " + (s.enabled ? "enabled" : "disabled") + ", week " + s.weekIndex
                    + ", next reset " + formatTime(s.nextResetMillis)
                    + (s.nextResetMillis > now ? " (in " + formatDuration(s.nextResetMillis - now) + ")" : "")
                    + ". Lobby world: " + (s.hostWorld == null ? "-" : s.hostWorld) + ".");
            if (s.layout < PortalState.LAYOUT_LOBBY && s.weekIndex > 0) {
                out.add("Still on the older two-gate layout: it is converted about 30 s after startup.");
            }
            Reset r = reset;
            if (r != null) {
                out.add((r.worlds ? "A weekly reset" : r.convert ? "The conversion from the older layout" : "A gate rebuild")
                        + " is in progress (step " + r.phase + ").");
            }
            PortalState.Portal p = s.portal(KEY);
            if (p == null) {
                out.add("Not set up yet.");
            } else {
                World sw = Universe.get().getWorld(p.survivalWorld);
                out.add("Lobby gate: " + (p.shortcutBuilt ? "at " + p.shortcutX + ", " + p.shortcutY + ", " + p.shortcutZ
                        : "not built yet") + ". World " + p.survivalWorld + ": "
                        + (sw != null ? "loaded, " + sw.getPlayerCount() + " player(s)" : "not loaded")
                        + ", seed " + p.seed + (p.returnBuilt ? ", return gate at " + p.returnX + ", " + p.returnY + ", " + p.returnZ
                        : ", return gate pending") + ".");
                out.add(p.found ? "First in this week: " + p.finder + "." : "Nobody has gone in yet this week.");
                // Pull #14 (item 9): what a gate that isn't built yet is waiting on
                WAITING.forEach((gate, why) -> out.add("The " + gate + " is waiting: " + why + "."));
                if (!p.spawnKnown && sw != null) out.add("The return gate waits for the survival world's spawn to be found.");
            }
            if (!s.staleGates.isEmpty()) {
                out.add(s.staleGates.size() + " old gate frame(s) still to take down (waiting for their chunks to load).");
            }
        }
        World b = Universe.get().getWorld(WORLD_B);
        if (b != null) out.add(WORLD_B + " (older layout) is loaded but unused; anyone in it is sent to the lobby.");
        return out;
    }

    /** Starts a weekly reset now (survival world recreated, everyone in it sent to the lobby). */
    @Nonnull
    public static String resetNow() {
        if (scheduler == null) return "The portal service is not running.";
        if (!state.enabled) return "The survival portal is disabled in portals.json.";
        synchronized (LOCK) {
            if (reset != null) return "A reset is already in progress.";
            reset = new Reset(true, true, true, false);
        }
        return "Resetting now: players in the survival world go back to the lobby and " + WORLD_A
                + " is recreated with a new seed. This starts a new week (new boss, new first-in announcement).";
    }

    /** Rebuilds (repairs) the gate on the Starter Lobby where it stands; the survival world is kept. */
    @Nonnull
    public static String placeNow() {
        if (scheduler == null) return "The portal service is not running.";
        if (!state.enabled) return "The survival portal is disabled in portals.json.";
        synchronized (LOCK) {
            if (reset != null) return "A reset is already in progress.";
            PortalState.Portal p = state.portal(KEY);
            if (p == null) return "The survival portal is not set up yet.";
            p.shortcutBuilt = false;   // upkeep builds it again within seconds (same spot, missing blocks restored)
            if (p.shortcutWorlds != null) p.shortcutWorlds.clear();
        }
        save();
        return "Rebuilding the survival gate on the Starter Lobby (and its copies in the other sky worlds).";
    }

    /** Sends an admin to the survival gate on the Starter Lobby. Returns a message for the admin. */
    @Nonnull
    public static String teleportTo(@Nonnull PlayerRef player) {
        PortalState.Portal p;
        synchronized (LOCK) {
            p = state.portal(KEY);
        }
        if (p == null || !p.shortcutBuilt) return "The survival gate is not built yet.";
        World w = lobbyWorldFor(player);
        if (w == null) return "The sky world is not loaded.";
        COOLDOWN.put(player.getUuid(), System.currentTimeMillis() + ENTRY_COOLDOWN_MS);
        IslandService.teleport(player, w, lobbyGateArrival(p));
        return "Sending you to the survival gate at " + p.shortcutX + ", " + p.shortcutY + ", " + p.shortcutZ + ".";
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
                    if (reset == null) reset = new Reset(true, s.weekIndex > 0, true, false);
                    r = reset;
                }
            } else if (r == null && s.layout < PortalState.LAYOUT_LOBBY) {
                // older two-gate file: convert in place (week and next reset kept, worlds kept)
                synchronized (LOCK) {
                    if (reset == null) reset = new Reset(false, false, false, true);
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
            gateEffects(host, now);
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Portal tick failed");
        }
    }

    private static long warned60For, warned30For;

    private static void warnings(PortalState s, long now) {
        long next = s.nextResetMillis;
        long left = next - now;
        // batch 11: earlier warnings too (an hour and half an hour before)
        if (left <= 60 * 60_000L && left > 59 * 60_000L && warned60For != next) {
            warned60For = next;
            announce("The survival world resets in 1 hour. Bring back what you want to keep before then.");
        }
        if (left <= 30 * 60_000L && left > 29 * 60_000L && warned30For != next) {
            warned30For = next;
            announce("The survival world resets in 30 minutes.");
        }
        if (left <= 10 * 60_000L && left > 60_000L && warned10For != next) {
            warned10For = next;
            long mins = Math.max(2, (left + 59_999L) / 60_000L);
            announce("The survival world resets in " + mins + " minutes. Everyone in it will be brought back to the Starter Lobby, with their belongings.");
        }
        if (left <= 60_000L && left > 0 && warned1For != next) {
            warned1For = next;
            warned10For = next;
            announce("The survival world resets in 1 minute.");
        }
    }

    /** The sky world whose Starter Lobby holds the gate: the remembered one, else the current sky world, else the first. */
    @Nullable
    static World hostWorld() {
        String remembered = state.hostWorld;
        if (remembered != null) {   // stay on the same host while it is a loaded world of the current realm
            World w = Universe.get().getWorld(remembered);
            if (w != null && w.isAlive() && com.skyislands.grid.Realms.CURRENT.equals(IslandService.realmOf(w))) return w;
        }
        World cur = IslandService.currentSkyWorld();
        if (cur != null) return cur;   // the new SkyIslands world hosts the gate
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
        final boolean worlds;      // recreate the survival world (false = conversion only)
        final boolean evacuate;    // false on the very first setup
        final boolean newWeek;     // week index +1, next reset rescheduled, first-in cleared
        final boolean convert;     // converting an older two-gate portals.json
        int phase;                 // 0 evacuate, 1 wait, 2 removing world, 3 creating world, 4 finish
        long phaseStarted;
        final List<CompletableFuture<?>> futures = new ArrayList<>();
        final Map<String, Long> newSeeds = new HashMap<>();
        List<PortalState.Portal> old = List.of();

        Reset(boolean worlds, boolean evacuate, boolean newWeek, boolean convert) {
            this.worlds = worlds;
            this.evacuate = evacuate;
            this.newWeek = newWeek;
            this.convert = convert;
        }
    }

    private static void advanceReset(Reset r, World host, long now) {
        switch (r.phase) {
            case 0 -> {
                synchronized (LOCK) {
                    r.old = new ArrayList<>(state.portals);
                }
                if (r.evacuate && r.worlds) {
                    announce("The survival world is resetting. Everyone in it is being brought back to the Starter Lobby.");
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
                for (String name : RESET_WORLDS) {
                    World w = Universe.get().getWorld(name);
                    if (w != null && w.getPlayerCount() > 0) empty = false;
                }
                if (!empty && now - r.phaseStarted < EVACUATE_WAIT_MS) {
                    if (now - r.phaseStarted > 5_000L) evacuate(r, host); // stragglers
                    return;
                }
                for (String name : RESET_WORLDS) {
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
                for (String name : RESET_WORLDS) {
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

    /**
     * Sends everyone in the survival world (weekly reset) and anyone standing on an older portal island
     * to the lobby. The gate on the Starter Lobby stays where it is.
     */
    private static void evacuate(Reset r, World host) {
        if (r.worlds) {
            for (String name : RESET_WORLDS) {
                World w = Universe.get().getWorld(name);
                if (w == null || w.getPlayerCount() <= 0) continue;
                postToWorld(w, () -> {
                    for (PlayerRef pr : new ArrayList<>(w.getPlayerRefs())) {
                        World back = lobbyWorldFor(pr);   // the sky world they came from
                        sendToLobby(pr, back != null ? back : host, LOBBY_MSG_RESET);
                    }
                });
            }
        }
        List<IslandPlot> oldPlots = new ArrayList<>();
        for (IslandPlot plot : service.registry().allPlots()) {
            if (isPortalIsland(plot)) oldPlots.add(plot);
        }
        if (oldPlots.isEmpty()) return;
        List<World> worlds = new ArrayList<>(otherSkyWorlds(host));
        worlds.add(host);
        for (World w : worlds) {
            postToWorld(w, () -> {
                for (PlayerRef pr : new ArrayList<>(w.getPlayerRefs())) {
                    Vector3d pos = positionOf(pr);
                    if (pos == null) continue;
                    for (IslandPlot plot : oldPlots) {
                        double rad = plot.islandWidth() / 2.0 + 40;
                        if (Math.hypot(pos.x - plot.centerWorldX(), pos.z - plot.centerWorldZ()) <= rad) {
                            sendToLobby(pr, w, LOBBY_MSG_ISLAND_GONE);
                            break;
                        }
                    }
                }
            });
        }
    }

    private static void finishReset(Reset r, World host, long now) {
        IslandRegistry reg = service.registry();
        // Remove every older portal island (blocks cleared in every sky world, then the registry entry goes).
        // This is the same removal the weekly reset always used for its own portal islands; none are made now.
        int removed = 0;
        for (IslandPlot plot : reg.allPlots()) {
            if (!isPortalIsland(plot) || IslandRegistry.DELETING.contains(plot.id())) continue;
            IslandRegistry.DELETING.add(plot.id());
            removed++;
            com.skyislands.hub.WorldSetup.clearElsewhere(plot, host);   // its copies in the other sky worlds
            final String hostName = host.getName();
            service.builder().enqueueClear(host, plot, done -> {
                com.skyislands.hub.WorldSetup.forget(hostName, done.id());
                reg.remove(done.id());
                ShaperCache.forget(done.id());
                LOG.at(Level.INFO).log("[SkyIslands] Removed old portal island " + done.id());
            });
        }
        if (removed > 0) LOG.at(Level.INFO).log("[SkyIslands] Removing " + removed + " old portal island(s); there are no portal islands any more.");

        PortalState.Portal prev = null;
        List<PortalState.StaleGate> stale = new ArrayList<>();
        String oldHost;
        synchronized (LOCK) {
            oldHost = state.hostWorld != null ? state.hostWorld : host.getName();
        }
        for (PortalState.Portal o : r.old) {
            if (KEY.equalsIgnoreCase(o.key)) {
                prev = o;
                continue;
            }
            // older layout's second gate (B): take its lobby shortcut down wherever it was built
            if (o.shortcutBuilt) stale.add(new PortalState.StaleGate(oldHost.toLowerCase(Locale.ROOT), o.shortcutX, o.shortcutY, o.shortcutZ));
            if (o.shortcutWorlds != null) {
                for (String wn : o.shortcutWorlds) {
                    if (wn != null && !wn.equalsIgnoreCase(oldHost)) stale.add(new PortalState.StaleGate(wn, o.shortcutX, o.shortcutY, o.shortcutZ));
                }
            }
        }

        PortalState.Portal p = new PortalState.Portal();
        p.key = KEY;
        p.gateName = GATE_NAME;
        p.survivalWorld = WORLD_A;
        Long seed = r.newSeeds.get(WORLD_A);
        if (seed == null) {
            if (prev != null && (!r.worlds || Universe.get().getWorld(WORLD_A) != null)) {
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
        if (prev != null) {
            // the gate on the Starter Lobby stays standing across resets (older files: the shortcut to A,
            // which the same code put on the same spot)
            p.shortcutBuilt = prev.shortcutBuilt;
            p.shortcutX = prev.shortcutX;
            p.shortcutY = prev.shortcutY;
            p.shortcutZ = prev.shortcutZ;
            p.shortcutWorlds = prev.shortcutWorlds;
            if (!r.newWeek) {   // conversion: this week's first-in stays
                p.found = prev.found;
                p.finder = prev.finder;
                p.finderUuid = prev.finderUuid;
                p.foundAtMillis = prev.foundAtMillis;
            }
        }
        long week;
        synchronized (LOCK) {
            if (r.newWeek) {
                state.weekIndex = state.weekIndex + 1;
                state.nextResetMillis = state.computeNextReset(now);
            } else if (state.nextResetMillis <= 0) {
                state.nextResetMillis = state.computeNextReset(now);
            }
            week = state.weekIndex;
            state.portals = new ArrayList<>(List.of(p));
            state.staleGates.addAll(stale);
            state.hostWorld = host.getName();
            state.layout = PortalState.LAYOUT_LOBBY;
            state.save(file);
        }
        JOBS.clear();
        if (r.convert) {
            LOG.at(Level.INFO).log("[SkyIslands] Converted portals.json to the single survival portal (week " + week
                    + " and next reset kept). " + WORLD_B + " is no longer used; its folder, if any, is left on disk.");
        } else {
            LOG.at(Level.INFO).log("[SkyIslands] Survival portal week " + week + " set up.");
        }
        logSummary(state);
        if (r.worlds && r.newWeek) {
            announce("This week's survival world is open. Its gate stands on the Starter Lobby.");
        }
    }

    // ------------------------------------------------------------------ upkeep (every 2 s)

    private static void maintain(World host, long now) {
        List<PortalState.Portal> list;
        synchronized (LOCK) {
            list = new ArrayList<>(state.portals);
        }
        for (PortalState.Portal p : list) {
            if (!KEY.equalsIgnoreCase(p.key)) continue;
            ensureWorld(p, host, now);
            if (p.shortcutBuilt) verifyShortcut(host, p, now);
            if (!p.shortcutBuilt) buildShortcut(host, p);
            else copyLobbyGate(host, p);
            if (p.shortcutBuilt) resetSign(host, p);   // Pull #21
            World sw = Universe.get().getWorld(p.survivalWorld);
            if (sw != null) {
                if (!p.spawnKnown) findSpawn(sw, p);
                else if (!p.returnBuilt) buildReturnGate(sw, p);
                if (p.spawnKnown) SpawnTorches.upkeep(sw, state.weekIndex, p.spawnX, p.spawnY, p.spawnZ);   // Pull #14 (item 19)
            }
        }
        clearStaleGates();
    }

    /** Pull #21: the sign with the next reset time beside the lobby gate, in every sky world that has the gate. */
    private static void resetSign(World host, PortalState.Portal p) {
        long next = state.nextResetMillis;
        List<World> worlds = new ArrayList<>(otherSkyWorlds(host));
        worlds.removeIf(w -> !p.shortcutIn(w.getName()));
        worlds.add(host);
        for (World w : worlds) {
            if (w.getPlayerCount() <= 0) continue;
            String job = "sign:" + w.getName();
            if (!claim(job)) continue;
            if (!postToWorld(w, () -> {
                try {
                    ResetSign.update(w, p.shortcutX, p.shortcutY, p.shortcutZ, next);
                } finally {
                    JOBS.remove(job);
                }
            })) JOBS.remove(job);
        }
    }

    private static volatile long lastVerify;

    /**
     * Batch 13 (item 11): portals.json can say the lobby gate is built when its world was deleted and made
     * again (or the island world changed). Every 30 s the host world is checked; a missing gate is built again.
     */
    private static void verifyShortcut(World host, PortalState.Portal p, long now) {
        if (now - lastVerify < 30_000L) return;
        lastVerify = now;
        String job = "verify:" + p.key;
        if (!claim(job)) return;
        if (!postToWorld(host, () -> {
            try {
                int glow = PortalFrames.blockIdByName(PortalFrames.GLOW_BLOCKS);
                if (glow <= 0) return;
                int cur = PortalFrames.blockAt(host.getChunkStore(), p.shortcutX, p.shortcutY, p.shortcutZ);
                if (cur < 0) {
                    // not loaded: ask for it, look again next time
                    PortalFrames.ensureLoaded(host.getChunkStore(), p.shortcutX, p.shortcutY, p.shortcutZ, p.shortcutX, p.shortcutY, p.shortcutZ);
                    return;
                }
                if (cur != glow) {
                    synchronized (LOCK) {
                        p.shortcutBuilt = false;
                        state.hostWorld = host.getName();
                    }
                    save();
                    LOG.at(Level.INFO).log("[SkyIslands] The survival gate was missing on the Starter Lobby in " + host.getName()
                            + "; building it again.");
                }
            } finally {
                JOBS.remove(job);
            }
        })) JOBS.remove(job);
    }

    /** Takes down old gate frames (the older layout's lobby shortcut to B), retrying until their chunks load. */
    private static void clearStaleGates() {
        List<PortalState.StaleGate> list;
        synchronized (LOCK) {
            if (state.staleGates.isEmpty()) return;
            list = new ArrayList<>(state.staleGates);
        }
        for (PortalState.StaleGate g : list) {
            World w = Universe.get().getWorld(g.world);
            if (w == null || !w.isAlive()) continue;   // that sky world is not loaded; kept for later
            String job = "stale:" + g.world + ":" + g.x + ":" + g.y + ":" + g.z;
            if (!claim(job)) continue;
            if (!postToWorld(w, () -> {
                try {
                    if (!PortalFrames.clear(w.getChunkStore(), g.x, g.y, g.z)) return;   // not loaded yet
                    synchronized (LOCK) {
                        state.staleGates.remove(g);
                    }
                    save();
                    LOG.at(Level.INFO).log("[SkyIslands] Took down the old gate frame at " + g.x + ", " + g.y + ", " + g.z + " in " + w.getName());
                } finally {
                    JOBS.remove(job);
                }
            })) JOBS.remove(job);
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

    static final int RETURN_GATE_VERSION = 15;

    /**
     * Return gate beside the survival world's spawn. Pull #15 (item 7): it used to take the highest block 6 east
     * of the spawn, which put it on the roof of the spawn ruin. Now it looks for a clear, flat, open-sky spot on
     * the ground at the players' standing level, closest to the spawn first (5 to 16 blocks out); if none is
     * found it uses 6 east of the spawn, still at standing level, and says so in the log.
     */
    private static void buildReturnGate(World sw, PortalState.Portal p) {
        String job = "return:" + p.key;
        if (!claim(job)) return;
        if (!postToWorld(sw, () -> {
            try {
                int sx = (int) Math.floor(p.spawnX);
                int sz = (int) Math.floor(p.spawnZ);
                int feet = (int) Math.floor(p.spawnY);
                ChunkStore cs = sw.getChunkStore();
                if (!PortalFrames.ensureLoaded(cs, sx - 18, feet - 12, sz - 18, sx + 18, feet + 12, sz + 18)) {
                    waiting("return gate", "the area around the spawn in " + sw.getName() + " isn't loaded yet (asked for it)");
                    return;
                }
                int[] spot = returnGateSpot(cs, sx, sz, feet);
                int rx, rz, floor;
                if (spot != null) {
                    rx = spot[0];
                    floor = spot[1];
                    rz = spot[2];
                } else {
                    rx = sx + 6;
                    rz = sz;
                    floor = PortalFrames.floorFor(cs, rx, rz, feet + 1, feet - 12);   // standing level, never a roof
                    if (floor == PortalFrames.UNLOADED) {
                        waiting("return gate", "the spot " + rx + ", " + rz + " in " + sw.getName() + " isn't loaded yet (asked for it)");
                        return;
                    }
                    if (floor == PortalFrames.NONE) floor = feet - 1;
                    LOG.at(Level.INFO).log("[SkyIslands] No clear open spot found near the " + sw.getName()
                            + " spawn for the return gate; using 6 blocks east of it at ground level.");
                }
                if (!PortalFrames.build(cs, rx, floor, rz)) {
                    waiting("return gate", PortalFrames.problem);
                    return;
                }
                if (!isCurrent(p)) return;
                synchronized (LOCK) {
                    p.returnX = rx;
                    p.returnY = floor;
                    p.returnZ = rz;
                    p.returnBuilt = true;
                    p.returnGateVersion = RETURN_GATE_VERSION;
                    WAITING.remove("return gate");
                }
                save();
                LOG.at(Level.INFO).log("[SkyIslands] Return gate in " + sw.getName() + " built at " + rx + ", " + floor + ", " + rz
                        + " (spawn " + sx + ", " + feet + ", " + sz + ")");
            } finally {
                JOBS.remove(job);
            }
        })) JOBS.remove(job);
    }

    /**
     * Pull #15 (item 7): the closest spot near the spawn where a gate fits on open ground: the 5x3 footprint
     * is flat (1 block of difference at most), within a few blocks of the spawn's standing level, and has
     * open sky over it (no roof, wall or tree in the 7 blocks above). {x, floorY, z} or null.
     */
    private static boolean isPlant(int id) {
        try {
            var t = com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap().getAsset(id);
            return t != null && t.getId() != null && t.getId().startsWith("Plant_");
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Nullable
    private static int[] returnGateSpot(ChunkStore cs, int sx, int sz, int feet) {
        for (int r = 5; r <= 16; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;   // ring by ring, closest first
                    int x = sx + dx, z = sz + dz;
                    int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
                    boolean ok = true;
                    for (int fx = -2; fx <= 2 && ok; fx++) {
                        for (int fz = -1; fz <= 1 && ok; fz++) {
                            int g = PortalFrames.groundY(cs, x + fx, z + fz, feet + 3, feet - 6);
                            if (g == PortalFrames.UNLOADED || g == PortalFrames.NONE) {
                                ok = false;
                                break;
                            }
                            lo = Math.min(lo, g);
                            hi = Math.max(hi, g);
                        }
                    }
                    if (!ok || hi - lo > 1) continue;
                    // open sky: nothing solid in the 7 blocks above the floor over the whole footprint
                    for (int fx = -2; fx <= 2 && ok; fx++) {
                        for (int fz = -1; fz <= 1 && ok; fz++) {
                            for (int dy = 1; dy <= 7; dy++) {
                                int id = PortalFrames.blockAt(cs, x + fx, hi + dy, z + fz);
                                if (id != 0 && !isPlant(id)) {   // grass and flowers are fine (the build clears them)
                                    ok = false;
                                    break;
                                }
                            }
                        }
                    }
                    if (ok) return new int[]{x, hi, z};
                }
            }
        }
        return null;
    }

    /**
     * The survival gate on the Starter Lobby, east of its centre (where the older layout put the shortcut
     * to A, so an existing one is reused). Builds or repairs the frame there.
     */
    private static void buildShortcut(World host, PortalState.Portal p) {
        String job = "shortcut:" + p.key;
        if (!claim(job)) return;
        if (!postToWorld(host, () -> {
            try {
                IslandPlot lobby = service.registry().starter();
                double ang = 0.0;   // east side
                double rad = lobby.islandWidth() * 0.22;
                int sx = lobby.centerWorldX() + (int) Math.round(Math.cos(ang) * rad);
                int sz = lobby.centerWorldZ() + (int) Math.round(Math.sin(ang) * rad);
                int top = lobby.topElevationY();
                ChunkStore cs = host.getChunkStore();
                int floor = PortalFrames.floorFor(cs, sx, sz, top + 30, top - 30);
                if (floor == PortalFrames.UNLOADED) {
                    waiting("lobby gate", "the spot " + sx + ", " + sz + " isn't loaded yet (asked for it)");
                    return;
                }
                if (floor == PortalFrames.NONE) floor = top;
                int standing = PortalFrames.standingFloor(cs, sx, sz, top + 30, top - 30);
                if (standing != PortalFrames.NONE) floor = standing;   // repair it where it is, never one on top of it
                if (!PortalFrames.build(cs, sx, floor, sz)) {
                    waiting("lobby gate", PortalFrames.problem);
                    return;
                }
                if (!isCurrent(p)) return;   // replaced by a reset meanwhile; the new state rebuilds the same spot
                synchronized (LOCK) {
                    p.shortcutX = sx;
                    p.shortcutY = floor;
                    p.shortcutZ = sz;
                    p.shortcutBuilt = true;
                    WAITING.remove("lobby gate");
                }
                save();
                LOG.at(Level.INFO).log("[SkyIslands] Survival gate built on the Starter Lobby at " + sx + ", " + floor + ", " + sz
                        + " (leads to " + p.survivalWorld + ")");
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

    /** Every other sky world that holds the Starter Lobby (WorldSetup generated it there) gets the same gate. */
    private static void copyLobbyGate(World host, PortalState.Portal p) {
        String lobbyId = service.registry().starter().id();
        for (World w : otherSkyWorlds(host)) {
            String wn = w.getName();
            if (!p.shortcutBuilt || p.shortcutIn(wn) || !com.skyislands.hub.WorldSetup.isPresent(wn, lobbyId)) continue;
            String job = "shortcut:" + p.key + ":" + wn.toLowerCase(Locale.ROOT);
            if (claim(job) && !postToWorld(w, () -> {
                try {
                    if (!PortalFrames.build(w.getChunkStore(), p.shortcutX, p.shortcutY, p.shortcutZ)) return;
                    if (!isCurrent(p)) return;
                    synchronized (LOCK) {
                        if (p.shortcutWorlds == null) p.shortcutWorlds = new java.util.HashSet<>();
                        p.shortcutWorlds.add(wn.toLowerCase(Locale.ROOT));
                    }
                    save();
                    LOG.at(Level.INFO).log("[SkyIslands] Survival gate copied into " + wn + " at " + p.shortcutX + ", " + p.shortcutY + ", " + p.shortcutZ);
                } finally {
                    JOBS.remove(job);
                }
            })) JOBS.remove(job);
        }
    }

    /** True if players in this sky world can use the lobby gate there. */
    private static boolean shortcutUsable(PortalState.Portal p, World w, boolean isHost) {
        return p.shortcutBuilt && (isHost || p.shortcutIn(w.getName()));
    }

    /** Sky world each player last left through the gate, so the way back leads to the same world. */
    private static final Map<UUID, String> ORIGIN = new ConcurrentHashMap<>();

    /** True for a loaded sky world whose Starter Lobby is there (the host, or one WorldSetup filled). */
    private static boolean holdsLobby(@Nullable World w) {
        if (!IslandService.isSkyWorld(w) || !w.isAlive()) return false;
        String h = state.hostWorld;
        if (h != null && h.equalsIgnoreCase(w.getName())) return true;
        try {
            return com.skyislands.hub.WorldSetup.isPresent(w.getName(), service.registry().starter().id());
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * The sky world to bring this player back to: the one they are in if it holds the lobby, else the one
     * they left through the gate, else the host.
     */
    @Nullable
    private static World lobbyWorldFor(PlayerRef pr) {
        try {
            World cur = Universe.get().getWorld(pr.getWorldUuid());
            if (holdsLobby(cur)) return cur;
        } catch (RuntimeException ignored) {
            // fall through
        }
        String o = ORIGIN.get(pr.getUuid());
        if (o != null) {
            World w = Universe.get().getWorld(o);
            if (holdsLobby(w)) return w;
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
        sendStraysHome(host);
        list.removeIf(p -> !KEY.equalsIgnoreCase(p.key));
        if (list.isEmpty()) return;
        checkWorld(host, list, true);
        for (World w : otherSkyWorlds(host)) checkSkyWorld(w, list);
        World a = Universe.get().getWorld(WORLD_A);
        if (a != null) checkWorld(a, list, false);
    }

    /** Anyone in the older layout's SkyPortal_B (if the server loaded it) is sent to the Starter Lobby. */
    private static void sendStraysHome(World host) {
        World b = Universe.get().getWorld(WORLD_B);
        if (b == null || b.getPlayerCount() <= 0) return;
        String job = "stray:" + WORLD_B;
        if (!claim(job)) return;
        if (!postToWorld(b, () -> {
            try {
                for (PlayerRef pr : new ArrayList<>(b.getPlayerRefs())) {
                    World back = lobbyWorldFor(pr);
                    sendToLobby(pr, back != null ? back : host, LOBBY_MSG_OLD_WORLD);
                    LOG.at(Level.INFO).log("[SkyIslands] " + pr.getUsername() + " was in the old " + WORLD_B + "; sent to the Starter Lobby.");
                }
            } finally {
                JOBS.remove(job);
            }
        })) JOBS.remove(job);
    }

    /** A sky world other than the host: its copy of the lobby gate. */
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
                            if (shortcutUsable(p, world, isHost) && PortalFrames.inside(p.shortcutX, p.shortcutY, p.shortcutZ, pos.x, pos.y, pos.z)) {
                                ORIGIN.put(pr.getUuid(), world.getName());
                                enterGate(pr, p, now);
                                break;
                            }
                        } else if (p.survivalWorld.equalsIgnoreCase(world.getName()) && p.returnBuilt
                                && PortalFrames.inside(p.returnX, p.returnY, p.returnZ, pos.x, pos.y, pos.z)) {
                            COOLDOWN.put(pr.getUuid(), now + ENTRY_COOLDOWN_MS);
                            sendToLobbyGate(pr, p);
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

    /** Pull #14 (item 9): what each gate is waiting on, logged at most once a minute per gate, shown in status. */
    private static final java.util.Map<String, String> WAITING = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<String, Long> WAIT_LOGGED = new java.util.concurrent.ConcurrentHashMap<>();

    private static void waiting(String gate, String why) {
        WAITING.put(gate, why);
        long now = System.currentTimeMillis();
        Long last = WAIT_LOGGED.get(gate);
        if (last != null && now - last < 60_000L) return;
        WAIT_LOGGED.put(gate, now);
        LOG.at(Level.INFO).log("[SkyIslands] Survival " + gate + " not built yet: " + why + ". Trying again in a few seconds.");
    }

    // ------------------------------------------------------------------ Pull #14: lit gates

    /** Pull #26: the block under the survival gate on this world's Starter Lobby, or null when there is none. Any thread. */
    @Nullable
    public static int[] lobbyGate(@Nonnull World world) {
        synchronized (LOCK) {
            if (state == null || !state.enabled || state.weekIndex <= 0) return null;
            boolean host = world.getName().equalsIgnoreCase(state.hostWorld);
            for (PortalState.Portal p : state.portals) {
                if (KEY.equalsIgnoreCase(p.key) && p.shortcutBuilt && (host || p.shortcutIn(world.getName()))) return new int[]{p.shortcutX, p.shortcutY, p.shortcutZ};
            }
        }
        return null;
    }

    /** Swirl in the opening of each built gate, so it looks lit (Sam: "add a swirl and glow to the portal"). */
    // Pull #15 (item 6): sky-blue see-through fill with a slow swirl; no green sparkle fallback any more (Sam: "the
    // sparkles look awful"). If the fill particle is missing the gate just shows no fill, and the log says so.
    private static final String[] SWIRLS = {"SkyIslands_PortalSwirl"};
    private static volatile boolean swirlMissingLogged;
    private static final long SWIRL_MS = 1_200L;
    private static final double SWIRL_SEEN = 64.0;
    private static volatile long lastSwirl, swirlNextLook;
    private static volatile String swirl;

    @Nullable
    private static String swirlSystem(long now) {
        if (swirl == null && now >= swirlNextLook) {   // looks again every minute (our pack can load after us)
            swirlNextLook = now + 60_000L;
            for (String n : SWIRLS) {
                try {
                    if (com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem.getAssetMap().getAsset(n) != null) {
                        swirl = n;
                        LOG.at(Level.INFO).log("[SkyIslands] Survival gates swirl with particle " + n + ".");
                        break;
                    }
                } catch (RuntimeException ignored) {
                    // asset map not ready
                }
            }
            if (swirl == null && !swirlMissingLogged) {
                swirlMissingLogged = true;
                LOG.at(Level.WARNING).log("[SkyIslands] Survival gate fill particle SkyIslands_PortalSwirl isn't loaded yet; gates show no fill until it is.");
            }
        }
        return swirl;
    }

    private static void gateEffects(World host, long now) {
        if (now - lastSwirl < SWIRL_MS) return;
        lastSwirl = now;
        String sys = swirlSystem(now);
        if (sys == null) return;
        List<PortalState.Portal> list;
        synchronized (LOCK) {
            list = new ArrayList<>(state.portals);
        }
        for (PortalState.Portal p : list) {
            if (!KEY.equalsIgnoreCase(p.key)) continue;
            if (p.shortcutBuilt) {
                swirlAt(host, sys, p.shortcutX, p.shortcutY, p.shortcutZ);
                for (World w : otherSkyWorlds(host)) {
                    if (p.shortcutIn(w.getName())) swirlAt(w, sys, p.shortcutX, p.shortcutY, p.shortcutZ);
                }
            }
            if (p.returnBuilt) {
                World sw = Universe.get().getWorld(p.survivalWorld);
                if (sw != null) swirlAt(sw, sys, p.returnX, p.returnY, p.returnZ);
            }
        }
    }

    /** The swirl, sent to the players of that world who are close enough to see the gate. */
    private static void swirlAt(World w, String sys, int x, int y, int z) {
        try {
            if (w.getPlayerCount() <= 0) return;
            var pkt = new com.hypixel.hytale.protocol.packets.world.SpawnParticleSystem(sys, null,
                    // Pull #15 (item 6): centre of the 3x4 opening (x-1..x+1, y+1..y+4), so the fill sits in the middle of the frame
                    new com.hypixel.hytale.protocol.Position(x + 0.5, y + 3.0, z + 0.5),
                    new com.hypixel.hytale.protocol.Direction(0f, 0f, 0f), 1.0f, null, 3f);
            for (PlayerRef pr : new ArrayList<>(w.getPlayerRefs())) {
                Vector3d pos = positionOf(pr);
                if (pos == null) continue;
                double dx = pos.x - x, dy = pos.y - y, dz = pos.z - z;
                if (dx * dx + dy * dy + dz * dz > SWIRL_SEEN * SWIRL_SEEN) continue;
                try {
                    pr.getPacketHandler().writeNoCache(pkt);
                } catch (RuntimeException ignored) {
                    // left mid-tick
                }
            }
        } catch (RuntimeException ignored) {
            // world going away
        }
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

    private static boolean enterGate(PlayerRef pr, PortalState.Portal p, long now) {
        COOLDOWN.put(pr.getUuid(), now + ENTRY_COOLDOWN_MS);
        World sw = Universe.get().getWorld(p.survivalWorld);
        if (sw == null || !p.spawnKnown || reset != null) {
            pr.sendMessage(com.skyislands.social.Fr.raw(pr, PREFIX + "The gate is dormant. It will awaken shortly."));
            return false;
        }
        discover(pr, p);
        com.skyislands.util.Bursts.on(pr, com.skyislands.util.Bursts.PURPLE);   // Pull #26: for the players who stay behind
        IslandService.teleport(pr, sw, new Transform(p.spawnX, p.spawnY, p.spawnZ));
        com.skyislands.social.Checklist.tick(pr, com.skyislands.social.Checklist.PORTAL);
        com.skyislands.social.Checklist.tick(pr, com.skyislands.social.Checklist.VISIT);
        com.skyislands.progress.SkyRanks.saw(pr, com.skyislands.progress.SkyRanks.SURVIVAL);
        return true;
    }

    /** Pull #33: the Survival world button of the menu: the same as walking through the gate. World thread of the player. */
    public static boolean visit(@Nonnull PlayerRef pr) {
        PortalState.Portal p;
        synchronized (LOCK) {
            p = state.enabled ? state.portal(KEY) : null;
        }
        World here = pr.getWorldUuid() == null ? null : Universe.get().getWorld(pr.getWorldUuid());
        if (p == null || p.survivalWorld == null) {
            pr.sendMessage(com.skyislands.social.Fr.raw(pr, PREFIX + "The survival world isn't open right now."));
            COOLDOWN.put(pr.getUuid(), System.currentTimeMillis() + ENTRY_COOLDOWN_MS);
            return false;
        }
        if (here != null && p.survivalWorld.equalsIgnoreCase(here.getName())) {
            pr.sendMessage(com.skyislands.social.Fr.raw(pr, PREFIX + "You're already in the survival world."));
            return false;
        }
        if (here != null && holdsLobby(here)) ORIGIN.put(pr.getUuid(), here.getName());   // the return gate leads back there
        return enterGate(pr, p, System.currentTimeMillis());
    }

    /** They went through a gate a moment ago. */
    static boolean resting(@Nonnull UUID player) {
        Long until = COOLDOWN.get(player);
        return until != null && System.currentTimeMillis() < until;
    }

    /** Where the way back leads, when it isn't the old gate. */
    record Back(@Nonnull World world, @Nonnull Transform at) {
    }

    private static void discover(PlayerRef pr, PortalState.Portal p) {
        synchronized (LOCK) {
            if (p.found || !isCurrent(p)) return;
            p.found = true;
            p.finder = pr.getUsername();
            p.finderUuid = pr.getUuid().toString();
            p.foundAtMillis = System.currentTimeMillis();
            state.save(file);
        }
        announce(pr.getUsername() + " is the first into this week's survival world.");
    }

    /** Return gate: back to the gate on the Starter Lobby, in the sky world the player came from. */
    private static void sendToLobbyGate(PlayerRef pr, PortalState.Portal p) {
        Back portal = WorldPortal.back(pr);   // Pull #62: who came through the World portal goes back to it
        if (portal != null) {
            com.skyislands.util.Bursts.on(pr, com.skyislands.util.Bursts.PURPLE);
            IslandService.teleport(pr, portal.world(), portal.at());
            return;
        }
        World w = lobbyWorldFor(pr);
        if (w == null) {
            pr.sendMessage(com.skyislands.social.Fr.raw(pr, PREFIX + "The way back is closed for now. Try /i lobby."));
            return;
        }
        com.skyislands.util.Bursts.on(pr, com.skyislands.util.Bursts.PURPLE);
        IslandService.teleport(pr, w, lobbyGateArrival(p));
    }

    private static final String LOBBY_MSG_RESET = "The survival world has reset. You have been brought back to the Starter Lobby.";
    private static final String LOBBY_MSG_ISLAND_GONE = "The old portal islands are gone. You have been brought to the Starter Lobby.";
    private static final String LOBBY_MSG_OLD_WORLD = "That old survival world is closed. You have been brought to the Starter Lobby.";

    private static void sendToLobby(PlayerRef pr, World host, String message) {
        try {
            COOLDOWN.put(pr.getUuid(), System.currentTimeMillis() + ENTRY_COOLDOWN_MS);
            if (!com.skyislands.hub.Spots.send(com.skyislands.hub.Spots.Kind.LOBBY, pr)) {   // Pull #58: where the lobby is now
                double[] sp = ShaperCache.get(service.registry().starter()).spawnPoint();
                IslandService.teleport(pr, host, new Transform(sp[0], sp[1], sp[2]));
            }
            pr.sendMessage(com.skyislands.social.Fr.raw(pr, PREFIX + message));
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not send " + pr.getUsername() + " to the lobby");
        }
    }

    /**
     * Where players land at the lobby gate: on the gate's own floor, just south of the opening (the frame
     * build keeps that spot clear), outside the trigger box. The lobby spawn until the gate is built.
     */
    private static Transform lobbyGateArrival(PortalState.Portal p) {
        if (p.shortcutBuilt) {
            return new Transform(p.shortcutX + 0.5, p.shortcutY + 1.2, p.shortcutZ + 1.6);
        }
        double[] sp = ShaperCache.get(service.registry().starter()).spawnPoint();
        return new Transform(sp[0], sp[1], sp[2]);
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
