package com.skyislands.cards;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Pull #31: draws a player's head and shoulders from the game's own shapes (.blockymodel) and pictures. The public picture service
 * only knew very few players, so most cards showed the plain figure.
 *
 * <p>Plain Java on purpose (no server classes), so it can be tested outside the game. A shape is a tree of boxes and flat squares; a
 * piece of clothing or hair names the body's bones it hangs on. Seen without perspective, from a little to the side.
 */
final class AvatarPainter {

    /** One piece: its shape, its picture, and the row of colors for its gray parts (null = its own colors). */
    record Part(@Nonnull String model, @Nonnull String texture, @Nullable String gradient) {
    }

    /** A flat piece in the world: a corner, its two sides, the way it faces, and where its picture starts and runs. */
    private record Face(double[] at, double[] u, double[] v, double light, double tx, double ty, double[] tu, double[] tv, BufferedImage picture) {
    }

    private record Place(double[] at, double[] turn) {
    }

    private static final String[] SIDES = {"front", "back", "right", "left", "top", "bottom"};
    private static final double YAW = Math.toRadians(-24), PITCH = Math.toRadians(8);
    /** Every pixel of the picture is looked at this many times in each direction, so the edges are smooth. */
    private static final int FINE = 3;
    /** How much of the player is in the picture, in units of the model, and how far its middle is above the middle of the head. */
    static final double SHOWN = 70, MIDDLE = -7;

    private final Function<String, byte[]> files;
    private final Map<String, Place> bones = new HashMap<>();
    private final List<Face> faces = new ArrayList<>();

    private AvatarPainter(Function<String, byte[]> files) {
        this.files = files;
    }

    /** The picture, or null when the body or its head can't be read. The body comes first; a piece that can't be read is left out. */
    @Nullable
    static BufferedImage paint(@Nonnull List<Part> parts, @Nonnull Function<String, byte[]> files, int size) {
        AvatarPainter p = new AvatarPainter(files);
        for (int i = 0; i < parts.size(); i++) {
            try {
                p.add(parts.get(i), i == 0);
            } catch (IOException | RuntimeException e) {
                if (i == 0) return null;
            }
        }
        Place head = p.bones.get("Head");
        return head == null || p.faces.isEmpty() ? null : p.draw(head.at, size);
    }

    private void add(Part part, boolean body) throws IOException {
        byte[] model = files.apply(part.model());
        BufferedImage picture = picture(part.texture());
        if (model == null || picture == null) throw new IOException("missing " + part);
        if (part.gradient() != null) {
            BufferedImage colors = picture(part.gradient());
            if (colors != null) picture = tint(picture, colors);
        }
        JsonObject root = JsonParser.parseString(new String(model, StandardCharsets.UTF_8)).getAsJsonObject();
        for (JsonElement n : root.getAsJsonArray("nodes")) node(n.getAsJsonObject(), new Place(new double[3], new double[]{0, 0, 0, 1}), picture, body);
    }

    private BufferedImage picture(String name) throws IOException {
        byte[] bytes = files.apply(name);
        return bytes == null ? null : ImageIO.read(new ByteArrayInputStream(bytes));
    }

    /** Gray pixels take their color from the row of colors, dark on the left; pixels with a color of their own keep it. */
    static BufferedImage tint(BufferedImage in, BufferedImage colors) {
        BufferedImage out = new BufferedImage(in.getWidth(), in.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < in.getHeight(); y++) for (int x = 0; x < in.getWidth(); x++) {
            int c = in.getRGB(x, y), r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
            if (r == g && g == b) c = c & 0xFF000000 | colors.getRGB(Math.min(colors.getWidth() - 1, r * colors.getWidth() / 256), 0) & 0xFFFFFF;
            out.setRGB(x, y, c);
        }
        return out;
    }

    private void node(JsonObject n, Place parent, BufferedImage picture, boolean body) {
        JsonObject shape = n.getAsJsonObject("shape"), settings = shape.getAsJsonObject("settings");
        String name = n.get("name").getAsString();
        Place here = null;
        if (!body && settings != null && settings.has("isPiece") && settings.get("isPiece").getAsBoolean()) here = bones.get(name);   // hangs on the body
        boolean hangs = here != null;
        if (!hangs) {
            double[] p = turn(parent.turn, xyz(n.get("position")));
            JsonObject o = n.getAsJsonObject("orientation");
            here = new Place(plus(parent.at, p), mul(parent.turn, new double[]{num(o, "x"), num(o, "y"), num(o, "z"), num(o, "w")}));
        }
        // the children start at the middle of their parent's shape; a piece takes the middle of the bone it hangs on, not its own
        double[] middle = hangs ? here.at : plus(here.at, turn(here.turn, xyz(shape.get("offset"))));
        if (body) bones.putIfAbsent(name, new Place(middle, here.turn));
        if (!shape.has("visible") || shape.get("visible").getAsBoolean()) shape(shape, settings, new Place(middle, here.turn), picture);
        JsonArray kids = n.getAsJsonArray("children");
        if (kids != null) for (JsonElement k : kids) node(k.getAsJsonObject(), new Place(middle, here.turn), picture, body);
    }

    private void shape(JsonObject shape, JsonObject settings, Place at, BufferedImage picture) {
        String type = shape.get("type").getAsString();
        boolean quad = type.equals("quad");
        if (!quad && !type.equals("box")) return;
        JsonObject s = settings.getAsJsonObject("size"), layout = shape.getAsJsonObject("textureLayout");
        double[] size = {num(s, "x"), num(s, "y"), quad || !s.has("z") ? 0 : num(s, "z")}, stretch = xyz(shape.get("stretch"));
        double[] turn = at.turn;
        if (quad) turn = mul(turn, facing(settings.has("normal") ? settings.get("normal").getAsString() : "+Z"));
        boolean both = quad && shape.has("doubleSided") && shape.get("doubleSided").getAsBoolean();
        for (int i = 0; i < (quad ? 1 : 6); i++) {
            JsonObject l = layout.getAsJsonObject(SIDES[i]);
            if (l == null) continue;
            double fw = i < 2 || i > 3 ? size[0] : size[2], fh = i < 4 ? size[1] : size[2];
            double x = size[0] / 2, y = size[1] / 2, z = size[2] / 2;
            double[] corner = switch (i) {   // the picture's top left corner, then its way right and its way down
                case 0 -> new double[]{-x, y, z};
                case 1 -> new double[]{x, y, -z};
                case 2 -> new double[]{x, y, z};
                case 3 -> new double[]{-x, y, -z};
                case 4 -> new double[]{-x, y, -z};
                default -> new double[]{-x, -y, z};
            };
            double[] u = switch (i) {
                case 1 -> new double[]{-fw, 0, 0};
                case 2 -> new double[]{0, 0, -fw};
                case 3 -> new double[]{0, 0, fw};
                default -> new double[]{fw, 0, 0};
            };
            double[] v = i < 4 ? new double[]{0, -fh, 0} : new double[]{0, 0, i == 4 ? fh : -fh};
            corner = turn(turn, times(corner, stretch));
            u = turn(turn, times(u, stretch));
            v = turn(turn, times(v, stretch));
            double[] su = see(u), sv = see(v), normal = cross(sv, su);
            double flip = stretch[0] * stretch[1] * stretch[2] < 0 ? -1 : 1;
            if (normal[2] * flip <= 1e-9 && !both) continue;   // turned away from us
            double long_ = Math.sqrt(normal[0] * normal[0] + normal[1] * normal[1] + normal[2] * normal[2]);
            double up = flip * normal[1] / Math.max(1e-9, long_), side = flip * normal[0] / Math.max(1e-9, long_);
            JsonObject o = l.getAsJsonObject("offset"), m = l.getAsJsonObject("mirror");
            double mx = m != null && m.get("x").getAsBoolean() ? -fw : fw, my = m != null && m.get("y").getAsBoolean() ? -fh : fh;
            int angle = l.has("angle") ? l.get("angle").getAsInt() : 0;
            faces.add(new Face(see(plus(at.at, corner)), su, sv, Math.clamp(0.93 + 0.14 * up - 0.14 * Math.abs(side), 0.6, 1.08), num(o, "x"), num(o, "y"),
                    spin(mx, 0, angle), spin(0, my, angle), picture));
        }
    }

    /** The turn of a flat square that doesn't face the front. */
    private static double[] facing(String normal) {
        double h = Math.sqrt(0.5);
        return switch (normal) {
            case "-Z" -> new double[]{0, 1, 0, 0};
            case "+X" -> new double[]{0, h, 0, h};
            case "-X" -> new double[]{0, -h, 0, h};
            case "+Y" -> new double[]{-h, 0, 0, h};
            case "-Y" -> new double[]{h, 0, 0, h};
            default -> new double[]{0, 0, 0, 1};
        };
    }

    /** A way on the picture, turned by quarters. */
    private static double[] spin(double x, double y, int angle) {
        return switch (angle) {
            case 90 -> new double[]{-y, x};
            case 180 -> new double[]{-x, -y};
            case 270 -> new double[]{y, -x};
            default -> new double[]{x, y};
        };
    }

    private BufferedImage draw(double[] head, int size) {
        int n = size * FINE;
        double k = n / SHOWN;
        double[] eye = see(head), depth = new double[n * n];
        int[] color = new int[n * n];
        Arrays.fill(depth, -1e9);
        double left = eye[0] - SHOWN / 2, top = eye[1] + MIDDLE + SHOWN / 2;
        for (Face f : faces) {
            // on the picture a face is a leaning rectangle: for every pixel, how far along its two sides
            double ux = f.u[0] * k, uy = -f.u[1] * k, vx = f.v[0] * k, vy = -f.v[1] * k, x0 = (f.at[0] - left) * k, y0 = (top - f.at[1]) * k;
            double area = ux * vy - uy * vx;
            if (Math.abs(area) < 1e-6) continue;
            int xa = (int) Math.floor(x0 + Math.min(0, ux) + Math.min(0, vx)), xb = (int) Math.ceil(x0 + Math.max(0, ux) + Math.max(0, vx));
            int ya = (int) Math.floor(y0 + Math.min(0, uy) + Math.min(0, vy)), yb = (int) Math.ceil(y0 + Math.max(0, uy) + Math.max(0, vy));
            for (int y = Math.max(0, ya); y < Math.min(n, yb); y++) for (int x = Math.max(0, xa); x < Math.min(n, xb); x++) {
                double px = x + 0.5 - x0, py = y + 0.5 - y0, a = (px * vy - py * vx) / area, b = (py * ux - px * uy) / area;
                if (a < 0 || b < 0 || a >= 1 || b >= 1) continue;
                double z = f.at[2] + a * f.u[2] + b * f.v[2];
                if (z < depth[y * n + x] - 1e-4) continue;   // at the same depth the later piece wins: clothes over skin
                int tx = (int) Math.floor(f.tx + a * f.tu[0] + b * f.tv[0]), ty = (int) Math.floor(f.ty + a * f.tu[1] + b * f.tv[1]);
                if (tx < 0 || ty < 0 || tx >= f.picture.getWidth() || ty >= f.picture.getHeight()) continue;
                int c = f.picture.getRGB(tx, ty);
                if (c >>> 24 < 100) continue;
                depth[y * n + x] = z;
                int out = 0xFF000000;
                for (int q = 0; q <= 16; q += 8) out |= (int) Math.min(255, (c >> q & 255) * f.light) << q;
                color[y * n + x] = out;
            }
        }
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            int r = 0, g = 0, b = 0, full = 0;
            for (int j = 0; j < FINE; j++) for (int i = 0; i < FINE; i++) {
                int c = color[(y * FINE + j) * n + x * FINE + i];
                if (c == 0) continue;
                full++;
                r += c >> 16 & 255;
                g += c >> 8 & 255;
                b += c & 255;
            }
            if (full > 0) img.setRGB(x, y, 255 * full / (FINE * FINE) << 24 | r / full << 16 | g / full << 8 | b / full);
        }
        return img;
    }

    /** As the eye sees it: x right, y up, z toward the eye. */
    private static double[] see(double[] p) {
        double x = p[0] * Math.cos(YAW) + p[2] * Math.sin(YAW), z = -p[0] * Math.sin(YAW) + p[2] * Math.cos(YAW);
        return new double[]{x, p[1] * Math.cos(PITCH) - z * Math.sin(PITCH), p[1] * Math.sin(PITCH) + z * Math.cos(PITCH)};
    }

    private static double num(JsonObject o, String k) {
        return o.get(k).getAsDouble();
    }

    private static double[] xyz(JsonElement e) {
        JsonObject o = e.getAsJsonObject();
        return new double[]{num(o, "x"), num(o, "y"), num(o, "z")};
    }

    private static double[] plus(double[] a, double[] b) {
        return new double[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]};
    }

    private static double[] times(double[] a, double[] b) {
        return new double[]{a[0] * b[0], a[1] * b[1], a[2] * b[2]};
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static double[] mul(double[] a, double[] b) {
        return new double[]{a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1], a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
                a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3], a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]};
    }

    private static double[] turn(double[] q, double[] v) {
        double[] r = mul(mul(q, new double[]{v[0], v[1], v[2], 0}), new double[]{-q[0], -q[1], -q[2], q[3]});
        return new double[]{r[0], r[1], r[2]};
    }
}
