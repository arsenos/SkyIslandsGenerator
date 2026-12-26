package com.skyislands.social;

import com.hypixel.hytale.math.matrix.Matrix4dUtil;
import com.hypixel.hytale.protocol.DebugShape;
import com.hypixel.hytale.protocol.packets.player.ClearDebugShapes;
import com.hypixel.hytale.protocol.packets.player.DisplayDebug;
import com.hypixel.hytale.server.core.modules.debug.DebugUtils;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import org.joml.Matrix4d;
import org.joml.Vector3d;
import org.joml.Vector3f;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.logging.Level;

/**
 * Pull #30: the walls of light that "Show my border" puts around an island, for one player only: a golden lattice with purple
 * glass, a teal crystal on every bar, and a copper post with a purple crystal on each corner.
 *
 * <p>Sam saw no border at all in three versions: it was made of particles alone, and those started see-through. The walls need
 * no particles. They are Hytale's own see-through shapes (the DisplayDebug packet); its server sends them to one player in the
 * same way to show the wilderness. No block is touched, and the game takes them away by itself when their time is up.
 *
 * <p>Where every piece stands is plain arithmetic, so it's tested and drawn outside the game (BorderTest, BorderPreview).
 */
final class BorderWalls {

    static final int SECONDS = 10;
    /** From this far below the player's feet to this far above them: the edge is out in the open sky, past the island's rim. */
    static final double BELOW = 16, ABOVE = 48;
    /** Pull #37: how far above the feet the walls reach: higher when even the closest one is far, or hills hide them on a wide island. */
    static double above(@Nonnull int[] b, double px, double pz) {
        double closest = Math.min(Math.min(Math.abs(px - b[0]), Math.abs(b[2] + 1 - px)), Math.min(Math.abs(pz - b[1]), Math.abs(b[3] + 1 - pz)));
        return Math.max(ABOVE, Math.min(160, closest * 0.2));
    }

    /** A piece of wall near the player is one chunk wide at most, like the boxes Hytale draws. */
    private static final double PIECE = 32;
    /** The bright line around the player runs this high above their feet. */
    static final double LINE = 1;
    /**
     * The heights of the lines above the feet, and how many bars stand in one piece: a close lattice near the player, a wide one
     * far away. One pale line on a see-through wall is easy to miss by day (seen in the drawing), a golden lattice is not.
     */
    private static final double[][] LINES = {{-BELOW, LINE, ABOVE}, {-BELOW, LINE, 16, 32, ABOVE}, {-BELOW, -8, LINE, 8, 16, 24, 32, 40, ABOVE}};
    private static final int[] BARS = {2, 2, 4};
    private static final double CLOSE = 64, MIDDLE = 160;

    private static final int GOLD = 0xE8A92F, LIGHT = 0xFFE39A, COPPER = 0xC4703A, GLASS = 0x7B4DF0, PURPLE = 0x7A4FE0, TEAL = 0x4FD1D9;
    private static final int SOLID = DebugUtils.FLAG_NO_WIREFRAME, FADING = DebugUtils.FLAG_NO_WIREFRAME | DebugUtils.FLAG_FADE;

    enum Kind {WALL, LINE, BAR, POST, CRYSTAL, SPARK}

    /** One box of light: its middle, its size, and whether it stands on its corner like a cut stone. */
    record Box(Kind kind, double x, double y, double z, double w, double h, double d, boolean onCorner, int color, float opacity) {

        /** Hytale's cube is 1 wide with its middle at 0. */
        Matrix4d matrix() {
            Matrix4d m = new Matrix4d().translate(x, y, z);
            if (onCorner) m.rotateX(Math.PI / 4).rotateZ(Math.atan(1 / Math.sqrt(2)));
            return m.scale(w, h, d);
        }

        DisplayDebug packet(float seconds, int flags) {
            Vector3f rgb = new Vector3f((color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f);
            return new DisplayDebug(DebugShape.Cube, Matrix4dUtil.asFloatData(matrix()), rgb, seconds, (byte) flags, null, opacity, null);
        }
    }

    private BorderWalls() {
    }

    /**
     * Every piece around a protected area.
     *
     * @param b the area's blocks {minX, minZ, maxX, maxZ}, the last ones included ({@code IslandProtection.claimBounds})
     */
    @Nonnull
    static List<Box> around(@Nonnull int[] b, double px, double py, double pz) {
        double x0 = b[0], z0 = b[1], x1 = b[2] + 1, z1 = b[3] + 1;
        List<Box> out = new ArrayList<>();
        double above = above(b, px, pz);
        side(out, true, x0, x1 - x0, z0, true, px, py, pz, above);
        side(out, true, x0, x1 - x0, z1, true, px, py, pz, above);
        side(out, false, z0, z1 - z0, x0, true, px, py, pz, above);
        side(out, false, z0, z1 - z0, x1, true, px, py, pz, above);
        for (double x : new double[]{x0, x1}) {
            for (double z : new double[]{z0, z1}) {
                double t = 2.5 * thick(Math.hypot(x - px, z - pz));
                double top = py + above + t;
                out.add(new Box(Kind.POST, x, (py - BELOW + top) / 2, z, t, top - (py - BELOW), t, false, COPPER, 1f));
                out.add(new Box(Kind.CRYSTAL, x, top + 2 * t, z, 2.4 * t, 2.4 * t, 2.4 * t, true, PURPLE, 1f));
            }
        }
        return out;
    }

    /**
     * A stretch of one side, along x at a fixed z or along z at a fixed x. It's cut in two until each piece is small for how far
     * away it is, so the lattice looks the same around a small island and a very big one.
     */
    private static void side(List<Box> out, boolean alongX, double from, double w, double at, boolean corner, double px, double py, double pz, double above) {
        double along = alongX ? px : pz, away = (alongX ? pz : px) - at;
        double far = Math.hypot(Math.max(0, Math.max(from - along, along - from - w)), away);
        if (w > Math.max(PIECE, far / 4)) {
            side(out, alongX, from, w / 2, at, corner, px, py, pz, above);
            side(out, alongX, from + w / 2, w / 2, at, false, px, py, pz, above);
            return;
        }
        double mid = from + w / 2, t = thick(far);
        int fine = far < CLOSE ? 2 : far < MIDDLE ? 1 : 0;
        add(out, Kind.WALL, alongX, mid, at, py + (above - BELOW) / 2, w, above + BELOW, 0.1, GLASS, 0.3f);
        for (double up : LINES[fine]) {
            boolean main = up == LINE || up == ABOVE || up == -BELOW;
            add(out, Kind.LINE, alongX, mid, at, py + (up == ABOVE ? above : up), w, main ? t : 0.6 * t, main ? t : 0.6 * t, up == LINE ? LIGHT : GOLD, 1f);
        }
        for (int k = corner ? 1 : 0; k < BARS[fine]; k++) {   // on the corner itself stands the post
            double bar = from + k * w / BARS[fine];
            add(out, Kind.BAR, alongX, bar, at, py + (above - BELOW) / 2, 0.6 * t, above + BELOW, 0.6 * t, GOLD, 1f);
            out.add(new Box(Kind.CRYSTAL, alongX ? bar : at, py + LINE, alongX ? at : bar, 2.6 * t, 2.6 * t, 2.6 * t, true, TEAL, 1f));
        }
    }

    private static void add(List<Box> out, Kind kind, boolean alongX, double mid, double at, double y, double w, double h, double d, int color, float opacity) {
        out.add(alongX ? new Box(kind, mid, y, at, w, h, d, false, color, opacity) : new Box(kind, at, y, mid, d, h, w, false, color, opacity));
    }

    /** A line far away is thicker, or it would be thinner than a dot on the screen. */
    private static double thick(double far) {
        return Math.max(0.3, Math.min(15, far / 100));
    }

    /** How far the everyday sparkles reach from the closest point of the border: along it, below and above the feet. */
    static final double ALONG = 24, DOWN = 12, UP = 16;

    /** The closest point {x, z} of one side: 0 = low x, 1 = high x, 2 = low z, 3 = high z. */
    static double[] closest(@Nonnull int[] b, int edge, double x, double z) {
        return edge < 2 ? new double[]{edge == 0 ? b[0] : b[2] + 1, Math.max(b[1], Math.min(b[3] + 1, z))}
                : new double[]{Math.max(b[0], Math.min(b[2] + 1, x)), edge == 2 ? b[1] : b[3] + 1};
    }

    /**
     * The everyday sparkles: small see-through cubes spread over the border near a player, on both sides of it (Pull #31: along it, up and
     * down, not only at eye height; smaller up close, a bit bigger far away so they are still seen from 15 blocks).
     *
     * @param b   the area, so none of them stands past a corner
     * @param alongX whether this side runs along x
     * @param far how far the player is from this side
     */
    @Nonnull
    static List<Box> twinkles(@Nonnull int[] b, boolean alongX, double x, double y, double z, double far, @Nonnull Random rnd) {
        List<Box> out = new ArrayList<>();
        double lo = alongX ? b[0] : b[1], hi = (alongX ? b[2] : b[3]) + 1, mid = alongX ? x : z;
        lo = Math.max(lo, mid - ALONG);
        hi = Math.min(hi, mid + ALONG);
        int columns = Math.max(3, (int) Math.round((hi - lo) / 4));   // one in every 4 blocks, so no part stays empty
        for (int i = 0; i < columns; i++) {
            double a = lo + (hi - lo) * (i + rnd.nextDouble()) / columns, size = 0.08 + far * 0.005 + rnd.nextDouble() * 0.06;
            out.add(new Box(Kind.SPARK, alongX ? a : x, y - DOWN + rnd.nextDouble() * (DOWN + UP), alongX ? z : a, size, size, size, true,
                    i % 5 == 0 ? TEAL : i % 2 == 0 ? LIGHT : GOLD, 0.6f));
        }
        java.util.Collections.shuffle(out, rnd);
        return out;
    }

    // ------------------------------------------------------------------ sending; any thread

    /** Puts the walls around this area on one player's screen. How many pieces, or 0 when this server can't do it. */
    static int show(@Nonnull PlayerRef p, @Nonnull int[] b, @Nonnull Vector3d me) {
        return send(p, around(b, me.x, me.y, me.z), SECONDS, SOLID);
    }

    /** They stay a bit longer than the 2 seconds until the next ones, and fade out. */
    static void twinkle(@Nonnull PlayerRef p, @Nonnull int[] b, boolean alongX, double x, double y, double z, double far, @Nonnull Random rnd) {
        send(p, twinkles(b, alongX, x, y, z, far, rnd), 2.4f, FADING);
    }

    private static int send(PlayerRef p, List<Box> boxes, float seconds, int flags) {
        try {
            for (Box box : boxes) p.getPacketHandler().write(box.packet(seconds, flags));
            return boxes.size();
        } catch (RuntimeException | LinkageError e) {   // they left just now, or a Hytale update changed the shapes
            SocialStore.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] The walls of light of the border were not sent");
            return 0;
        }
    }

    /** Takes the shapes off this player's screen before their time is up. */
    static void clear(@Nonnull PlayerRef p) {
        try {
            p.getPacketHandler().write(new ClearDebugShapes());
        } catch (RuntimeException | LinkageError ignored) {
            // they left
        }
    }
}
