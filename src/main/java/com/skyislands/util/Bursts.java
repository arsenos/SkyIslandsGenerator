package com.skyislands.util;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.Direction;
import com.hypixel.hytale.protocol.Position;
import com.hypixel.hytale.protocol.packets.world.SpawnParticleSystem;
import com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Pull #26: a short burst of sparks at a place, sent once to the players nearby. Any thread. It never gets in the way: a
 * particle the server doesn't know, or a player who just left, means no burst and nothing else.
 */
public final class Bursts {
    /** Gold sparks and a small turning gear: a vote, an achievement, something bought, a saved card. */
    public static final String GOLD = "SkyIslands_Burst_Gold";
    /** Purple and teal sparks: a player goes through a gate, a meteor lands. */
    public static final String PURPLE = "SkyIslands_Burst_Purple";
    /** Three gears turning flat on the ground, under a player who lands. */
    public static final String LANDING = "SkyIslands_LandingGears";
    /** One gear, for each corner of the island border. */
    public static final String CORNER = "SkyIslands_BorderGear";
    /** Hytale's own fireworks: an island is finished. */
    public static final String FIREWORK = "Firework_GS";

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final double SEEN = 64;

    private Bursts() {
    }

    /** At chest height of this player, for them and everyone near them. */
    public static void on(@Nullable PlayerRef player, @Nonnull String system) {
        if (player == null) return;
        try {
            Vector3d at = player.getTransform().getPosition();
            send(player.getWorldUuid(), system, at.x, at.y + 1.3, at.z, 1f);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Burst " + system + " skipped");
        }
    }

    public static void at(@Nonnull World world, @Nonnull String system, double x, double y, double z, float scale) {
        try {
            send(world.getWorldConfig().getUuid(), system, x, y, z, scale);
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Burst " + system + " skipped");
        }
    }

    private static void send(@Nullable UUID world, String system, double x, double y, double z, float scale) {
        if (world == null || ParticleSystem.getAssetMap().getAsset(system) == null) return;
        SpawnParticleSystem packet = new SpawnParticleSystem(system, null, new Position(x, y, z), new Direction(0f, 0f, 0f), scale, null, 3f);
        for (PlayerRef p : new ArrayList<>(Universe.get().getPlayers())) {
            try {
                if (!world.equals(p.getWorldUuid())) continue;
                Vector3d q = p.getTransform().getPosition();
                double dx = q.x - x, dy = q.y - y, dz = q.z - z;
                if (dx * dx + dy * dy + dz * dz <= SEEN * SEEN) p.getPacketHandler().writeNoCache(packet);
            } catch (RuntimeException ignored) {
                // left just now
            }
        }
    }
}
