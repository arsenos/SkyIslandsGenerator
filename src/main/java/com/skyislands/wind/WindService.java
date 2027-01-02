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
import com.skyislands.hub.Spots;
import com.skyislands.worldgen.IslandShaper;
import com.skyislands.worldgen.ShaperCache;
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
 * The two layers of wind corridors over the island world (Pull #60, {@link WindField}), which push gliding players only, plus the
 * storm effects (sideways gusts on airborne players, lightning near players) that SkyEvents turns
 * on during a storm. One daemon ticker; every entity change runs on the world thread. Settings in
 * wind.json.
 */
public final class WindService {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final long TICK_MS = 125L;
    private static final double TICK = TICK_MS / 1000.0;
    /** The storm was tuned for four pushes a second, and where somebody is going is measured that often too. */
    private static final int SLOW = 2;
    private static final long RISING_MS = 30_000L;

    private static final class WorldState {
        volatile List<WindField.Rising> rising = List.of();
        long risingAt;
        long tick;
        long nextLightningAt;
        final Map<UUID, double[]> lastPos = new ConcurrentHashMap<>(); // x, y, z, millis, speed x, y, z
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
        LOG.at(Level.INFO).log("[SkyIslands] Wind corridors " + (config.enabled ? "enabled" : "disabled")
                + " (" + config.speed + " blocks a second).");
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
        if (c.enabled && now - ws.risingAt > RISING_MS) {   // the lobby or the market may have moved
            ws.rising = rising(world, c);
            ws.risingAt = now;
        }
        boolean slow = ws.tick % SLOW == 0;
        Store<EntityStore> store = world.getEntityStore().getStore();
        boolean showParticles = c.enabled && c.showParticles && ws.tick % 8 == 0;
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
            double[] last = ws.lastPos.get(id);
            if (last == null || slow) {
                double[] next = {pos.x, pos.y, pos.z, now, 0, 0, 0};
                double dt = last == null ? 0 : (now - last[3]) / 1000.0;
                if (dt > 0.05 && dt < 2.0 && Math.hypot(pos.x - last[0], pos.z - last[2]) / dt <= Math.max(120, c.speed * 1.5)) {   // faster = a teleport
                    for (int i = 0; i < 3; i++) next[4 + i] = (next[i] - last[i]) / dt;
                }
                ws.lastPos.put(id, last = next);
            }
            double vx = last[4], vz = last[6];
            MovementStatesComponent msc = store.getComponent(ref, MovementStatesComponent.getComponentType());
            MovementStates ms = msc == null ? null : msc.getMovementStates();
            boolean gliding = ms != null && ms.gliding;
            boolean airborne = ms != null && !ms.onGround && !ms.inFluid && !ms.flying && !ms.mounting
                    && !ms.passenger && !ms.climbing;

            double addX = 0, addY = 0, addZ = 0;
            if (c.enabled && gliding) {
                double[] v = {last[4], last[5], last[6]};
                WindField.Force f = c.force();
                WindField.Wind wind = WindField.at(pos.x, pos.y, pos.z);
                if (wind != null) {
                    double[] push = WindField.push(wind, f, v, TICK);
                    addX += push[0];
                    addY += push[1];
                    addZ += push[2];
                }
                for (WindField.Rising r : ws.rising) addY += WindField.lift(r, f, pos.x, pos.y, pos.z, v[1], TICK);
            }
            if (storm && slow && airborne) {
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
            if (showParticles) show(ws.rising, c, pos, ref, store, rnd);
        }
        ws.lastPos.keySet().retainAll(seen);

        if (storm && c.lightningEnabled && !players.isEmpty() && now >= ws.nextLightningAt) {
            int lo = Math.max(2, c.lightningMinSec), hi = Math.max(lo, c.lightningMaxSec);
            ws.nextLightningAt = now + (lo + rnd.nextInt(hi - lo + 1)) * 1000L;
            strikeNear(world, store, players.get(rnd.nextInt(players.size())), players, c, rnd);
        }
    }

    /** Streaks of wind around a player in a corridor or up to 40 below one, and in the rising winds nearby. Only they see them. */
    private static void show(List<WindField.Rising> rising, Config c, Vector3d pos, Ref<EntityStore> viewer, Store<EntityStore> store, ThreadLocalRandom rnd) {
        List<Ref<EntityStore>> to = List.of(viewer);
        try {
            for (int i = 0; i < c.streaks; i++) {
                double x = pos.x + rnd.nextDouble(-30, 30), y = Math.max(pos.y + rnd.nextDouble(-10, 14), WindField.LOW + 2), z = pos.z + rnd.nextDouble(-30, 30);
                WindField.Wind w = y - pos.y > 40 ? null : WindField.at(x, y, z);
                if (w != null) ParticleUtil.spawnParticleEffect(c.particle, x, y, z, (float) Math.atan2(-w.x(), -w.z()), 0f, 0f, null, to, store);
            }
            for (WindField.Rising r : rising) {
                if (Math.hypot(pos.x - r.x(), pos.z - r.z()) > 90) continue;
                for (int i = 0; i < c.streaks; i++) {
                    double a = rnd.nextDouble(Math.PI * 2), far = r.radius() * Math.sqrt(rnd.nextDouble());
                    double y = Math.clamp(pos.y + rnd.nextDouble(-12, 30), r.ground(), Math.max(r.ground(), WindField.LOW));
                    ParticleUtil.spawnParticleEffect(c.particle, r.x() + Math.cos(a) * far, y, r.z() + Math.sin(a) * far, 0f, (float) (Math.PI / 2), 0f, null, to, store);
                }
            }
        } catch (RuntimeException e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Wind particle failed");
        }
    }

    // ------------------------------------------------------------------ rising winds

    /** One at the lobby and one at the market, where they are now: a few blocks ahead of where people arrive. */
    private static List<WindField.Rising> rising(World world, Config c) {
        List<WindField.Rising> out = new ArrayList<>();
        for (Spots.Kind k : new Spots.Kind[]{Spots.Kind.LOBBY, Spots.Kind.MARKET}) {
            try {
                Spots.Spot s = Spots.get(k);
                double[] at;
                double dx = 1, dz = 0;
                if (s != null) {
                    if (!s.world().equals(world.getName())) continue;
                    at = s.at();
                    Vector3d look = s.transform().getDirection();
                    double l = Math.hypot(look.x, look.z);
                    if (l > 1e-3) {
                        dx = look.x / l;
                        dz = look.z / l;
                    }
                } else {
                    IslandPlot p = k == Spots.Kind.LOBBY ? Spots.lobby() : Spots.market();
                    IslandShaper shape = p == null ? null : ShaperCache.ready(p);
                    if (shape == null) continue;   // the next look finds it
                    at = shape.spawnPoint();
                }
                out.add(new WindField.Rising(at[0] + dx * c.risingAhead, at[1], at[2] + dz * c.risingAhead, c.risingRadius));
            } catch (RuntimeException e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] No rising wind at the " + k.id());
            }
        }
        return List.copyOf(out);
    }

    // ------------------------------------------------------------------ for admins

    /** /iadmin wind: the wind where an admin is, and how fast they go. World thread. */
    @Nonnull
    static String tell(@Nonnull PlayerRef p, @Nonnull World world) {
        Vector3d pos = p.getTransform().getPosition();
        WorldState ws = WORLDS.get(world.getName());
        double[] last = ws == null ? null : ws.lastPos.get(p.getUuid());
        long going = last == null ? 0 : Math.round(Math.sqrt(last[4] * last[4] + last[5] * last[5] + last[6] * last[6]));
        String where = "You are at height " + (int) Math.floor(pos.y) + " and go " + going + " blocks a second. ";
        if (!config.enabled) return where + "The wind is off.";
        WindField.Wind w = IslandService.isSkyWorld(world) ? WindField.at(pos.x, pos.y, pos.z) : null;
        if (w != null) return where + "The wind blows " + WindField.way(w) + ", up to " + Math.round(config.speed) + " blocks a second.";
        if (ws != null) for (WindField.Rising r : ws.rising) if (r.share(pos.x, pos.y, pos.z) > 0) return where + "You are in a rising wind.";
        return where + "No wind here. It blows from height " + WindField.LOW + " up.";
    }

    /** /iadmin wind 110: how fast the corridors carry from now on. Saved. */
    static void speed(double blocks) {
        config.speed = Math.clamp(blocks, 20.0, 300.0);
        config.gain = Math.max(20, config.speed / 4);   // full speed within about five seconds
        config.save(configFile);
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
        /**
         * Off since Jan 2, 2027 (Sam: the air currents are disabled, the code stays). Kept under a new name in wind.json, "corridorsOn", so the
         * "enabled": true of an older file doesn't switch them on again. To bring them back: put "corridorsOn": true there and restart.
         */
        boolean enabled = false;
        /** Pull #60: Sam picked a safe speed to start with, in place of 50 times the old one. */
        volatile double speed = 100;      // blocks a second, in the direction of the corridor
        volatile double gain = 25;        // how much faster each second
        double lift = 8;                  // holds a level glide up, blocks a second each second
        double rise = 14;                 // the rising winds at the lobby and the market
        double risingRadius = 7;
        double risingAhead = 24;          // blocks ahead of the arrival point
        boolean showParticles = true;
        String particle = "Wind";
        int streaks = 3;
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

        WindField.Force force() {
            return new WindField.Force(speed, gain, lift, rise);
        }

        static Config load(Path file) {
            Config c = new Config();
            try {
                if (Files.exists(file)) {
                    JsonObject r = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                    c.enabled = b(r, "corridorsOn", c.enabled);
                    c.speed = Math.clamp(d(r, "corridorSpeed", c.speed), 20.0, 300.0);   // the old lanes' settings are left out
                    c.gain = Math.clamp(d(r, "corridorGain", c.gain), 1.0, 200.0);
                    c.lift = Math.clamp(d(r, "corridorLift", c.lift), 0.0, 40.0);
                    c.rise = Math.clamp(d(r, "risingSpeed", c.rise), 0.0, 40.0);
                    c.risingRadius = Math.clamp(d(r, "risingRadius", c.risingRadius), 2.0, 40.0);
                    c.risingAhead = Math.clamp(d(r, "risingAhead", c.risingAhead), -100.0, 100.0);
                    c.showParticles = b(r, "showParticles", c.showParticles);
                    c.particle = s(r, "particle", c.particle);
                    c.streaks = Math.clamp((int) d(r, "streaks", c.streaks), 0, 12);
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
            r.addProperty("corridorsOn", enabled);
            r.addProperty("corridorSpeed", speed);
            r.addProperty("corridorGain", gain);
            r.addProperty("corridorLift", lift);
            r.addProperty("risingSpeed", rise);
            r.addProperty("risingRadius", risingRadius);
            r.addProperty("risingAhead", risingAhead);
            r.addProperty("showParticles", showParticles);
            r.addProperty("particle", particle);
            r.addProperty("streaks", streaks);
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
