package com.skyislands.portals;

import com.google.gson.Gson;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.server.core.entity.AnimationUtils;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The models of the World portal: the island behind it, three balloons, seven isles with a building each, gears and the swirl.
 * Where each one stands is in world-portal.json, written together with the models. They are never saved with the world:
 * whoever shows them also takes them away. The walkway is made of real blocks (two prefabs). How the isles move: {@link PortalGate}; when: {@link WorldPortalClock}. World thread only.
 */
public final class WorldPortalModels {

    private static final String PLAN = "/world-portal.json";

    /** One model of the plan. closed = how far an isle moves, in blocks, when the portal is closed. Null for what stays. */
    public static final class Piece {
        public String model;
        public String kind;
        public float scale;
        public double x;
        public double y;
        public double z;
        public double[] closed;
        /** Where a goblin looks, in the plan's x and z. Null: as the portal does. */
        public double[] look;
    }

    private static final class Plan {
        List<Piece> pieces;
    }

    private record Part(Piece piece, Ref<EntityStore> ref) {
    }

    /** A goblin. {@code hops}: when it saw somebody (nanoTime), 0: nobody is near. */
    private static final class Goblin {
        final Piece piece;
        final Ref<EntityStore> ref;
        long hops;
        /** When it began to play because the gate opens (nanoTime), or 0. */
        long blown;
        boolean waves;
        final GoblinTalk.Who who;
        /** When it began its cartwheel, when it last shouted, and until when its words stay (nanoTime), or 0. */
        long rolls, tooted, talks;
        /** Somebody is right beside it. */
        boolean close;
        /** Where it looks now, and where it wants to look: the angle around the y axis, 0 = south. */
        double angle, goal;

        Goblin(Piece piece, Ref<EntityStore> ref) {
            this.piece = piece;
            this.ref = ref;
            this.who = GoblinTalk.who(piece.model);
        }

        boolean fishes() {
            return piece.model.contains("Goblin_Fish");
        }

        /** Plays the trumpet, on a turning stand: it raises the horn and blows, and doesn't hop. */
        boolean blows() {
            return piece.model.contains("Goblin_Trumpet");
        }
    }

    /** A goblin sees a player this close, in blocks; it forgets them a little further away. */
    private static final double SEES = 9, FORGETS = 12;
    /** Not through the walkway or the island: only who is about as high. */
    private static final double LEVEL = 4;
    /** How far a goblin turns in one step (30 a second), and how far to a side the ones with trumpets do: they never turn their back to the gate. */
    private static final double TURNS = Math.toRadians(8), ASIDE = Math.toRadians(60), SHY = Math.toRadians(40);
    private static final double GREETS = 3, BLOWS = 8;

    private final List<Ref<EntityStore>> refs = new ArrayList<>();
    private final List<List<Part>> isles = new ArrayList<>();
    /** The pieces of each isle's building, the lowest first, and the ones that stand or come down. */
    private final List<List<Piece>> houses = new ArrayList<>();
    private final List<List<Part>> built = new ArrayList<>();
    private final List<Goblin> goblins = new ArrayList<>();
    private GoblinTalk talk = GoblinTalk.start();
    private int x, y, z, fx, fz;

    /** Somebody near the portal: where, and in which language a goblin talks to them. */
    record Visitor(@Nonnull Vector3d at, boolean french) {
    }

    @Nonnull
    public static List<Piece> plan() throws IOException {
        try (InputStream in = WorldPortalModels.class.getResourceAsStream(PLAN)) {
            if (in == null) throw new IOException(PLAN + " is not in the mod");
            return new Gson().fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), Plan.class).pieces;
        }
    }

    /**
     * Shows the whole portal. x, y, z = the walkway's floor block under the swirl; (fx, fz) = where the portal looks.
     * Closed: the isles guard the swirl and have no building; the gate opens when a player comes.
     */
    public int show(@Nonnull Store<EntityStore> store, int x, int y, int z, int fx, int fz, boolean open) throws IOException {
        List<Piece> all = plan();
        for (Piece p : all) if (ModelAsset.getAssetMap().getAsset(p.model) == null) throw new IOException("no model " + p.model);
        hide(store);
        this.x = x;
        this.y = y;
        this.z = z;
        this.fx = fx;
        this.fz = fz;
        for (int i = 0; i < PortalGate.ISLES.size(); i++) {
            isles.add(new ArrayList<>());
            houses.add(new ArrayList<>());
            built.add(new ArrayList<>());
        }
        for (Piece p : all) {
            int isle = PortalGate.ISLES.indexOf(p.kind.substring(p.kind.indexOf('_') + 1));
            if (isle >= 0 && p.kind.startsWith("house_")) {
                houses.get(isle).add(p);
                continue;
            }
            boolean moves = isle >= 0 && p.kind.startsWith("isle_");
            double[] to = moves && !open ? PortalGate.closed(isle, -1) : null, from = moves ? PortalGate.open(isle) : null;
            Vector3d at = to == null ? world(p.x, p.y, p.z) : world(p.x + to[0] - from[0], p.y + to[1] - from[1], p.z + to[2] - from[2]);
            Ref<EntityStore> ref = spawn(store, p, at.x, at.y, at.z, fx, fz);
            refs.add(ref);
            if (moves) isles.get(isle).add(new Part(p, ref));
            if (p.kind.equals("goblin")) {
                Goblin g = new Goblin(p, ref);
                g.angle = g.goal = home(p);
                goblins.add(g);
            }
        }
        for (List<Piece> h : houses) h.sort(java.util.Comparator.comparingDouble(p -> p.y));
        if (open) for (int i = 0; i < houses.size(); i++) build(store, i, PortalGate.DONE);
        WorldPortalClock.at(store, this, open);
        return refs.size() + built.stream().mapToInt(List::size).sum();
    }

    /** False when the game took them away with the land they stood on. */
    boolean there() {
        for (Ref<EntityStore> r : refs) if (r == null || !r.isValid()) return false;
        return !refs.isEmpty();
    }

    public void hide(@Nonnull Store<EntityStore> store) {
        for (Ref<EntityStore> r : refs) if (r != null && r.isValid()) store.removeEntity(r, RemoveReason.REMOVE);
        refs.clear();
        for (int i = 0; i < built.size(); i++) clear(store, i);
        isles.clear();
        houses.clear();
        built.clear();
        goblins.clear();
        talk = GoblinTalk.start();
        WorldPortalClock.gone(store);
    }

    /** A place of the plan in the world. The plan looks to +z: it turns to where the portal looks. Its z starts at the block's edge, its x in the middle. */
    @Nonnull
    Vector3d world(double px, double py, double pz) {
        double dz = pz - 0.5;
        return new Vector3d(x + 0.5 + px * fz + dz * fx, y + py, z + 0.5 - px * fx + dz * fz);
    }

    /** The other way round: {to the right, above the walkway's floor, away from the swirl}. */
    @Nonnull
    double[] plan(@Nonnull Vector3d at) {
        double dx = at.x - x - 0.5, dz = at.z - z - 0.5;
        return new double[]{dx * fz - dz * fx, at.y - y - 1, dx * fx + dz * fz + 0.5};
    }

    /** How far to turn around the y axis from the plan to the world. */
    double turned() {
        return Math.atan2(fx, fz);
    }

    /** Brings an isle to this place of its top. */
    void move(@Nonnull Store<EntityStore> store, int isle, @Nonnull double[] to) {
        double[] from = PortalGate.open(isle);
        for (Part q : isles.get(isle)) put(store, q.ref(), world(q.piece().x + to[0] - from[0], q.piece().y + to[1] - from[1], q.piece().z + to[2] - from[2]));
    }

    /** The building of an isle, {@code t} seconds after the spin began: its pieces come down one after the other. */
    void build(@Nonnull Store<EntityStore> store, int isle, double t) {
        List<Piece> all = houses.get(isle);
        List<Part> there = built.get(isle);
        for (int i = 0; i < all.size(); i++) {
            double since = t - PortalGate.starts(isle, i, all.size());
            if (since < 0) return;
            Piece p = all.get(i);
            Vector3d at = world(p.x, p.y + PortalGate.height(since), p.z);
            if (i < there.size()) put(store, there.get(i).ref(), at);
            else there.add(new Part(p, spawn(store, p, at.x, at.y, at.z, fx, fz)));
        }
    }

    /** Takes the building of an isle away. */
    void clear(@Nonnull Store<EntityStore> store, int isle) {
        for (Part q : built.get(isle)) if (q.ref() != null && q.ref().isValid()) store.removeEntity(q.ref(), RemoveReason.REMOVE);
        built.get(isle).clear();
    }

    private static void put(Store<EntityStore> store, Ref<EntityStore> ref, Vector3d at) {
        if (ref == null || !ref.isValid()) return;
        TransformComponent c = store.getComponent(ref, TransformComponent.getComponentType());
        if (c != null) c.setPosition(at);
    }

    /** Sam: "goblins arent reacting to me". Who comes close is seen: the goblin turns to them, step by step, hops twice and waves, then goes on with what it did. The two on top raise their trumpet. {@code look}: turn now, a few times a second. */
    void goblins(@Nonnull Store<EntityStore> store, @Nonnull List<Visitor> players, boolean look, long now) {
        for (Goblin g : goblins) {
            if (!g.ref.isValid()) continue;
            Vector3d at = world(g.piece.x, g.piece.y, g.piece.z);
            if (look) {
                Vector3d who = null;
                boolean french = false;
                double near = g.hops == 0 ? SEES : FORGETS;
                for (Visitor v : players) {
                    Vector3d p = v.at();
                    double d = p.distance(at);
                    if (d > near || Math.abs(p.y - at.y) > LEVEL) continue;
                    near = d;
                    who = p;
                    french = v.french();
                }
                boolean came = who != null && near < GoblinTalk.ACTS && !g.close;
                g.close = who != null && near < (g.close ? GoblinTalk.ACTS + 1 : GoblinTalk.ACTS);
                if (who != null) talk(store, g, near, french, came, now);
                if (who == null && g.hops != 0) {
                    g.hops = 0;
                    wave(store, g, false);
                    put(store, g.ref, at);
                    g.goal = home(g.piece);
                } else if (who != null) {
                    if (g.hops == 0) {
                        g.hops = now;
                        wave(store, g, true);
                    }
                    if (g.fishes()) {   // shy: it looks away from who comes close
                        double to = Math.atan2(who.x - at.x, who.z - at.z), home = home(g.piece);
                        g.goal = g.close ? home - Math.copySign(SHY, Math.IEEEremainder(to - home, 2 * Math.PI)) : home;
                    } else if (Math.hypot(who.x - at.x, who.z - at.z) > 0.5) {   // who fishes sits on the edge
                        double to = Math.atan2(who.x - at.x, who.z - at.z), home = home(g.piece);
                        g.goal = g.blows() ? home + Math.clamp(Math.IEEEremainder(to - home, 2 * Math.PI), -ASIDE, ASIDE) : to;
                    }
                }
            }
            if (g.talks != 0 && now > g.talks) {
                g.talks = 0;
                words(store, g, null);
            }
            if (g.rolls != 0) {   // the one that juggles: a cartwheel to the left, and back
                double t = (now - g.rolls) / 1e9;
                double[] c = GoblinTalk.cartwheel(t);
                put(store, g.ref, new Vector3d(at).add(Math.cos(g.angle) * c[0], Math.sin(Math.abs(c[1]) / 2) * 0.35, -Math.sin(g.angle) * c[0]));
                Rotation3f rot = Rotation3f.lookAt(Math.sin(g.angle), 0.0, Math.cos(g.angle));
                rot.setRoll((float) c[1]);
                turn(store, g, rot);
                if (t >= 2) g.rolls = 0;
                continue;
            }
            double way = Math.IEEEremainder(g.goal - g.angle, 2 * Math.PI);
            if (Math.abs(way) > 0.01) {
                g.angle += Math.clamp(way, -TURNS, TURNS);
                turn(store, g, Rotation3f.lookAt(Math.sin(g.angle), 0.0, Math.cos(g.angle)));
            }
            if (g.blown != 0 && (now - g.blown) / 1e9 > BLOWS) {
                g.blown = 0;
                if (g.hops == 0) wave(store, g, false);
            }
            if (g.hops == 0) continue;
            double since = (now - g.hops) / 1e9;
            if (g.blown == 0 && since > (g.blows() ? BLOWS : GREETS)) wave(store, g, false);
            if (g.close && g.who == GoblinTalk.Who.JIG) put(store, g.ref, at.add(0, PortalGate.hop(since * 1.6 % 1) * 0.6, 0));   // the dance goes faster
            else if (since >= 1 && g.who == GoblinTalk.Who.JIG) put(store, g.ref, at);
            else if (since < 1 && !g.blows()) put(store, g.ref, at.add(0, PortalGate.hop(since) * (g.fishes() ? 0.5 : 1), 0));
        }
    }

    /** What it says, and what it does when somebody comes right up to it. */
    private void talk(Store<EntityStore> store, Goblin g, double away, boolean french, boolean came, long now) {
        if (g.who == null) return;
        double second = now / 1e9;
        if (g.blows() && away < GoblinTalk.TOO_CLOSE && (g.tooted == 0 || (now - g.tooted) / 1e9 > GoblinTalk.TOOT_AGAIN)) {
            g.tooted = now;
            wave(store, g, false);
            wave(store, g, true);
            toot(store, world(g.piece.x, g.piece.y + 1, g.piece.z));
            talk.shouted(second);
            say(store, g, g.who.goAway(french), now);
            return;
        }
        if (came && g.who == GoblinTalk.Who.CLANK && g.rolls == 0) g.rolls = now;
        String words = talk.speak(g.who, away, french, second);
        if (words != null) say(store, g, words, now);
    }

    private void say(Store<EntityStore> store, Goblin g, String words, long now) {
        for (Goblin o : goblins) if (o != g && o.talks != 0) {   // one at a time
            o.talks = 0;
            words(store, o, null);
        }
        g.talks = now + (long) (GoblinTalk.STAYS * 1e9);
        words(store, g, words);
    }

    private static void words(Store<EntityStore> store, Goblin g, String words) {
        if (g.ref.isValid()) store.putComponent(g.ref, com.hypixel.hytale.server.core.entity.nameplate.Nameplate.getComponentType(), com.skyislands.util.Names.plate(words == null ? "" : words, com.skyislands.util.Names.PLAIN));
    }

    private static void toot(Store<EntityStore> store, Vector3d at) {
        try {
            int i = com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent.getAssetMap().getIndexOrDefault("SkyIslands_Goblin_Toot", -1);
            if (i >= 0) com.hypixel.hytale.server.core.universe.world.SoundUtil.playSoundEvent3d(i, com.hypixel.hytale.protocol.SoundCategory.SFX, at.x, at.y, at.z, store);
        } catch (RuntimeException | LinkageError e) {
            // it still shouts
        }
    }

    /** The gate opens: the two on top play. */
    void fanfare(@Nonnull Store<EntityStore> store, long now) {
        for (Goblin g : goblins) {
            if (!g.blows() || !g.ref.isValid()) continue;
            wave(store, g, false);
            wave(store, g, true);
            g.blown = now;
        }
    }

    private double home(Piece p) {
        return p.look == null ? Math.atan2(fx, fz) : Math.atan2(p.look[0] * fz + p.look[1] * fx, p.look[1] * fz - p.look[0] * fx);
    }

    private static void turn(Store<EntityStore> store, Goblin g, Rotation3f rot) {
        TransformComponent c = store.getComponent(g.ref, TransformComponent.getComponentType());
        if (c != null) c.setRotation(rot);
        HeadRotation head = store.getComponent(g.ref, HeadRotation.getComponentType());
        if (head != null) head.setRotation(rot);
    }

    private static void wave(Store<EntityStore> store, Goblin g, boolean on) {
        if (g.fishes() || g.waves == on) return;
        g.waves = on;
        try {
            if (on) AnimationUtils.playAnimation(g.ref, AnimationSlot.Action, "React", store);
            else AnimationUtils.stopAnimation(g.ref, AnimationSlot.Action, store);
        } catch (RuntimeException | LinkageError e) {
            // it still turns and hops
        }
    }

    private Rotation3f facing(Piece p) {
        return p.look == null ? Rotation3f.lookAt(fx, 0.0, fz) : Rotation3f.lookAt(p.look[0] * fz + p.look[1] * fx, 0.0, p.look[1] * fz - p.look[0] * fx);
    }

    private Ref<EntityStore> spawn(Store<EntityStore> store, Piece p, double x, double y, double z, int fx, int fz) {
        Model model = Model.createScaledModel(ModelAsset.getAssetMap().getAsset(p.model), p.scale);
        Holder<EntityStore> h = EntityStore.REGISTRY.newHolder();
        Rotation3f rot = facing(p);
        h.addComponent(TransformComponent.getComponentType(), new TransformComponent(new Vector3d(x, y, z), rot));
        h.addComponent(HeadRotation.getComponentType(), new HeadRotation(rot));
        h.addComponent(UUIDComponent.getComponentType(), UUIDComponent.randomUUID());
        h.addComponent(ModelComponent.getComponentType(), new ModelComponent(model));
        h.addComponent(BoundingBox.getComponentType(), new BoundingBox(model.getBoundingBox()));
        h.addComponent(NetworkId.getComponentType(), new NetworkId(store.getExternalData().takeNextNetworkId()));
        h.ensureComponent(Invulnerable.getComponentType());
        h.ensureComponent(Intangible.getComponentType());
        h.ensureComponent(EntityStore.REGISTRY.getNonSerializedComponentType());
        Ref<EntityStore> ref = store.addEntity(h, AddReason.SPAWN);
        if (ref == null || !ref.isValid()) throw new IllegalStateException("the model wasn't added: " + p.model);
        return ref;
    }
}
