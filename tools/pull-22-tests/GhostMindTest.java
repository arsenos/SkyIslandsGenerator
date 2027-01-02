package com.skyislands.ghosts;

import java.util.List;

/** Job 103: the wild ghosts: only at night, shy, never far from home. */
public class GhostMindTest {
    static int bad;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) bad++;
    }

    static GhostMind ghost(GhostMind.Ghost g) {
        return new GhostMind(g, 100, 120, 100, 7);
    }

    static List<GhostMind.Seen> at(double x, double speed) {
        return List.of(new GhostMind.Seen(0, x, 120, 100, speed));
    }

    public static void main(String[] a) {
        GhostMind m = ghost(GhostMind.Ghost.TICK);
        for (int i = 0; i < 200; i++) m.step(0.05, false, List.of());
        check("not by day", m.mood == GhostMind.Mood.AWAY);
        double far = 0, fast = 0;
        for (int i = 0; i < 20_000; i++) {
            double x = m.x, z = m.z;
            m.step(0.05, true, List.of());
            far = Math.max(far, Math.hypot(m.x - 100, m.z - 100));
            fast = Math.max(fast, Math.hypot(m.x - x, m.z - z) / 0.05);
        }
        check("floats around its place, slowly: " + far, m.mood == GhostMind.Mood.FLOATS && far <= GhostMind.ROAMS + 0.01 && far > 3 && fast <= GhostMind.FLOATS_AT + 0.01);
        int met = 0;
        double near = 99;
        boolean looked = false;
        for (int i = 0; i < 600; i++) {
            if (m.step(0.05, true, at(112, 1)) == 0) met++;
            if (m.mood == GhostMind.Mood.LOOKS) looked = true;
            if (m.mood != GhostMind.Mood.AWAY) near = Math.min(near, Math.hypot(m.x - 112, m.z - 100));
        }
        check("comes to who stands still, looks and says hello once", met == 1 && looked && near > 4.5);
        check("then it goes, and is not back at once", m.mood == GhostMind.Mood.AWAY);
        for (int i = 0; i < 2000; i++) m.step(0.05, true, List.of());
        check("it comes back later", m.mood == GhostMind.Mood.FLOATS);
        m.step(0.05, true, at(108, 9));
        check("who runs frightens it", m.mood == GhostMind.Mood.AWAY);
        for (int i = 0; i < 400; i++) m.step(0.05, true, List.of());
        check("for a while", m.mood == GhostMind.Mood.AWAY);
        GhostMind d = ghost(GhostMind.Ghost.DONG), t = ghost(GhostMind.Ghost.TOCK);
        d.step(0.05, true, List.of());
        t.step(0.05, true, List.of());
        d.step(0.05, true, at(112, 4));
        t.step(0.05, true, at(112, 4));
        check("Dong is shier than Tock", d.mood == GhostMind.Mood.AWAY && t.mood != GhostMind.Mood.AWAY);
        d = ghost(GhostMind.Ghost.DONG);
        d.step(0.05, true, at(102, 0));
        check("never appears right in front of somebody", d.mood == GhostMind.Mood.AWAY);
        check("names", GhostMind.Ghost.of("tac") == GhostMind.Ghost.TOCK && GhostMind.Ghost.of("Dong") == GhostMind.Ghost.DONG && GhostMind.Ghost.of("x") == null);
        System.out.println(bad == 0 ? "ALL GOOD" : bad + " FAILED");
        if (bad > 0) System.exit(1);
    }
}
