package com.skyislands.ghosts;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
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
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.hub.Spots;
import com.skyislands.portals.PortalFrames;
import com.skyislands.protect.IslandProtection;
import com.skyislands.social.Achievements;
import com.skyislands.social.Notice;
import com.skyislands.social.SocialStore;
import com.skyislands.ui.Sheet;
import com.skyislands.util.Builds;
import com.skyislands.util.Bursts;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Tick, Tock and Dong: three little ghosts of the server's own islands, at night. They hurt nobody and can't be hurt. Off until an admin types
 * /iadmin ghosts on. What they do: {@link GhostMind}. They are never saved with the world.
 */
public final class WildGhosts {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final long BEAT_MS = 50, TICKING_MS = 1_500;

    /** wild-ghosts.json */
    private static final class Saved {
        boolean on;
        /** Where an admin put them; without one a ghost has its usual place. {x, y, z} */
        Map<String, double[]> places = new LinkedHashMap<>();
    }

    private static final class One {
        final GhostMind mind;
        Ref<EntityStore> ref;
        long ticked;

        One(GhostMind mind) {
            this.mind = mind;
        }
    }

    private static volatile Saved saved = new Saved();
    private static Path file;
    private static ScheduledExecutorService timer;
    /** World thread of the sky world only. */
    private static final Map<GhostMind.Ghost, One> OUT = new EnumMap<>(GhostMind.Ghost.class);
    private static final Map<UUID, double[]> LAST = new HashMap<>();
    private static long before, tries;
    private static boolean warned;

    private WildGhosts() {
    }

    public static synchronized void install(@Nonnull Path folder) {
        if (timer != null) return;
        file = folder.resolve("wild-ghosts.json");
        try {
            if (Files.exists(file)) {
                Saved s = GSON.fromJson(Files.readString(file), Saved.class);
                if (s != null) {
                    if (s.places == null) s.places = new LinkedHashMap<>();
                    saved = s;
                }
            }
        } catch (IOException | RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] wild-ghosts.json can't be read: the ghosts stay away");
        }
        timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Ghosts");
            t.setDaemon(true);
            return t;
        });
        timer.scheduleWithFixedDelay(WildGhosts::tick, 20_000, BEAT_MS, TimeUnit.MILLISECONDS);
    }

    public static synchronized void stop() {
        if (timer != null) timer.shutdownNow();
        timer = null;
    }

    private static void tick() {
        if (!saved.on && OUT.isEmpty()) return;
        try {
            for (World w : new ArrayList<>(Universe.get().getWorlds().values())) if (IslandService.isSkyWorld(w)) {
                w.execute(() -> {
                    try {
                        beat(w);
                    } catch (RuntimeException | LinkageError e) {
                        if (!warned) LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The wild ghosts failed (further errors hidden)");
                        warned = true;
                    }
                });
                return;
            }
        } catch (RuntimeException e) {
            // the world is closing
        }
    }

    /** World thread. */
    private static void beat(World w) {
        Store<EntityStore> store = w.getEntityStore().getStore();
        long now = System.currentTimeMillis();
        if (!saved.on) {
            clear(store);
            return;
        }
        if (now - tries > 10_000 && OUT.size() < GhostMind.Ghost.values().length) {   // a place may not be loaded yet
            tries = now;
            for (GhostMind.Ghost g : GhostMind.Ghost.values()) if (!OUT.containsKey(g)) {
                double[] at = place(w, g);
                if (at != null) OUT.put(g, new One(new GhostMind(g, at[0], at[1], at[2], now + g.ordinal())));
            }
        }
        double dt = before == 0 ? 0.05 : Math.min(0.5, (now - before) / 1000.0);
        before = now;
        List<PlayerRef> players = new ArrayList<>(w.getPlayerRefs());
        List<GhostMind.Seen> seen = new ArrayList<>();
        for (int i = 0; i < players.size(); i++) {
            Vector3d p = players.get(i).getTransform().getPosition();
            double[] l = LAST.get(players.get(i).getUuid());
            double speed = l == null ? 0 : l[3] * 0.8 + 0.2 * Math.hypot(p.x - l[0], p.z - l[2]) / Math.max(dt, 0.01);   // smoothed: a player's place comes in jumps
            LAST.put(players.get(i).getUuid(), new double[]{p.x, p.y, p.z, Math.min(speed, 60)});
            seen.add(new GhostMind.Seen(i, p.x, p.y, p.z, speed));
        }
        if (LAST.size() > players.size() + 20) LAST.keySet().removeIf(id -> players.stream().noneMatch(p -> p.getUuid().equals(id)));
        boolean night = night(store);
        for (One o : OUT.values()) {
            int met = o.mind.step(dt, night, seen);
            show(w, store, o, now);
            if (met >= 0) met(players.get(met), o.mind.ghost);
        }
    }

    private static boolean night(Store<EntityStore> store) {
        WorldTimeResource time = store.getResource(WorldTimeResource.getResourceType());
        if (time == null) return false;
        int h = time.getCurrentHour();
        return h >= 20 || h < 5;
    }

    private static void show(World w, Store<EntityStore> store, One o, long now) {
        GhostMind m = o.mind;
        boolean there = o.ref != null && o.ref.isValid();
        double y = m.homeY + m.bob();
        if (m.mood == GhostMind.Mood.AWAY) {
            if (there) {
                Bursts.at(w, Bursts.PURPLE, m.x, y + 0.6, m.z, 0.7f);
                store.removeEntity(o.ref, RemoveReason.REMOVE);
            }
            o.ref = null;
            return;
        }
        // the ground is not flat: a little higher or lower than its own place, never through a wall
        int g = Builds.groundUnder(w.getChunkStore(), (int) Math.floor(m.x), (int) Math.floor(m.z), (int) Math.floor(m.homeY) + 4, (int) Math.floor(m.homeY) - 5);
        if (g != PortalFrames.NONE && g != PortalFrames.UNLOADED) y = g + 1 + m.bob();
        Rotation3f rot = Rotation3f.lookAt(Math.sin(m.angle), 0.0, Math.cos(m.angle));
        if (!there) {
            o.ref = spawn(store, m.ghost, m.x, y, m.z, rot);
            return;
        }
        TransformComponent t = store.getComponent(o.ref, TransformComponent.getComponentType());
        if (t != null) {
            double old = t.getPosition().y;
            t.setPosition(new Vector3d(m.x, old + Math.clamp(y - old, -0.12, 0.12), m.z));   // over a step it rises softly
            t.setRotation(rot);
        }
        if (now - o.ticked > TICKING_MS) {
            o.ticked = now;
            int i = SoundEvent.getAssetMap().getIndexOrDefault("SkyIslands_Ghost_Ticking", -1);
            if (i >= 0) SoundUtil.playSoundEvent3d(i, SoundCategory.Ambient, m.x, y, m.z, store);
        }
    }

    private static Ref<EntityStore> spawn(Store<EntityStore> store, GhostMind.Ghost g, double x, double y, double z, Rotation3f rot) {
        ModelAsset asset = ModelAsset.getAssetMap().getAsset("SkyIslands_Wild_Ghost_" + g.english);
        if (asset == null) return null;
        Model model = Model.createScaledModel(asset, 2f);
        Holder<EntityStore> h = EntityStore.REGISTRY.newHolder();
        h.addComponent(TransformComponent.getComponentType(), new TransformComponent(new Vector3d(x, y, z), rot));
        h.addComponent(HeadRotation.getComponentType(), new HeadRotation(rot));
        h.addComponent(UUIDComponent.getComponentType(), UUIDComponent.randomUUID());
        h.addComponent(ModelComponent.getComponentType(), new ModelComponent(model));
        h.addComponent(BoundingBox.getComponentType(), new BoundingBox(model.getBoundingBox()));
        h.addComponent(NetworkId.getComponentType(), new NetworkId(store.getExternalData().takeNextNetworkId()));
        h.ensureComponent(Invulnerable.getComponentType());
        h.ensureComponent(Intangible.getComponentType());
        h.ensureComponent(EntityStore.REGISTRY.getNonSerializedComponentType());
        return store.addEntity(h, AddReason.SPAWN);
    }

    private static void clear(Store<EntityStore> store) {
        for (One o : OUT.values()) if (o.ref != null && o.ref.isValid()) store.removeEntity(o.ref, RemoveReason.REMOVE);
        OUT.clear();
        LAST.clear();
        before = tries = 0;
    }

    /** The place an admin picked, or the usual one: beside the lobby's and the market's arrival point, on the ground. Null: not loaded yet. */
    private static double[] place(World w, GhostMind.Ghost g) {
        double[] own = saved.places.get(g.name());
        if (own != null && own.length == 3) return own;
        double[] hub = Spots.at(g == GhostMind.Ghost.TOCK ? Spots.Kind.MARKET : Spots.Kind.LOBBY);
        if (hub == null) return null;
        for (int i = 0; i < 12; i++) {   // the first spot around it with ground, far enough from the arrival point
            double a = (g.ordinal() * 2.4) + i * Math.PI / 6, r = g == GhostMind.Ghost.DONG ? 42 : 24;
            int x = (int) Math.floor(hub[0] + Math.cos(a) * r), z = (int) Math.floor(hub[2] + Math.sin(a) * r);
            int y = Builds.groundUnder(w.getChunkStore(), x, z, (int) hub[1] + 14, (int) hub[1] - 14);
            if (y == PortalFrames.UNLOADED) return null;
            if (y != PortalFrames.NONE) return new double[]{x + 0.5, y + 1, z + 0.5};
        }
        return null;
    }

    private static void met(PlayerRef p, GhostMind.Ghost g) {
        SocialStore.PlayerData d = SocialStore.player(p.getUuid().toString());
        if (d.ghostsMet == null) d.ghostsMet = new java.util.LinkedHashSet<>();
        if (!d.ghostsMet.add(g.name())) return;
        SocialStore.savePlayers();
        int n = d.ghostsMet.size();
        boolean french = com.skyislands.social.Fr.isFrench(p);
        Notice.TROPHY.show(p, french ? "Tu as rencontré " + g.french + " ! " + n + (n == 1 ? " fantôme sur 3." : " fantômes sur 3.") : "You met " + g.english + "! " + n + " of 3 ghosts.",
                n == 1 ? "Ghosts come out at night. Walk slowly, they are shy." : n == 3 ? "You met all three ghosts!" : "");
        if (n == GhostMind.Ghost.values().length) Achievements.check(p);
    }

    private static boolean save() {
        try {
            Path part = file.resolveSibling(file.getFileName() + ".part");
            Files.writeString(part, GSON.toJson(saved));
            Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save wild-ghosts.json");
            return false;
        }
    }

    /** /iadmin ghosts: how it is. /iadmin ghosts on|off. /iadmin ghosts <tick|tock|dong>: this ghost lives where the admin stands. */
    public static final class Admin extends AbstractPlayerCommand {
        public Admin() {
            super("ghosts", "The three wild ghosts: on, off, or where one lives");
            com.skyislands.moderation.CommandText.allowExtraWords(this);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef me, @Nonnull World world) {
            if (!IslandProtection.isAdmin(me)) return;
            String word = com.skyislands.moderation.CommandText.rest(ctx, getName(), 0, "").strip();
            GhostMind.Ghost g = GhostMind.Ghost.of(word);
            String said = "They come out at night, on the lobby and the market. They hurt nobody.";
            if (word.equalsIgnoreCase("on") || word.equalsIgnoreCase("off")) {
                boolean was = saved.on;
                saved.on = word.equalsIgnoreCase("on");
                if (!save()) {
                    saved.on = was;
                    said = "It could not be saved. Try again.";
                }
            } else if (g != null) {
                if (!IslandService.isSkyWorld(world)) said = "Ghosts only live in the sky world.";
                else {
                    Vector3d at = me.getTransform().getPosition();
                    saved.places.put(g.name(), new double[]{at.x, at.y, at.z});
                    save();
                    One o = OUT.remove(g);   // it comes again at its new place within 10 seconds
                    if (o != null && o.ref != null && o.ref.isValid()) store.removeEntity(o.ref, RemoveReason.REMOVE);
                    said = "This ghost lives here now.";
                }
            } else if (!word.isEmpty()) said = "Type on, off, tick, tock or dong.";
            Sheet s = new Sheet("Wild ghosts").sign(Sheet.Sign.STAR).hint(said);
            s.fact(Sheet.Sign.CHECK, "Wild ghosts", saved.on ? "On" : "Off");
            for (GhostMind.Ghost one : GhostMind.Ghost.values()) {
                double[] p = saved.places.get(one.name());
                s.fact(Sheet.Sign.HOME, com.skyislands.social.Fr.isFrench(me) ? one.french : one.english, p == null ? "Its usual place" : Math.round(p[0]) + ", " + Math.round(p[1]) + ", " + Math.round(p[2]));
            }
            s.open(me);
        }
    }
}
