package com.skyislands.lobby;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pull #36: the night panel of a lobby board as a picture (Sam's look A): dark blue with small stars, a gold frame, the title on a
 * purple plate and our own pixel letters. Plain Java, so {@code tools/clockwork/BoardPreview} draws the very same pictures.
 * One dot of the picture is 1/40 block; a panel is 5 blocks wide and a whole number of blocks high.
 */
public final class BoardArt {

    public static final int WIDE = 200, BLOCK = 40, MAX_ROWS = 18;
    private static final int IN = 12, TEXT = WIDE - 2 * IN;
    static final int BODY = 0xFFF3D0, COMMAND = 0x5FD6D8, HEAD = 0xFFE39A, FOOT = 0xB9B2E8;
    private static final int SHADOW = 0x04051A, BACK = 0x12133C, ROW = 0x1F2060, ROW_EDGE = 0x35378A, RULE = 0x7A5520;
    /** Rows with a gear in front: high enough for one line, or for two. */
    static final int ROW_ONE = 21, ROW_TWO = 27, ROW_GAP = 3;

    /** One line of the waypoint or top board: a letter in a gear, a name, a smaller line under it (or "") and what stands on the right. */
    public record Row(String badge, String name, String small, String right) {
    }

    /** Words at a spot of the panel; {@code y} is the top of the letters. */
    record Word(String text, int x, int y, int color) {
    }

    /** A finished panel: its picture and all its words, for when they have to be shown as separate letters. {@code rowsTop}: the first row. */
    public record Panel(int high, int[] argb, List<Word> words, int rowsTop) {
        public int blocks() {
            return high / BLOCK;
        }
    }

    private static final Map<Character, String[]> FONT = font();
    private static final BufferedImage FRAME = piece("frame.png"), BADGE = piece("badge.png");
    private static final String ACCENTED = "éèêëàâäîïôöûüùçÉÈÊÀÂÇÎÔ", PLAIN = "eeeeaaaiioouuucEEEAACIO", MARKS = "/\\^:\\^:^:^:^:\\,/\\^\\^,^^";

    private final int[] a;
    private final int w, h;

    private BoardArt(int w, int h) {
        this.w = w;
        this.h = h;
        a = new int[w * h];
    }

    // ------------------------------------------------------------------ the pieces

    private static InputStream open(String name) throws IOException {
        InputStream in = BoardArt.class.getResourceAsStream("/boards/" + name);
        if (in == null) throw new IOException("no /boards/" + name);
        return in;
    }

    private static BufferedImage piece(String name) {
        try (InputStream in = open(name)) {
            return ImageIO.read(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Map<Character, String[]> font() {
        Map<Character, String[]> out = new HashMap<>();
        try (InputStream in = open("font.txt")) {
            for (String l : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\r?\n")) {
                if (l.length() > 2) out.put(l.charAt(0), l.substring(2).trim().split("/"));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out;
    }

    // ------------------------------------------------------------------ letters

    /** The letters we have a picture of: anything else becomes its plain letter, or a question mark. */
    static String known(String s) {
        StringBuilder out = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c == '\u2019') c = '\'';
            if (c == '\u201c' || c == '\u201d' || c == '\u00ab' || c == '\u00bb') c = '"';
            if (c == ' ' || c == '\u00A0' || FONT.containsKey(c) || ACCENTED.indexOf(c) >= 0) {
                out.append(c);
                continue;
            }
            String plain = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
            out.append(plain.length() == 1 && FONT.containsKey(plain.charAt(0)) ? plain.charAt(0) : '?');
        }
        return out.toString();
    }

    /** Draws one letter with its top at y, or only measures it when {@code p} is null: how far on the next one stands. */
    private static int glyph(BoardArt p, char c, int x, int y, int size, int color) {
        if (c == ' ' || c == '\u00A0') return 3 * size;
        int at = ACCENTED.indexOf(c);
        char mark = 0;
        if (at >= 0) {
            c = PLAIN.charAt(at);
            mark = MARKS.charAt(at);
        }
        String[] g = FONT.get(c);
        int wide = 0;
        for (String r : g) wide = Math.max(wide, r.length());
        boolean i = c == 'i' && mark != 0;   // its dot makes room for the accent
        if (i) wide = 3;
        if (p != null) {
            for (int j = 0; j < g.length; j++) for (int q = 0; q < g[j].length(); q++) {
                if (g[j].charAt(q) == '#' && !(i && j < 2)) p.rect(x + (q + (i ? 1 : 0)) * size, y + j * size, size, size, color);
            }
            if (mark != 0) {
                String[] m = switch (mark) {
                    case '/' -> new String[]{"..#", ".#."};
                    case '\\' -> new String[]{"#..", ".#."};
                    case '^' -> new String[]{".#.", "#.#"};
                    case ':' -> new String[]{"#.#"};
                    default -> new String[]{".#", "#."};
                };
                int my = mark == ',' ? 7 : Character.isUpperCase(c) ? -3 : mark == ':' ? 0 : -1, mx = (wide - 2) / 2;
                for (int j = 0; j < m.length; j++) for (int q = 0; q < m[j].length(); q++) {
                    if (m[j].charAt(q) == '#') p.rect(x + (mx + q) * size, y + (my + j) * size, size, size, color);
                }
            }
        }
        return (wide + 1) * size;
    }

    /** How far the next letter stands from this one. */
    static int step(char c) {
        return glyph(null, c, 0, 0, 1, 0);
    }

    static int width(String s, int size) {
        int out = 0;
        for (char c : s.toCharArray()) out += glyph(null, c, 0, 0, size, 0);
        return Math.max(0, out - size);
    }

    private int text(String s, int x, int y, int size, int color) {
        int q = x;
        for (char c : s.toCharArray()) q += glyph(this, c, q + 1, y + 1, size, SHADOW);
        for (char c : s.toCharArray()) x += glyph(this, c, x, y, size, color);
        return x;
    }

    /** One letter on its own small picture (32 x 32), its top left corner at (1, 4). */
    static int[] letter(char c, int color) {
        BoardArt p = new BoardArt(32, 32);
        glyph(p, c, 2, 5, 1, SHADOW);
        glyph(p, c, 1, 4, 1, color);
        return p.a;
    }

    /** All letters a board can show. */
    static List<Character> letters() {
        List<Character> out = new ArrayList<>(FONT.keySet());
        for (char c : ACCENTED.toCharArray()) out.add(c);
        return out;
    }

    /** Cut to this width, with dots at the end. */
    static String cut(String s, int max) {
        if (width(s, 1) <= max) return s;
        while (!s.isEmpty() && width(s + "...", 1) > max) s = s.substring(0, s.length() - 1);
        return s.stripTrailing() + "...";
    }

    static List<String> wrap(String s, int max, int size) {
        List<String> out = new ArrayList<>();
        String l = "";
        for (String word : s.trim().replace(" /i ", " /i\u00A0").replaceFirst("^/i ", "/i\u00A0").split(" +")) {   // "/i vote" stays together
            if (word.matches("[!?:;]") && !l.isEmpty()) {   // French signs stay with their word
                l += "\u00A0" + word;
                continue;
            }
            while (width(word, size) > max && word.length() > 1) {   // a word longer than a line
                int n = word.length();
                while (n > 1 && width(word.substring(0, n), size) > max) n--;
                if (!l.isEmpty()) out.add(l);
                l = "";
                out.add(word.substring(0, n));
                word = word.substring(n);
            }
            String t = l.isEmpty() ? word : l + " " + word;
            if (width(t, size) > max && !l.isEmpty()) {
                out.add(l);
                l = word;
            } else {
                l = t;
            }
        }
        if (!l.isEmpty()) out.add(l);
        return out;
    }

    /** A line in pieces: commands ("/i home") in teal, the rest in the text's color. {@code sub}: true for a word that belongs to /i. */
    static List<Word> rich(String s, int x, int y, int color, Predicate<String> sub) {
        List<Word> out = new ArrayList<>();
        boolean after = false;
        for (String t : s.split("(?<=[ \u00A0])")) {
            String bare = t.replaceAll("[ \u00A0:,.!?)]+$", "");
            boolean command = bare.length() > 1 && bare.startsWith("/") || after && sub.test(bare);
            after = bare.equals("/i") && t.length() == bare.length() + 1;
            for (String part : command && bare.length() < t.length() ? new String[]{bare, t.substring(bare.length())} : new String[]{t}) {
                out.add(new Word(part, x, y, command && part.startsWith(bare) ? COMMAND : color));
                for (char c : part.toCharArray()) x += step(c);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ drawing

    private void set(int x, int y, int rgb) {
        if (x >= 0 && y >= 0 && x < w && y < h) a[y * w + x] = 0xFF000000 | rgb;
    }

    private void rect(int x, int y, int rw, int rh, int rgb) {
        for (int j = y; j < y + rh; j++) for (int i = x; i < x + rw; i++) set(i, j, rgb);
    }

    private void badge(int x, int y, String n) {
        for (int j = 0; j < BADGE.getHeight(); j++) for (int i = 0; i < BADGE.getWidth(); i++) {
            int c = BADGE.getRGB(i, j);
            if (c >>> 24 != 0) set(x + i, y + j, c & 0xFFFFFF);
        }
        int q = x + 8 - (width(n, 1) + 1) / 2;
        for (char c : n.toCharArray()) q += glyph(this, c, q, y + 4, 1, 0xFFFFFF);
    }

    private void rule(int y) {
        rect(IN + 10, y, TEXT - 20, 1, RULE);
        for (int d = 0; d < 3; d++) {
            rect(WIDE / 2 - 2 + d, y - 2 + d, 5 - 2 * d, 1, 0x7A4FE0);
            rect(WIDE / 2 - 2 + d, y + 2 - d, 5 - 2 * d, 1, 0x7A4FE0);
        }
    }

    private void words(List<Word> some) {
        for (Word t : some) text(t.text, t.x, t.y, 1, t.color);
    }

    /** The bar of one row with its gear, on a picture of 192 x 32: the bar itself is 176 wide. */
    static int[] strip(String badge, boolean two) {
        BoardArt p = new BoardArt(192, 32);
        int high = two ? ROW_TWO : ROW_ONE;
        p.rect(0, 0, TEXT, high, ROW_EDGE);
        p.rect(1, 1, TEXT - 2, high - 2, ROW);
        p.badge(3, (high - 15) / 2, badge);
        return p.a;
    }

    /** The words of one row whose bar starts at y: the name and the right side (first list), then the small line. */
    static List<List<Word>> rowWords(Row r, boolean two, int y, Predicate<String> sub) {
        boolean small = two && !r.small.isEmpty();
        int line = y + (small ? 5 : (two ? ROW_TWO : ROW_ONE) / 2 - 3);
        String right = known(r.right);
        List<Word> top = new ArrayList<>(), low = new ArrayList<>();
        int room = TEXT - 22 - 5 - (right.isEmpty() ? 0 : width(right, 1) + 6);
        top.add(new Word(cut(known(r.name), room), IN + 22, line, HEAD));
        if (!right.isEmpty()) top.add(new Word(right, IN + TEXT - 5 - width(right, 1), line, COMMAND));
        if (small) low.addAll(rich(cut(known(r.small), TEXT - 27), IN + 22, y + 16, BODY, sub));
        return List.of(top, low);
    }

    /**
     * The panel. {@code rows}: room for this many rows with a gear, {@code two} lines high each, under the title; they are not drawn.
     * {@code small}: the title in small letters, for a text that is shown letter by letter.
     */
    public static Panel panel(String title, List<String> lines, int rows, boolean two, String foot, boolean small, Predicate<String> sub) {
        BoardArt p = new BoardArt(WIDE, 1200);
        p.rect(0, 0, WIDE, p.h, BACK);
        List<Word> all = new ArrayList<>();
        int y = 14, size = small ? 1 : 2;
        List<String> heading = title.isBlank() ? List.of() : wrap(known(title), TEXT - 6, size);
        if (!heading.isEmpty()) {
            int plate = heading.size() * 19 + 9;
            p.rect(IN - 2, y - 4, TEXT + 4, plate, RULE);
            p.rect(IN - 2, y - 4, TEXT + 4, plate - 2, HEAD);
            p.rect(IN - 1, y - 3, TEXT + 2, plate - 4, 0x33258A);
            p.rect(IN - 1, y - 3, TEXT + 2, 1, 0x7A4FE0);
            for (String t : heading) {
                int x = (WIDE - width(t, size)) / 2;
                p.text(t, x, y + 3, size, HEAD);
                all.add(new Word(t, x, y + 3, HEAD));
                y += 19;
            }
            y += 11;
        }
        int rowsTop = y;
        if (rows > 0) y += rows * ((two ? ROW_TWO : ROW_ONE) + ROW_GAP) + 4;
        int most = MAX_ROWS * BLOCK - 40;
        for (int i = 0; i < lines.size() && y < most; i++) {
            String s = known(lines.get(i));
            if (s.isBlank()) {
                if (i + 1 < lines.size() && !lines.get(i + 1).startsWith("- ")) {
                    p.rule(y + 4);
                    y += 13;
                } else {
                    y += 3;
                }
                continue;
            }
            Matcher number = Pattern.compile("^(\\d+)\\. (.*)$").matcher(s);
            List<Word> now = new ArrayList<>();
            if (number.matches()) {
                List<String> w = wrap(number.group(2), TEXT - 20, 1);
                p.badge(IN, y - 3, number.group(1));
                if (small) now.add(new Word(number.group(1), IN + 8 - (width(number.group(1), 1) + 1) / 2, w.size() == 1 ? y + 1 : y, HEAD));
                int yy = w.size() == 1 ? y + 1 : y;
                for (String t : w) {
                    now.addAll(rich(t, IN + 20, yy, BODY, sub));
                    yy += 11;
                }
                y = Math.max(y + 16, yy + 4);
            } else if (s.startsWith("- ") && s.endsWith(" -") && s.length() > 4 && width(s, 1) < TEXT) {
                String t = s.substring(2, s.length() - 2);
                int wide = width(t, 1);
                p.rect(IN, y + 3, (TEXT - wide) / 2 - 6, 1, RULE);
                p.rect(IN + (TEXT + wide) / 2 + 6, y + 3, (TEXT - wide) / 2 - 6, 1, RULE);
                now.add(new Word(t, (WIDE - wide) / 2, y, HEAD));
                y += 13;
            } else {
                boolean command = s.startsWith("/");
                int n = 0;
                for (String t : wrap(s, command ? TEXT - 8 : TEXT, 1)) {
                    now.addAll(rich(t, command ? IN + (n++ == 0 ? 0 : 8) : (WIDE - width(t, 1)) / 2, y, BODY, sub));
                    y += 11;
                }
                y += 2;
            }
            p.words(now);
            all.addAll(now);
        }
        int body = y + 3;
        int need = body + (foot.isEmpty() ? 14 : 26);
        int high = Math.min(MAX_ROWS * BLOCK, Math.max(3 * BLOCK, (need + BLOCK - 1) / BLOCK * BLOCK));
        if (!foot.isEmpty()) {   // at the very bottom, whatever room is left above it
            Word f = new Word(known(foot), (WIDE - width(known(foot), 1)) / 2, high - 20, FOOT);
            p.rect(IN, high - 26, TEXT, 1, RULE);
            p.words(List.of(f));
            all.add(f);
        }
        p.stars(high);
        p.frame(high);
        return new Panel(high, Arrays.copyOf(p.a, WIDE * high), all, rowsTop);
    }

    private void stars(int high) {
        Random r = new Random(7);
        for (int k = 0; k < high * 3; k++) {
            int i = 9 + r.nextInt(WIDE - 18), j = 9 + r.nextInt(high - 18);
            boolean free = true;
            for (int dy = -7; dy < 8 && free; dy++) for (int dx = -14; dx < 15 && free; dx++) {
                int x = i + dx, y = j + dy;
                free = x < 0 || y < 0 || x >= WIDE || y >= high || (a[y * WIDE + x] & 0xFFFFFF) == BACK;
            }
            if (free) set(i, j, k % 4 == 0 ? BODY : 0x4A4C96);
        }
    }

    /** The gold frame: its corners as they are, a plain row of its sides over and over in between. */
    private void frame(int high) {
        int fh = FRAME.getHeight();
        for (int y = 0; y < high; y++) {
            int from = y < 40 ? y : y >= high - 40 ? fh - (high - y) : 60;
            for (int x = 0; x < WIDE; x++) {
                int c = FRAME.getRGB(x, from);
                if (c >>> 24 != 0) set(x, y, c & 0xFFFFFF);
            }
        }
        for (int[] c : new int[][]{{0, 0}, {WIDE - 1, 0}, {0, high - 1}, {WIDE - 1, high - 1}}) a[c[1] * WIDE + c[0]] = 0;
    }

    // ------------------------------------------------------------------ for the preview

    /** The panel with these rows drawn on it, as a player sees it. */
    public static BufferedImage picture(Panel panel, List<Row> rows, boolean two, Predicate<String> sub) {
        BoardArt p = new BoardArt(WIDE, panel.high);
        System.arraycopy(panel.argb, 0, p.a, 0, p.a.length);
        int y = panel.rowsTop;
        for (Row r : rows) {
            int[] s = strip(r.badge, two);
            for (int j = 0; j < 32; j++) for (int i = 0; i < 192; i++) if (s[j * 192 + i] >>> 24 != 0) p.set(IN + i, y + j, s[j * 192 + i] & 0xFFFFFF);
            for (List<Word> l : rowWords(r, two, y, sub)) p.words(l);
            y += (two ? ROW_TWO : ROW_ONE) + ROW_GAP;
        }
        BufferedImage b = new BufferedImage(WIDE, panel.high, BufferedImage.TYPE_INT_ARGB);
        b.setRGB(0, 0, WIDE, panel.high, p.a, 0, WIDE);
        return b;
    }

    static int textLeft() {
        return IN;
    }

    static int textWide() {
        return TEXT;
    }
}
