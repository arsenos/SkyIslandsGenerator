package com.skyislands.lobby;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/** Job 150: the hands of the lobby's clock show the right time, go clockwise, and never jump back. */
public class ClockPlanTest {
    static int bad;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) bad++;
    }

    static boolean is(double a, double b) {
        return Math.abs(a - b) < 1e-3;
    }

    public static void main(String[] a) throws Exception {
        check("three o'clock", is(ClockPlan.hour(3 * 3600), 90) && is(ClockPlan.minute(3 * 3600), 0));
        check("half past four in the afternoon", is(ClockPlan.hour(16.5 * 3600), 135) && is(ClockPlan.minute(16.5 * 3600), 180));
        double m = 0, h = 0, worst = 0, back = 0, m0 = 0, h0 = 0;
        for (int i = 0; i <= 86_400; i++) {
            double nm = ClockPlan.next(m, ClockPlan.minute(i)), nh = ClockPlan.next(h, ClockPlan.hour(i));
            worst = Math.max(worst, nm - m);
            back = Math.min(back, Math.min(nm - m, nh - h));
            m = nm;
            h = nh;
        }
        check("a whole day: never back, never a jump", back > -1e-9 && worst < 0.11);
        check("the long hand goes around 12 times as fast: " + m / h, is(m, 24 * 360) && is(h, 720));
        check("fast: one circle in 30 seconds", is(ClockPlan.minute(ClockPlan.fast(30_000, 30)), ClockPlan.minute(ClockPlan.fast(0, 30))) && is(ClockPlan.minute(ClockPlan.fast(15_000, 30)), 180) && is(ClockPlan.hour(ClockPlan.fast(90_000, 30)), 90));
        boolean right = true;
        for (int[] f : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {   // looking at it from the front, right x up = towards us
            int[] r = new ClockPlan.Face(0, 0, 0, f[0], f[1]).cell(1, 0, 0);
            right &= -r[2] == f[0] && r[0] == f[1];
        }
        check("right is right for who looks at it", right);
        Path p = Path.of("C:/SkyIslandsScenes/lobby/Wardens_Lobby_V11_FINAL.prefab.json");
        if (Files.exists(p)) {   // the lobby that stands on the server
            java.util.Map<String, String> b = new java.util.HashMap<>();
            for (var e : JsonParser.parseString(Files.readString(p)).getAsJsonObject().getAsJsonArray("blocks")) {
                JsonObject o = e.getAsJsonObject();
                b.put(o.get("x").getAsInt() + " " + o.get("y").getAsInt() + " " + o.get("z").getAsInt(), o.get("name").getAsString());
            }
            int all = 0;
            Set<String> same = new HashSet<>();
            for (ClockPlan.Face f : new ClockPlan.Face[]{new ClockPlan.Face(18, 57, 0, 1, 0), new ClockPlan.Face(-18, 57, 0, -1, 0), new ClockPlan.Face(0, 57, 18, 0, 1), new ClockPlan.Face(0, 57, -18, 0, -1)}) {
                StringBuilder s = new StringBuilder();
                for (int[] q : ClockPlan.hands()) {
                    int[] c = f.cell(q[0], q[1], 0);
                    String n = b.get(c[0] + " " + c[1] + " " + c[2]);
                    if (n != null && (n.equals("N1F_Wood_Bluewood_Planks") || n.equals("Metal_Gold_Pipe_Large_Mouthpiece"))) {
                        all++;
                        s.append(q[0]).append(',').append(q[1]).append(' ');
                    }
                }
                same.add(s.toString());
                boolean free = true;   // nothing stands where the hands turn
                for (int r = -6; r <= 6; r++) for (int u = -6; u <= 6; u++) if (Math.hypot(r, u) <= 6.6) {
                    int[] c = f.cell(r, u, 1);
                    free &= !b.containsKey(c[0] + " " + c[1] + " " + c[2]);
                }
                check("nothing in the way of the hands at " + f, free);
            }
            check("the still hands: 12 blocks a face, all four the same: " + same, all == 48 && same.size() == 1);
        }
        check("words", ClockPlan.Mode.of("Real") == ClockPlan.Mode.REAL && ClockPlan.Mode.of("x") == null);
        System.out.println(bad == 0 ? "ALL GOOD" : bad + " FAILED");
        if (bad > 0) System.exit(1);
    }
}
