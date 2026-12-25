import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.zip.ZipFile;

/**
 * Draws our .ui files as pictures without the game, so a menu can be looked at, and measured for texts that don't fit.
 * It reads the real files (first from the folders given, then from Hytale's Assets.zip) and lays them out the way
 * Hytale's documents describe. It is a helper, not the game: only the game shows the exact look.
 *
 * <pre>
 * UiPreview ui = new UiPreview(List.of(Path.of("src/main/resources/Common")), 1920, 1080);
 * ui.append("Pages/SkyIslands/IslandListPage.ui");
 * ui.append("#Rows", "Pages/SkyIslands/IslandListRow.ui");
 * ui.set("#Rows[0] #Name.Text", "Cloud Nine");
 * ui.save(Path.of("list.png"), 2);
 * </pre>
 */
public class UiPreview {

    // ================================================================ reading .ui
    sealed interface Expr permits Lit, Ref, Obj, Bin, Tpl {
    }

    record Lit(Object v) implements Expr {
    }

    record Ref(String file, String name) implements Expr {
    }

    record Obj(List<Object[]> parts) implements Expr {      // {key, Expr} or {null, Expr} for a spread
    }

    record Bin(char op, Expr a, Expr b) implements Expr {
    }

    record Tpl(Node node) implements Expr {
    }

    record Argb(int v) {
    }

    static final class Node {
        String type, file, tpl, id;
        final Map<String, Expr> vars = new LinkedHashMap<>(), props = new LinkedHashMap<>();
        final List<Node> kids = new ArrayList<>();
    }

    final class Doc {
        final String path;
        final Map<String, String> imports = new HashMap<>();
        final Map<String, Expr> vars = new HashMap<>();
        final List<Node> roots = new ArrayList<>();
        final String s;
        int i;

        Doc(String path, String text) {
            this.path = path;
            s = text.startsWith("\uFEFF") ? text.substring(1) : text;
            while (true) {
                ws();
                if (i >= s.length()) break;
                if (s.charAt(i) == '$' && s.substring(i).matches("(?s)\\$\\w+\\s*=.*")) {
                    String n = name();
                    need('=');
                    ws();
                    imports.put(n, resolve(path, (String) ((Lit) atom()).v()));
                    need(';');
                } else if (s.charAt(i) == '@' && s.substring(i).matches("(?s)@\\w+\\s*=.*")) {
                    String n = name();
                    need('=');
                    vars.put(n, expr());
                    need(';');
                } else roots.add(node());
            }
        }

        void ws() {
            while (i < s.length()) {
                char c = s.charAt(i);
                if (Character.isWhitespace(c)) i++;
                else if (s.startsWith("//", i)) while (i < s.length() && s.charAt(i) != '\n') i++;
                else if (s.startsWith("/*", i)) i = s.indexOf("*/", i) + 2;
                else break;
            }
        }

        RuntimeException bad(String m) {
            int line = 1;
            for (int k = 0; k < Math.min(i, s.length()); k++) if (s.charAt(k) == '\n') line++;
            return new IllegalStateException(path + ":" + line + " " + m + " at \"" + s.substring(Math.min(i, s.length()), Math.min(s.length(), i + 30)).replace("\n", " ") + "\"");
        }

        void need(char c) {
            ws();
            if (i >= s.length() || s.charAt(i) != c) throw bad("expected " + c);
            i++;
        }

        boolean at(char c) {
            ws();
            return i < s.length() && s.charAt(i) == c;
        }

        String name() {
            ws();
            int b = i;
            if ("$@#".indexOf(s.charAt(i)) >= 0) i++;
            while (i < s.length() && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '_')) i++;
            if (b == i) throw bad("expected a name");
            return s.substring(b, i);
        }

        Node node() {
            Node n = new Node();
            ws();
            if (s.charAt(i) == '#') n.type = "";
            else {
                String a = name();
                if (a.startsWith("$")) {
                    need('.');
                    n.file = a;
                    n.tpl = name();
                } else if (a.startsWith("@")) n.tpl = a;
                else n.type = a;
            }
            if (at('#')) n.id = name().substring(1);
            need('{');
            while (!at('}')) {
                int back = i;
                char c = s.charAt(i);
                if (c == '#' || c == '$') {
                    n.kids.add(node());
                    continue;
                }
                String a = name();
                if (at('=') && c == '@') {
                    i++;
                    n.vars.put(a, expr());
                    need(';');
                } else if (at(':') && c != '@') {
                    i++;
                    n.props.put(a, expr());
                    if (!at('}')) need(';');
                } else {
                    i = back;
                    n.kids.add(node());
                }
            }
            i++;
            return n;
        }

        Expr expr() {
            Expr a = term();
            while (at('+') || at('-')) {
                char op = s.charAt(i++);
                a = new Bin(op, a, term());
            }
            return a;
        }

        Expr term() {
            Expr a = atom();
            while (at('*') || at('/')) {
                char op = s.charAt(i++);
                a = new Bin(op, a, atom());
            }
            return a;
        }

        Expr atom() {
            ws();
            char c = s.charAt(i);
            if (c == '"') {
                StringBuilder b = new StringBuilder();
                for (i++; s.charAt(i) != '"'; i++) {
                    if (s.charAt(i) == '\\') i++;
                    b.append(s.charAt(i));
                }
                i++;
                return new Lit(b.toString());
            }
            if (c == '%') {
                int b = i;
                while (Character.isLetterOrDigit(s.charAt(i)) || "%._".indexOf(s.charAt(i)) >= 0) i++;
                return new Lit(s.substring(b, i));
            }
            if (c == '#') {
                int b = ++i;
                while (i < s.length() && Character.digit(s.charAt(i), 16) >= 0) i++;
                String h = s.substring(b, i);
                int v = h.length() == 8 ? (int) Long.parseLong(h.substring(6) + h.substring(0, 6), 16) : 0xFF000000 | Integer.parseInt(h, 16);
                if (i < s.length() && s.charAt(i) == '(') {
                    int e = s.indexOf(')', i);
                    v = v & 0xFFFFFF | (int) Math.round(255 * Double.parseDouble(s.substring(i + 1, e).trim())) << 24;
                    i = e + 1;
                }
                return new Lit(new Argb(v));
            }
            if (c == '-' || Character.isDigit(c)) {
                int b = i++;
                while (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) i++;
                return new Lit(Double.parseDouble(s.substring(b, i)));
            }
            if (c == '(') return paren();
            if (c == '$') {
                String f = name();
                need('.');
                return new Ref(f, name());
            }
            int back = i;
            String n = name();
            if (n.startsWith("@")) {
                if (at('{') || at('#')) {
                    i = back;
                    return new Tpl(node());
                }
                return new Ref(null, n);
            }
            if (at('(')) return paren();
            if (at('{')) {
                i = back;
                return new Tpl(node());
            }
            return new Lit(n.equals("true") ? Boolean.TRUE : n.equals("false") ? (Object) Boolean.FALSE : n);
        }

        Expr paren() {
            need('(');
            ws();
            if (!at(')') && !s.startsWith("...", i) && !s.substring(i).matches("(?s)[A-Za-z]\\w*\\s*:.*")) {
                Expr e = expr();
                need(')');
                return e;
            }
            List<Object[]> parts = new ArrayList<>();
            while (!at(')')) {
                if (s.startsWith("...", i)) {
                    i += 3;
                    parts.add(new Object[]{null, atom()});
                } else {
                    String k = name();
                    need(':');
                    parts.add(new Object[]{k, expr()});
                }
                if (at(',')) i++;
            }
            i++;
            return new Obj(parts);
        }
    }

    static String resolve(String from, String rel) {
        return Path.of(from).resolveSibling(rel).normalize().toString().replace('\\', '/');
    }

    // ================================================================ from the text to elements
    final class Scope {
        final Doc doc;
        final Map<String, Object[]> vars = new HashMap<>();   // name -> {Expr, Scope}

        Scope(Doc doc) {
            this.doc = doc;
        }
    }

    static final class El {
        String type, id, base;
        final Map<String, Object> p = new LinkedHashMap<>();
        final List<El> kids = new ArrayList<>();
        String state = "Default";

        double num(String k, double or) {
            return p.get(k) instanceof Double d ? d : or;
        }
    }

    @SuppressWarnings("unchecked")
    Object eval(Expr e, Scope sc) {
        switch (e) {
            case Lit l -> {
                return l.v();
            }
            case Bin b -> {
                double x = (Double) eval(b.a(), sc), y = (Double) eval(b.b(), sc);
                return b.op() == '+' ? x + y : b.op() == '-' ? x - y : b.op() == '*' ? x * y : x / y;
            }
            case Obj o -> {
                Map<String, Object> m = new LinkedHashMap<>();
                for (Object[] q : o.parts()) {
                    Object v = eval((Expr) q[1], sc);
                    if (v instanceof String s && s.endsWith(".png") && !s.contains("/Custom/")) v = resolve(sc.doc.path, s);   // next to the file that names it
                    if (q[0] != null) m.put((String) q[0], v);
                    else m.putAll((Map<String, Object>) v);
                }
                m.putIfAbsent("$from", sc.doc.path);          // pictures are looked for next to the file that names them
                return m;
            }
            case Ref r -> {
                if (r.file() != null) {
                    Doc d = doc(imported(sc.doc, r.file()));
                    Expr v = d.vars.get(r.name());
                    if (v == null) throw new IllegalStateException(sc.doc.path + ": " + r.file() + "." + r.name() + " isn't set");
                    return eval(v, new Scope(d));
                }
                Object[] v = sc.vars.get(r.name());
                if (v != null) return eval((Expr) v[0], (Scope) v[1]);
                Expr f = sc.doc.vars.get(r.name());
                if (f == null) throw new IllegalStateException(sc.doc.path + ": " + r.name() + " isn't set");
                return eval(f, new Scope(sc.doc));
            }
            case Tpl t -> {
                return t;
            }
        }
    }

    static String imported(Doc d, String alias) {
        String p = d.imports.get(alias);
        if (p == null) throw new IllegalStateException(d.path + ": " + alias + " isn't imported");
        return p;
    }

    El make(Node n, Scope sc) {
        El el;
        if (n.tpl != null) {
            Doc d = n.file == null ? sc.doc : doc(imported(sc.doc, n.file));
            if (!(d.vars.get(n.tpl) instanceof Tpl t)) throw new IllegalStateException(sc.doc.path + ": no element " + n.tpl);
            Scope in = new Scope(d);
            t.node().vars.forEach((k, v) -> in.vars.put(k, new Object[]{v, new Scope(d)}));
            n.vars.forEach((k, v) -> in.vars.put(k, new Object[]{v, sc}));
            Node body = new Node();
            body.type = t.node().type;
            body.tpl = t.node().tpl;
            body.file = t.node().file;
            body.props.putAll(t.node().props);
            body.kids.addAll(t.node().kids);
            if (body.tpl != null) body.vars.putAll(t.node().vars);
            el = make(body, in);
        } else {
            el = new El();
            el.type = n.type;
        }
        if (n.id != null) el.id = n.id;
        el.base = sc.doc.path;
        n.props.forEach((k, v) -> {
            Object o = eval(v, sc);
            if (o instanceof String s && s.endsWith(".png")) o = resolve(sc.doc.path, s);
            el.p.put(k, o);
        });
        for (Node k : n.kids) el.kids.add(make(k, sc));
        return el;
    }

    // ================================================================ files
    final List<Path> roots;
    final Map<String, Doc> docs = new HashMap<>();
    final Map<String, Object[]> pictures = new HashMap<>();   // path -> {BufferedImage, pixels per unit}
    static ZipFile game;
    final El root = new El();
    final int width, height;
    public final List<String> problems = new ArrayList<>();
    /** Texts that only fit in much smaller letters. */
    public final List<String> tight = new ArrayList<>();
    static Font body, bold, title;

    public UiPreview(List<Path> roots, int width, int height) throws IOException {
        this.roots = roots;
        this.width = width;
        this.height = height;
        root.type = "Group";
        if (game == null) {
            for (String p : new String[]{System.getenv("HYTALE_ASSETS"), "C:/HytaleServerTest/Assets.zip", "C:/SkyIslandsTestRun/Assets.zip"})
                if (game == null && p != null && Files.exists(Path.of(p))) game = new ZipFile(p);
            Path f = Path.of(System.getenv("APPDATA"), "Hytale/install/release/package/game/latest/Client/Data/Shared/UI/Fonts");
            body = font(f.resolve("NunitoSans-SemiBold.ttf"));
            bold = font(f.resolve("NunitoSans-ExtraBold.ttf"));
            title = font(f.resolve("Lexend-Bold.ttf"));
        }
    }

    static Font font(Path p) {
        try {
            return Font.createFont(Font.TRUETYPE_FONT, p.toFile());
        } catch (Exception e) {
            return new Font("SansSerif", Font.BOLD, 12);
        }
    }

    byte[] read(String path) {
        try {
            for (Path r : roots) if (Files.exists(r.resolve(path))) return Files.readAllBytes(r.resolve(path));
            var e = game == null ? null : game.getEntry("Common/" + path);
            return e == null ? null : game.getInputStream(e).readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    Doc doc(String path) {
        Doc d = docs.get(path);
        if (d != null) return d;
        byte[] b = read(path);
        if (b == null) throw new IllegalStateException("no file " + path);
        d = new Doc(path, new String(b, StandardCharsets.UTF_8));
        docs.put(path, d);
        return d;
    }

    Object[] picture(String path) {
        return pictures.computeIfAbsent(path, k -> {
            try {
                byte[] b = read(k.replace(".png", "@2x.png"));
                double per = 2;
                if (b == null) {
                    b = read(k);
                    per = 1;
                }
                if (b == null) {
                    problems.add("no picture " + k);
                    return new Object[]{null, 1.0};
                }
                return new Object[]{ImageIO.read(new ByteArrayInputStream(b)), per};
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    // ================================================================ what the Java side does
    public void append(String file) {
        add(root, file);
    }

    public void append(String selector, String file) {
        add(find(selector), file);
    }

    private void add(El to, String file) {
        Doc d = doc("UI/Custom/" + file);
        for (Node n : d.roots) to.kids.add(make(n, new Scope(d)));
    }

    /** "#Rows[3] #Name.Text" and a value, as in cmd.set. */
    @SuppressWarnings("unchecked")
    public UiPreview set(String selector, Object v) {
        int dot = selector.lastIndexOf(' ') < 0 ? selector.indexOf('.') : selector.indexOf('.', selector.lastIndexOf(' '));
        El e = find(selector.substring(0, dot));
        String[] path = selector.substring(dot + 1).split("\\.");
        Map<String, Object> m = e.p;
        for (int i = 0; i < path.length - 1; i++) {
            Map<String, Object> next = new LinkedHashMap<>((Map<String, Object>) m.getOrDefault(path[i], Map.of()));
            m.put(path[i], next);
            m = next;
        }
        if (v instanceof Integer n) v = (double) n;
        if (v instanceof String s && s.matches("#[0-9a-fA-F]{6}")) v = new Argb(0xFF000000 | Integer.parseInt(s.substring(1), 16));
        m.put(path[path.length - 1], v);
        return this;
    }

    public void clear(String selector) {
        find(selector).kids.clear();
    }

    public UiPreview state(String selector, String state) {
        find(selector).state = state;
        return this;
    }

    El find(String selector) {
        El at = root;
        for (String part : selector.trim().split("\\s+")) {
            int b = part.indexOf('[');
            String id = part.substring(1, b < 0 ? part.length() : b);
            El f = byId(at, id);
            if (f == null) throw new IllegalStateException("no element " + part + " in " + selector);
            at = f;
            if (b >= 0) for (String n : part.substring(b + 1, part.length() - 1).split("]\\[")) at = at.kids.get(Integer.parseInt(n));
        }
        return at;
    }

    static El byId(El e, String id) {
        for (El k : e.kids) {
            if (id.equals(k.id)) return k;
            El f = byId(k, id);
            if (f != null) return f;
        }
        return null;
    }

    // ================================================================ layout and drawing
    Graphics2D g;
    double scale;
    /** Which picture of a Sprite to draw. */
    public int tick;

    static final class Box {
        double l = Double.NaN, t = Double.NaN, r = Double.NaN, b = Double.NaN, w = Double.NaN, h = Double.NaN;
    }

    static double z(double v) {
        return Double.isNaN(v) ? 0 : v;
    }

    @SuppressWarnings("unchecked")
    static Box box(Object o) {
        Box b = new Box();
        if (!(o instanceof Map<?, ?> m)) return b;
        for (var e : ((Map<String, Object>) m).entrySet()) {
            if (!(e.getValue() instanceof Double v)) continue;
            switch (e.getKey()) {
                case "Left" -> b.l = v;
                case "Right" -> b.r = v;
                case "Top" -> b.t = v;
                case "Bottom" -> b.b = v;
                case "Width" -> b.w = v;
                case "Height" -> b.h = v;
                case "Full" -> {
                    if (Double.isNaN(b.l)) b.l = v;
                    if (Double.isNaN(b.r)) b.r = v;
                    if (Double.isNaN(b.t)) b.t = v;
                    if (Double.isNaN(b.b)) b.b = v;
                }
                case "Horizontal" -> b.l = b.r = v;
                case "Vertical" -> b.t = b.b = v;
                default -> {
                }
            }
        }
        // a side named after Full wins
        for (String k : new String[]{"Left", "Right", "Top", "Bottom"}) if (((Map<String, Object>) m).get(k) instanceof Double v)
            switch (k) {
                case "Left" -> b.l = v;
                case "Right" -> b.r = v;
                case "Top" -> b.t = v;
                default -> b.b = v;
            }
        return b;
    }

    static boolean seen(El e) {
        return e.p.get("Visible") != Boolean.FALSE;
    }

    /** The size an element wants when its anchor doesn't say. */
    double[] want(El e, double room) {
        Box a = box(e.p.get("Anchor")), pad = box(e.p.get("Padding"));
        double w = a.w, h = a.h, pw = z(pad.l) + z(pad.r), ph = z(pad.t) + z(pad.b);
        if (Double.isNaN(w) || Double.isNaN(h)) {
            double cw = 0, ch = 0;
            if (e.p.get("Text") instanceof String s && !s.isEmpty()) {
                Map<String, Object> st = style(e);
                double[] t = textSize(s, st, Double.isNaN(w) ? room - pw : w - pw);
                cw = t[0];
                ch = t[1];
            }
            String mode = String.valueOf(e.p.get("LayoutMode"));
            for (El k : e.kids) {
                if (!seen(k)) continue;
                Box kb = box(k.p.get("Anchor"));
                double[] s = want(k, (Double.isNaN(w) ? room : w) - pw);
                double kw = s[0] + z(kb.l) + z(kb.r), kh = s[1] + z(kb.t) + z(kb.b);
                if (mode.startsWith("Top") || mode.startsWith("Middle") || mode.startsWith("Bottom")) {
                    cw = Math.max(cw, kw);
                    ch += kh;
                } else if (mode.startsWith("Left") || mode.startsWith("Center") || mode.startsWith("Right")) {
                    cw += kw;
                    ch = Math.max(ch, kh);
                } else {
                    cw = Math.max(cw, kw);
                    ch = Math.max(ch, kh);
                }
            }
            if (Double.isNaN(w)) w = cw + pw;
            if (Double.isNaN(h)) h = ch + ph;
        }
        return new double[]{w, h};
    }

    void draw(El e, double x, double y, double w, double h) {
        if (!seen(e)) return;
        paint(e, x, y, w, h);
        Box pad = box(e.p.get("Padding"));
        double cx = x + z(pad.l), cy = y + z(pad.t), cw = w - z(pad.l) - z(pad.r), ch = h - z(pad.t) - z(pad.b);
        String mode = String.valueOf(e.p.get("LayoutMode"));
        boolean down = mode.startsWith("Top") || mode.startsWith("Middle") || mode.startsWith("Bottom");
        boolean across = mode.startsWith("Left") || mode.startsWith("Center") || mode.startsWith("Right");
        List<El> kids = e.kids.stream().filter(UiPreview::seen).toList();
        if (!down && !across) {
            for (El k : kids) {
                Box b = box(k.p.get("Anchor"));
                double kw = Double.isNaN(b.w) ? cw - z(b.l) - z(b.r) : b.w, kh = Double.isNaN(b.h) ? ch - z(b.t) - z(b.b) : b.h;
                double kx = Double.isNaN(b.w) || !Double.isNaN(b.l) ? cx + z(b.l) : !Double.isNaN(b.r) ? cx + cw - b.r - kw : cx + (cw - kw) / 2;
                double ky = Double.isNaN(b.h) || !Double.isNaN(b.t) ? cy + z(b.t) : !Double.isNaN(b.b) ? cy + ch - b.b - kh : cy + (ch - kh) / 2;
                draw(k, kx, ky, kw, kh);
            }
            return;
        }
        double used = 0, flex = 0;
        double[] size = new double[kids.size()];
        for (int i = 0; i < size.length; i++) {
            El k = kids.get(i);
            Box b = box(k.p.get("Anchor"));
            double f = k.num("FlexWeight", 0), fix = down ? b.h : b.w;
            size[i] = f > 0 && Double.isNaN(fix) ? 0 : want(k, cw)[down ? 1 : 0];
            if (f > 0 && Double.isNaN(fix)) flex += f;
            used += size[i] + (down ? z(b.t) + z(b.b) : z(b.l) + z(b.r));
        }
        double room = down ? ch : cw, left = Math.max(0, room - used);
        if (used > room + 1 && !mode.contains("Scrolling")) problems.add((e.id == null ? e.type : "#" + e.id) + " in " + short_(e.base) + ": its parts need " + Math.round(used) + " and there is " + Math.round(room));
        double at = flex > 0 ? 0 : mode.startsWith("Middle") || mode.startsWith("Center") ? (room - used) / 2 : mode.startsWith("Right") || mode.startsWith("Bottom") ? room - used : 0;
        Shape clip = g.getClip();
        if (mode.contains("Scrolling")) g.clip(new java.awt.geom.Rectangle2D.Double(cx, cy, cw, ch));
        for (int i = 0; i < size.length; i++) {
            El k = kids.get(i);
            Box b = box(k.p.get("Anchor"));
            double s = size[i], f = k.num("FlexWeight", 0);
            if (f > 0 && Double.isNaN(down ? b.h : b.w)) s = left * f / flex;
            if (down) {
                double kw = Double.isNaN(b.w) ? cw - z(b.l) - z(b.r) : b.w;
                double kx = Double.isNaN(b.w) || !Double.isNaN(b.l) || Double.isNaN(b.r) && !mode.equals("MiddleCenter") ? cx + z(b.l) : mode.equals("MiddleCenter") ? cx + (cw - kw) / 2 : cx + cw - b.r - kw;
                draw(k, kx, cy + at + z(b.t), kw, s);
                at += s + z(b.t) + z(b.b);
            } else {
                double kh = Double.isNaN(b.h) ? ch - z(b.t) - z(b.b) : b.h;
                draw(k, cx + at + z(b.l), mode.equals("CenterMiddle") ? cy + (ch - kh) / 2 : cy + z(b.t), s, kh);
                at += s + z(b.l) + z(b.r);
            }
        }
        g.setClip(clip);
    }

    static String short_(String p) {
        return p == null ? "?" : p.substring(p.lastIndexOf('/') + 1);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> style(El e) {
        Object st = e.p.get("Style");
        if (!(st instanceof Map<?, ?> m)) return Map.of();
        if (m.get(e.state) instanceof Map<?, ?> s) return (Map<String, Object>) ((Map<String, Object>) s).getOrDefault("LabelStyle", Map.of());
        return (Map<String, Object>) m;
    }

    void paint(El e, double x, double y, double w, double h) {
        fill(e.p.get("Background"), e.base, x, y, w, h);
        if (e.p.get("Style") instanceof Map<?, ?> m) {
            if (m.get(e.state) instanceof Map<?, ?> s) fill(s.get("Background"), e.base, x, y, w, h);
            else if (m.get("Default") instanceof Map<?, ?> s) fill(s.get("Background"), e.base, x, y, w, h);
            if (e.type.equals("DropdownBox")) {
                fill(m.get("DefaultBackground"), e.base, x, y, w, h);
                Object[] caret = m.get("DefaultArrowTexturePath") instanceof String c ? picture(full(c, m, e.base)) : null;
                if (caret != null && caret[0] != null) image((BufferedImage) caret[0], x + w - 26, y + h / 2 - 9, 13, 18);
                if (e.p.get("Text") instanceof String t) text(t, castMap(m.get("LabelStyle")), x + 12, y, w - 44, h, e);
            }
            if (e.type.contains("Slider") && m.get("Handle") instanceof String hs) {
                double hw = ((Map<?, ?>) m).get("HandleWidth") instanceof Double d ? d : 16, hh = ((Map<?, ?>) m).get("HandleHeight") instanceof Double d ? d : 16;
                fill(m.get("Background"), e.base, x, y, w, h);
                Object[] p = picture(full(hs, m, e.base));
                if (p[0] != null) image((BufferedImage) p[0], x + e.num("Value", 0.5) * (w - hw), y + (h - hh) / 2, hw, hh);
            }
        }
        if (e.type.equals("Sprite") && e.p.get("TexturePath") instanceof String t && e.p.get("Frame") instanceof Map<?, ?> f) {
            Object[] p = picture(t);
            if (p[0] != null) {
                double fw = (Double) f.get("Width"), fh = (Double) f.get("Height"), k = (Double) p[1];
                int per = ((Double) f.get("PerRow")).intValue(), n = tick % ((Double) f.get("Count")).intValue();
                BufferedImage im = ((BufferedImage) p[0]).getSubimage((int) (n % per * fw * k), (int) (n / per * fh * k), (int) (fw * k), (int) (fh * k));
                image(im, x, y, w, h);
            }
        }
        if (e.type.equals("ItemIcon") && e.p.get("ItemId") instanceof String id && System.getProperty("icons") != null) {
            java.io.File f = new java.io.File(System.getProperty("icons"), id + ".png");   // -Dicons=[Icons/ItemsGenerated of Assets.zip]
            try {
                if (f.exists()) image(javax.imageio.ImageIO.read(f), x, y, w, h);
            } catch (IOException ex) {
                problems.add("can't read " + f);
            }
        }
        if (e.type.equals("ProgressBar")) {
            double v = e.num("Value", 0);
            fill(e.p.get("BarTexturePath"), e.base, x, y, w * v, h);
            if (e.p.get("EffectTexturePath") instanceof String t) {
                Object[] p = picture(t);
                double ew = e.num("EffectWidth", 0), eh = e.num("EffectHeight", 0);
                if (p[0] != null) image((BufferedImage) p[0], x + w * v - e.num("EffectOffset", 0), y + (h - eh) / 2, ew, eh);
            }
        }
        if (!e.type.equals("DropdownBox") && e.p.get("Text") instanceof String s && !s.isEmpty()) {
            Box pad = box(e.p.get("Padding"));
            text(s, style(e), x + z(pad.l), y + z(pad.t), w - z(pad.l) - z(pad.r), h - z(pad.t) - z(pad.b), e);
        }
        if (e.type.equals("MultilineTextField") && e.p.get("Value") instanceof String s) text(s, Map.of("FontSize", 14.0, "TextColor", new Argb(0xFFFFF3D0), "Wrap", true), x + 12, y + 9, w - 24, h - 18, e);
        if (e.type.equals("TextField") && e.p.get("Value") instanceof String s) text(s, Map.of("FontSize", 14.0, "TextColor", new Argb(0xFFFFF3D0), "VerticalAlignment", "Center"), x + 10, y, w - 20, h, e);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> castMap(Object o) {
        return o instanceof Map<?, ?> ? (Map<String, Object>) o : Map.of();
    }

    static String full(String png, Map<?, ?> style, String base) {
        return png.contains("/Custom/") ? png : resolve(String.valueOf(style.get("$from") == null ? base : style.get("$from")), png);
    }

    void fill(Object bg, String base, double x, double y, double w, double h) {
        if (bg == null) return;
        if (bg instanceof Argb c) {
            g.setColor(new Color(c.v(), true));
            g.fill(new java.awt.geom.Rectangle2D.Double(x, y, w, h));
            return;
        }
        String path = null;
        double bh = 0, bv = 0;
        if (bg instanceof String s) path = s.contains("/Custom/") ? s : s.startsWith("Pages/") ? "UI/Custom/" + s : resolve(base, s);
        else if (bg instanceof Map<?, ?> m) {
            if (m.get("TexturePath") instanceof String s) path = full(s, m, base);
            else if (m.get("Color") instanceof Argb c) {
                fill(c, base, x, y, w, h);
                return;
            }
            double b = m.get("Border") instanceof Double d ? d : 0;
            bh = m.get("HorizontalBorder") instanceof Double d ? d : b;
            bv = m.get("VerticalBorder") instanceof Double d ? d : b;
        }
        if (path == null) return;
        Object[] p = picture(path);
        if (p[0] == null) return;
        BufferedImage im = (BufferedImage) p[0];
        double k = (Double) p[1];
        if (bh == 0 && bv == 0) {
            image(im, x, y, w, h);
            return;
        }
        double[] sx = {0, bh * k, im.getWidth() - bh * k, im.getWidth()}, sy = {0, bv * k, im.getHeight() - bv * k, im.getHeight()};
        double[] dx = {x, x + bh, x + w - bh, x + w}, dy = {y, y + bv, y + h - bv, y + h};
        for (int j = 0; j < 3; j++) for (int i = 0; i < 3; i++) {
            int iw = (int) Math.round(sx[i + 1] - sx[i]), ih = (int) Math.round(sy[j + 1] - sy[j]);
            if (iw <= 0 || ih <= 0 || dx[i + 1] <= dx[i] || dy[j + 1] <= dy[j]) continue;
            image(im.getSubimage((int) sx[i], (int) sy[j], iw, ih), dx[i], dy[j], dx[i + 1] - dx[i], dy[j + 1] - dy[j]);
        }
    }

    void image(BufferedImage im, double x, double y, double w, double h) {
        AffineTransform t = AffineTransform.getTranslateInstance(x, y);
        t.scale(w / im.getWidth(), h / im.getHeight());
        g.drawImage(im, t, null);
    }

    // ---------------------------------------------------------------- texts
    static Font face(Map<String, Object> st, double size) {
        Font f = "Secondary".equals(st.get("FontName")) ? title : st.get("RenderBold") == Boolean.TRUE ? bold : body;
        Map<java.awt.font.TextAttribute, Object> a = new HashMap<>();
        if (st.get("LetterSpacing") instanceof Double s) a.put(java.awt.font.TextAttribute.TRACKING, s / size);
        if (st.get("RenderItalics") == Boolean.TRUE) a.put(java.awt.font.TextAttribute.POSTURE, java.awt.font.TextAttribute.POSTURE_OBLIQUE);
        return f.deriveFont((float) size).deriveFont(a);
    }

    static final java.awt.font.FontRenderContext FRC = new java.awt.font.FontRenderContext(null, true, true);

    static double wide(String s, Map<String, Object> st, double size) {
        return face(st, size).getStringBounds(s, FRC).getWidth();
    }

    static List<String> lines(String s, Map<String, Object> st, double size, double room) {
        List<String> out = new ArrayList<>();
        for (String par : s.split("\n", -1)) {
            if (st.get("Wrap") != Boolean.TRUE) {
                out.add(par);
                continue;
            }
            StringBuilder l = new StringBuilder();
            for (String word : par.split(" ")) {
                if (!l.isEmpty() && wide(l + " " + word, st, size) > room) {
                    out.add(l.toString());
                    l.setLength(0);
                }
                l.append(l.isEmpty() ? "" : " ").append(word);
            }
            out.add(l.toString());
        }
        return out;
    }

    static double size(Map<String, Object> st) {
        return st.get("FontSize") instanceof Double d ? d : 16;
    }

    static double[] textSize(String s, Map<String, Object> st, double room) {
        if (st.get("RenderUppercase") == Boolean.TRUE) s = s.toUpperCase(Locale.ROOT);
        double f = size(st), w = 0;
        List<String> l = lines(s, st, f, room);
        for (String x : l) w = Math.max(w, wide(x, st, f));
        return new double[]{Math.ceil(w), Math.ceil(l.size() * f * 1.3)};
    }

    void text(String s, Map<String, Object> st, double x, double y, double w, double h, El e) {
        if (st.get("RenderUppercase") == Boolean.TRUE) s = s.toUpperCase(Locale.ROOT);
        double f = size(st);
        String who = (e.id == null ? e.type : "#" + e.id) + " in " + short_(e.base) + ": \"" + s + "\"";
        if (st.get("ShrinkTextToFit") == Boolean.TRUE) {
            double min = st.get("MinShrinkTextToFitFontSize") instanceof Double d ? d : 8;
            while (f > min && wide(s, st, f) > w) f -= 0.5;
            if (f < size(st) * 0.75) tight.add(Math.round(100 * f / size(st)) + "% of its size (" + Math.round(f) + "): " + who);
        }
        List<String> l = lines(s, st, f, w);
        double line = f * 1.25, need = l.size() * line;
        for (String t : l) if (wide(t, st, f) > w + 1) problems.add("too wide by " + Math.round(wide(t, st, f) - w) + ": " + who);
        if (st.get("Wrap") == Boolean.TRUE && need > h + 4) problems.add("too tall by " + Math.round(need - h) + ": " + who);
        String va = String.valueOf(st.get("VerticalAlignment")), ha = String.valueOf(st.get("HorizontalAlignment"));
        double ty = va.equals("Center") ? y + (h - need) / 2 : va.equals("End") ? y + h - need : y;
        Font font = face(st, f);
        g.setFont(font);
        int color = st.get("TextColor") instanceof Argb c ? c.v() : 0xFFFFFFFF;
        for (String t : l) {
            double tw = wide(t, st, f), tx = ha.equals("Center") ? x + (w - tw) / 2 : ha.equals("End") ? x + w - tw : x;
            double base = ty + line * 0.5 + f * 0.355;
            if (st.get("OutlineColor") instanceof Argb o) {
                g.setColor(new Color(o.v(), true));
                double d = 1.1;
                for (int i = 0; i < 8; i++) g.drawString(t, (float) (tx + Math.cos(i * Math.PI / 4) * d), (float) (base + Math.sin(i * Math.PI / 4) * d));
            }
            g.setColor(new Color(color, true));
            g.drawString(t, (float) tx, (float) base);
            ty += line;
        }
    }

    // ---------------------------------------------------------------- the picture
    public BufferedImage render(double scale, BufferedImage under) {
        this.scale = scale;
        problems.clear();
        tight.clear();
        BufferedImage im = new BufferedImage((int) (width * scale), (int) (height * scale), BufferedImage.TYPE_INT_RGB);
        g = im.createGraphics();
        if (under != null) g.drawImage(under, 0, 0, im.getWidth(), im.getHeight(), null);
        g.scale(scale, scale);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        draw(root, 0, 0, width, height);
        g.dispose();
        return im;
    }

    public void save(Path file, double scale, BufferedImage under) throws IOException {
        ImageIO.write(render(scale, under), "png", file.toFile());
    }
}
