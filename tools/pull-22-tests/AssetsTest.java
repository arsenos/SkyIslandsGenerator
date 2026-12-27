import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;

/**
 * Every JSON, model, animation and particle file reads as JSON; every .ui file is well formed, and what it names exists
 * (other .ui files, @styles, pictures, element and property names that Hytale's own .ui files use); every #name Java
 * changes on a page exists there; every block, item, model, picture, particle, sound and creature name in our code and
 * files exists in the game. Needs the game's Assets.zip: give its path, or HYTALE_ASSETS, or it looks in the server
 * folders on this PC (only reads). Run from the repo's folder.
 */
public class AssetsTest {

    private static int failures, checks;
    static final Path RES = Path.of("src/main/resources"), UI = RES.resolve("Common/UI/Custom");
    static final Set<String> COMMON = new HashSet<>();      // "UI/Custom/Common.ui", lower case
    static final Map<String, Set<String>> NAMES = new HashMap<>();   // name -> folders under Server/
    static final Map<String, String> GAME_UI = new HashMap<>();
    static final Set<String> ELEMENTS = new HashSet<>(), PROPS = new HashSet<>();

    static void check(String name, boolean ok) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("FAIL " + name);
        }
    }

    static void group(String name, Runnable r) {
        int c = checks, f = failures;
        r.run();
        System.out.println((failures == f ? "ok   " : "     ") + name + ": " + (checks - c) + " checks, " + (failures - f) + " wrong");
    }

    public static void main(String[] args) throws Exception {
        Path zip = null;
        for (String p : new String[]{args.length > 0 ? args[0] : null, System.getenv("HYTALE_ASSETS"), "C:/SkyIslandsTestRun/Assets.zip",
                "C:/HytaleServerTest/Assets.zip"}) {
            if (zip == null && p != null && Files.exists(Path.of(p))) zip = Path.of(p);
        }
        if (zip == null) {
            System.out.println("FAIL no Assets.zip found; give its path");
            System.exit(1);
        }
        try (ZipFile z = new ZipFile(zip.toFile())) {
            for (var en = z.entries(); en.hasMoreElements(); ) {
                ZipEntry e = en.nextElement();
                add(e.getName());
                if (e.getName().startsWith("Common/UI/") && e.getName().endsWith(".ui")) {
                    String t = new String(z.getInputStream(e).readAllBytes(), StandardCharsets.UTF_8);
                    GAME_UI.put(e.getName().substring(7), t);
                    Matcher m = Pattern.compile("(?m)([A-Z][A-Za-z]+)\\s*(#\\w+)?\\s*\\{").matcher(t);
                    while (m.find()) ELEMENTS.add(m.group(1));
                    m = Pattern.compile("([A-Z][A-Za-z]+)\\s*:").matcher(t);
                    while (m.find()) PROPS.add(m.group(1));
                }
            }
        }
        PROPS.add("AutoSelectAll");   // Pull #31: in Hytale's own documentation of the text field, though none of its files uses it
PROPS.add("AutoScrollDown");  // Pull #51: Hytale's own Chat.ui uses it; it is in the game's program folder, not in Assets.zip
// blocks and items of the other mods next to it (picture frames, floors...)
        Path mods = zip.resolveSibling("mods");
        if (Files.isDirectory(mods)) try (var s = Files.list(mods)) {
            for (Path m : s.filter(x -> x.toString().matches(".*\\.(jar|zip)") && !x.toString().contains("SkyIslandsGenerator")).toList()) {
                try (ZipFile z = new ZipFile(m.toFile())) {
                    z.stream().forEach(e -> add(e.getName()));
                }
            }
        }
        List<Path> files;
        try (var s = Files.walk(RES)) {
            files = s.filter(Files::isRegularFile).toList();
        }
        for (Path p : files) add(RES.relativize(p).toString().replace('\\', '/'));
        List<Path> java;
        try (var s = Files.walk(Path.of("src/main/java"))) {
            java = s.filter(p -> p.toString().endsWith(".java")).toList();
        }

        Map<Path, JsonElement> json = new LinkedHashMap<>();
        group("JSON, models, animations, particles", () -> {
            for (Path p : files) {
                if (!p.toString().matches(".*\\.(json|blockymodel|blockyanim|particlesystem|particlespawner)")) continue;
                try {
                    json.put(p, JsonParser.parseString(text(p)));
                    check(p + "", true);
                } catch (RuntimeException e) {
                    check(p + ": " + e.getMessage(), false);
                }
            }
        });
        // Pull #29: the animation multiplies this value, so 0 = never seen (the border, the gears, the gates)
        group("effects that can be seen", () -> json.forEach((p, j) -> {
            if (!p.toString().endsWith(".particlespawner")) return;
            var first = j.getAsJsonObject().getAsJsonObject("Particle").getAsJsonObject("InitialAnimationFrame");
            check(p + " starts at opacity 0", first == null || !first.has("Opacity") || first.get("Opacity").getAsDouble() > 0);
        }));
        group("names inside those files", () -> json.forEach((p, j) -> inside(p, j, "")));
        group("pictures can be read", () -> {
            for (Path p : files) {
                if (!p.toString().endsWith(".png")) continue;
                try {
                    var img = javax.imageio.ImageIO.read(p.toFile());
                    check(p + " isn't a picture", img != null && img.getWidth() > 0);
                } catch (java.io.IOException e) {
                    check(p + ": " + e, false);
                }
            }
        });
        // Pull #32: a player's game puts every menu picture of every mod on one sheet. 67 million points of ours filled it (0.23.0):
        // the game refused 616 pictures and showed red crosses, also in Hytale's own menus. 0.22.0 had 13.4 million and was fine.
        group("all menu pictures together fit in the game", () -> {
            long points = 0;
            for (Path p : files) {
                if (!p.toString().endsWith(".png") || !p.toString().replace('\\', '/').contains("Common/UI/")) continue;
                try {
                    var img = javax.imageio.ImageIO.read(p.toFile());
                    points += (long) img.getWidth() * img.getHeight();
                } catch (java.io.IOException e) {
                    check(p + ": " + e, false);
                }
            }
            System.out.println("     menu pictures: " + points + " of at most 13400000 points");
            check("the menu pictures have " + points + " points, more than the 13400000 that are known to fit", points > 0 && points <= 13_400_000);
        });
        group(".ui files", () -> {
            for (Path p : files) if (p.toString().endsWith(".ui")) ui(p);
        });
        group("#names that Java changes on a page", () -> {
            for (Path p : java) page(p);
        });
        group("names of blocks, items, creatures, sounds, particles in Java", () -> {
            for (Path p : java) names(p);
        });
        System.out.println(failures == 0 ? "all ok" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }

    static void add(String entry) {
        if (entry.startsWith("Common/")) COMMON.add(entry.substring(7).toLowerCase(Locale.ROOT));
        if (!entry.startsWith("Server/")) return;
        String file = entry.substring(entry.lastIndexOf('/') + 1);
        int dot = file.indexOf('.');
        if (dot > 0) NAMES.computeIfAbsent(file.substring(0, dot), k -> new TreeSet<>()).add(entry.substring(7, Math.max(7, entry.lastIndexOf('/'))));
    }

    static String text(Path p) {
        try {
            return Files.readString(p);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    static final Pattern NAME = Pattern.compile("[A-Z][A-Za-z0-9]*(_[A-Z0-9][A-Za-z0-9]*)+");

    static void inside(Path p, JsonElement e, String key) {
        if (e instanceof JsonObject o) o.entrySet().forEach(x -> inside(p, x.getValue(), x.getKey()));
        else if (e instanceof JsonArray a) a.forEach(x -> inside(p, x, key));
        else if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
            String s = e.getAsString();
            if (s.matches("[\\w/ .-]+\\.(png|blockymodel|blockyanim|ogg|wav|ui)")) check(p.getFileName() + ": " + key + " " + s + " doesn't exist", file(s));
            else if (NAME.matcher(s).matches() && !key.matches("(?i)id|name|Bone|TargetNode|.*Tag.*")) check(p.getFileName() + ": " + key + " " + s + " doesn't exist", known(s));
        }
    }

    static boolean file(String s) {
        String l = s.toLowerCase(Locale.ROOT);
        return COMMON.contains(l) || COMMON.contains("particles/" + l) || COMMON.contains("blockytextures/" + l);
    }

    /** A file of that name, or a form of one: "*Container_Bucket_State_Filled_Water" is the state Filled_Water of Container_Bucket. */
    static boolean known(String s) {
        if (!s.startsWith("*")) return NAMES.containsKey(s);
        int at = s.indexOf("_State_");
        return at > 0 && NAMES.containsKey(s.substring(1, at));
    }

    // ------------------------------------------------------------------ .ui

    /** The text without comments and strings (strings become ""), or null when a string or bracket isn't closed. */
    static String bare(String t, List<String> strings) {
        StringBuilder out = new StringBuilder();
        Deque<Character> open = new ArrayDeque<>();
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '/' && i + 1 < t.length() && t.charAt(i + 1) == '/') {
                while (i < t.length() && t.charAt(i) != '\n') i++;
                out.append('\n');
            } else if (c == '"') {
                int j = i + 1;
                while (j < t.length() && t.charAt(j) != '"') j += t.charAt(j) == '\\' ? 2 : 1;
                if (j >= t.length()) return null;
                strings.add(t.substring(i + 1, j));
                out.append("\"\"");
                i = j;
            } else {
                if ("({[".indexOf(c) >= 0) open.push(c);
                if (")}]".indexOf(c) >= 0 && (open.isEmpty() || "({[".indexOf(open.pop()) != ")}]".indexOf(c))) return null;
                out.append(c);
            }
        }
        return open.isEmpty() ? out.toString() : null;
    }

    static String gameOrOurs(Path target) {
        Path n = target.normalize();
        if (Files.exists(n)) return text(n);
        Path rel = RES.resolve("Common").relativize(n);
        return GAME_UI.get(rel.toString().replace('\\', '/'));
    }

    static void ui(Path p) {
        String t = text(p), name = p.getFileName().toString();
        List<String> strings = new ArrayList<>();
        String b = bare(t, strings);
        check(name + ": a string or bracket isn't closed", b != null);
        if (b == null) return;
        Map<String, String> in = new HashMap<>();
        Matcher m = Pattern.compile("(\\$\\w+)\\s*=\\s*\"([^\"]+)\"").matcher(t);
        while (m.find()) {
            String other = gameOrOurs(p.getParent().resolve(m.group(2)));
            check(name + ": " + m.group(2) + " doesn't exist", other != null);
            in.put(m.group(1), other == null ? "" : other);
        }
        m = Pattern.compile("(\\$\\w+)\\.(@\\w+)").matcher(b);
        while (m.find()) {
            check(name + ": " + m.group(1) + " isn't set", in.containsKey(m.group(1)));
            check(name + ": " + m.group() + " doesn't exist", Pattern.compile("(?m)^\\s*" + m.group(2) + "\\s*=").matcher(in.getOrDefault(m.group(1), "")).find());
        }
        m = Pattern.compile("(?<![\\w.])(@\\w+)").matcher(b);
        while (m.find()) check(name + ": " + m.group(1) + " isn't set", Pattern.compile(m.group(1) + "\\s*=").matcher(b).find());
        for (String s : strings) {
            if (!s.endsWith(".png")) continue;
            Path at = RES.resolve("Common").relativize(p.getParent().resolve(s).normalize());
            String key = at.toString().replace('\\', '/').toLowerCase(Locale.ROOT);
            // the game keeps pictures at twice the size under name@2x.png
            check(name + ": picture " + s + " doesn't exist", COMMON.contains(key) || COMMON.contains(key.replace(".png", "@2x.png")));
        }
        m = Pattern.compile("(?<![\\w@$.#])([A-Z][A-Za-z]+)\\s*(#\\w+)?\\s*\\{").matcher(b);
        while (m.find()) check(name + ": Hytale has no element " + m.group(1), ELEMENTS.contains(m.group(1)));
        m = Pattern.compile("(?<![\\w@$.#])([A-Z][A-Za-z]+)\\s*:").matcher(b);
        while (m.find()) check(name + ": Hytale's files never use the property " + m.group(1), PROPS.contains(m.group(1)));
        Set<String> ids = new HashSet<>();
        m = Pattern.compile("#(\\w+)\\s*\\{").matcher(b);
        while (m.find()) check(name + ": #" + m.group(1) + " is there twice", ids.add(m.group(1)));
        check(name + ": #names with _ or a digit in front aren't allowed", ids.stream().allMatch(x -> x.matches("[A-Za-z][A-Za-z0-9]*")));
    }

    static List<String> literals(Path p) {
        List<String> out = new ArrayList<>();
        Matcher q = Pattern.compile("\"((?:[^\"\\\\\\n]|\\\\.)*)\"").matcher(text(p).replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)(?<![:\"/])//.*$", ""));
        while (q.find()) out.add(q.group(1));
        return out;
    }

    static void page(Path p) {
        List<String> all = literals(p);
        StringBuilder ui = new StringBuilder();
        for (String s : all) if (s.endsWith(".ui") && !s.equals(".ui")) {   // ".ui" alone is the end of a built name (ChatRow13.ui)
            Path f = UI.resolve(s.contains("/") ? s : "Pages/SkyIslands/" + s);
            String t = gameOrOurs(f);
            check(p.getFileName() + ": " + s + " doesn't exist", t != null);
            if (t != null) ui.append(t);
        }
        if (ui.isEmpty()) return;
        if (ui.indexOf("$S.@") >= 0) ui.append(text(UI.resolve("Pages/SkyIslands/SkyStyle.ui")));   // the ids inside the shared pieces (#Title of a plate, #Bar)
        // the pages that build on another class' file
        for (Path f : pages()) if (Pattern.compile("\\b" + f.getFileName().toString().replace(".java", "") + "\\.\\w").matcher(text(p)).find()) {
            for (String s : literals(f)) if (s.endsWith(".ui") && Files.exists(UI.resolve(s))) ui.append(text(UI.resolve(s)));
        }
        Matcher m;
        for (String s : all) {
            if (s.matches("#[0-9A-Fa-f]{6}")) continue;   // a color
            m = Pattern.compile("(?<![\\w&])#([A-Z][A-Za-z0-9]*)").matcher(s);
            while (m.find()) {
                boolean cut = m.end() == s.length();   // "#Tab" + name
                String id = m.group(1);
                check(p.getFileName() + ": #" + id + " isn't on its page", Pattern.compile("#" + id + (cut ? "" : "\\b")).matcher(ui).find());
            }
        }
    }

    static List<Path> pages;

    static List<Path> pages() {
        if (pages == null) {
            try (var s = Files.walk(Path.of("src/main/java"))) {
                pages = s.filter(x -> x.toString().matches(".*(Page|Hud|Screen|Card)\\.java")).toList();
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }
        return pages;
    }

    /** Names we make up ourselves (worlds, permission groups...), or only the start of a name. */
    static final Set<String> OURS = Set.of("SkyIslands_Licence", "MARKET_RULE", "SkyPortal_A", "SkyPortal_B",
            "Tool_Grappling_Hook");   // from a mod that isn't on the server: the kit leaves it out

    static void names(Path p) {
        // a list of names where the first that exists is used: one of them has to exist
        String t = text(p).replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)(?<![:\"/])//.*$", "");
        Set<String> seen = new HashSet<>();
        Matcher list = Pattern.compile("(?s)(\"[A-Za-z0-9_*]+\"(?:\\s*,\\s*\"[A-Za-z0-9_*]+\")+)").matcher(t);
        while (list.find()) {
            List<String> n = new ArrayList<>();
            Matcher q = Pattern.compile("\"([^\"]+)\"").matcher(list.group(1));
            while (q.find()) n.add(q.group(1));
            if (n.stream().noneMatch(x -> NAME.matcher(x).matches())) continue;
            boolean any = n.stream().anyMatch(AssetsTest::known);
            check(p.getFileName() + ": none of " + n + " exists", any);
            if (any) for (String x : n) if (!known(x) && NAME.matcher(x).matches()) System.out.println("note " + p.getFileName() + ": " + x + " doesn't exist, another in its list does");
            seen.addAll(n);
        }
        for (String s : literals(p)) {
            // the start or a part of names, or the old names of our own biomes
            if (t.contains("startsWith(\"" + s + "\")") || t.contains("contains(\"" + s + "\")") || s.equals(s.toUpperCase(Locale.ROOT))) continue;
            if ((s.matches("\\*[A-Z]\\w+") || NAME.matcher(s).matches()) && seen.add(s) && !OURS.contains(s)) check(p.getFileName() + ": " + s + " doesn't exist", known(s));
        }
    }
}
