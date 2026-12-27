package com.skyislands.film;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.EasingType;
import com.hypixel.hytale.server.core.modules.camera.CameraSequenceBuilder;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.player.ChunkTracker;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.hub.Spots;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import java.util.List;
import java.util.logging.Level;

/** Pull #49: flies the one shot of the arrival ({@link BoatShot}) for one player, with the game's own camera, and gives it back. World thread. */
public final class BoatCamera {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();

    private BoatCamera() {
    }

    /** False when it couldn't start: the ride goes on with the camera behind them, as before. */
    public static boolean start(@Nonnull PlayerRef p, @Nonnull World world, @Nonnull BoatShot.Boat boat, double flight, @Nonnull Vector3d land, double stopY) {
        try {
            Spots.Spot moved = Spots.get(Spots.Kind.MARKET);
            double[] stalls = moved != null && !moved.world().equals(world.getName()) ? null : Spots.at(Spots.Kind.MARKET);
            double[] market = stalls == null ? new double[]{land.x + 300, land.z} : new double[]{stalls[0], stalls[2]};
            List<FilmShots.Key> keys = BoatShot.keys(boat, flight, new double[]{land.x, land.y, land.z}, stopY, market, new WorldGround(world.getChunkStore()));
            CameraSequenceBuilder camera = new CameraSequenceBuilder().addFlag((byte) 1);   // no steering; without flag 2 they see themselves on deck
            FilmShots.Key last = null;
            for (FilmShots.Key k : keys) {
                camera.keyframeLookingAt(new Vector3d(k.x(), k.y(), k.z()), new Vector3d(k.lookX(), k.lookY(), k.lookZ()), (float) k.seconds(), EasingType.Linear);
                last = k;
            }
            if (last != null) camera.keyframeLookingAt(new Vector3d(last.x(), last.y(), last.z()), new Vector3d(last.lookX(), last.lookY(), last.lookZ()), 12f, EasingType.Linear);
            camera.sendTo(p);
            return true;
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The film of the arrival couldn't start; the ride goes on without it");
            return false;
        }
    }

    /** The camera is theirs again. */
    public static void stop(@Nonnull PlayerRef p) {
        try {
            Ref<EntityStore> ref = p.getReference();
            if (ref == null || !ref.isValid()) return;
            TransformComponent t = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            if (t == null) return;
            new CameraSequenceBuilder().addFlag((byte) 1).addFlag((byte) 4)
                    .keyframe(new Vector3d(t.getPosition()).add(0, 1.6, 0), new Rotation3f(t.getRotation()), 0.05f, EasingType.Linear).sendTo(p);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The camera didn't come back after the arrival");
        }
    }

    /** True while land around them still has to come. */
    public static boolean loading(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        ChunkTracker t = store.getComponent(ref, ChunkTracker.getComponentType());
        return t != null && t.getLoadingSectionsCount() > 0;
    }
}
