package com.skyislands.portals;

import com.hypixel.hytale.math.matrix.Matrix4dUtil;
import com.hypixel.hytale.protocol.DebugShape;
import com.hypixel.hytale.protocol.packets.player.DisplayDebug;
import com.hypixel.hytale.server.core.modules.debug.DebugUtils;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import org.joml.Matrix4d;
import org.joml.Vector3d;
import org.joml.Vector3f;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;

/** Pull #60: the light that shoots out between the isles at the burst, as in Sam's picture: seven beams of see-through shapes ({@code social/BorderWalls} has the same) that fade. */
final class PortalLight {

    /** Between the isles, in degrees, from the right and up. */
    static final double[] ANGLES = {64, 13, -38.6, -90, -141, 167, 116};
    private static final double FROM = 9.5, LONG = 30, LEANS = 0.3;
    private static final float SECONDS = 3.5f;

    private PortalLight() {
    }

    /** One beam: a bright heart, blue around it, purple outside. */
    private static DisplayDebug beam(WorldPortalModels where, double degrees, double wide, double length, int color, float strong) {
        double a = Math.toRadians(degrees), mid = FROM + length / 2;
        Vector3d c = where.world(PortalGate.MIDDLE_X + mid * Math.cos(a), PortalGate.MIDDLE_Y + mid * Math.sin(a), 2 + LEANS * length / 2);
        Matrix4d m = new Matrix4d().translate(c.x, c.y, c.z).rotateY(where.turned()).rotateZ(a).rotateY(-Math.atan(LEANS)).scale(length * Math.sqrt(1 + LEANS * LEANS), wide, wide * 0.4);
        return new DisplayDebug(DebugShape.Cube, Matrix4dUtil.asFloatData(m), new Vector3f((color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f), SECONDS,
                (byte) (DebugUtils.FLAG_NO_WIREFRAME | DebugUtils.FLAG_FADE), null, strong, null);
    }

    static void shine(@Nonnull WorldPortalModels where, @Nonnull Iterable<PlayerRef> players) {
        List<DisplayDebug> all = new ArrayList<>();
        for (double a : ANGLES) {
            all.add(beam(where, a, 4.2, LONG * 0.8, 0x7A4FE0, 0.22f));
            all.add(beam(where, a, 2.6, LONG * 0.95, 0x3F8CFF, 0.35f));
            all.add(beam(where, a, 1.0, LONG, 0xBFF6FF, 0.75f));
        }
        for (PlayerRef p : players) {
            try {
                for (DisplayDebug one : all) p.getPacketHandler().write(one);
            } catch (RuntimeException | LinkageError e) {
                // they left just now
            }
        }
    }
}
