import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;

/**
 * Draws every picture of the CLOCKWORK style (locked by Sam, Dec 25, 2026) from its color codes, pixel by pixel.
 * One art pixel is 2 x 2 on the screen (4 x 4 on the big gear), and the files are twice that size, named X@2x.png the way
 * Hytale names its own. Nothing is drawn by hand: change a color or a size here and run it again.
 *
 * java tools/clockwork/ClockworkArt.java [folder]      (from the repo's folder)
 */
public class ClockworkArt {

    // ---------------------------------------------------------------- the locked colors
    static final int GOLD = 0xD9A441, GOLD_LIGHT = 0xF6E3A8, GOLD_DARK = 0x7A5520, COPPER = 0xC4703A, COPPER_DARK = 0x6E3A1E,
            BRASS = 0xB8862F, PURPLE = 0x7A4FE0, TEAL = 0x4FD1D9, NAVY = 0x12133C, ROW = 0x1B1B52, SELECTED = 0x33258A,
            SHADOW = 0x04051A, NAME = 0xFFF3D0, SMALL_TEXT = 0xB9B2E8;
    /** face, light strip, side */
    static final int[] KEY_PURPLE = {0x5A2FC8, 0xA98BFF, 0x2C1675}, KEY_TEAL = {0x0A626D, 0x5FD6D8, 0x06363E},
            KEY_GOLD = {0xE8A92F, 0xFFE39A, 0x8A5312}, KEY_RED = {0xA82239, 0xFF9BA9, 0x5A0F22}, KEY_GRAY = {0x3A3768, 0x5D5A94, 0x1C1A40},
            // Pull #31: copper = does it right away, green = on, off = the gray key of something that is off
            KEY_COPPER = {0x9A4B1E, 0xF0A878, 0x4F230C}, KEY_GREEN = {0x1B6B33, 0x8FE6A0, 0x0C3819}, KEY_OFF = {0x474475, 0x8E8ACB, 0x232048};
    /** light edge, face, dark edge */
    static final int[] M_GOLD = {GOLD_LIGHT, GOLD, GOLD_DARK}, M_COPPER = {0xEBA877, COPPER, COPPER_DARK}, M_BRASS = {0xE3BE72, BRASS, 0x5E4212},
            M_IRON = {0x8481B8, 0x4A477C, 0x24224C};
    /** highlight, light, middle, dark */
    static final int[] C_PURPLE = {0xE9DDFF, 0xA98BFF, PURPLE, 0x3D2196}, C_TEAL = {0xE4FFFF, 0x9CF1F3, TEAL, 0x146B78},
            C_GOLD = {0xFFFBE6, 0xFFE39A, 0xE8A92F, 0x8A5312}, C_GREEN = {0xEDFFE4, 0xA8F59A, 0x4CD964, 0x1C7A35},
            C_DARK = {0x5D5A94, 0x3A3768, 0x24224C, 0x100F2C}, C_RED = {0xFFE1E5, 0xFF9BA9, 0xD9435E, 0x7A1830};

    // ---------------------------------------------------------------- a small canvas
    static final class Pix {
        final int w, h;
        final int[] a;

        Pix(int w, int h) {
            this.w = w;
            this.h = h;
            a = new int[w * h];
        }

        void set(int x, int y, int rgb) {
            if (x >= 0 && y >= 0 && x < w && y < h) a[y * w + x] = 0xFF000000 | rgb;
        }

        void soft(int x, int y, int rgb, int alpha) {
            if (x >= 0 && y >= 0 && x < w && y < h && a[y * w + x] >>> 24 == 0) a[y * w + x] = alpha << 24 | rgb;
        }

        void clear(int x, int y) {
            if (x >= 0 && y >= 0 && x < w && y < h) a[y * w + x] = 0;
        }

        boolean on(int x, int y) {
            return x >= 0 && y >= 0 && x < w && y < h && a[y * w + x] >>> 24 == 255;
        }

        void rect(int x, int y, int rw, int rh, int rgb) {
            for (int j = y; j < y + rh; j++) for (int i = x; i < x + rw; i++) set(i, j, rgb);
        }

        void put(Pix p, int x, int y) {
            for (int j = 0; j < p.h; j++) for (int i = 0; i < p.w; i++) {
                int c = p.a[j * p.w + i], al = c >>> 24;
                if (al == 0 || x + i < 0 || y + j < 0 || x + i >= w || y + j >= h) continue;
                int at = (y + j) * w + x + i, under = a[at];
                if (al == 255 || under >>> 24 == 0) a[at] = c;
                else a[at] = 0xFF000000 | mix(under & 0xFFFFFF, c & 0xFFFFFF, al / 255.0);
            }
        }

        BufferedImage scale(int k) {
            BufferedImage b = new BufferedImage(w * k, h * k, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < h * k; y++) for (int x = 0; x < w * k; x++) b.setRGB(x, y, a[y / k * w + x / k]);
            return b;
        }
    }

    static int mix(int a, int b, double t) {
        int r = 0;
        for (int s = 0; s <= 16; s += 8) r |= (int) Math.round((a >> s & 255) * (1 - t) + (b >> s & 255) * t) << s;
        return r;
    }

    // ---------------------------------------------------------------- gears
    /** Is this point metal? Teeth, ring, open spokes, hub. */
    static boolean metal(double dx, double dy, Gear g, double turn) {
        double r = Math.hypot(dx, dy), t = Math.atan2(dy, dx) - turn;
        if (r > g.out) return false;
        if (r > g.root) {
            double pitch = 2 * Math.PI / g.teeth, f = Math.abs(Math.IEEEremainder(t, pitch)) * r;
            double half = pitch * g.root * (g.size < 32 ? 0.33 : 0.27) * (1 - 0.22 * (r - g.root) / (g.out - g.root));
            return f <= half;
        }
        if (r >= g.ring || r <= g.hub) return true;
        double step = 2 * Math.PI / g.spokes, d = Math.abs(Math.sin(Math.IEEEremainder(t, step))) * r;
        return Math.abs(Math.IEEEremainder(t, step)) < Math.PI / 2 && d <= g.spoke / 2;
    }

    record Gear(int size, int teeth, double out, double root, double ring, double hub, int spokes, double spoke) {
    }

    static Pix gear(Gear g, double turn, int[] m, int[] crystal) {
        Pix p = new Pix(g.size, g.size);
        double c = g.size / 2.0;
        boolean[][] s = new boolean[g.size + 2][g.size + 2];
        for (int y = 0; y < g.size; y++) for (int x = 0; x < g.size; x++) {
            int n = 0;
            for (int j = 0; j < 3; j++) for (int i = 0; i < 3; i++) if (metal(x + (i + 0.5) / 3 - c, y + (j + 0.5) / 3 - c, g, turn)) n++;
            s[y + 1][x + 1] = n >= 5;
        }
        for (int y = 0; y < g.size; y++) for (int x = 0; x < g.size; x++) {
            boolean me = s[y + 1][x + 1], up = s[y][x + 1], left = s[y + 1][x], down = s[y + 2][x + 1], right = s[y + 1][x + 2];
            if (!me) {
                if (up || left || down || right) p.set(x, y, SHADOW);
                continue;
            }
            double r = Math.hypot(x + 0.5 - c, y + 0.5 - c), groove = (g.ring + g.root) / 2;
            int col = m[1];
            if (!down || !right) col = m[2];
            if (!up || !left) col = m[0];
            else if (g.root - g.ring > 4 && Math.abs(r - groove) < 0.55) col = mix(m[1], m[2], 0.6);
            else if (g.size > 100 && col == m[1]) {
                double low = Math.max(0, Math.min(1, (x + y + 1 - g.size * 0.62) / (g.size * 0.75)));
                col = mix(col, m[2], Math.floor(low * 5) / 5 * 0.42);
                if (r < g.ring + 3.2) col = mix(col, m[2], 0.45);
                else if (r > g.root - 2.6 && r < g.root - 0.6) col = mix(col, m[0], 0.40);
                else if (r > g.root + 1) col = mix(col, m[0], 0.14);
            } else if (y + 0.5 - c > 0 && col == m[1] && (x + y) % 2 == 0 && r > g.ring) col = mix(m[1], m[2], 0.22);
            p.set(x, y, col);
        }
        if (crystal != null) p.put(gem((int) Math.max(5, Math.round(g.hub * 1.5)) | 1, crystal), (int) (c - (((int) Math.max(5, Math.round(g.hub * 1.5)) | 1) / 2.0)),
                (int) (c - (((int) Math.max(5, Math.round(g.hub * 1.5)) | 1) / 2.0)));
        return p;
    }

    /** A cut gem in a dark setting, n x n. */
    static Pix gem(int n, int[] k) {
        Pix p = new Pix(n, n);
        double c = (n - 1) / 2.0;
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
            double dx = x - c, dy = y - c, d = Math.max(Math.max(Math.abs(dx), Math.abs(dy)), (Math.abs(dx) + Math.abs(dy)) * 0.72);
            if (d > c + 0.3) continue;
            int col;
            if (d > c - 0.8) col = SHADOW;
            else if (Math.abs(dx) + Math.abs(dy) < c * 0.45) col = k[1];
            else if (dx + dy < 0) col = dy < dx ? k[1] : k[2];
            else col = dy > dx ? k[3] : k[2];
            p.set(x, y, col);
        }
        int q = (int) Math.round(c - c * 0.35);
        p.set(q, q, k[0]);
        if (n > 9) {
            p.set(q + 1, q, k[0]);
            p.set(q, q + 1, k[0]);
        }
        return p;
    }

    /** A tall crystal, point up, with facets. */
    static Pix crystal(int w, int h, int[] k) {
        Pix p = new Pix(w, h);
        double c = (w - 1) / 2.0;
        int top = (int) Math.round(h * 0.34), foot = (int) Math.round(h * 0.80);
        for (int y = 0; y < h; y++) {
            double half = y < top ? c * (0.12 + 0.88 * y / top) : y < foot ? c : c * (1 - 0.62 * (y - foot) / (double) (h - foot));
            for (int x = 0; x < w; x++) {
                double d = x - c;
                if (Math.abs(d) > half + 0.25) continue;
                boolean edge = Math.abs(d) > half - 0.75 || y == 0 || y == h - 1;
                double ridge = c * 0.30;
                int col = d < -ridge ? k[1] : d < ridge ? (y < top ? k[1] : k[2]) : k[3];
                if (d >= -ridge && d < ridge && y < top) col = mix(k[0], k[1], (double) y / top);
                if (d < -ridge && y > foot) col = k[2];
                if (d >= ridge && y < top) col = k[2];
                if (d >= -ridge - 0.6 && d < -ridge + 0.4 && y > 2 && y < foot) col = k[0];
                p.set(x, y, edge ? SHADOW : col);
            }
        }
        for (int i = 0; i < Math.max(2, h / 9); i++) p.set((int) (c - c * 0.62), top + 2 + i, k[0]);
        return p;
    }

    // ---------------------------------------------------------------- the keys (buttons)
    /**
     * A raised metal key with a gold frame all the way around it (Sam, Pull #34: "B is a real fix"). state: 0 waiting,
     * 1 pointed at (rises, brighter, glows), 2 pressed (sinks, darker), 3 locked.
     * Only the middle is stretched sideways; a key is always shown at its own height, so the rivets stay round.
     */
    static final int KEY_BORDER = 15, STEP_BORDER = 8;
    /** See-through margin above and below a key (one less at the sides): the room for the glow. */
    static final int KEY_MARGIN = 2;

    static Pix key(int h, int[] k, int state, boolean small) {
        return key(h, k, state, small, true);
    }

    /** Without rivets a key can be narrow: the square keys for -, +, ? and page numbers. */
    static Pix key(int h, int[] k, int state, boolean small, boolean rivets) {
        int w = (rivets ? KEY_BORDER : STEP_BORDER) * 2 + 8 - 2 * (KEY_MARGIN - 1), side = 1, rise = small ? 1 : 2;   // side: the frame's lower edge
        int body = h - 2 - side - rise - 1;                       // frame + face
        int top = state == 1 ? 1 : state == 2 ? 2 + rise : 1 + rise;
        int deep = state == 1 ? side + rise - 1 : state == 2 ? 1 : side;
        Pix p = new Pix(w, h);
        int face = k[0], strip = k[1], dark = k[2];
        int[] gold = state == 3 ? new int[]{0x77749F, 0x55527F, 0x2C2A52} : new int[]{GOLD_LIGHT, GOLD, GOLD_DARK};
        if (state == 1) {
            face = mix(face, strip, 0.2);   // not more, or the words get hard to read
            strip = mix(strip, 0xFFFFFF, 0.45);
            gold = new int[]{0xFFF7D8, 0xF3C765, 0x9A6E2C};
        }
        if (state == 2) {
            face = mix(face, dark, 0.35);
            strip = mix(k[0], k[1], 0.25);
        }
        // the outline, then the lower edge
        p.rect(1, top - 1 + 1, w - 2, body + deep, SHADOW);
        p.rect(2, top - 1, w - 4, body + deep + 2, SHADOW);
        for (int y = 0; y < deep; y++) {
            boolean last = y == deep - 1;
            p.rect(2, top + body + y, w - 4, 1, last ? mix(gold[2], SHADOW, 0.3) : mix(gold[1], gold[2], y == 0 ? 0.75 : 0.45));
            if (!last) p.set(2, top + body + y, gold[1]);
        }
        // gold frame, 2 thick
        p.rect(2, top, w - 4, body, gold[1]);
        p.rect(3, top, w - 6, 1, gold[0]);
        p.rect(2, top + 1, 1, body - 2, gold[0]);
        p.rect(2, top + body - 1, w - 4, 1, gold[2]);
        p.rect(w - 3, top + 1, 1, body - 1, mix(gold[1], gold[2], 0.5));
        // face with its light strip
        int fx = 4, fy = top + 2, fw = w - 8, fh = body - 4;
        p.rect(fx, fy, fw, fh, mix(dark, SHADOW, 0.25));
        p.rect(fx + 1, fy, fw - 2, fh, face);
        p.rect(fx, fy + 1, fw, fh - 1, face);
        p.rect(fx + 1, fy, fw - 2, small ? 1 : 2, strip);
        p.rect(fx, fy + 1, 1, fh / 2, mix(face, strip, 0.6));
        p.rect(fx + 1, fy + fh - 1, fw - 2, 1, mix(face, dark, 0.65));
        p.rect(fx + fw - 1, fy + 2, 1, fh - 2, mix(face, dark, 0.45));
        // a rivet left and right
        int ry = fy + fh / 2 - 1;
        if (rivets) for (int rx : new int[]{fx + 3, fx + fw - 6}) rivet(p, rx, ry, gold, dark);
        Pix all = new Pix(w + 2 * (KEY_MARGIN - 1), h + 2 * KEY_MARGIN);
        all.put(p, KEY_MARGIN - 1, KEY_MARGIN);
        if (state == 1) glow(all, 0xFFD25E, 235, 120);
        return all;
    }

    static void rivet(Pix p, int x, int y, int[] m, int under) {
        p.rect(x - 1, y, 5, 3, mix(under, SHADOW, 0.2));
        p.rect(x, y - 1, 3, 5, mix(under, SHADOW, 0.2));
        p.rect(x, y, 3, 3, m[1]);
        p.set(x, y, m[0]);
        p.set(x + 1, y, m[0]);
        p.set(x, y + 1, m[0]);
        p.set(x + 2, y + 2, m[2]);
        p.set(x + 1, y + 2, mix(m[1], m[2], 0.6));
        p.set(x + 2, y + 1, mix(m[1], m[2], 0.6));
    }

    static void glow(Pix p, int rgb, int near, int far) {
        boolean[] on = new boolean[p.w * p.h];
        for (int i = 0; i < on.length; i++) on[i] = p.a[i] >>> 24 == 255;
        for (int y = 0; y < p.h; y++) for (int x = 0; x < p.w; x++) {
            if (on[y * p.w + x]) continue;
            int d = 9;
            for (int j = -2; j <= 2; j++) for (int i = -2; i <= 2; i++) {
                int a = x + i, b = y + j;
                if (a >= 0 && b >= 0 && a < p.w && b < p.h && on[b * p.w + a]) d = Math.min(d, Math.abs(i) + Math.abs(j));
            }
            if (d <= 2) p.soft(x, y, rgb, d == 1 ? near : far);
        }
    }

    // ---------------------------------------------------------------- frames, rows, fields
    /** Thick gold frame with corner plates and rivets around the night panel. Border: 22 art pixels = 44 on screen. */
    static final int FRAME_BORDER = 22;

    static Pix frame(int w, int h, int inside, int[] m, int[] rivet, boolean mid) {
        Pix p = new Pix(w, h);
        // the cards' frame (mid) is 8 thick; the lists' is 12, with a copper line on its inner side
        int[] ring = mid ? new int[]{SHADOW, m[0], m[1], m[1], m[1], m[2], mix(m[2], SHADOW, 0.55), SHADOW}
                : new int[]{SHADOW, m[0], m[0], m[1], m[1], m[1], m[1], m[2], SHADOW, COPPER, COPPER_DARK, SHADOW};
        int last = mid ? 5 : 7;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int d = Math.min(Math.min(x, y), Math.min(w - 1 - x, h - 1 - y));
            if (d >= ring.length) {
                p.set(x, y, d == ring.length ? mix(inside, SHADOW, 0.5) : inside);
                continue;
            }
            boolean low = Math.min(x, y) > Math.min(w - 1 - x, h - 1 - y);
            int c = ring[d];
            if (low && d == 1) c = mix(m[1], m[2], 0.35);
            if (low && d == 2 && !mid) c = m[1];
            if (low && d == last) c = mix(m[0], m[1], 0.5);
            if (low && d >= 3 && d < last) c = mix(m[1], m[2], 0.25);
            p.set(x, y, c);
        }
        int s = mid ? 13 : 17;
        for (int[] at : new int[][]{{0, 0}, {w - s, 0}, {0, h - s}, {w - s, h - s}}) {
            for (int y = 0; y < s; y++) for (int x = 0; x < s; x++) {
                int d = Math.min(Math.min(x, y), Math.min(s - 1 - x, s - 1 - y));
                int c = d == 0 ? SHADOW : d == 1 ? (x + y < s ? m[0] : m[2]) : m[1];
                if (d == 0 && (x == 0 || x == s - 1) && (y == 0 || y == s - 1)) {
                    boolean corner = (at[0] == 0) == (x == 0) && (at[1] == 0) == (y == 0);
                    if (corner) p.clear(at[0] + x, at[1] + y);
                    continue;
                }
                p.set(at[0] + x, at[1] + y, c);
            }
            bolt(p, at[0] + s / 2 - 2, at[1] + s / 2 - 2, rivet);
        }
        // a small rivet on each edge, close to the corners (inside the part that isn't stretched)
        if (mid) for (int x : new int[]{16, w - 18}) for (int y : new int[]{3, h - 5}) dot(p, x, y, m);
        if (mid) for (int y : new int[]{16, h - 18}) for (int x : new int[]{3, w - 5}) dot(p, x, y, m);
        if (mid) for (int x = 34; x < w - 34; x += 18) for (int y : new int[]{3, h - 5}) dot(p, x, y, m);
        return p;
    }

    /** One rivet of the list frame, on its own see-through picture. */
    static Pix stud() {
        Pix p = new Pix(7, 7);
        bolt(p, 1, 1, M_BRASS);
        return p;
    }

    static void bolt(Pix p, int x, int y, int[] m) {
        p.rect(x, y, 5, 5, SHADOW);
        p.rect(x + 1, y, 3, 5, m[1]);
        p.rect(x, y + 1, 5, 3, m[1]);
        p.rect(x + 1, y, 2, 1, m[0]);
        p.rect(x, y + 1, 1, 2, m[0]);
        p.set(x + 1, y + 1, m[0]);
        p.rect(x + 2, y + 4, 2, 1, m[2]);
        p.rect(x + 4, y + 2, 1, 2, m[2]);
        p.set(x + 3, y + 3, m[2]);
    }

    static void dot(Pix p, int x, int y, int[] m) {
        p.rect(x, y, 2, 2, m[2]);
        p.set(x, y, m[0]);
        p.set(x - 1, y + 1, mix(m[1], m[2], 0.5));
        p.set(x + 1, y + 2, mix(m[1], m[2], 0.7));
    }

    /** A row of a list: navy plate, light top edge, a small rivet at each end. */
    static Pix row(int h, int face, int light, int edge, boolean rivets) {
        Pix p = new Pix(36, h);
        p.rect(0, 1, 36, h - 2, SHADOW);
        p.rect(1, 0, 34, h, SHADOW);
        p.rect(1, 1, 34, h - 3, edge);
        p.rect(2, 2, 32, h - 5, face);
        p.rect(2, 2, 32, 1, light);
        p.rect(1, h - 2, 34, 1, mix(face, SHADOW, 0.6));
        if (rivets) for (int x : new int[]{4, 30}) {
            p.rect(x, h / 2 - 1, 2, 2, GOLD);
            p.set(x, h / 2 - 1, GOLD_LIGHT);
            p.set(x + 1, h / 2, GOLD_DARK);
        }
        return p;
    }

    /** A sunk metal field: text boxes, dropdowns, tracks. */
    static Pix field(int w, int h, int face, int[] m) {
        Pix p = new Pix(w, h);
        p.rect(0, 1, w, h - 2, SHADOW);
        p.rect(1, 0, w - 2, h, SHADOW);
        p.rect(1, 1, w - 2, h - 2, m[1]);
        p.rect(1, 1, w - 2, 1, m[2]);
        p.rect(1, h - 2, w - 2, 1, m[0]);
        p.rect(2, 2, w - 4, h - 4, SHADOW);
        p.rect(3, 4, w - 6, h - 7, face);
        p.rect(3, 3, w - 6, 1, mix(face, SHADOW, 0.6));
        return p;
    }

    /** The plate a title or a name stands on. */
    static Pix plate(int h) {
        int w = 44;
        Pix p = new Pix(w, h);
        p.rect(0, 2, w, h - 4, SHADOW);
        p.rect(2, 0, w - 4, h, SHADOW);
        p.rect(1, 1, w - 2, h - 2, SHADOW);
        p.rect(1, 3, w - 2, h - 6, GOLD);
        p.rect(3, 1, w - 6, h - 2, GOLD);
        p.rect(2, 2, w - 4, h - 4, GOLD);
        p.rect(3, 1, w - 6, 1, GOLD_LIGHT);
        p.rect(1, 3, 1, h - 6, GOLD_LIGHT);
        p.rect(3, h - 2, w - 6, 1, GOLD_DARK);
        p.rect(w - 2, 3, 1, h - 6, GOLD_DARK);
        p.rect(4, 4, w - 8, h - 8, GOLD_DARK);
        p.rect(5, 5, w - 10, h - 10, ROW);
        p.rect(5, 5, w - 10, 1, mix(ROW, SHADOW, 0.6));
        for (int x : new int[]{8, w - 10}) {
            p.rect(x, h / 2 - 1, 2, 2, GOLD);
            p.set(x, h / 2 - 1, GOLD_LIGHT);
            p.set(x + 1, h / 2, GOLD_DARK);
        }
        return p;
    }

    /** Gold rule with a small gear in the middle; the ends fade. */
    static Pix rule() {
        Pix p = new Pix(260, 11);
        for (int x = 0; x < 260; x++) {
            int al = (int) Math.min(255, Math.min(x, 259 - x) * 5.0);
            p.a[5 * 260 + x] = al << 24 | GOLD;
            p.a[4 * 260 + x] = al << 24 | GOLD_LIGHT;
            p.a[6 * 260 + x] = al << 24 | GOLD_DARK;
        }
        for (int x : new int[]{66, 193}) for (int y = -2; y <= 2; y++) for (int i = -2 + Math.abs(y); i <= 2 - Math.abs(y); i++) p.set(x + i, 5 + y, i + y < 0 ? GOLD_LIGHT : GOLD);
        Pix g = gear(new Gear(11, 6, 5.4, 3.7, 3.7, 3.7, 3, 1), 0, M_COPPER, null);
        p.put(g, 124, 0);
        p.put(gem(5, C_TEAL), 127, 3);
        return p;
    }

    // ---------------------------------------------------------------- dropdowns, sliders, scrollbars
    static void controls() throws IOException {
        int[] bright = {0xFFF7D8, 0xF3C765, 0x9A6E2C};
        save(field(24, 19, 0x0B0C2A, M_GOLD), "ClockDropdown@2x", 4);
        save(field(24, 19, SELECTED, bright), "ClockDropdownHovered@2x", 4);
        save(field(24, 19, SHADOW, M_BRASS), "ClockDropdownPressed@2x", 4);
        save(field(24, 24, NAVY, M_GOLD), "ClockDropdownPanel@2x", 4);
        save(caret(), "ClockCaret@2x", 4);
        save(field(24, 6, 0x0B0C2A, M_BRASS), "ClockSliderTrack@2x", 4);
        save(gear(new Gear(17, 8, 8.3, 6.3, 4.4, 4, 4, 1.6), 0, M_GOLD, C_TEAL), "ClockSliderGear@2x", 4);
        Pix track = new Pix(6, 24);
        track.rect(0, 1, 6, 22, SHADOW);
        track.rect(1, 0, 4, 24, SHADOW);
        track.rect(1, 1, 4, 22, 0x0B0C2A);
        track.rect(1, 1, 1, 22, 0x2B2A6B);
        save(track, "ClockScroll@2x", 4);
        save(scrollHandle(M_GOLD), "ClockScrollHandle@2x", 4);
        save(scrollHandle(bright), "ClockScrollHandleHovered@2x", 4);
        save(scrollHandle(new int[]{0x7DF0EE, 0x17A3B0, 0x0A515E}), "ClockScrollHandleDragged@2x", 4);
        // a small frame: the map, a picture, an item
        save(field(24, 24, 0x0B0C2A, M_GOLD), "ClockInset@2x", 4);
        save(frame(48, 48, 0x070B1A, M_BRASS, M_COPPER, true), "ClockMapFrame@2x", 4);
        save(gem(9, C_TEAL), "ClockGemTeal@2x", 4);
        save(gem(9, C_GOLD), "ClockGemGold@2x", 4);
        save(gem(9, C_DARK), "ClockGemOff@2x", 4);
        save(gem(9, C_RED), "ClockGemRed@2x", 4);
    }

    static Pix scrollHandle(int[] m) {
        Pix p = new Pix(6, 24);
        p.rect(0, 1, 6, 22, SHADOW);
        p.rect(1, 0, 4, 24, SHADOW);
        p.rect(1, 1, 4, 22, m[1]);
        p.rect(1, 1, 1, 22, m[0]);
        p.rect(1, 1, 4, 1, m[0]);
        p.rect(4, 2, 1, 21, m[2]);
        p.rect(1, 22, 4, 1, m[2]);
        return p;
    }

    /** The small arrow of a dropdown. */
    static Pix caret() {
        Pix p = new Pix(9, 7);
        for (int y = 0; y < 5; y++) for (int x = y; x < 9 - y; x++) p.set(x, y + 1, SHADOW);
        for (int y = 0; y < 3; y++) for (int x = y + 1; x < 8 - y; x++) p.set(x, y + 1, y == 0 ? GOLD_LIGHT : x > 4 ? GOLD_DARK : GOLD);
        p.set(4, 4, GOLD_DARK);
        return p;
    }

    // ---------------------------------------------------------------- night sky
    static Pix stars(int w, int h, long seed, int many) {
        Pix p = new Pix(w, h);
        java.util.Random r = new java.util.Random(seed);
        for (int i = 0; i < many; i++) star(p, 2 + r.nextInt(w - 4), 2 + r.nextInt(h - 4), r.nextInt(12), r);
        return p;
    }

    static void star(Pix p, int x, int y, int kind, java.util.Random r) {
        int c = r.nextInt(6) == 0 ? TEAL : r.nextInt(3) == 0 ? SMALL_TEXT : NAME;
        int al = 70 + r.nextInt(110);
        if (kind == 0) {
            p.soft(x, y, c, 235);
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) p.soft(x + d[0], y + d[1], c, 90);
        } else p.soft(x, y, c, al);
    }

    /** One star that twinkles: 6 pictures side by side. */
    static Pix twinkle() {
        Pix p = new Pix(7 * 6, 7);
        int[] big = {0, 0, 1, 2, 1, 0};
        for (int f = 0; f < 6; f++) {
            int cx = f * 7 + 3;
            p.soft(cx, 3, NAME, f == 0 ? 110 : 255);
            for (int i = 1; i <= big[f] + (f == 1 || f == 5 ? 0 : 0); i++) for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}})
                p.soft(cx + d[0] * i, 3 + d[1] * i, i == 1 ? GOLD_LIGHT : GOLD, i == 1 ? 220 : 130);
        }
        return p;
    }

    // ---------------------------------------------------------------- the main menu: one big gear
    static final Gear MAIN = new Gear(240, 20, 119, 107, 94, 0, 1, 0);

    static Pix mainGear() {
        int n = 240;
        Pix p = gear(MAIN, Math.PI / 20, M_GOLD, null);
        double c = n / 2.0;
        // the night disc inside the ring, with small stars
        Pix sky = stars(n, n, 77, 230);
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
            double r = Math.hypot(x + 0.5 - c, y + 0.5 - c);
            if (r >= 93.2) continue;
            double t = Math.max(0, Math.min(1, (y - 32) / 176.0));
            int col = r > 92 ? SHADOW : r > 90.6 ? mix(COPPER_DARK, SHADOW, 0.2) : r > 89.2 ? COPPER : r > 88 ? SHADOW
                    : mix(mix(NAVY, 0x2A1C6B, 0.55), mix(NAVY, SHADOW, 0.35), Math.floor(t * 9) / 9);
            p.set(x, y, col);
            int s = sky.a[y * n + x];
            if (r < 86 && s >>> 24 > 0 && !(y > 30 && y < 70 && x > 48 && x < 192)) p.set(x, y, mix(col, s & 0xFFFFFF, (s >>> 24) / 255.0));
        }
        // bolts around the ring
        for (int i = 0; i < 20; i++) {
            double t = Math.PI * 2 * i / 20 + Math.PI / 20;
            bolt(p, (int) Math.round(c + Math.cos(t) * 101.5) - 2, (int) Math.round(c + Math.sin(t) * 101.5) - 2, M_COPPER);
        }
        return p;
    }

    /** The purple crystal in its gold claw, on top of the main menu. */
    static Pix crown() {
        Pix p = new Pix(39, 46);
        p.put(crystal(25, 36, C_PURPLE), 7, 0);
        for (int side = 0; side < 2; side++) for (int y = 0; y < 14; y++) {
            int wide = 4 + Math.max(0, y - 6) / 2, in = Math.max(0, y - 5) * 5 / 4;
            for (int i = 0; i < wide; i++) {
                int x = 5 + in / 2 + i, c = i == 0 ? GOLD_LIGHT : i == wide - 1 ? GOLD_DARK : GOLD;
                p.set(side == 0 ? x : 38 - x, 26 + y, c);
                if (i == 0) p.set(side == 0 ? x - 1 : 39 - x, 26 + y, SHADOW);
                if (y == 0) p.set(side == 0 ? x : 38 - x, 25, SHADOW);
            }
        }
        p.rect(5, 37, 29, 9, SHADOW);
        p.rect(6, 38, 27, 7, GOLD);
        p.rect(6, 38, 27, 1, GOLD_LIGHT);
        p.rect(6, 44, 27, 1, GOLD_DARK);
        for (int x : new int[]{8, 26}) bolt(p, x, 39, M_COPPER);
        p.put(gem(7, C_TEAL), 16, 38);
        return p;
    }

    // ---------------------------------------------------------------- strips of pictures (Hytale's Sprite)
    static Pix strip(Gear g, int frames, int perRow, int[] m, int[] crystal, int way) {
        Pix p = new Pix(g.size * perRow, g.size * ((frames + perRow - 1) / perRow));
        for (int f = 0; f < frames; f++) p.put(gear(g, way * 2 * Math.PI / g.spokes * f / frames + (way < 0 ? Math.PI / g.teeth : 0), m, crystal), f % perRow * g.size, f / perRow * g.size);
        return p;
    }

    static final Gear TOP = new Gear(44, 12, 21.4, 16.8, 11.6, 6.6, 4, 3.4), TAB = new Gear(60, 12, 29.4, 23.6, 17.4, 11, 4, 4.4),
            MINI_BAR = new Gear(15, 8, 7.3, 5.4, 4, 4, 4, 1),
            MINI = new Gear(18, 8, 8.7, 6.7, 5, 5, 4, 1), SIDE = new Gear(30, 8, 14.6, 11, 7.6, 4.6, 4, 3);

    /** 9-slice pieces, whole pictures and strips, all in one folder. */
    static Path out;
    static int count;

    /** Pull #31: a gold arrow, 0 = up (north), then clockwise in steps of 45 degrees. */
    static Pix arrow(int way) {
        Pix p = new Pix(13, 13);
        String[] up = {"......#......", ".....###.....", "....#####....", "...#######...", "..#########..", ".....###.....", ".....###.....", ".....###.....", ".....###.....", ".....###.....", "............."};
        String[] corner = {".............", "....#######..", ".....######..", "......#####..", ".....######..", "....#######..", "...#####.##..", "..#####...#..", ".#####.......", "..###........", "...#........."};
        String[] g = way % 2 == 0 ? up : corner;
        for (int y = 0; y < g.length; y++) for (int x = 0; x < 13; x++) {
            if (g[y].charAt(x) != '#') continue;
            int a = x, b = y + 1;
            for (int k = 0; k < way / 2; k++) {
                int n = 12 - b;
                b = a;
                a = n;
            }
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) if (a + d[0] >= 0 && a + d[0] < 13 && b + d[1] >= 0 && b + d[1] < 13 && !ARROW.contains(way + ":" + (a + d[0]) + ":" + (b + d[1]))) p.set(a + d[0], b + d[1], SHADOW);
            ARROW.add(way + ":" + a + ":" + b);
            p.set(a, b, y < 3 ? GOLD_LIGHT : GOLD);
        }
        return p;
    }

    private static final java.util.Set<String> ARROW = new java.util.HashSet<>();

    // ---------------------------------------------------------------- Pull #45: the key hints on the screen (Sam picked the teal ones)
    static final java.util.Map<String, String[]> PROMPTS = new java.util.LinkedHashMap<>();

    static {
        PROMPTS.put("Menu",new String[]{"....###....",".##.###.##.",".#########.","..##...##..","###.....###","###..#..###","###.....###","..##...##..",".#########.",".##.###.##.","....###...."});
        PROMPTS.put("Bag",new String[]{"....###....","...#...#...","..#######..",".#.......#.",".#.#####.#.",".#.#...#.#.",".#.#.#.#.#.",".#.#####.#.",".#.......#.",".#.......#.","..#######.."});
        PROMPTS.put("Map",new String[]{"...........","##...##...#","#.###..###.","#..#...#..#","#..#...#..#","#..#.#.#..#","#..#...#..#","#..#...#..#","#.###..###.","##...##...#","..........."});
        PROMPTS.put("Chat",new String[]{"...........",".#########.","#.........#","#.#.#.#.#.#","#.........#","#.#####...#","#.........#",".####.####.","....#.#....","....##.....","....#......"});
        PROMPTS.put("Card",new String[]{"...........","###########","#.........#","#.##......#","#.##.####.#","#....####.#","#.##......#","#.##.###..#","#.........#","###########","..........."});
        PROMPTS.put("Island",new String[]{".....##....","...####....","....#.##...","....#......",".#########.","###########",".#.......#.","..#.....#..","...#...#...","....#.#....",".....#....."});
        PROMPTS.put("Off",new String[]{".....#.....","....#.#....","...#...#...","....#.#....",".....#.....","...........",".....#.....",".....#.....","..#..#..#..","...#.#.#...",".....#....."});
        PROMPTS.put("Glider",new String[]{"...........",".....#.....","...##.##...",".##.....##.","#.........#","###########","..#..#..#..","...#.#.#...","....###....",".....#.....",".....#....."});
        PROMPTS.put("Up",new String[]{".....#.....","....###....","...#.#.#...","..#..#..#..",".....#.....",".....#.....","...........",".##...##...","#..#.#..#.#","....#....#.","..........."});
        PROMPTS.put("Test",new String[]{"..#######..","..#.....#..","..#....##..","..#...#.#..","..##.#..#..","..#.#...#..","..#.....#..","..#.###.#..","..#.....#..","..#######..","..........."});
    }

    /** See-through on purpose, so {@link Pix#set} is no use here. */
    static void glass(Pix p, int x, int y, int rgb, double alpha) {
        p.a[y * p.w + x] = (int) (alpha * 255) << 24 | rgb;
    }

    /** A key: a teal line, gold in the corners, purple light at the foot. */
    static Pix promptKey(int w) {
        Pix p = new Pix(w, 14);
        for (int y = 0; y < p.h; y++) for (int x = 0; x < w; x++) {
            boolean ex = x == 0 || x == w - 1, ey = y == 0 || y == p.h - 1;
            if (ex && ey) continue;
            boolean corner = (x <= 1 || x >= w - 2) && (y <= 1 || y >= p.h - 2);
            if (ex || ey || corner) glass(p, x, y, corner ? 0xD9A441 : 0x4FD1D9, 0.6);
            else glass(p, x, y, y == p.h - 2 ? 0x7A4FE0 : 0x12133C, y == p.h - 2 ? 0.3 : 0.54);
        }
        return p;
    }

    /** A mouse with its left button lit. */
    static Pix promptMouse() {
        String[] g = {"...######...", "..#..##..#..", ".#XXX##...#.", ".#XXX##...#.", ".#XXX##...#.", ".#XXX##...#.", ".##########.", ".#........#.", ".#........#.", ".#........#.", ".#........#.", "..#......#..", "...######..."};
        Pix p = new Pix(12, 14);
        for (int y = 0; y < g.length; y++) for (int x = 0; x < 12; x++) {
            char c = g[y].charAt(x);
            if (c != '.') glass(p, x, y, 0x4FD1D9, c == '#' ? 0.6 : 0.47);
            else if (x > 1 && x < 10 && y > 1 && y < 12) glass(p, x, y, 0x12133C, 0.52);
        }
        return p;
    }

    static Pix promptIcon(String[] g) {
        Pix p = new Pix(12, 12);
        for (int k = 1; k >= 0; k--) for (int y = 0; y < 11; y++) for (int x = 0; x < 11; x++) if (g[y].charAt(x) == '#') glass(p, x + k, y + k, k == 1 ? SHADOW : 0xA98BFF, k == 1 ? 0.3 : 0.6);
        return p;
    }

    static void save(Pix p, String name, int k) throws IOException {
        ImageIO.write(p.scale(k), "png", out.resolve(name + ".png").toFile());
        count++;
    }

    public static void main(String[] args) throws IOException {
        out = Path.of(args.length > 0 ? args[0] : "src/main/resources/Common/UI/Custom/Pages/SkyIslands");
        Files.createDirectories(out);
        String[] names = {"Purple", "Teal", "Gold", "Red", "Copper", "Green", "Off"}, states = {"", "Hovered", "Pressed"};
        int[][] keys = {KEY_PURPLE, KEY_TEAL, KEY_GOLD, KEY_RED, KEY_COPPER, KEY_GREEN, KEY_OFF};
        for (int i = 0; i < keys.length; i++) for (int s = 0; s < 3; s++) {
            save(key(26, keys[i], s, false), "Key" + names[i] + states[s] + "@2x", 4);
            save(key(19, keys[i], s, true), "KeySmall" + names[i] + states[s] + "@2x", 4);
            save(key(19, keys[i], s, true, false), "KeyStep" + names[i] + states[s] + "@2x", 4);
        }
        int[][] small = {{0x1F55C4, 0x8FC0FF, 0x0E2A66}, {0xB83A8C, 0xFFA6DC, 0x5A1744}, {0xFF7A33, 0xFFC79E, 0x8A3208}, {0xA9C6F2, 0xF2F8FF, 0x4A6496}, {0x9BD62E, 0xE2FF9E, 0x47700F}};   // Pull #34: blue and pink; Pull #59: orange, ice, lime (music). Blue and orange also big
        String[] smallNames = {"Blue", "Pink", "Orange", "Ice", "Lime"};
        for (int i = 0; i < small.length; i++) for (int s = 0; s < 3; s++) {
            save(key(19, small[i], s, true), "KeySmall" + smallNames[i] + states[s] + "@2x", 4);
            if (i == 0 || i == 2) save(key(26, small[i], s, false), "Key" + smallNames[i] + states[s] + "@2x", 4);
        }
        save(key(26, KEY_GRAY, 3, false), "KeyLocked@2x", 4);
        save(key(19, KEY_GRAY, 3, true), "KeySmallLocked@2x", 4);
        save(key(19, KEY_GRAY, 3, true, false), "KeyStepLocked@2x", 4);

        for (int i = 0; i < 8; i++) save(arrow(i), "ClockArrow" + i + "@2x", 4);
        for (int w : new int[]{28, 44, 58}) save(promptKey(w / 2), "PromptKey" + w + "@2x", 4);
        save(promptMouse(), "PromptMouse@2x", 4);
        for (var e : PROMPTS.entrySet()) save(promptIcon(e.getValue()), "Prompt" + e.getKey() + "@2x", 4);

        save(frame(64, 64, NAVY, M_GOLD, M_COPPER, false), "ClockFrame@2x", 4);
        save(stud(), "ClockRivet@2x", 4);
        save(row(21, ROW, mix(ROW, 0x5D5A94, 0.45), 0x2B2A6B, true), "ClockRow@2x", 4);
        save(row(21, SELECTED, 0x5A45C8, GOLD, true), "ClockRowSelected@2x", 4);
        save(row(21, ROW, mix(ROW, 0x5D5A94, 0.45), 0x2B2A6B, false), "ClockRowTall@2x", 4);   // tall rows: rivets would be stretched into bars
        save(row(21, SELECTED, 0x5A45C8, GOLD, false), "ClockRowTallSelected@2x", 4);
        save(row(16, mix(ROW, SHADOW, 0.35), 0x2B2A6B, 0x2B2A6B, false), "ClockBox@2x", 4);
        save(field(24, 19, 0x0B0C2A, M_BRASS), "ClockField@2x", 4);
        save(plate(20), "ClockPlate@2x", 4);
        controls();
        save(rule(), "ClockRule@2x", 4);
        save(stars(120, 90, 5, 46), "ClockStarsA@2x", 4);
        save(stars(120, 90, 9, 40), "ClockStarsB@2x", 4);
        save(twinkle(), "ClockTwinkle@2x", 4);

        save(mainGear(), "ClockMenu", 4);
        save(crown(), "ClockCrystal", 4);
        save(strip(TOP, 12, 4, M_GOLD, C_PURPLE, 1), "ClockGearTop@2x", 4);
        save(strip(SIDE, 12, 4, M_COPPER, C_TEAL, -1), "ClockGearSide@2x", 4);
        int[][] gems = {C_PURPLE, C_TEAL, C_GOLD, C_GREEN};
        for (int i = 0; i < 4; i++) {
            save(gear(TAB, 0, M_COPPER, dim(gems[i])), "ClockTab" + i + "@2x", 4);
            Pix lit = gear(TAB, 0, new int[]{0xFFD9B0, 0xDE8A50, 0x8A4A26}, gems[i]);
            save(lit, "ClockTab" + i + "Hovered@2x", 4);
            save(strip(TAB, 12, 4, M_GOLD, gems[i], 1), "ClockTab" + i + "On@2x", 4);
        }
        save(gear(MINI, 0, M_GOLD, C_GREEN), "GearOnline@2x", 4);
        save(gear(MINI, 0, M_IRON, C_DARK), "GearAway@2x", 4);

        Pix fill = new Pix(8, 6);
        fill.rect(0, 0, 8, 6, 0x17A3B0);
        fill.rect(0, 0, 8, 1, 0x7DF0EE);
        fill.rect(0, 1, 8, 1, 0x4FD1D9);
        fill.rect(0, 5, 8, 1, 0x0A515E);
        save(fill, "ClockBarFill@2x", 4);
        save(field(24, 13, 0x0B0C2A, M_GOLD), "ClockBarTrack@2x", 4);
        save(gear(new Gear(18, 8, 8.8, 6.4, 4.4, 3.6, 4, 1.6), 0, M_GOLD, C_TEAL), "ClockBarGear@2x", 4);

        cards();
        if (args.length == 0) {
            notices();
            WorldArt.draw();   // Pull #26: eggs, licence, map markers, particles, stars
            VehicleArt.draw();   // Pull #27: balloons, boat, gondola
        }
        System.out.println(count + " pictures in " + out);
    }

    static int[] dim(int[] k) {
        int[] d = new int[k.length];
        for (int i = 0; i < k.length; i++) d[i] = mix(k[i], SHADOW, 0.35);
        return d;
    }

    // ---------------------------------------------------------------- cards
    /** The sign of each mood, 9 by 9: 1 lightest, 2 light, 3 the mood's color, 4 dark. */
    static final String[][] MOODS = {
            {"NONE", "E2B65B", "", "....1....,...121...,..12321..,.1233321.,123333334,.1333334.,..13334..,...134...,....4...."},
            {"COZY", "F2A541", "bricks", "...222...,..2...2..,..44444..,.4.111.4.,.4.131.4.,.4.131.4.,.4.111.4.,..44444..,...444..."},
            {"SPOOKY", "A97BFF", "webs", ".........,3.......3,33.3.3.33,333333333,333131333,333333333,.3.333.3.,....3....,........."},
            {"WILD", "5CCB7F", "vines", "......333,....33313,...333133,..3331333,..331333.,..31333..,..1333...,.2.......,2........"},
            {"MYSTERIOUS", "4FA3FF", "mist", ".........,..33333..,.3111113.,311343113,311444113,311343113,.3111113.,..33333..,........."},
            {"CHEERFUL", "FFD23F", "confetti", "....3....,.3.....3.,...222...,..21112..,3.21112.3,..21112..,...222...,.3.....3.,....3...."},
            {"DREAMY", "FF93C9", "clouds", "...3333..,..332....,.332....1,.33...1..,.33......,.332....1,..332....,...3333..,........."},
            {"GRIM", "C23B3B", "cracks", "..22222..,.2111112.,.2111112.,.2441442.,.2441442.,.2114112.,..21112..,..21212..,........."},
            {"PEACEFUL", "4FD0C5", "waves", "....1....,...131...,.1.131.1.,.3113113.,.3313133.,..33333..,...333...,222222222,.2.2.2.2."},
            {"LONELY", "9FB0C8", "rain", "....1....,....2....,...223...,...233...,..22333..,..21333..,..22333..,...333...,........."},
            {"FROSTY", "A8E6FF", "ice", "....1....,.1..1..1.,..1.1.1..,...121...,111222111,...121...,..1.1.1..,.1..1..1.,....1...."},
            {"REGAL", "F3E2B0", "diamonds", ".........,3...3...3,33.313.33,331333133,333333333,313333313,333333333,444444444,........."},
            {"ROWDY", "E8743B", "stripes", ".11111...,1111111..,3222223..,322222333,3222223.3,3222223.3,322222333,3222223..,.33333..."}};

    /** Every card border, with the names the mod already uses. */
    static void cards() throws IOException {
        for (String[] m : MOODS) {
            int mood = Integer.parseInt(m[1], 16);
            card("CardBig_" + m[0], mood, m[2], m[3], CARD_HEIGHT);
            int face = mix(mood, SHADOW, 0.5);
            save(badge(110, 17, face, mix(mood, 0xFFFFFF, 0.35), mix(mood, SHADOW, 0.78)), "CardBadge_" + m[0], 2);   // Pull #36: at its real size, the middle stretches
            save(bar(115, 28, 22, mood, medallion(26, mood, m[3])), "CardSmall_" + m[0], 4);
            Pix o = new Pix(32, 32);
            o.put(medallion(26, mood, m[3]), 3, 3);
            save(o, "CardOrnament_" + m[0], 2);
        }
        save(bar(250, 20, 20, 0x4FD1D9, gear(MINI_BAR, 0, M_GOLD, C_TEAL)), "ChatLine", 4);
        save(nobody(), "AvatarNobody", 2);
        save(roof(0x0A626D, 0xF6E3A8), "StallRoof", 4);
        save(roof(0x9A4B1E, 0xF6E3A8), "StallRoofMine", 4);
        charFrame("CharFrame_GOLDEN", M_GOLD, C_RED, 0xD9A441, CARD_HEIGHT);
        charFrame("CharFrame_WOODEN", new int[]{0xD9A06A, 0x9C673A, 0x50311A}, C_GOLD, 0x8E5E34, CARD_HEIGHT);
        charFrame("CharFrame_STONE", new int[]{0xD3DAE6, 0x8B93A3, 0x474E5E}, C_PURPLE, 0x8B93A3, CARD_HEIGHT);
        charFrame("CharFrame_LEAFY", new int[]{0xA9E8A6, 0x4C9A55, 0x1E5430}, C_GOLD, 0x4C9A55, CARD_HEIGHT);
        charFrame("CharFrame_CRYSTAL", new int[]{0xE6FBFF, 0x6FC9F2, 0x1F5F8A}, C_TEAL, 0x6FC9F2, CARD_HEIGHT);
        charFrame("CharFrame_CLOUDY", new int[]{0xFFFFFF, 0xDCE9F5, 0x8499BC}, C_PURPLE, 0xDCE9F5, CARD_HEIGHT);
    }

    /** Pull #25: the pictures of the corner messages (social/Notice.java), shown at 48 by 48. */
    static final String[][] NOTICES = {
            {"Vote", "D9435E", ".........,.22...22.,2113.3333,211333333,213333333,.3333333.,..33333..,...333...,....3...."},
            {"Trophy", "E8A92F", "222222222,3.12233.3,3.12233.3,.3122333.,..12233..,...123...,....3....,...223...,..33333.."},
            {"Gift", "4FD1D9", "..2...2..,.2.2.2.2.,..22122..,222212222,333313333,444414444,.3331333.,.3331333.,.3331333."},
            {"Coin", "E8A92F", "..22222..,.2333332.,233111332,231333332,231333332,231333332,233111332,.2333334.,..44444.."},
            {"Visitor", "A98BFF", "...222...,..21113..,..21113..,..21113..,...333...,..22222..,.2222233.,222222333,222222333"},
            {"Bounty", "F3D9A0", ".2222222.,221111122,..14441..,..11111..,..14441..,..11111..,..14411..,221111122,.2222222."},
            {"Check", "4FD1D9", ".........,........1,.......12,1.....12.,21...12..,.21.12...,..212....,...2.....,........."}};

    static void notices() throws IOException {
        Path menu = out;
        out = Path.of("src/main/resources/Common/NotificationIcons/SkyIslands");
        Files.createDirectories(out);
        for (String[] n : NOTICES) save(medallion(24, Integer.parseInt(n[1], 16), n[2]), n[0] + "@2x", 4);
        out = menu;
    }

    /** A low gold plate with a night sky inside and a picture on its left end: the small Island Card and the chat line. */
    static Pix bar(int w, int h, int plate, int mood, Pix left) {
        Pix p = new Pix(w, h);
        int x0 = left.w / 2 - 3, y0 = (h - plate) / 2, x1 = w - 1, y1 = y0 + plate - 1;
        for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
            int d = Math.min(Math.min(x - x0, x1 - x), Math.min(y - y0, y1 - y));
            if (d == 0 && (x == x0 || x == x1) && (y == y0 || y == y1)) continue;
            int c = d == 0 || d == 4 ? SHADOW : d == 1 ? (y - y0 == 1 ? GOLD_LIGHT : y1 - y == 1 ? GOLD_DARK : GOLD) : d == 2 ? GOLD : d == 3 ? GOLD_DARK : -1;
            if (c < 0) c = d == 5 ? mix(mood, SHADOW, 0.35) : mix(NAVY, mood, 0.16);
            p.set(x, y, c);
        }
        for (int y : new int[]{y0 + 1, y1 - 2}) for (int x = x0 + 24; x < x1 - 8; x += 22) {
            p.set(x, y, GOLD_DARK);
            p.set(x + 1, y, GOLD_LIGHT);
        }
        p.put(left, 0, (h - left.h) / 2);
        return p;
    }

    /** A gold gear with the mood's sign on a dark plate in its center. */
    static Pix medallion(int size, int mood, String sign) {
        double r = size / 2.0;
        Pix p = gear(new Gear(size, 10, r - 0.4, r - 3.2, r - 5.4, 3, 4, 2), 0, M_GOLD, C_DARK);
        int[] k = {0, mix(mood, 0xFFFFFF, 0.75), mix(mood, 0xFFFFFF, 0.35), mood, mix(mood, SHADOW, 0.5)};
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            double d = Math.hypot(x + 0.5 - r, y + 0.5 - r);
            if (d < r - 5) p.set(x, y, d > r - 6 ? mix(mood, SHADOW, 0.6) : mix(NAVY, SHADOW, 0.45));
        }
        String[] rows = sign.split(",");
        int at = (size - 9) / 2;
        for (int y = 0; y < 9; y++) for (int x = 0; x < 9; x++) if (rows[y].charAt(x) != '.') p.set(at + x, at + y, k[rows[y].charAt(x) - '0']);
        return p;
    }

    /** Pull #27: a player whose own picture isn't there yet: a plain head and shoulders in a gold gear. Shown at 60 by 60. */
    static Pix nobody() {
        int n = 60;
        double c = n / 2.0;
        Pix p = gear(new Gear(n, 16, 29.4, 25.6, 22, 0, 1, 0), 0, M_GOLD, null), sky = stars(n, n, 27, 34);
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
            double r = Math.hypot(x + 0.5 - c, y + 0.5 - c);
            if (r >= 22) continue;
            int col = r > 21 ? SHADOW : r > 19.8 ? COPPER : r > 19 ? SHADOW : mix(mix(NAVY, 0x2A1C6B, 0.55), mix(NAVY, SHADOW, 0.35), Math.floor(y / 8.0) / 7);
            int s = sky.a[y * n + x];
            if (r < 18 && s >>> 24 > 0) col = mix(col, s & 0xFFFFFF, (s >>> 24) / 255.0);
            boolean me = nobody(x, y);
            if (r <= 19 && me) col = !nobody(x, y - 1) || !nobody(x - 1, y) ? C_PURPLE[1] : !nobody(x + 1, y) ? 0x3A3768 : (x + y) % 2 == 0 && x > c + 2 ? 0x4A477C : 0x5D5A94;
            else if (r <= 19 && (nobody(x - 1, y) || nobody(x + 1, y) || nobody(x, y - 1) || nobody(x, y + 1))) col = SHADOW;
            p.set(x, y, col);
        }
        p.put(gem(9, C_PURPLE), (n - 9) / 2, 0);
        return p;
    }

    /** Is this point the head, the neck or the shoulders? Blocky, like the game. */
    private static boolean nobody(int x, int y) {
        if (y >= 16 && y < 30) return x >= 23 && x < 37 && !((y == 16 || y == 29) && (x == 23 || x == 36));
        if (y >= 30 && y < 33) return x >= 27 && x < 33;
        return y >= 33 && x >= 18 + Math.max(0, 35 - y) && x < 42 - Math.max(0, 35 - y);
    }

    /**
     * Pull #32: one frame per look, shown twice as big. A taller card stretches only the two rows in the middle, so those stay plain
     * (the .ui files: VerticalBorder 148 of 300). Four pictures per look at double size filled the game's one sheet for menu pictures.
     */
    static final int CARD_HEIGHT = 150, PLAIN = 26;

    /** A raised plate of one color: the motto at the bottom of an Island Card. */
    static Pix badge(int w, int h, int face, int light, int side) {
        Pix p = new Pix(w, h);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int d = Math.min(Math.min(x, w - 1 - x), Math.min(y, h - 1 - y));
            if (d == 0 && (x == 0 || x == w - 1) && (y == 0 || y == h - 1)) continue;
            int c = d == 0 ? SHADOW : y >= h - 4 ? side : y == 1 ? light : x == 1 || x == w - 2 ? mix(light, face, 0.5) : face;
            p.set(x, y, c);
        }
        return p;
    }

    /** Pull #31: the striped roof of a stall in the list of stalls, shown at 316 by 60. */
    static Pix roof(int a, int b) {
        int w = 158, h = 30;
        Pix p = new Pix(w, h);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int stripe = x / 14, in = x % 14, end = 24 + (in < 2 || in > 11 ? 0 : in < 4 || in > 9 ? 2 : 4);
            if (y > end) continue;
            int c = stripe % 2 == 0 ? a : b;
            c = y == 0 || x == 0 || x == w - 1 || y == end ? SHADOW : y == 1 ? GOLD_LIGHT : y == 2 ? GOLD : y == 3 ? GOLD_DARK : y == 21 ? mix(c, SHADOW, 0.45) : y > 21 ? mix(c, SHADOW, 0.25) : in == 0 ? mix(c, SHADOW, 0.3) : c;
            p.set(x, y, c);
        }
        return p;
    }

    static void card(String name, int mood, String pattern, String sign, int h) throws IOException {
        int w = 260, top = 12;
        Pix p = new Pix(w, h);
        int[] k = {mix(mood, 0xFFFFFF, 0.75), mix(mood, 0xFFFFFF, 0.35), mood, mix(mood, SHADOW, 0.55)};
        Pix f = frame(w, h - top, NAVY, M_GOLD, M_COPPER, true);
        tint(f, mood, pattern, CARD_HEIGHT / 2 - top);
        p.put(f, 0, top);
        p.put(medallion(26, mood, sign), w / 2 - 13, 0);
        for (int[] at : new int[][]{{4, top + 4}, {w - 9, top + 4}, {4, h - 9}, {w - 9, h - 9}}) p.put(gem(5, k), at[0], at[1]);
        save(p, name, 2);
    }

    static void charFrame(String name, int[] metal, int[] gems, int mood, int h) throws IOException {
        Pix p = new Pix(220, h);
        Pix f = frame(220, h - 10, NAVY, metal, M_COPPER, true);
        tint(f, mood, "", CARD_HEIGHT / 2 - 10);
        p.put(f, 0, 10);
        p.put(gear(new Gear(23, 10, 11.1, 8.4, 5.8, 4.4, 4, 2.2), 0, metal, gems), 98, 0);
        for (int[] at : new int[][]{{4, 14}, {211, 14}, {4, h - 9}, {211, h - 9}}) p.put(gem(5, gems), at[0], at[1]);
        save(p, name, 2);
    }

    /** Where the faint pattern of a mood shows. */
    static boolean pattern(String name, int x, int y, int w, int h) {
        switch (name) {
            case "bricks": return y % 7 == 0 || x % 14 == (y / 7 % 2) * 7;
            case "ice": return (x + y) % 17 == 0 || (x - y + 400) % 23 == 0;
            case "webs": {
                int cx = Math.min(x, w - 1 - x), cy = Math.min(y, h - 1 - y);
                double r = Math.hypot(cx, cy), a = Math.toDegrees(Math.atan2(cy, cx)) % 22.5;
                return r < 62 && ((int) r % 11 == 0 || a * r < 57);
            }
            case "vines": return Math.abs((x + 1000) % 34 - 17 - 6 * Math.sin(y / 6.0)) < 0.7 || (y % 9 == 0 && Math.abs((x + 1000) % 34 - 17 - 6 * Math.sin(y / 6.0)) < 3);
            case "mist": return (y + 3 * Math.sin(x / 12.0) + 100) % 14 < 2.4;
            case "confetti": return Math.floorMod((x / 2) * 73856093 ^ (y / 2) * 19349663, 29) == 0;
            case "clouds": return (y + 5 * Math.abs(Math.sin(x / 9.0)) + 100) % 22 < 1.1;
            case "cracks": return Math.abs(x % 46 - 23 - (Math.abs(y % 22 - 11) - 5)) < 0.8 || (y % 22 == 11 && x % 46 > 17 && x % 46 < 27);
            case "waves": return (y + 2 * Math.sin(x / 4.0) + 100) % 11 < 1.1;
            case "rain": return x % 9 == 4 && (y + x * 5) % 15 < 5;
            case "diamonds": return (x + y) % 20 == 0 || (x - y + 400) % 20 == 0;
            case "stripes": return (x + y) / 11 % 2 == 0;
            default: return false;
        }
    }

    /** Inside a card: an inner line in the mood's color, a faint pattern and stars, both fading out towards the row {@code middle}. */
    static void tint(Pix f, int mood, String pattern, int middle) {
        Pix sky = stars(f.w, f.h, f.w * 31L + mood, f.w * f.h / 330);
        for (int y = 8; y < f.h - 8; y++) for (int x = 8; x < f.w - 8; x++) {
            int d = Math.min(Math.min(x, y), Math.min(f.w - 1 - x, f.h - 1 - y));
            if (Math.min(x, f.w - 1 - x) < 14 && Math.min(y, f.h - 1 - y) < 14) continue;
            int col = mix(mix(NAVY, mood, 0.16), mix(NAVY, SHADOW, 0.35), Math.floor(8.0 * y / f.h) / 8);
            double strong = Math.min(1, Math.max(0, y >= middle ? y - middle : middle - 1 - y) / (double) PLAIN);
            if (pattern(pattern, x, y, f.w, f.h)) col = mix(col, mood, strong * (pattern.equals("stripes") ? 0.05 : 0.10));
            int s = sky.a[y * f.w + x];
            if (s >>> 24 > 0) col = mix(col, s & 0xFFFFFF, strong * (s >>> 24) / 520.0);
            if (d == 8) col = mix(mood, SHADOW, 0.35);
            f.set(x, y, col);
        }
    }
}
