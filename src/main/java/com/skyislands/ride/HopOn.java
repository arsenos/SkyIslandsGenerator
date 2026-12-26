package com.skyislands.ride;

import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.packets.interaction.SyncInteractionChain;
import com.hypixel.hytale.protocol.packets.interaction.SyncInteractionChains;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.entity.entities.player.hud.HudManager;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketFilter;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketWatcher;
import com.hypixel.hytale.server.core.modules.entity.component.Interactable;
import com.hypixel.hytale.server.core.modules.entity.component.Spectating;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.skyislands.arrival.ArrivalService;
import com.skyislands.build.BuildSpectator;
import com.skyislands.portals.PortalFrames;
import com.skyislands.social.Fr;
import com.skyislands.social.SocialConfig;
import com.skyislands.util.Bursts;
import com.skyislands.worldgen.BlockPalette;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Pull #30 (Sam): a player who looks at the platform under a balloon or a sky whale and presses the Use key (F) sits down on it, from the side or from
 * below, from as far as the game shows it ({@code rideReach} in social.json, 240 blocks): balloons pass 34 to 66 blocks above everybody's head and 60 to 120
 * to the side, the whales' decks fly 100 to 190 blocks above the ground. A small line under the crosshair says when it works.
 *
 * <p>The platforms hang below the hit box of the balloon and the whale, with our invisible floor in between, so the player's game never names them. The server
 * works out by itself what the player looks at ({@link Hop}). The key always sends a message, also with nothing in reach, and this only watches it.
 *
 * <p>The way up is the one of the arrival boat: a teleport onto the platform, then the game's own passenger seat a moment later. When that seat is gone by
 * then, the player goes back to where they stood, so nobody is left in mid-air.
 */
final class HopOn {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    static final String KEY = "SkyIslandsRide";
    /** One press can send more than one message. */
    private static final long SAME_PRESS_MS = 400L;
    /** From the teleport to the seat, and how long that is tried. */
    private static final long SEAT_AFTER_MS = 100L, HOP_MS = 2_000L;
    /** This close to the place they were sent to, a player has arrived. The platform itself has flown on by then. */
    private static final double ARRIVED = 12;
    /** A player this close in front is the one meant: F opens their Character Card. */
    private static final float PLAYER_REACH = 8f;
    private static final Map<UUID, Long> PRESSED = new ConcurrentHashMap<>();
    /** On their way up, until when. */
    private static final Map<UUID, Long> HOPPING = new ConcurrentHashMap<>();
    /** Who has the line on screen, and in which world. */
    private static final Map<UUID, World> SHOWN = new ConcurrentHashMap<>();
    private static PacketFilter watching;

    private HopOn() {
    }

    static synchronized void install() {
        stop();
        try {
            PlayerPacketWatcher watcher = HopOn::onPacket;
            watching = PacketAdapters.registerInbound(watcher);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] F on a platform is off. Standing on it still seats players.");
        }
    }

    static synchronized void stop() {
        PacketFilter w = watching;
        watching = null;
        PRESSED.clear();
        HOPPING.clear();
        SHOWN.clear();
        if (w == null) return;
        try {
            PacketAdapters.deregisterInbound(w);
        } catch (RuntimeException | LinkageError ignored) {
            // the server is stopping
        }
    }

    /** Worlds with the line on somebody's screen: they need a look even when their last platform is gone. */
    static java.util.Collection<World> worlds() {
        return SHOWN.values();
    }

    // ------------------------------------------------------------------ the key

    /** Network thread, for every message of every player: quick, never throws, changes nothing. */
    private static void onPacket(PlayerRef player, Packet packet) {
        if (!(packet instanceof SyncInteractionChains chains) || player == null || chains.updates == null) return;
        try {
            for (SyncInteractionChain c : chains.updates) {
                if (c == null || !c.initial || c.interactionType != InteractionType.Use) continue;
                World world = Universe.get().getWorld(player.getWorldUuid());
                if (world == null || !RideService.hasPlatforms(world)) return;
                long now = System.currentTimeMillis();
                Long last = PRESSED.put(player.getUuid(), now);
                if (last != null && now - last < SAME_PRESS_MS) return;
                int entity = c.data == null ? -1 : c.data.entityId;
                world.execute(() -> pressed(player, entity));
                return;
            }
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not read a press of the Use key");
        }
    }

    /** World thread. */
    private static void pressed(PlayerRef player, int entity) {
        try {
            Ref<EntityStore> me = player.getReference();
            if (me == null || !me.isValid() || !SocialConfig.get().rideKey) return;
            Store<EntityStore> store = me.getStore();
            if (entity >= 0) {
                // a shopkeeper, a boat: the key is for them
                Ref<EntityStore> other = store.getExternalData().getRefFromNetworkId(entity);
                if (other != null && other.isValid() && store.getComponent(other, Interactable.getComponentType()) != null) return;
            }
            RideService.Vehicle v = aimedAt(store, player, me, RideService.platforms(store));
            if (v != null) hop(store, player, me, v);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] " + player.getUsername() + " could not hop on a platform");
        }
    }

    /** World thread. The platform this player looks at and may hop on, or null. */
    @Nullable
    private static RideService.Vehicle aimedAt(Store<EntityStore> store, PlayerRef player, Ref<EntityStore> me, List<RideService.Vehicle> platforms) {
        if (platforms.isEmpty() || RideService.isRiding(player) || RideService.leftJustNow(player.getUuid()) || onTheWay(player)
                || BuildSpectator.isWatching(player.getUuid()) || com.skyislands.film.Films.isWatching(player.getUuid()) || ArrivalService.isArriving(player.getUuid()) || busy(store, me)) return null;
        Transform look = TargetUtil.getLook(me, store);
        Vector3d eye = look.getPosition(), dir = look.getDirection();
        double reach = Math.max(4, Math.min(320, SocialConfig.get().rideReach));
        RideService.Vehicle best = null;
        double bestAt = reach;
        for (RideService.Vehicle v : platforms) {
            TransformComponent t = store.getComponent(v.ref(), TransformComponent.getComponentType());
            if (t == null) continue;
            Vector3d at = t.getPosition();
            Rotation3f turned = t.getRotation();
            double far = Hop.hit(eye.x, eye.y, eye.z, dir.x, dir.y, dir.z, at.x, at.y + v.seatOffset().y, at.z, turned == null ? 0 : turned.yaw(), v.half());
            if (far < 0 || far > bestAt) continue;
            best = v;
            bestAt = far;
        }
        if (best == null) return null;
        ChunkStore blocks = store.getExternalData().getWorld().getChunkStore();
        int ours = BlockPalette.invisibleId(0);   // the invisible floors and rims of our platforms
        if (!Hop.clear(eye.x, eye.y, eye.z, dir.x, dir.y, dir.z, bestAt, (x, y, z) -> {
            int b = PortalFrames.blockAt(blocks, x, y, z);
            return b > 0 && b != ours;
        })) return null;
        Ref<EntityStore> other = TargetUtil.getTargetEntity(me, PLAYER_REACH, store);
        return other != null && other.isValid() && store.getComponent(other, PlayerRef.getComponentType()) != null ? null : best;
    }

    /** On a mount of the game's own (a horse, a boat, a chair), dead, or only watching. */
    private static boolean busy(Store<EntityStore> store, Ref<EntityStore> me) {
        Player p = store.getComponent(me, Player.getComponentType());
        return p == null || p.getMountEntityId() != 0 || store.getComponent(me, MountedComponent.getComponentType()) != null
                || store.getComponent(me, DeathComponent.getComponentType()) != null || store.getComponent(me, Spectating.getComponentType()) != null
                || com.skyislands.util.HeldItem.usesF(store, me);   // Pull #31: F is for the item in the hand
    }

    private static boolean onTheWay(PlayerRef player) {
        Long until = HOPPING.get(player.getUuid());
        return until != null && System.currentTimeMillis() < until;
    }

    // ------------------------------------------------------------------ the hop

    private static void hop(Store<EntityStore> store, PlayerRef player, Ref<EntityStore> me, RideService.Vehicle v) {
        Vector3d to = RideService.freePlace(v, store);
        TransformComponent here = store.getComponent(me, TransformComponent.getComponentType());
        if (to == null || here == null) return;   // full: the line on screen says so
        Vector3d from = new Vector3d(here.getPosition());
        long until = System.currentTimeMillis() + HOP_MS;
        HOPPING.put(player.getUuid(), until);
        RideService.aboard(player.getUuid(), true);   // leaving the game right now: caught when they come back
        Bursts.on(player, Bursts.PURPLE);
        move(store, me, to);
        seatSoon(player, v, from, to, until);
    }

    /** Looking the same way, but straight ahead: they looked up at the platform. */
    private static void move(Store<EntityStore> store, Ref<EntityStore> me, Vector3d to) {
        float yaw = TargetUtil.getLook(me, store).getRotation().yaw();
        store.putComponent(me, Teleport.getComponentType(), Teleport.createForPlayer(new Vector3d(to).add(0, 0.05, 0), new Rotation3f(0f, yaw, 0f)));
    }

    private static void seatSoon(PlayerRef player, RideService.Vehicle v, Vector3d from, Vector3d to, long until) {
        RideService.later(v.world(), SEAT_AFTER_MS, () -> {
            boolean over = true;
            try {
                over = arrived(player, v, from, to) || System.currentTimeMillis() >= until;
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not seat " + player.getUsername() + " on a platform");
            }
            if (over) HOPPING.remove(player.getUuid(), until);
            else seatSoon(player, v, from, to, until);
        });
    }

    /** World thread. True when the hop is over: seated, back where they stood, or gone. False: not up there yet. */
    private static boolean arrived(PlayerRef player, RideService.Vehicle v, Vector3d from, Vector3d to) {
        Ref<EntityStore> me = player.getReference();
        if (me == null || !me.isValid() || me.getStore() != v.world().getEntityStore().getStore() || RideService.isRiding(player)) return true;
        Store<EntityStore> store = me.getStore();
        TransformComponent t = store.getComponent(me, TransformComponent.getComponentType());
        if (t == null || new Vector3d(t.getPosition()).distance(to) > ARRIVED) return false;
        if (v.ref().isValid() && RideService.seat(player, v, store)) {
            Bursts.on(player, Bursts.GOLD);
            return true;
        }
        RideService.aboard(player.getUuid(), false);
        move(store, me, from);   // somebody took the last place, or the platform is gone
        return true;
    }

    // ------------------------------------------------------------------ the line on screen

    /** World thread, five times a second: shows, changes or takes away each player's line. */
    static void look(@Nonnull World world) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<RideService.Vehicle> platforms = SocialConfig.get().rideKey ? RideService.platforms(store) : List.of();
        for (PlayerRef player : new ArrayList<PlayerRef>(world.getPlayerRefs())) {
            try {
                Ref<EntityStore> me = player.getReference();
                if (me == null || !me.isValid() || me.getStore() != store) continue;
                RideService.Vehicle v = aimedAt(store, player, me, platforms);
                boolean free = v != null && RideService.freePlace(v, store) != null;
                line(store, player, me, world, v == null ? null : text(v, free), free);
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not show the line about a platform");
            }
        }
        // whoever went to another world is looked at there, and loses the line there
        SHOWN.keySet().removeIf(id -> Universe.get().getPlayer(id) == null);
        SHOWN.replaceAll((id, w) -> {
            PlayerRef p = Universe.get().getPlayer(id);
            World now = p == null || p.getWorldUuid() == null ? null : Universe.get().getWorld(p.getWorldUuid());
            return now == null ? w : now;
        });
        long now = System.currentTimeMillis();
        PRESSED.values().removeIf(at -> now - at > 60_000L);
    }

    private static String text(RideService.Vehicle v, boolean free) {
        if (v.balloon()) return free ? "Ride the balloon" : "This balloon is full";
        return free ? "Ride the sky whale" : "This sky whale is full";
    }

    private static void line(Store<EntityStore> store, PlayerRef player, Ref<EntityStore> me, World world, @Nullable String text, boolean key) {
        if (text == null && !SHOWN.containsKey(player.getUuid())) return;
        Player p = store.getComponent(me, Player.getComponentType());
        if (p == null) return;
        HudManager hud = p.getHudManager();
        if (text == null) {
            SHOWN.remove(player.getUuid());
            hud.removeCustomHud(player, KEY);
            return;
        }
        String own = Fr.text(player, text);
        SHOWN.put(player.getUuid(), world);
        if (hud.getCustomHud(KEY) instanceof Line on && on.text.equals(own)) return;
        hud.removeCustomHud(player, KEY);
        hud.addCustomHud(player, new Line(player, own, key));
    }

    private static final class Line extends CustomUIHud {
        private final String text;
        private final boolean key;

        Line(@Nonnull PlayerRef player, @Nonnull String text, boolean key) {
            super(player, KEY, 10);
            this.text = text;
            this.key = key;
        }

        @Override
        protected void build(@Nonnull UICommandBuilder cmd) {
            cmd.append("Pages/SkyIslands/RideHint.ui");
            cmd.set("#RideKey.Visible", key);
            cmd.set("#RideFull.Visible", !key);
            cmd.set("#RideText.Text", text);
        }
    }
}
