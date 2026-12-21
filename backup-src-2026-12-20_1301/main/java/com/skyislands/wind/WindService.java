package com.skyislands.wind;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Invisible wind lanes between neighbouring islands that push gliding players along, plus the
 * storm effects (sideways gusts on airborne players, lightning near players) that SkyEvents turns
 * on during a storm. One daemon ticker; every entity change runs on the world thread. Settings in
 * wind.json.
 */
public final class WindService {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final long TICK_MS = 250L;
    private static final long LANE_REBUILD_MS = 30_000L;

    private record Lane(double ax, double ay, double az, double by, double dx, double dz, double len) {
        double yAt(double t) {
            return ay + (by - ay) * (t / len);
        }
    }

    private static final class WorldState {
        volatile List<Lane> lanes = List.of();
        long lanesBuiltAt;
        long tick;
        long nextLightningAt;
        final Map<UUID, double[]> lastPos = new ConcurrentHashMap<>(); // x, y, z, millis
    }

    private static Path configFile;
    private static Config config = new Config();
    private static IslandService service;
    private static ScheduledExecutorService scheduler;
    private static final Map<String, WorldState> WORLDS = new ConcurrentHashMap<>();

    // storm state (set by SkyEvents)
    private static volatile String stormWorld;
    private static volatile long stormEndsAt;
    private static volatile double stormDirX = 1, stormDirZ = 0;

    private WindService() {
    }

    public static void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService islandService) {
        stop();
        service = islandService;
        configFile = plugin.getDataDirectory().resolve("wind.json");
        config = Config.load(configFile);
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Wind");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(WindService::tick, 3_000L, TICK_MS, TimeUnit.MILLISECONDS);
        LOG.at(Level.INFO).log("[SkyIslands] Wind lanes " + (config.enabled ? "enabled" : "disabled")
                + " (strength " + config.strength + ", width " + config.width + ").");
    }

    public static void stop() {
        ScheduledExecutorService s = scheduler;
        scheduler = null;
        if (s != null) s.shutdownNow();
        WORLDS.clear();
        stormWorld = null;
    }

    // ------------------------------------------------------------------ storm API

    /** Called by SkyEvents when a storm starts. Picks a random wind direction. */
    public static void startStorm(@Nonnull World world, long durationMs) {
        double a = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
        stormDirX = Math.cos(a);
        stormDirZ = Math.sin(a);
        stormEndsAt = System.currentTimeMillis() + durationMs;
        stormWorld = world.getName();
        WorldState ws = WORLDS.get(world.getName());
        if (ws != null) ws.nextLightningAt = System.currentTimeMillis() + 4_000L;
    }

    public static void stopStorm() {
        stormWorld = null;
    }

    private static boolean stormIn(World w) {
        String s = stormWorld;
        if (s == null) return false;
        if (System.currentTimeMillis() > stormEndsAt) {
            stormWorld = null;
            return false;
        }
        return s.equals(w.getName());
    }

    // ------------------------------------------------------------------ ticking

    private static void tick() {
        try {
            Config c = config;
            for (World w : Universe.get().getWorlds().values()) {
                if (!IslandService.isSkyWorld(w) || w.getPlayerCount() <= 0) continue;
                boolean storm = stormIn(w);
                if (!c.enabled && !storm) continue;
                WorldState ws = WORLDS.computeIfAbsent(w.getName(), k -> new WorldState());
                try {
                    w.execute(() -> {
                        try {
                            tickWorld(w, ws, c, storm);
                        } catch (RuntimeException e) {
                            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Wind tick failed");
                        }
                    });
                } catch (RuntimeException ignored) {
                    // world shutting down
                }
            }
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Wind tick failed");
        }
    }

    /** World thread. */
    private static void tickWorld(World world, WorldState ws, Config c, boolean storm) {
        long now = System.currentTimeMillis();
        ws.tick++;
        if (c.enabled && now - ws.lanesBuiltAt > LANE_REBUILD_MS) {
            ws.lanes = buildLanes(c);
            ws.lanesBuiltAt = now;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        boolean showParticles = c.enabled && c.showParticles && ws.tick % 4 == 0;
        Set<UUID> seen = new HashSet<>();
        List<PlayerRef> players = new ArrayList<>(world.getPlayerRefs());
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (PlayerRef p : players) {
            UUID id;
            Vector3d pos;
            Ref<EntityStore> ref;
            try {
                id = p.getUuid();
                pos = p.getTransform().getPosition();
                ref = p.getReference();
            } catch (RuntimeException e) {
                continue;
            }
            if (ref == null || !ref.isValid() || pos == null) continue;
            seen.add(id);
            double[] last = ws.lastPos.put(id, new double[]{pos.x, pos.y, pos.z, now});
            double vx = 0, vz = 0;
            if (last != null) {
                double dt = (now - last[3]) / 1000.0;
                if (dt > 0.05 && dt < 2.0) {
                    vx = (pos.x - last[0]) / dt;
                    vz = (pos.z - last[2]) / dt;
                }
                if (Math.hypot(vx, vz) > 120) { // teleport
                    vx = 0;
                    vz = 0;
                }
            }
            MovementStatesComponent msc = store.getComponent(ref, MovementStatesComponent.getComponentType());
            MovementStates ms = msc == null ? null : msc.getMovementStates();
            boolean gliding = ms != null && ms.gliding;
            boolean airborne = ms != null && !ms.onGround && !ms.inFluid && !ms.flying && !ms.mounting
                    && !ms.passenger && !ms.climbing;

            double addX = 0, addY = 0, addZ = 0;
            if (c.enabled && gliding) {
                double[] push = lanePush(ws.lanes, c, pos, vx, vz);
                if (push != null) {
                    addX += push[0];
                    addY += push[1];
                    addZ += push[2];
                }
            }
            if (storm && airborne) {
                double gust = 0.6 + 0.8 * (0.5 + 0.5 * Math.sin(now / 1300.0 + id.hashCode()));
                double along = vx * stormDirX + vz * stormDirZ;
                if (along < c.stormMaxSpeed) {
                    double k = c.stormStrength * gust * (gliding ? 1.0 : 0.6);
                    addX += stormDirX * k;
                    addZ += stormDirZ * k;
                }
            }
            if (addX != 0 || addY != 0 || addZ != 0) {
                Velocity vel = store.getComponent(ref, Velocity.getComponentType());
                if (vel != null) vel.addInstruction(new Vector3d(addX, addY, addZ), null, ChangeVelocityType.Add);
            }
            if (showParticles) showLanes(ws.lanes, c, pos, ref, store, rnd);
        }
        ws.lastPos.keySet().retainAll(seen);

        if (storm && c.lightningEnabled && !players.isEmpty() && now >= ws.nextLightningAt) {
            int lo = Math.max(2, c.lightningMinSec), hi = Math.max(lo, c.lightningMaxSec);
            ws.nextLightningAt = now + (lo + rnd.nextInt(hi - lo + 1)) * 1000L;
            strikeNear(world, store, players.get(rnd.nextInt(players.size())), players, c, rnd);
        }
    }

    /** Velocity to add for a gliding player inside a lane and heading along it, or null. */
    @Nullable
    private static double[] lanePush(List<Lane> lanes, Config c, Vector3d pos, double vx, double vz) {
        double speed = Math.hypot(vx, vz);
        if (speed < 1.5) return null;
        double half = c.width / 2.0;
        Lane best = null;
        double bestCos = c.minAlignment;
        int bestSign = 1;
        for (Lane l : lanes) {
            double rx = pos.x - l.ax(), rz = pos.z - l.az();
            double t = rx * l.dx() + rz * l.dz();
            if (t < 0 || t > l.len()) continue;
            double lat = Math.abs(rx * -l.dz() + rz * l.dx());
            if (lat > half) continue;
            double ly = l.yAt(t);
            if (pos.y < ly - c.bandBelow || pos.y > ly + c.bandAbove) continue;
            double cos = (vx * l.dx() + vz * l.dz()) / speed;
            if (Math.abs(cos) > bestCos) {
                bestCos = Math.abs(cos);
                best = l;
                bestSign = cos >= 0 ? 1 : -1;
            }
        }
        if (best == null) return null;
        double along = speed * bestCos;
        if (along >= c.maxSpeed) return new double[]{0, c.lift, 0};
        double k = Math.min(c.strength, c.maxSpeed - along);
        return new double[]{best.dx() * bestSign * k, c.lift, best.dz() * bestSign * k};
    }

    private static void showLanes(List<Lane> lanes, Config c, Vector3d pos, Ref<EntityStore> viewer,
                                  Store<EntityStore> store, ThreadLocalRandom rnd) {
        List<Ref<EntityStore>> to = List.of(viewer);
        double half = c.width / 2.0;
        for (Lane l : lanes) {
            double rx = pos.x - l.ax(), rz = pos.z - l.az();
            double t = rx * l.dx() + rz * l.dz();
            if (t < -30 || t > l.len() + 30) continue;
            double lat = Math.abs(rx * -l.dz() + rz * l.dx());
            if (lat > 40) continue;
            double ly = l.yAt(Math.max(0, Math.min(l.len(), t)));
            if (Math.abs(pos.y - ly) > 45) continue;
            float yaw = (float) Math.atan2(-l.dx(), -l.dz());
            for (int i = 0; i < c.particlesPerLane; i++) {
                double pt = Math.max(0, Math.min(l.len(), t + rnd.nextDouble(-26, 26)));
                double off = rnd.nextDouble(-half, half);
                double x = l.ax() + l.dx() * pt - l.dz() * off;
                double z = l.az() + l.dz() * pt + l.dx() * off;
                double y = l.yAt(pt) + rnd.nextDouble(-3, 3);
                try {
                    ParticleUtil.spawnParticleEffect(c.particle, x, y, z, yaw, 0f, 0f, null, to, store);
                } catch (RuntimeException e) {
                    return;
                }
            }
        }
    }

    // ------------------------------------------------------------------ lanes

    private static List<Lane> buildLanes(Config c) {
        IslandService svc = service;
        if (svc == null) return List.of();
        List<IslandPlot> nodes = new ArrayList<>();
        IslandPlot lobby = null;
        try {
            for (IslandPlot p : svc.registry().allPlots()) {
                if (p.isStarter()) {
                    lobby = p;
                    nodes.add(p);
                } else if (p.built()) {
                    nodes.add(p);
                }
            }
        } catch (RuntimeException e) {
            return List.of();
        }
        Set<String> done = new HashSet<>();
        List<Lane> out = new ArrayList<>();
        double maxLen = Math.max(32, c.maxLaneLength);
        for (IslandPlot a : nodes) {
            List<IslandPlot> others = new ArrayList<>(nodes);
            others.remove(a);
            others.sort((p, q) -> Double.compare(dist(a, p), dist(a, q)));
            int n = 0;
            for (IslandPlot b : others) {
                if (n >= Math.max(0, c.neighbours)) break;
                if (dist(a, b) > maxLen) break;
                addLane(out, done, a, b, c);
                n++;
            }
            if (c.connectLobby && lobby != null && a != lobby && dist(a, lobby) <= maxLen) {
                addLane(out, done, a, lobby, c);
            }
        }
        return List.copyOf(out);
    }

    private static double dist(IslandPlot a, IslandPlot b) {
        return Math.hypot(a.centerWorldX() - b.centerWorldX(), a.centerWorldZ() - b.centerWorldZ());
    }

    private static void addLane(List<Lane> out, Set<String> done, IslandPlot a, IslandPlot b, Config c) {
        String key = a.id().compareTo(b.id()) < 0 ? a.id() + "|" + b.id() : b.id() + "|" + a.id();
        if (!done.add(key)) return;
        double ax = a.centerWorldX() + 0.5, az = a.centerWorldZ() + 0.5;
        double bx = b.centerWorldX() + 0.5, bz = b.centerWorldZ() + 0.5;
        double len = Math.hypot(bx - ax, bz - az);
        if (len < 1) return;
        out.add(new Lane(ax, a.topElevationY() + c.heightOffset, az, b.topElevationY() + c.heightOffset,
                (bx - ax) / len, (bz - az) / len, len));
    }

    // ------------------------------------------------------------------ lightning

    private static void strikeNear(World world, Store<EntityStore> store, PlayerRef target, List<PlayerRef> players,
                                   Config c, ThreadLocalRandom rnd) {
        Vector3d p;
        try {
            p = target.getTransform().getPosition();
        } catch (RuntimeException e) {
            return;
        }
        double ang = rnd.nextDouble(Math.PI * 2);
        double d = rnd.nextDouble(Math.max(4, c.lightningMinDist), Math.max(c.lightningMinDist + 1, c.lightningMaxDist));
        double x = p.x + Math.cos(ang) * d, z = p.z + Math.sin(ang) * d;
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        double y = p.y - 4;
        ChunkStore cs = world.getChunkStore();
        for (int yy = (int) p.y + 16; yy >= (int) p.y - 60; yy--) {
            int b = blockAt(cs, bx, yy, bz);
            if (b < 0) break;
            if (b > 0) {
                y = yy + 1;
                break;
            }
        }
        List<Ref<EntityStore>> to = new ArrayList<>();
        for (PlayerRef pr : players) {
            try {
                Ref<EntityStore> r = pr.getReference();
                Vector3d q = pr.getTransform().getPosition();
                if (r != null && r.isValid() && q != null && Math.hypot(q.x - x, q.z - z) < 160) to.add(r);
            } catch (RuntimeException ignored) {
                // leaving
            }
        }
        float scale = (float) Math.max(0.5, c.lightningScale);
        double step = 4.5 * scale;
        try {
            for (int i = 0; i < Math.max(1, c.lightningSegments); i++) {
                ParticleUtil.spawnParticleEffect(c.lightningParticle, x, y + i * step, z, 0f, 0f, 0f, scale, null,
                        null, to, store);
            }
        } catch (RuntimeException e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Lightning particle failed");
        }
        int sound = -1;
        try {
            var map = SoundEvent.getAssetMap();
            if (map != null) sound = map.getIndexOrDefault(c.thunderSound, -1);
        } catch (RuntimeException ignored) {
            // no sound
        }
        if (sound >= 0) {
            float vol = 1.0f;
            for (PlayerRef pr : players) {
                try {
                    SoundUtil.playSoundEvent2dToPlayer(pr, sound, SoundCategory.Ambient, vol, 1.0f);
                } catch (RuntimeException ignored) {
                    // leaving
                }
            }
        }
    }

    private static int blockAt(ChunkStore chunkStore, int x, int y, int z) {
        Ref<ChunkStore> ref = chunkStore.getChunkSectionReferenceAtBlock(x, y, z);
        if (ref == null || !ref.isValid()) return -1;
        BlockSection s = chunkStore.getStore().getComponent(ref, BlockSection.getComponentType());
        return s == null ? -1 : s.get(x, y, z);
    }

    // ------------------------------------------------------------------ config

    static final class Config {
        boolean enabled = true;
        double strength = 1.2;        // blocks/s added per tick (4 ticks/s) along the lane
        double maxSpeed = 26.0;       // no more push once this fast along the lane (blocks/s)
        double lift = 0.25;           // small upward push per tick while boosted
        double width = 12.0;
        double minAlignment = 0.7;    // cos of the max angle between heading and lane (~45 deg)
        int neighbours = 2;
        boolean connectLobby = true;
        int maxLaneLength = 400;
        double heightOffset = -2.0;   // lane centre line relative to the island tops
        double bandBelow = 26.0;
        double bandAbove = 12.0;
        boolean showParticles = true;
        String particle = "Wind";
        int particlesPerLane = 2;
        double stormStrength = 0.9;
        double stormMaxSpeed = 9.0;
        boolean lightningEnabled = true;
        String lightningParticle = "Lightning";
        double lightningScale = 3.0;
        int lightningSegments = 3;
        int lightningMinSec = 6;
        int lightningMaxSec = 14;
        int lightningMinDist = 10;
        int lightningMaxDist = 26;
        String thunderSound = "SFX_Global_Weather_Thunder";

        static Config load(Path file) {
            Config c = new Config();
            try {
                if (Files.exists(file)) {
                    JsonObject r = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                    c.enabled = b(r, "enabled", c.enabled);
                    c.strength = d(r, "strength", c.strength);
                    c.maxSpeed = d(r, "maxSpeed", c.maxSpeed);
                    c.lift = d(r, "lift", c.lift);
                    c.width = d(r, "width", c.width);
                    c.minAlignment = d(r, "minAlignment", c.minAlignment);
                    c.neighbours = (int) d(r, "neighbours", c.neighbours);
                    c.connectLobby = b(r, "connectLobby", c.connectLobby);
                    c.maxLaneLength = (int) d(r, "maxLaneLength", c.maxLaneLength);
                    c.heightOffset = d(r, "heightOffset", c.heightOffset);
                    c.bandBelow = d(r, "bandBelow", c.bandBelow);
                    c.bandAbove = d(r, "bandAbove", c.bandAbove);
                    c.showParticles = b(r, "showParticles", c.showParticles);
                    c.particle = s(r, "particle", c.particle);
                    c.particlesPerLane = (int) d(r, "particlesPerLane", c.particlesPerLane);
                    JsonElement se = r.get("storm");
                    JsonObject st = se != null && se.isJsonObject() ? se.getAsJsonObject() : new JsonObject();
                    c.stormStrength = d(st, "pushStrength", c.stormStrength);
                    c.stormMaxSpeed = d(st, "maxPushSpeed", c.stormMaxSpeed);
                    c.lightningEnabled = b(st, "lightning", c.lightningEnabled);
                    c.lightningParticle = s(st, "lightningParticle", c.lightningParticle);
                    c.lightningScale = d(st, "lightningScale", c.lightningScale);
                    c.lightningSegments = (int) d(st, "lightningSegments", c.lightningSegments);
                    c.lightningMinSec = (int) d(st, "lightningMinSeconds", c.lightningMinSec);
                    c.lightningMaxSec = (int) d(st, "lightningMaxSeconds", c.lightningMaxSec);
                    c.lightningMinDist = (int) d(st, "lightningMinDistance", c.lightningMinDist);
                    c.lightningMaxDist = (int) d(st, "lightningMaxDistance", c.lightningMaxDist);
                    c.thunderSound = s(st, "thunderSound", c.thunderSound);
                }
            } catch (IOException | RuntimeException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read wind.json; using defaults");
            }
            c.save(file);
            return c;
        }

        void save(Path file) {
            JsonObject r = new JsonObject();
            r.addProperty("enabled", enabled);
            r.addProperty("strength", strength);
            r.addProperty("maxSpeed", maxSpeed);
            r.addProperty("lift", lift);
            r.addProperty("width", width);
            r.addProperty("minAlignment", minAlignment);
            r.addProperty("neighbours", neighbours);
            r.addProperty("connectLobby", connectLobby);
            r.addProperty("maxLaneLength", maxLaneLength);
            r.addProperty("heightOffset", heightOffset);
            r.addProperty("bandBelow", bandBelow);
            r.addProperty("bandAbove", bandAbove);
            r.addProperty("showParticles", showParticles);
            r.addProperty("particle", particle);
            r.addProperty("particlesPerLane", particlesPerLane);
            JsonObject st = new JsonObject();
            st.addProperty("pushStrength", stormStrength);
            st.addProperty("maxPushSpeed", stormMaxSpeed);
            st.addProperty("lightning", lightningEnabled);
            st.addProperty("lightningParticle", lightningParticle);
            st.addProperty("lightningScale", lightningScale);
            st.addProperty("lightningSegments", lightningSegments);
            st.addProperty("lightningMinSeconds", lightningMinSec);
            st.addProperty("lightningMaxSeconds", lightningMaxSec);
            st.addProperty("lightningMinDistance", lightningMinDist);
            st.addProperty("lightningMaxDistance", lightningMaxDist);
            st.addProperty("thunderSound", thunderSound);
            r.add("storm", st);
            try {
                Files.createDirectories(file.getParent());
                Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
                Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(r), StandardCharsets.UTF_8);
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not write wind.json");
            }
        }

        private static double d(JsonObject p, String k, double def) {
            JsonElement e = p.get(k);
            return e != null && e.isJsonPrimitive() ? e.getAsDouble() : def;
        }

        private static boolean b(JsonObject p, String k, boolean def) {
            JsonElement e = p.get(k);
            return e != null && e.isJsonPrimitive() ? e.getAsBoolean() : def;
        }

        private static String s(JsonObject p, String k, String def) {
            JsonElement e = p.get(k);
            return e != null && e.isJsonPrimitive() ? e.getAsString() : def;
        }
    }
}
