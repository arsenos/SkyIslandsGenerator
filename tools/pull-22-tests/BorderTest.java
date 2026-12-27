package com.skyislands.social;

import com.google.gson.*;
import org.joml.Matrix4d;
import org.joml.Vector3d;

import java.nio.file.*;
import java.util.*;

/**
 * Pull #30: the walls of light around an island, our particles, and the rule that one of the two chats always stays on. Outside the
 * game. Run from the repo's folder.
 */
public class BorderTest {
    static int bad;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) bad++;
    }

    static boolean near(double a, double b) {
        return Math.abs(a - b) < 0.01;
    }

    /** Which boxes, seen from above, cover this spot of the edge at this height. */
    static List<BorderWalls.Box> at(List<BorderWalls.Box> all, BorderWalls.Kind kind, double x, double y, double z) {
        List<BorderWalls.Box> hit = new ArrayList<>();
        for (BorderWalls.Box box : all) {
            if (box.kind() != kind) continue;
            Vector3d in = new Matrix4d(box.matrix()).invert().transformPosition(new Vector3d(x, y, z));
            if (Math.abs(in.x) <= 0.5001 && Math.abs(in.y) <= 0.5001 && Math.abs(in.z) <= 0.5001) hit.add(box);
        }
        return hit;
    }

    public static void main(String[] args) throws Exception {
        // ---- the walls: islands of every size, the player in the middle, near an edge, on a corner and outside
        Random rnd = new Random(30);
        int gaps = 0, doubles = 0, noLine = 0, most = 0, looked = 0, wrongMatrix = 0;
        double thinnest = 1;
        for (int size : new int[]{17, 32, 33, 100, 201, 257, 401, 801, 1601, 3001}) {
            int[] b = {-4000 - size / 2, 700 - size / 2, -4000 - size / 2 + size - 1, 700 - size / 2 + size - 1};
            double x0 = b[0], z0 = b[1], x1 = b[2] + 1, z1 = b[3] + 1;
            for (double[] me : new double[][]{{-4000, 130, 700}, {x0 + 1.5, 95.2, 700}, {x1, 200, z1}, {x0 - 40, 60, z0 - 90}}) {
                List<BorderWalls.Box> all = BorderWalls.around(b, me[0], me[1], me[2]);
                most = Math.max(most, all.size());
                for (int i = 0; i < 300; i++) {
                    double t = rnd.nextDouble(), y = me[1] - BorderWalls.BELOW + rnd.nextDouble() * (BorderWalls.above(b, me[0], me[2]) + BorderWalls.BELOW);
                    double x = i % 4 < 2 ? x0 + t * size : i % 4 == 2 ? x0 : x1, z = i % 4 >= 2 ? z0 + t * size : i % 4 == 0 ? z0 : z1;
                    int walls = at(all, BorderWalls.Kind.WALL, x, y, z).size();
                    if (walls < 1) gaps++;
                    if (walls > 2) doubles++;   // two only where pieces meet
                    if (at(all, BorderWalls.Kind.LINE, x, me[1] + BorderWalls.LINE, z).isEmpty()) noLine++;
                    looked++;
                }
                for (double x : new double[]{x0, x1}) for (double z : new double[]{z0, z1}) if (at(all, BorderWalls.Kind.POST, x, me[1], z).size() != 1) gaps++;
                for (BorderWalls.Box box : all) {
                    var p = box.packet(10f, 2);
                    // what the game gets: 16 numbers in columns, the middle of the box in the last one
                    if (p.matrix == null || p.matrix.length != 16 || !near(p.matrix[12], box.x()) || !near(p.matrix[13], box.y()) || !near(p.matrix[14], box.z()) || !near(p.matrix[15], 1)) wrongMatrix++;
                    if (box.kind() != BorderWalls.Kind.WALL) thinnest = Math.min(thinnest, Math.min(box.w(), Math.min(box.h(), box.d())) / Math.hypot(box.x() - me[0], box.z() - me[2]));
                    if (box.kind() == BorderWalls.Kind.WALL && (box.x() < x0 - 1 || box.x() > x1 + 1 || box.z() < z0 - 1 || box.z() > z1 + 1)) gaps++;
                }
            }
        }
        check(gaps == 0 && doubles == 0, looked + " spots on the edge of 9 island sizes: a wall stands on every one, " + gaps + " gaps, " + doubles + " doubled");
        check(noLine == 0, "the bright line runs all the way round, " + noLine + " holes");
        // 960 dots of a 1920 wide screen are one block at one block's distance (a field of view of 90 degrees)
        check(wrongMatrix == 0 && thinnest * 960 >= 2, "every piece is sent the way the game reads it, the thinnest looks " + Math.round(thinnest * 9600) / 10.0 + " dots thick");
        check(most < 700, "at most " + most + " pieces for the biggest island");
        // what makes it easy to see: a golden line and a golden bar never far away, close to the player and across a big island
        int empty = 0;
        for (int size : new int[]{100, 201, 401}) {
            int[] b = {0, 0, size - 1, size - 1};
            List<BorderWalls.Box> all = BorderWalls.around(b, size / 2.0, 100, 17);
            for (double x = 1; x < size; x += 1.5) {
                double wide = size / 2.0;
                boolean bar = false;
                double reach = Math.abs(x - wide) < 40 ? 4.6 : 16.6;
                for (BorderWalls.Box box : all) bar |= (box.kind() == BorderWalls.Kind.BAR || box.kind() == BorderWalls.Kind.POST) && Math.abs(box.z()) < 0.01 && Math.abs(box.x() - x) <= reach;
                if (!bar) empty++;
            }
        }
        check(empty == 0, "a golden bar every 8 blocks near the player, every 32 at most further away");
        var packet = BorderWalls.around(new int[]{0, 0, 99, 99}, 50, 100, 50).get(0).packet(10f, 2);
        int faint = 0, golden = 0;
        for (BorderWalls.Box box : BorderWalls.around(new int[]{0, 0, 99, 99}, 50, 100, 50)) {
            if (box.kind() == BorderWalls.Kind.WALL ? box.opacity() < 0.2 || box.opacity() > 0.4 : box.opacity() < 1) faint++;
            if (box.kind() == BorderWalls.Kind.BAR && box.color() == 0xE8A92F) golden++;
        }
        check(faint == 0 && golden > 10 && packet.time == 10f && packet.flags == 2, "the glass is see-through, everything else solid, for 10 seconds");
        // the packet survives the trip: written and read back by Hytale's own code
        check(roundTrip(packet), "Hytale's own code writes and reads the piece without a complaint");

        // ---- the everyday sparkles: on the border, on both sides of it, all along, up and down (Pull #31)
        int[] b = {0, 0, 199, 199};
        int off = 0, count = 0, low = 0, high = 0, left = 0, right = 0;
        for (int i = 0; i < 200; i++) {
            boolean alongX = i % 2 == 0;
            for (BorderWalls.Box box : BorderWalls.twinkles(b, alongX, alongX ? 190 : 200, 100, alongX ? 0 : 190, 15, rnd)) {
                count++;
                double fixed = alongX ? box.z() : box.x(), free = alongX ? box.x() : box.z();
                if (fixed != (alongX ? 0 : 200) || free < 166 || free > 200 || box.y() < 88 || box.y() > 116 || box.w() < 0.15 || box.w() > 0.25) off++;
                if (box.y() < 96) low++;
                if (box.y() > 106) high++;
                if (free < 175) left++;
                if (free > 191) right++;
            }
        }
        check(off == 0 && count > 1200, count + " sparkles, all on the border, none past a corner, big enough at 15 blocks");
        check(low > 100 && high > 100 && left > 100 && right > 100, "they are below, above, left and right of the player");
        double[] in = BorderWalls.closest(b, 1, 185, 50), out = BorderWalls.closest(b, 1, 215, 50), past = BorderWalls.closest(b, 1, 215, -10);
        check(in[0] == 200 && out[0] == 200 && in[1] == 50 && out[1] == 50 && past[1] == 0, "the same spot of the border from 15 blocks inside and 15 outside");

        // ---- Sam's "no sparkles": a particle that starts see-through is never seen, whatever its animation says
        List<String> unseen = new ArrayList<>();
        int spawners = 0;
        try (var s = Files.walk(Path.of("src/main/resources/Server/Particles"))) {
            for (Path p : s.filter(x -> x.toString().endsWith(".particlespawner")).toList()) {
                spawners++;
                JsonObject particle = JsonParser.parseString(Files.readString(p)).getAsJsonObject().getAsJsonObject("Particle");
                JsonObject first = particle == null ? null : particle.getAsJsonObject("InitialAnimationFrame");
                if (first != null && first.has("Opacity") && first.get("Opacity").getAsDouble() <= 0) unseen.add(p.getFileName().toString());
            }
        }
        check(spawners >= 15 && unseen.isEmpty(), spawners + " particles of ours, none starts see-through " + unseen);

        // ---- one of the two chats always stays on
        Path file = Files.createTempFile("chat-channels", ".json");
        UUID both = new UUID(1, 1), one = new UUID(1, 2), fresh = new UUID(1, 3), talks = new UUID(1, 4);
        Files.writeString(file, "{\"" + both + "\":[\"en\",\"fr\"],\"" + one + "\":[\"fr\"],\"" + talks + "\":[\"en\",\"fr\",\"talk:fr\"]}");
        ChatChannels.load(file);
        check(ChatChannels.hears(both, "en") && !ChatChannels.hears(both, "fr") && ChatChannels.hears(talks, "en"), "a player who had both chats off gets the one of their language back");
        check(ChatChannels.hears(one, "en") && !ChatChannels.hears(one, "fr"), "a player with one chat off keeps it that way");
        ChatChannels.load(file);
        check(!Files.readString(file).contains("\"en\"") && Files.readString(file).contains("talk:fr"), "and that is saved, with the chat they talk in");
        boolean first = ChatChannels.set(fresh, "en", false), second = ChatChannels.set(fresh, "fr", false);
        check(!first && second && ChatChannels.hears(fresh, "en") && !ChatChannels.hears(fresh, "fr"), "English off, then French off: English is back on");
        second = ChatChannels.set(fresh, "en", false);
        check(second && !ChatChannels.hears(fresh, "en") && ChatChannels.hears(fresh, "fr"), "and the other way round");
        check(!ChatChannels.set(fresh, "en", true) && ChatChannels.hears(fresh, "en") && ChatChannels.hears(fresh, "fr"), "turning one on never touches the other");
        int none = 0;
        for (int i = 0; i < 2000; i++) {
            ChatChannels.set(fresh, rnd.nextBoolean() ? "en" : "fr", rnd.nextInt(3) == 0);
            if (!ChatChannels.hears(fresh, "en") && !ChatChannels.hears(fresh, "fr")) none++;
            for (String t : new String[]{"en", "fr", "all"}) {
                String to = ChatChannels.talksIn(fresh, t);
                if (!to.equals("all") && !ChatChannels.hears(fresh, to)) none++;
            }
        }
        check(none == 0, "2000 random switches: never both off, and nobody talks in a chat they switched off");
        Files.deleteIfExists(file);

        // ---- what a French player reads about it
        var parse = Fr.class.getDeclaredMethod("parse", String.class);
        parse.setAccessible(true);
        for (String f : new String[]{"fr-messages.txt", "fr-ui.txt"}) parse.invoke(null, Files.readString(Path.of("src/main/resources/lang/" + f)));
        var ready = Fr.class.getDeclaredField("loaded");
        ready.setAccessible(true);
        ready.set(null, true);
        List<String> english = new ArrayList<>();
        ChatChannels.set(fresh, "en", true);
        for (int i = 0; i < 4; i++) {
            if (i == 1 || i == 3) ChatChannels.set(fresh, i == 1 ? "fr" : "en", false);
            for (String line : new String[]{ChatChannels.status(fresh), ChatChannels.backOn(i % 2 == 0 ? "en" : "fr")}) {
                String french = Fr.toFrench(line);
                if (french == null || french.equals(line) || french.matches("(?i).*\\b(the|chat on|chat off|turn|stays|back on|off,)\\b.*") || !french.contains("L'un des deux") && !french.contains("l'un des deux")) english.add(line + " -> " + french);
            }
        }
        check(english.isEmpty(), "the chat's answers are whole French sentences " + english);

        // ---- the I key
        JsonObject key = JsonParser.parseString(Files.readString(Path.of("src/main/resources/Server/InputActions/SkyIslands_Island_Menu.json"))).getAsJsonObject();
        String code = Files.readString(Path.of("src/main/java/com/skyislands/command/MenuKey.java"));
        boolean names = true;
        for (String lang : new String[]{"en-US", "fr-FR"}) {
            String t = Files.readString(Path.of("src/main/resources/Server/Languages/" + lang + "/skyislands.lang"));
            for (String part : new String[]{"Name", "Description"}) names &= t.contains("\n" + key.get(part).getAsString().substring("skyislands.".length()) + " = ");
            names &= !t.contains("\r\r");
        }
        check(com.hypixel.hytale.protocol.InputKey.valueOf(key.get("Keycode").getAsString()) == com.hypixel.hytale.protocol.InputKey.I && code.contains("\"SkyIslands_Island_Menu\"") && names,
                "the I key is one Hytale knows, our code listens to it, and it has a name in both languages");
        Set<String> keys = new HashSet<>();
        int files = 0;
        try (var s = Files.list(Path.of("src/main/resources/Server/InputActions"))) {
            for (Path p : s.toList()) {
                files++;
                var o = JsonParser.parseString(Files.readString(p)).getAsJsonObject();
                String k = (o.has("Keycode") ? o.get("Keycode") : o.get("Scancode")).getAsString();
                com.hypixel.hytale.protocol.InputKey.valueOf(k);   // one Hytale knows, or this throws
                keys.add((o.has("Ctrl") ? "Ctrl+" : "") + k);
                for (String l : new String[]{"en-US", "fr-FR"}) for (String w : new String[]{"Name", "Description"})
                    if (!Files.readString(Path.of("src/main/resources/Server/Languages/" + l + "/skyislands.lang")).contains("\n" + o.get(w).getAsString().replaceFirst("^skyislands\\.", "") + " = ")) keys.remove((o.has("Ctrl") ? "Ctrl+" : "") + k);
            }
        }
        check(keys.size() == files, files + " keys of ours, no two on the same one " + keys);

        System.out.println(bad == 0 ? "ALL OK" : bad + " FAILED");
        System.exit(bad == 0 ? 0 : 1);
    }

    static boolean roundTrip(com.hypixel.hytale.protocol.packets.player.DisplayDebug p) {
        try {
            var c = com.hypixel.hytale.protocol.packets.player.DisplayDebug.class;
            byte[] raw = new byte[4096];
            var seg = java.lang.foreign.MemorySegment.ofArray(raw);
            for (var m : c.getMethods()) if (m.getName().equals("serialize")) System.out.println("     " + m.toString().replaceAll("[a-z_0-9]+\\.", ""));
            for (var m : c.getMethods()) if (m.getName().equals("toObject")) System.out.println("     " + m.toString().replaceAll("[a-z_0-9]+\\.", ""));
            var out = c.getMethod("serialize", java.lang.foreign.MemorySegment.class, int.class);
            out.invoke(p, seg, 0);
            var back = (com.hypixel.hytale.protocol.packets.player.DisplayDebug) c.getMethod("toObject", java.lang.foreign.MemorySegment.class, int.class).invoke(null, seg, 0);
            return back.shape == p.shape && Arrays.equals(back.matrix, p.matrix) && back.opacity == p.opacity && back.time == p.time && back.flags == p.flags && back.text == null && back.frustumProjection == null;
        } catch (ReflectiveOperationException e) {
            System.out.println("     " + e + " " + e.getCause());
            return false;
        }
    }
}
