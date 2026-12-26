package com.skyislands.events;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.builtin.weather.resources.WeatherResource;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.weather.config.Weather;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Random server-wide sky events (storm, meteor shower, passing sky creature). One daemon
 * scheduler picks an event every intervalMin..intervalMax minutes while somebody is in a sky
 * world; every world change runs on the world thread. Settings live in events.json.
 */
public final class SkyEvents {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final String PREFIX = "[Sky Islands] ";

    public enum Kind {
        STORM("storm"), METEOR("meteor"), CREATURE("creature");
        public final String key;
        Kind(String key) {
            this.key = key;
        }
        @Nullable
        public static Kind parse(String s) {
            for (Kind k : values()) {
                if (k.key.equalsIgnoreCase(s)) return k;
            }
            return null;
        }
    }

    // ------------------------------------------------------------------ state

    private static IslandService service;
    private static Path configFile;
    private static Config config = new Config();
    private static ScheduledExecutorService scheduler;
    private static volatile long nextEventAtMillis;
    private static volatile String lastEvent = "none yet";
    private static volatile boolean stormActive;
    private static volatile long stormEndsAtMillis;
    private static volatile World stormWorld;
    private static volatile String stormPrevious;

    private SkyEvents() {
    }

    public static void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService islandService) {
        stop();
        service = islandService;
        configFile = plugin.getDataDirectory().resolve("events.json");
        config = Config.load(configFile);
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Events");
            t.setDaemon(true);
            return t;
        });
        // Pull #17: any pterodactyl left behind (or past its time) is taken out of the sky within 10 seconds
        scheduler.scheduleWithFixedDelay(SkyEvents::sweepBirds, 15, 10, TimeUnit.SECONDS);
        scheduleNext();
        LOG.at(Level.INFO).log("[SkyIslands] Sky events scheduled (every " + config.intervalMin + "-" + config.intervalMax + " minutes).");
    }

    /** How long the "great creature" circles before it is gone. */
    private static final long CREATURE_MS = 180_000;

    private static void sweepBirds() {
        for (World w : Universe.get().getWorlds().values()) {
            try {
                if (IslandService.isSkyWorld(w) && w.getPlayerCount() > 0) {
                    w.execute(() -> com.skyislands.util.SkyBirds.sweep(w));
                }
            } catch (RuntimeException ignored) {
                // world closing
            }
        }
    }

    public static void stop() {
        ScheduledExecutorService s = scheduler;
        scheduler = null;
        if (s != null) s.shutdownNow();
        if (stormActive) {
            World w = stormWorld;
            if (w != null) {
                try {
                    w.execute(SkyEvents::restoreWeatherNow);
                } catch (RuntimeException ignored) {
                    // world already shutting down
                }
            }
        }
    }

    // ------------------------------------------------------------------ scheduling

    private static void scheduleNext() {
        ScheduledExecutorService s = scheduler;
        if (s == null || s.isShutdown()) return;
        int lo = Math.max(1, Math.min(config.intervalMin, config.intervalMax));
        int hi = Math.max(lo, Math.max(config.intervalMin, config.intervalMax));
        long minutes = lo + (hi > lo ? ThreadLocalRandom.current().nextInt(hi - lo + 1) : 0);
        long millis = minutes * 60_000L + ThreadLocalRandom.current().nextLong(60_000L);
        nextEventAtMillis = System.currentTimeMillis() + millis;
        try {
            s.schedule(SkyEvents::tick, millis, TimeUnit.MILLISECONDS);
        } catch (RuntimeException e) {
            // scheduler shut down
        }
    }

    private static void tick() {
        try {
            if (anyPlayerInSkyWorld()) {
                List<Kind> options = new ArrayList<>();
                for (Kind k : Kind.values()) {
                    if (config.enabled(k) && available(k) == null) options.add(k);
                }
                if (!options.isEmpty()) {
                    Kind k = options.get(ThreadLocalRandom.current().nextInt(options.size()));
                    String result = trigger(k);
                    LOG.at(Level.INFO).log("[SkyIslands] Scheduled event " + k.key + ": " + result);
                }
            }
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Sky event failed");
        } finally {
            scheduleNext();
        }
    }

    private static boolean anyPlayerInSkyWorld() {
        for (World w : Universe.get().getWorlds().values()) {
            if (IslandService.isSkyWorld(w) && w.getPlayerCount() > 0) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ admin API

    /** Multi-line status for /iadmin event list. */
    @Nonnull
    public static List<String> status() {
        List<String> out = new ArrayList<>();
        long in = nextEventAtMillis - System.currentTimeMillis();
        out.add("Next random event in about " + (scheduler == null ? "(scheduler not running)" : Math.max(0, in / 60_000L) + " min")
                + ". Interval " + config.intervalMin + "-" + config.intervalMax + " min. Last: " + lastEvent + ".");
        for (Kind k : Kind.values()) {
            String why = available(k);
            out.add(k.key + ": " + (config.enabled(k) ? "enabled" : "disabled")
                    + (why == null ? ", available" : ", unavailable (" + why + ")"));
        }
        if (stormActive) {
            out.add("A storm is active for about " + Math.max(0, (stormEndsAtMillis - System.currentTimeMillis()) / 60_000L) + " more min.");
        }
        return out;
    }

    /** Runs one event right now. Returns a one-line result for the admin. */
    @Nonnull
    public static String trigger(@Nonnull Kind kind) {
        String why = available(kind);
        if (why != null) return kind.key + " is unavailable: " + why + ".";
        List<World> worlds = new ArrayList<>();
        for (World w : Universe.get().getWorlds().values()) {
            if (IslandService.isSkyWorld(w) && w.getPlayerCount() > 0) worlds.add(w);
        }
        if (worlds.isEmpty()) return "No player is in a sky world.";
        World world = worlds.get(ThreadLocalRandom.current().nextInt(worlds.size()));
        lastEvent = kind.key + " at " + java.time.LocalTime.now().withNano(0);
        return switch (kind) {
            case STORM -> startStorm(world);
            case METEOR -> startMeteors(world);
            case CREATURE -> startCreature(world);
        };
    }

    /** null if the event can run, else a short reason. */
    @Nullable
    private static String available(Kind kind) {
        switch (kind) {
            case STORM:
                if (stormActive) return "a storm is already active";
                if (!weatherExists(config.stormWeather) && !weatherExists("Zone1_Storm")) return "weather '" + config.stormWeather + "' not found";
                return null;
            case CREATURE:
                try {
                    if (!NPCPlugin.get().hasRoleName(config.creatureRole)) return "role '" + config.creatureRole + "' not found";
                } catch (RuntimeException e) {
                    return "NPC system not ready";
                }
                return null;
            default:
                return null;
        }
    }

    private static boolean weatherExists(String id) {
        try {
            var map = Weather.getAssetMap();
            return map != null && id != null && map.getIndexOrDefault(id, -1) >= 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ chat

    private static void announce(String text) {
        for (PlayerRef p : Universe.get().getPlayers()) {
            try {
                p.sendMessage(com.skyislands.social.Fr.raw(p, PREFIX + text));
            } catch (RuntimeException ignored) {
                // player leaving
            }
        }
    }

    // ------------------------------------------------------------------ storm

    private static String startStorm(World world) {
        final String weather = weatherExists(config.stormWeather) ? config.stormWeather : "Zone1_Storm";
        final long durationMs = Math.max(1, config.stormMinutes) * 60_000L;
        stormActive = true;
        stormWorld = world;
        stormEndsAtMillis = System.currentTimeMillis() + durationMs;
        world.execute(() -> {
            try {
                stormPrevious = world.getWorldConfig().getForcedWeather();
                setForcedWeather(world, weather);
            } catch (RuntimeException e) {
                stormActive = false;
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not start storm");
            }
        });
        try {
            com.skyislands.wind.WindService.startStorm(world, durationMs);
        } catch (RuntimeException | LinkageError ignored) {
            // wind service unavailable
        }
        announce("The sky darkens. A storm gathers over the islands. Hold on to your gliders!");
        ScheduledExecutorService s = scheduler;
        if (s != null) {
            try {
                s.schedule(() -> {
                    try {
                        world.execute(SkyEvents::restoreWeatherNow);
                    } catch (RuntimeException ignored) {
                        stormActive = false;
                    }
                }, durationMs, TimeUnit.MILLISECONDS);
            } catch (RuntimeException ignored) {
                // shutting down
            }
        }
        return "Storm started on " + world.getName() + " for " + config.stormMinutes + " min.";
    }

    /** World thread only. */
    private static void restoreWeatherNow() {
        World w = stormWorld;
        if (!stormActive || w == null) return;
        try {
            com.skyislands.wind.WindService.stopStorm();
        } catch (RuntimeException | LinkageError ignored) {
            // wind service unavailable
        }
        try {
            setForcedWeather(w, stormPrevious);
            announce("The storm passes. The sky clears.");
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not restore weather");
        } finally {
            stormActive = false;
            stormWorld = null;
        }
    }

    /** Same steps as the built-in /weather set|reset. World thread only. */
    private static void setForcedWeather(World world, @Nullable String weatherId) {
        WeatherResource res = world.getEntityStore().getStore().getResource(WeatherResource.getResourceType());
        res.setForcedWeather(weatherId);
        var cfg = world.getWorldConfig();
        cfg.setForcedWeather(weatherId);
        cfg.markChanged();
    }

    // ------------------------------------------------------------------ eligible islands

    private record Target(IslandPlot plot, double cx, double cz) {
    }

    /** Built player islands in this world whose owner is online, or with a player within range. */
    private static List<Target> eligibleIslands(World world, double range) {
        List<double[]> pos = new ArrayList<>();
        for (PlayerRef p : new ArrayList<PlayerRef>(world.getPlayerRefs())) {
            try {
                Vector3d v = p.getTransform().getPosition();
                pos.add(new double[]{v.x, v.z});
            } catch (RuntimeException ignored) {
                // no position yet
            }
        }
        List<Target> out = new ArrayList<>();
        for (IslandPlot plot : service.registry().allPlots()) {
            if (plot.isStarter() || !plot.built()) continue;
            double cx = plot.centerWorldX(), cz = plot.centerWorldZ();
            boolean ok = false;
            PlayerRef owner = IslandService.onlinePlayer(plot.ownerUuid());
            if (owner != null && owner.getWorldUuid() != null && owner.getWorldUuid().equals(world.getWorldConfig().getUuid())) {
                ok = true;
            }
            if (!ok) {
                for (double[] p : pos) {
                    double dx = p[0] - cx, dz = p[1] - cz;
                    if (dx * dx + dz * dz <= range * range) {
                        ok = true;
                        break;
                    }
                }
            }
            if (ok) out.add(new Target(plot, cx, cz));
        }
        return out;
    }

    private static String approx(double x, double z) {
        return Math.round(x / 10.0) * 10 + ", " + Math.round(z / 10.0) * 10;
    }

    // ------------------------------------------------------------------ meteor shower

    private static final String[] ROCKS = {"Rock_Basalt", "Rock_Volcanic", "Rock_Stone", "Rock_Shale"};
    private static final String[] ORES = {"Ore_Iron_Stone", "Ore_Copper_Stone", "Ore_Silver_Stone", "Ore_Gold_Stone",
            "Ore_Iron_Basalt", "Ore_Gold_Basalt"};
    /** Pull #26: every fallen meteor has one crystal in it. */
    private static final String[] CRYSTALS = {"Rock_Crystal_Purple_Block", "Rock_Crystal_Cyan_Block"};
    private static final int SET_FLAGS = SetBlockSettings.NO_SEND_PARTICLES
            | SetBlockSettings.NO_SEND_AUDIO | SetBlockSettings.NO_DROP_ITEMS;
    private static final int[][] DIRS = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}};

    private static String startMeteors(World world) {
        List<Target> targets = eligibleIslands(world, config.meteorRange);
        if (targets.isEmpty()) return "No eligible island (needs a built island with an online owner or a player within "
                + config.meteorRange + " blocks).";
        int lo = Math.max(1, config.meteorMin), hi = Math.max(lo, config.meteorMax);
        int count = lo + ThreadLocalRandom.current().nextInt(hi - lo + 1);
        announce("Meteors streak across the sky. Fragments are falling on the islands.");
        world.execute(() -> {
            List<String> places = new ArrayList<>();
            ThreadLocalRandom rnd = ThreadLocalRandom.current();
            for (int i = 0; i < count; i++) {
                Target t = targets.get(rnd.nextInt(targets.size()));
                try {
                    int[] at = landMeteor(world, t, rnd);
                    if (at != null) places.add(approx(at[0], at[2]));
                } catch (RuntimeException e) {
                    LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Meteor failed");
                }
            }
            if (places.isEmpty()) {
                announce("The meteors burn up before reaching the ground.");
            } else {
                announce("Meteors have landed near (x, z): " + String.join("; ", places) + ".");
            }
            LOG.at(Level.INFO).log("[SkyIslands] Meteor shower landed " + places.size() + "/" + count);
        });
        return "Meteor shower of " + count + " on " + world.getName() + " (" + targets.size() + " eligible islands).";
    }

    /** World thread. Returns the landing block position, or null. */
    @Nullable
    private static int[] landMeteor(World world, Target t, ThreadLocalRandom rnd) {
        ChunkStore cs = world.getChunkStore();
        var blocks = BlockType.getAssetMap();
        if (blocks == null) return null;
        List<Integer> rockIds = new ArrayList<>();
        for (String n : ROCKS) {
            int id = blocks.getIndexOrDefault(n, -1);
            if (id > 0) rockIds.add(id);
        }
        List<Integer> oreIds = new ArrayList<>();
        for (String n : ORES) {
            int id = blocks.getIndexOrDefault(n, -1);
            if (id > 0) oreIds.add(id);
        }
        List<Integer> crystalIds = new ArrayList<>();
        for (String n : CRYSTALS) {
            int id = blocks.getIndexOrDefault(n, -1);
            if (id > 0) crystalIds.add(id);
        }
        if (rockIds.isEmpty()) return null;

        IslandPlot plot = t.plot();
        double radius = Math.max(4, plot.islandWidth() / 2.0 * 0.8);
        for (int attempt = 0; attempt < 10; attempt++) {
            double ang = rnd.nextDouble(Math.PI * 2);
            double r = radius * Math.sqrt(rnd.nextDouble());
            int x = (int) Math.floor(t.cx() + Math.cos(ang) * r);
            int z = (int) Math.floor(t.cz() + Math.sin(ang) * r);
            int top = plot.topElevationY();
            int ground = Integer.MIN_VALUE;
            boolean unloaded = false;
            for (int y = top + 24; y >= top - 48; y--) {
                int b = blockAt(cs, x, y, z);
                if (b < 0) {
                    unloaded = true;
                    break;
                }
                if (b > 0) {
                    ground = y;
                    break;
                }
            }
            if (unloaded || ground == Integer.MIN_VALUE) continue;
            BlockType gt = blocks.getAsset(blockAt(cs, x, ground, z));
            if (gt == null || gt.getId() == null) continue;
            String gid = gt.getId();
            if (gid.contains("Leaves") || gid.contains("Water") || gid.contains("Wood") || gid.contains("Lava")
                    || gid.startsWith("Plant_") || !gt.isCubeDrawType()) continue;
            if (blockAt(cs, x, ground + 1, z) != 0) continue;

            int size = 3 + rnd.nextInt(5);
            List<int[]> cells = new ArrayList<>();
            cells.add(new int[]{x, ground + 1, z});
            for (int guard = 0; guard < 40 && cells.size() < size; guard++) {
                int[] from = cells.get(rnd.nextInt(cells.size()));
                int[] d = DIRS[rnd.nextInt(DIRS.length)];
                int nx = from[0] + d[0], ny = from[1] + d[1], nz = from[2] + d[2];
                if (contains(cells, nx, ny, nz)) continue;
                if (blockAt(cs, nx, ny, nz) != 0) continue;
                boolean supported = d[1] == 1 || contains(cells, nx, ny - 1, nz) || blockAt(cs, nx, ny - 1, nz) > 0;
                if (!supported) continue;
                cells.add(new int[]{nx, ny, nz});
            }
            int ores = oreIds.isEmpty() ? 0 : Math.min(cells.size() - 1, 1 + rnd.nextInt(2));
            int placed = 0;
            for (int i = 0; i < cells.size(); i++) {
                int[] c = cells.get(i);
                int id = (i >= cells.size() - ores) ? oreIds.get(rnd.nextInt(oreIds.size()))
                        : i == cells.size() - ores - 1 && i > 0 && !crystalIds.isEmpty() ? crystalIds.get(rnd.nextInt(crystalIds.size()))
                        : rockIds.get(rnd.nextInt(rockIds.size()));
                Ref<ChunkStore> section = cs.getChunkSectionReferenceAtBlock(c[0], c[1], c[2]);
                if (section == null || !section.isValid()) continue;
                if (blockAt(cs, c[0], c[1], c[2]) != 0) continue; // air only
                if (BlockOperations.setBlock(cs, section, c[0], c[1], c[2], id, blocks.getAsset(id), 0, 0, SET_FLAGS)) {
                    placed++;
                }
            }
            if (placed > 0) {
                com.skyislands.util.Bursts.at(world, com.skyislands.util.Bursts.PURPLE, x + 0.5, ground + 2, z + 0.5, 1.8f);
                return new int[]{x, ground + 1, z};
            }
        }
        return null;
    }

    private static boolean contains(List<int[]> cells, int x, int y, int z) {
        for (int[] c : cells) {
            if (c[0] == x && c[1] == y && c[2] == z) return true;
        }
        return false;
    }

    /** Block id at a world position, or -1 if the section isn't loaded. World thread. */
    private static int blockAt(ChunkStore chunkStore, int x, int y, int z) {
        Ref<ChunkStore> ref = chunkStore.getChunkSectionReferenceAtBlock(x, y, z);
        if (ref == null || !ref.isValid()) return -1;
        Store<ChunkStore> store = chunkStore.getStore();
        BlockSection s = store.getComponent(ref, BlockSection.getComponentType());
        return s == null ? -1 : s.get(x, y, z);
    }

    // ------------------------------------------------------------------ sky creature

    private static String startCreature(World world) {
        List<Target> targets = eligibleIslands(world, config.meteorRange);
        if (targets.isEmpty()) return "No populated island to fly over.";
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        Target t = targets.get(rnd.nextInt(targets.size()));
        double ang = rnd.nextDouble(Math.PI * 2);
        double dist = 20 + rnd.nextDouble(30);
        double x = t.cx() + Math.cos(ang) * dist;
        double z = t.cz() + Math.sin(ang) * dist;
        double y = t.plot().topElevationY() + Math.max(8, config.creatureHeight);
        final String role = config.creatureRole;
        final int count = Math.max(1, Math.min(4, config.creatureCount));
        world.execute(() -> {
            int spawned = 0;
            try {
                Store<EntityStore> store = world.getEntityStore().getStore();
                for (int i = 0; i < count; i++) {
                    // Pull #17: leaves after CREATURE_MS and is never saved (it used to circle forever)
                    var ref = com.skyislands.util.SkyBirds.spawn(store, role,
                            new Vector3d(x + i * 3, y, z + i * 2), new Rotation3f(), false, CREATURE_MS);
                    if (ref != null) spawned++;
                }
            } catch (RuntimeException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not spawn sky creature " + role);
            }
            LOG.at(Level.INFO).log("[SkyIslands] Sky creature " + role + ": spawned " + spawned + "/" + count
                    + " at " + (int) x + ", " + (int) y + ", " + (int) z + " in " + world.getName());
            if (spawned > 0) {
                for (PlayerRef p : Universe.get().getPlayers()) {   // Pull #31: how far it is from each player
                    try {
                        var at = p.getTransform().getPosition();
                        p.sendMessage(com.skyislands.social.Fr.raw(p, PREFIX + "A great creature is circling the sky: " + com.skyislands.util.Where.of(at.x, at.z, x, z) + "."));
                    } catch (RuntimeException ignored) {
                        // leaving, or in another world
                    }
                }
            }
        });
        return "Sky creature (" + role + ") spawning near " + approx(x, z) + ", y " + (int) y + ".";
    }

    // ------------------------------------------------------------------ config

    static final class Config {
        int intervalMin = 30;
        int intervalMax = 60;
        boolean stormEnabled = true;
        String stormWeather = "SkyIslands_Storm";
        int stormMinutes = 4;
        boolean meteorEnabled = true;
        int meteorMin = 3;
        int meteorMax = 6;
        int meteorRange = 300;
        boolean creatureEnabled = true;
        String creatureRole = "Pterodactyl";
        int creatureCount = 1;
        int creatureHeight = 30;

        boolean enabled(Kind k) {
            return switch (k) {
                case STORM -> stormEnabled;
                case METEOR -> meteorEnabled;
                case CREATURE -> creatureEnabled;
            };
        }

        static Config load(Path file) {
            Config c = new Config();
            try {
                if (Files.exists(file)) {
                    JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                    c.intervalMin = i(root, "intervalMinMinutes", c.intervalMin);
                    c.intervalMax = i(root, "intervalMaxMinutes", c.intervalMax);
                    JsonObject s = o(root, "storm");
                    c.stormEnabled = b(s, "enabled", c.stormEnabled);
                    c.stormWeather = str(s, "weather", c.stormWeather);
                    if ("Zone1_Storm".equals(c.stormWeather)) c.stormWeather = "SkyIslands_Storm"; // old default
                    c.stormMinutes = i(s, "durationMinutes", c.stormMinutes);
                    JsonObject m = o(root, "meteor");
                    c.meteorEnabled = b(m, "enabled", c.meteorEnabled);
                    c.meteorMin = i(m, "minMeteors", c.meteorMin);
                    c.meteorMax = i(m, "maxMeteors", c.meteorMax);
                    c.meteorRange = i(m, "playerRangeBlocks", c.meteorRange);
                    JsonObject k = o(root, "creature");
                    c.creatureEnabled = b(k, "enabled", c.creatureEnabled);
                    c.creatureRole = str(k, "role", c.creatureRole);
                    c.creatureCount = i(k, "count", c.creatureCount);
                    c.creatureHeight = i(k, "heightAboveIsland", c.creatureHeight);
                }
            } catch (IOException | RuntimeException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read events.json; using defaults");
            }
            c.save(file);
            return c;
        }

        void save(Path file) {
            JsonObject root = new JsonObject();
            root.addProperty("intervalMinMinutes", intervalMin);
            root.addProperty("intervalMaxMinutes", intervalMax);
            JsonObject s = new JsonObject();
            s.addProperty("enabled", stormEnabled);
            s.addProperty("weather", stormWeather);
            s.addProperty("durationMinutes", stormMinutes);
            root.add("storm", s);
            JsonObject m = new JsonObject();
            m.addProperty("enabled", meteorEnabled);
            m.addProperty("minMeteors", meteorMin);
            m.addProperty("maxMeteors", meteorMax);
            m.addProperty("playerRangeBlocks", meteorRange);
            root.add("meteor", m);
            JsonObject k = new JsonObject();
            k.addProperty("enabled", creatureEnabled);
            k.addProperty("role", creatureRole);
            k.addProperty("count", creatureCount);
            k.addProperty("heightAboveIsland", creatureHeight);
            root.add("creature", k);
            try {
                Files.createDirectories(file.getParent());
                Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
                Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(root), StandardCharsets.UTF_8);
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not write events.json");
            }
        }

        private static JsonObject o(JsonObject p, String key) {
            JsonElement e = p.get(key);
            return e != null && e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
        }

        private static int i(JsonObject p, String key, int def) {
            JsonElement e = p.get(key);
            return e != null && e.isJsonPrimitive() ? e.getAsInt() : def;
        }

        private static boolean b(JsonObject p, String key, boolean def) {
            JsonElement e = p.get(key);
            return e != null && e.isJsonPrimitive() ? e.getAsBoolean() : def;
        }

        private static String str(JsonObject p, String key, String def) {
            JsonElement e = p.get(key);
            return e != null && e.isJsonPrimitive() ? e.getAsString() : def;
        }
    }

    /** For the admin command usage text. */
    public static String kinds() {
        return String.join("|", java.util.Arrays.stream(Kind.values()).map(k -> k.key.toLowerCase(Locale.ROOT)).toList());
    }
}
