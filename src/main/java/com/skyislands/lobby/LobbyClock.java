package com.skyislands.lobby;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.portals.PortalFrames;
import com.skyislands.protect.IslandProtection;
import com.skyislands.ui.Sheet;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * The hands of the lobby's clock tower turn. The tower and its faces stay as they were built: only the blocks that were the hands make room
 * for two models a face, and /iadmin clock off puts every one of them back. The server turns the hands by the time, so everybody sees the
 * same hour. The models are never saved with the world. What the numbers mean: {@link ClockPlan}.
 */
public final class LobbyClock {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String MIDDLE = "N1F_Wallpaper_Block_Purple", CORNER = "Rock_Marble_Brick_Ornate", HAND = "N1F_Wood_Bluewood_Planks", TAIL = "Metal_Gold_Pipe_Large_Mouthpiece";
    private static final long BEAT_MS = 50;
    private static final int AROUND = 28, BELOW = 20, ABOVE = 75;
    private static final double SEEN = 220;
    private static final float SCALE = 4;

    private static final class Was {
        int x, y, z, turn;
        String name;
    }

    /** lobby-clock.json */
    private static final class Saved {
        boolean on;
        ClockPlan.Mode mode = ClockPlan.Mode.GAME;
        /** FAST: seconds for a full circle of the long hand. */
        int seconds = 60;
        /** The hands turn the other way around (if the game counts a roll the other way). */
        boolean flipped;
        String world;
        List<ClockPlan.Face> faces = new ArrayList<>();
        /** The blocks that were the hands. */
        List<Was> blocks = new ArrayList<>();
    }

    private static final class Hands {
        Ref<EntityStore> minute, hour;
        double m, h;
    }

    private static volatile Saved saved = new Saved();
    private static Path file;
    private static boolean broken, warned;
    private static ScheduledExecutorService timer;
    /** One for each face; only touched on the clock's world thread. */
    private static final List<Hands> OUT = new ArrayList<>();

    private LobbyClock() {
    }

    public static synchronized void install(@Nonnull Path folder) {
        if (timer != null) return;
        file = folder.resolve("lobby-clock.json");
        try {
            if (Files.exists(file)) {
                Saved s = GSON.fromJson(Files.readString(file), Saved.class);
                if (s == null || s.faces == null || s.blocks == null) throw new IOException("it is empty");
                if (s.mode == null) s.mode = ClockPlan.Mode.GAME;
                saved = s;
            }
        } catch (IOException | RuntimeException e) {
            broken = true;   // never written over: it knows the blocks
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] lobby-clock.json can't be read: the clock's hands stay away");
        }
        timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Clock");
            t.setDaemon(true);
            return t;
        });
        timer.scheduleWithFixedDelay(LobbyClock::tick, 15_000, BEAT_MS, TimeUnit.MILLISECONDS);
    }

    public static synchronized void stop() {
        if (timer != null) timer.shutdownNow();
        timer = null;
    }

    private static void tick() {
        Saved s = saved;
        if (!s.on || s.world == null) return;
        try {
            World w = Universe.get().getWorld(s.world);
            if (w != null) w.execute(() -> {
                try {
                    beat(w);
                } catch (RuntimeException | LinkageError e) {
                    if (!warned) LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The lobby's clock failed (further errors hidden)");
                    warned = true;
                }
            });
        } catch (RuntimeException e) {
            // the world is closing
        }
    }

    /** World thread. */
    private static void beat(World w) {
        Saved s = saved;
        if (!s.on || s.faces.isEmpty()) return;
        ClockPlan.Face first = s.faces.getFirst();
        boolean near = false;
        for (PlayerRef p : w.getPlayerRefs()) {
            Vector3d at = p.getTransform().getPosition();
            if (Math.hypot(at.x - first.x(), at.z - first.z()) < SEEN) near = true;
        }
        if (!near) return;
        Store<EntityStore> store = w.getEntityStore().getStore();
        double seconds = seconds(store, s);
        while (OUT.size() < s.faces.size()) OUT.add(new Hands());
        for (int i = 0; i < s.faces.size(); i++) {
            ClockPlan.Face f = s.faces.get(i);
            if (PortalFrames.blockAt(w.getChunkStore(), f.x(), f.y(), f.z()) < 0) continue;   // not loaded
            Hands h = OUT.get(i);
            h.hour = turn(store, f, h.hour, "SkyIslands_Clock_Hand_Hour", 0.2, h.h, h.h = ClockPlan.next(h.h, ClockPlan.hour(seconds)), s.flipped);
            h.minute = turn(store, f, h.minute, "SkyIslands_Clock_Hand_Minute", 0.55, h.m, h.m = ClockPlan.next(h.m, ClockPlan.minute(seconds)), s.flipped);
        }
    }

    private static double seconds(Store<EntityStore> store, Saved s) {
        if (s.mode == ClockPlan.Mode.FAST) return ClockPlan.fast(System.currentTimeMillis(), s.seconds);
        WorldTimeResource time = s.mode == ClockPlan.Mode.GAME ? store.getResource(WorldTimeResource.getResourceType()) : null;
        return (time == null ? LocalTime.now() : time.getGameDateTime().toLocalTime()).toNanoOfDay() / 1e9;
    }

    private static Ref<EntityStore> turn(Store<EntityStore> store, ClockPlan.Face f, Ref<EntityStore> ref, String model, double before, double was, double degrees, boolean flipped) {
        boolean there = ref != null && ref.isValid();
        if (there && Math.abs(degrees - was) < 1e-4) return ref;
        Rotation3f rot = Rotation3f.lookAt(f.fx(), 0.0, f.fz());
        rot.setRoll((float) Math.toRadians(flipped ? -degrees : degrees));
        if (there) {
            TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
            if (t != null) t.setRotation(rot);
            return ref;
        }
        ModelAsset asset = ModelAsset.getAssetMap().getAsset(model);
        if (asset == null) return null;
        Model m = Model.createScaledModel(asset, SCALE);
        double[] at = f.axis(before);
        Holder<EntityStore> h = EntityStore.REGISTRY.newHolder();
        h.addComponent(TransformComponent.getComponentType(), new TransformComponent(new Vector3d(at[0], at[1], at[2]), rot));
        h.addComponent(HeadRotation.getComponentType(), new HeadRotation(rot));
        h.addComponent(UUIDComponent.getComponentType(), UUIDComponent.randomUUID());
        h.addComponent(ModelComponent.getComponentType(), new ModelComponent(m));
        h.addComponent(BoundingBox.getComponentType(), new BoundingBox(m.getBoundingBox()));
        h.addComponent(NetworkId.getComponentType(), new NetworkId(store.getExternalData().takeNextNetworkId()));
        h.ensureComponent(Invulnerable.getComponentType());
        h.ensureComponent(Intangible.getComponentType());
        h.ensureComponent(EntityStore.REGISTRY.getNonSerializedComponentType());
        return store.addEntity(h, AddReason.SPAWN);
    }

    // ------------------------------------------------------------------ on and off (world thread)

    private static int id(String name) {
        return PortalFrames.blockIdByName(new String[]{name});
    }

    /** The faces around this place: a purple block with four golden ones at its corners, a wall behind it and nothing in front. */
    private static List<ClockPlan.Face> find(ChunkStore cs, int px, int py, int pz) {
        int middle = id(MIDDLE), corner = id(CORNER);
        List<ClockPlan.Face> out = new ArrayList<>();
        if (middle <= 0 || corner <= 0) return out;
        int[][] ways = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int y = Math.max(8, py - BELOW); y <= Math.min(311, py + ABOVE); y++) {
            for (int x = px - AROUND; x <= px + AROUND; x++) {
                for (int z = pz - AROUND; z <= pz + AROUND; z++) {
                    if (PortalFrames.blockAt(cs, x, y, z) != middle) continue;
                    for (int[] w : ways) {
                        ClockPlan.Face f = new ClockPlan.Face(x, y, z, w[0], w[1]);
                        if (at(cs, f, 1, 1, 0) == corner && at(cs, f, -1, 1, 0) == corner && at(cs, f, 1, -1, 0) == corner && at(cs, f, -1, -1, 0) == corner
                                && at(cs, f, 0, 0, -1) > 0 && at(cs, f, 2, 2, -1) > 0 && at(cs, f, 0, 0, 1) == 0) out.add(f);
                    }
                }
            }
        }
        return out;
    }

    private static int at(ChunkStore cs, ClockPlan.Face f, int right, int up, int out) {
        int[] c = f.cell(right, up, out);
        return PortalFrames.blockAt(cs, c[0], c[1], c[2]);
    }

    private static String on(World w, Vector3d me) {
        if (saved.on) return "The hands turn already.";
        ChunkStore cs = w.getChunkStore();
        List<ClockPlan.Face> faces = find(cs, (int) Math.floor(me.x), (int) Math.floor(me.y), (int) Math.floor(me.z));
        if (faces.isEmpty()) return "No clock here. Stand at the foot of the clock tower and try again.";
        int hand = id(HAND), tail = id(TAIL);
        List<Was> blocks = new ArrayList<>();
        for (ClockPlan.Face f : faces) {
            List<int[]> cells = ClockPlan.hands();
            for (int[] q : cells) {
                int[] c = f.cell(q[0], q[1], 0);
                int there = PortalFrames.blockAt(cs, c[0], c[1], c[2]);
                if (there <= 0 || there != hand && there != tail) continue;
                Was b = new Was();
                b.x = c[0];
                b.y = c[1];
                b.z = c[2];
                b.turn = PortalFrames.rotationAt(cs, c[0], c[1], c[2]);
                b.name = BlockType.getAssetMap().getAsset(there).getId();
                blocks.add(b);
            }
        }
        Saved old = saved, s = copy(old);
        s.on = true;
        s.world = w.getName();
        s.faces = faces;
        s.blocks = blocks;
        saved = s;
        if (!save()) {   // written down before a block goes
            saved = old;
            return "It could not be saved. Nothing was changed.";
        }
        for (Was b : blocks) PortalFrames.setAtIndex(cs, b.x, b.y, b.z, 0, 0);
        return "The hands turn now.";
    }

    private static String off(World w) {
        if (!saved.on) return "The hands stand still already.";
        if (!w.getName().equals(saved.world)) return "The clock is in another world. Go there first.";
        ChunkStore cs = w.getChunkStore();
        for (Was b : saved.blocks) if (PortalFrames.blockAt(cs, b.x, b.y, b.z) < 0) return "The clock is too far away. Go there first.";
        Saved old = saved, s = copy(old);
        s.on = false;
        saved = s;
        if (!save()) {
            saved = old;
            return "It could not be saved. Nothing was changed.";
        }
        Store<EntityStore> store = w.getEntityStore().getStore();
        for (Hands h : OUT) for (Ref<EntityStore> r : new Ref[]{h.minute, h.hour}) if (r != null && r.isValid()) store.removeEntity(r, RemoveReason.REMOVE);
        OUT.clear();
        for (Was b : s.blocks) if (PortalFrames.blockAt(cs, b.x, b.y, b.z) == 0) PortalFrames.setAtIndex(cs, b.x, b.y, b.z, id(b.name), b.turn);
        return "The hands stand still, as they were built.";
    }

    private static Saved copy(Saved s) {
        return GSON.fromJson(GSON.toJson(s), Saved.class);
    }

    private static boolean save() {
        if (broken) return false;
        try {
            Path part = file.resolveSibling(file.getFileName() + ".part");
            Files.writeString(part, GSON.toJson(saved));
            Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save lobby-clock.json");
            return false;
        }
    }

    /** /iadmin clock: how it is. on, off, game, real, fast, fast 30, flip. */
    public static final class Admin extends AbstractPlayerCommand {
        public Admin() {
            super("clock", "The hands of the lobby's clock: on, off, and what time they show");
            com.skyislands.moderation.CommandText.allowExtraWords(this);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef me, @Nonnull World world) {
            if (!IslandProtection.isAdmin(me)) return;
            String[] words = com.skyislands.moderation.CommandText.rest(ctx, getName(), 0, "").strip().split("\\s+");
            ClockPlan.Mode mode = ClockPlan.Mode.of(words[0]);
            String said = "Everybody sees the same time.";
            if (broken) said = "The clock's file can't be read. Look at lobby-clock.json first.";
            else if (words[0].equalsIgnoreCase("on")) said = on(world, me.getTransform().getPosition());
            else if (words[0].equalsIgnoreCase("off")) said = off(world);
            else if (mode != null || words[0].equalsIgnoreCase("flip")) {
                Saved old = saved, s = copy(old);
                said = "Changed.";
                if (mode == null) s.flipped = !s.flipped;
                else s.mode = mode;
                if (mode == ClockPlan.Mode.FAST && words.length > 1) {
                    try {
                        s.seconds = Math.clamp(Integer.parseInt(words[1]), ClockPlan.FASTEST, ClockPlan.SLOWEST);
                    } catch (NumberFormatException e) {
                        said = "Seconds are a number, for example: fast 30.";
                        s = old;
                    }
                }
                saved = s;
                if (s != old && !save()) {
                    saved = old;
                    said = "It could not be saved. Nothing was changed.";
                }
            } else if (!words[0].isEmpty()) said = "Type on, off, game, real, fast or flip.";
            if (!words[0].isEmpty()) LOG.at(Level.INFO).log("[SkyIslands] " + me.getUsername() + " used /iadmin clock " + String.join(" ", words) + ": " + said);
            Sheet s = new Sheet("Lobby clock").sign(Sheet.Sign.STAR).hint(said);
            s.fact(Sheet.Sign.CHECK, "Turning hands", saved.on ? "On" : "Off");
            s.fact(Sheet.Sign.STAR, "Time shown", switch (saved.mode) {
                case GAME -> "The game's day";
                case REAL -> "The real time";
                case FAST -> "Fast, to look at";
            });
            if (saved.mode == ClockPlan.Mode.FAST) s.fact(Sheet.Sign.STAR, "Seconds for one circle", Integer.toString(saved.seconds));
            s.open(me);
        }
    }
}
