import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Pull #27: draws a .blockymodel made of boxes with its picture, seen from the front and a little from the side.
 * Arguments: model, picture, output, pixels per unit, the side it is seen from in degrees (-32 when left out) and how far from above (14; below 0 is
 * from below). It reads boxes only, no animation and no light, so it shows where the
 * parts and their pictures sit, not the game's own look.
 */
public class ModelPreview {
    record Box(double[] at, double[] turn, double[] size, Map<String, Object> layout) {
    }

    static final List<Box> BOXES = new ArrayList<>();
    static double pitch = Math.toRadians(14);
    static double yaw = Math.toRadians(-32);

    public static void main(String[] a) throws Exception {
        if (a.length > 4) yaw = Math.toRadians(Double.parseDouble(a[4]));
        if (a.length > 5) pitch = Math.toRadians(Double.parseDouble(a[5]));
        node(new Json(Files.readString(Path.of(a[0]))).value(), new double[3], new double[]{0, 0, 0, 1});
        BufferedImage t = ImageIO.read(new File(a[1]));
        double k = Double.parseDouble(a[3]);
        double x0 = 1e9, x1 = -1e9, y0 = 1e9, y1 = -1e9;
        for (Box b : BOXES) for (int c = 0; c < 8; c++) {
            double[] p = see(b, (c & 1) - 0.5, (c >> 1 & 1) - 0.5, (c >> 2 & 1) - 0.5);
            x0 = Math.min(x0, p[0]); x1 = Math.max(x1, p[0]);
            y0 = Math.min(y0, p[1]); y1 = Math.max(y1, p[1]);
        }
        int w = (int) ((x1 - x0) * k) + 40, h = (int) ((y1 - y0) * k) + 40;
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        double[] depth = new double[w * h];
        Arrays.fill(depth, -1e9);
        for (int i = 0; i < w * h; i++) out.setRGB(i % w, i / w, 0x2A3566);
        String[] sides = {"front", "back", "right", "left", "top", "bottom"};
        double[] light = {0.95, 0.95, 0.72, 0.72, 1.05, 0.5};
        for (Box b : BOXES) for (int s = 0; s < 6; s++) {
            Map<?, ?> l = (Map<?, ?>) b.layout.get(sides[s]);
            if (l == null) continue;
            Map<?, ?> o = (Map<?, ?>) l.get("offset");
            int u0 = ((Number) o.get("x")).intValue(), v0 = ((Number) o.get("y")).intValue();
            double fw = s < 2 || s > 3 ? b.size[0] : b.size[2], fh = s < 4 ? b.size[1] : b.size[2];
            int nu = (int) Math.ceil(fw * k * 1.6) + 1, nv = (int) Math.ceil(fh * k * 1.6) + 1;
            for (int j = 0; j <= nv; j++) for (int i = 0; i <= nu; i++) {
                double u = (double) i / nu, v = (double) j / nv;
                double[] c = switch (s) {
                    case 0 -> new double[]{u - 0.5, 0.5 - v, 0.5};
                    case 1 -> new double[]{0.5 - u, 0.5 - v, -0.5};
                    case 2 -> new double[]{0.5, 0.5 - v, 0.5 - u};
                    case 3 -> new double[]{-0.5, 0.5 - v, u - 0.5};
                    case 4 -> new double[]{u - 0.5, 0.5, v - 0.5};
                    default -> new double[]{u - 0.5, -0.5, 0.5 - v};
                };
                double[] p = see(b, c[0], c[1], c[2]);
                int x = (int) ((p[0] - x0) * k) + 20, y = (int) ((y1 - p[1]) * k) + 20;
                if (x < 0 || y < 0 || x >= w || y >= h || depth[y * w + x] > p[2]) continue;
                int tx = Math.min(t.getWidth() - 1, u0 + (int) Math.min(fw - 1e-6, u * fw)), ty = Math.min(t.getHeight() - 1, v0 + (int) Math.min(fh - 1e-6, v * fh));
                int col = t.getRGB(tx, ty);
                if (col >>> 24 < 100) continue;
                depth[y * w + x] = p[2];
                int r = 0;
                for (int q = 0; q <= 16; q += 8) r |= (int) Math.min(255, (col >> q & 255) * light[s]) << q;
                out.setRGB(x, y, r);
            }
        }
        ImageIO.write(out, "png", new File(a[2]));
    }

    /** A point of a box (in halves of its size) as the eye sees it: x right, y up, z toward the eye. */
    static double[] see(Box b, double x, double y, double z) {
        double[] p = turn(b.turn, new double[]{x * b.size[0], y * b.size[1], z * b.size[2]});
        double px = p[0] + b.at[0], py = p[1] + b.at[1], pz = p[2] + b.at[2];
        double rx = px * Math.cos(yaw) + pz * Math.sin(yaw), rz = -px * Math.sin(yaw) + pz * Math.cos(yaw);
        return new double[]{rx, py * Math.cos(pitch) - rz * Math.sin(pitch), py * Math.sin(pitch) + rz * Math.cos(pitch)};
    }

    @SuppressWarnings("unchecked")
    static void node(Object n, double[] at, double[] q) {
        Map<String, Object> m = (Map<String, Object>) n;
        if (m.containsKey("nodes")) {
            for (Object c : (List<Object>) m.get("nodes")) node(c, at, q);
            return;
        }
        double[] pos = xyz(m.get("position")), off = turn(q, pos);
        double[] here = {at[0] + off[0], at[1] + off[1], at[2] + off[2]};
        Map<String, Object> o = (Map<String, Object>) m.get("orientation"), sh = (Map<String, Object>) m.get("shape");
        double[] r = mul(q, new double[]{num(o, "x"), num(o, "y"), num(o, "z"), num(o, "w")});
        if ("box".equals(sh.get("type"))) {
            double[] so = turn(r, xyz(sh.get("offset")));
            BOXES.add(new Box(new double[]{here[0] + so[0], here[1] + so[1], here[2] + so[2]}, r,
                    xyz(((Map<String, Object>) sh.get("settings")).get("size")), (Map<String, Object>) sh.get("textureLayout")));
        }
        if (m.get("children") instanceof List<?> l) for (Object c : l) node(c, here, r);
    }

    static double num(Map<String, Object> m, String k) {
        return ((Number) m.get(k)).doubleValue();
    }

    @SuppressWarnings("unchecked")
    static double[] xyz(Object o) {
        Map<String, Object> m = (Map<String, Object>) o;
        return new double[]{num(m, "x"), num(m, "y"), num(m, "z")};
    }

    static double[] mul(double[] a, double[] b) {
        return new double[]{a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1], a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
                a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3], a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]};
    }

    static double[] turn(double[] q, double[] v) {
        double[] r = mul(mul(q, new double[]{v[0], v[1], v[2], 0}), new double[]{-q[0], -q[1], -q[2], q[3]});
        return new double[]{r[0], r[1], r[2]};
    }

    /** A small JSON reader, so this tool needs nothing but Java. */
    static final class Json {
        final String s;
        int i;

        Json(String s) {
            this.s = s;
        }

        void space() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        }

        Object value() {
            space();
            char c = s.charAt(i);
            if (c == '{') {
                Map<String, Object> m = new java.util.LinkedHashMap<>();
                i++;
                for (space(); s.charAt(i) != '}'; space()) {
                    if (s.charAt(i) == ',') { i++; space(); }
                    String k = (String) value();
                    space();
                    i++;   // the colon
                    m.put(k, value());
                }
                i++;
                return m;
            }
            if (c == '[') {
                List<Object> l = new ArrayList<>();
                i++;
                for (space(); s.charAt(i) != ']'; space()) {
                    if (s.charAt(i) == ',') i++;
                    l.add(value());
                }
                i++;
                return l;
            }
            if (c == '"') {
                int e = s.indexOf('"', i + 1);
                String r = s.substring(i + 1, e);
                i = e + 1;
                return r;
            }
            int e = i;
            while (e < s.length() && ",]} \r\n\t".indexOf(s.charAt(e)) < 0) e++;
            String r = s.substring(i, e);
            i = e;
            return r.equals("true") || r.equals("false") ? (Object) Boolean.valueOf(r) : r.equals("null") ? null : Double.valueOf(r);
        }
    }
}
