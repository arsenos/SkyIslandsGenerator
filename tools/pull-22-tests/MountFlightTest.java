package com.skyislands.mounts;

import java.util.Map;
import static com.skyislands.mounts.MountSettings.Key.*;

/** Run: java com.skyislands.mounts.MountFlightTest. No test library, like the small tests in tools. */
public final class MountFlightTest {
    static int ok, bad;

    static void is(boolean b, String what) {
        if (b) ok++;
        else {
            bad++;
            System.out.println("FAIL " + what);
        }
    }

    static MountFlight fly(MountKind k, MountSettings s) {
        return new MountFlight(k, s, 0, 150, 0, 0);
    }

    static void run(MountFlight f, MountFlight.Keys k, double look, double seconds) {
        for (int i = 0; i < seconds * 20; i++) f.step(k, look, 0.05);
    }

    public static void main(String[] a) {
        for (MountKind m : MountKind.values()) {
            MountSettings s = new MountSettings();
            String n = m.english + ": ";
            for (MountSettings.Key k : MountSettings.Key.values()) is(s.why(m, k, MountSettings.normal(m, k)) == null, n + "start value of " + k.id + " is in its range, " + MountSettings.normal(m, k));
            var k = new MountFlight.Keys();
            var f = fly(m, s);
            k.forward = true;
            run(f, k, 0, 5);
            is(Math.abs(f.speed - m.cruise) < 1e-6, n + "W reaches cruise");
            is(f.x > m.cruise * 3.5 && Math.abs(f.z) < 1e-6, n + "flies straight ahead");
            k.boost = true;
            run(f, k, 0, 5);
            is(Math.abs(f.speed - m.boost) < 1e-6, n + "Shift reaches boost");
            k.boost = false;
            run(f, k, 0, 5);
            is(Math.abs(f.speed - m.cruise) < 1e-6, n + "back to cruise");
            k.forward = false;
            run(f, k, 0, 5);
            is(f.speed == 0 && Math.abs(f.y - 150) < 1e-6, n + "stops and hovers without a key");
            // up and down
            k.up = true;
            run(f, k, 0, 2);
            is(f.y > 153, n + "Space goes up");
            run(f, k, 0, 120);
            is(f.y <= s.get(m, ALTITUDE) + 1, n + "never over its highest place, " + f.y);
            k.up = false;
            k.down = true;
            double y = f.y;
            f.energy = m.stamina;
            run(f, k, 0, 2);
            is(f.y < y - 3, n + "Ctrl goes down");
            // turning
            f = fly(m, s);
            k = new MountFlight.Keys();
            k.forward = true;
            run(f, k, 0, 3);
            double before = f.yaw;
            f.step(k, Math.PI / 2, 0.05);
            is(f.yaw - before < Math.toRadians(m.turnDegrees) * 0.05, n + "never turns faster than its number");
            double t = 0;
            while (Math.abs(MountFlight.between(f.yaw, Math.PI / 2)) > 0.1 && t < 20) {
                f.step(k, Math.PI / 2, 0.05);
                t += 0.05;
            }
            is(t < 90 / m.turnDegrees + 2.5, n + "a quarter turn ends, " + t);
            run(f, k, Math.PI / 2, 3);
            is(Math.abs(MountFlight.between(f.yaw, Math.PI / 2)) < Math.toRadians(4), n + "and stays there, " + f.yaw);
            run(f, k, -Math.PI / 2 + 0.01 + 2 * Math.PI, 15);
            is(Math.abs(MountFlight.between(f.yaw, -Math.PI / 2)) < Math.toRadians(5), n + "turns across the back without going round");
            // drift
            f = fly(m, s);
            k = new MountFlight.Keys();
            k.forward = true;
            run(f, k, 0, 3);
            k.drift = k.right = true;
            double most = 0;
            for (int i = 0; i < 20; i++) {
                f.step(k, 0, 0.05);
                most = Math.max(most, Math.abs(MountFlight.between(f.way, f.yaw)));
            }
            is(f.drifting() && most > Math.toRadians(8), n + "Alt and a turn slides, " + Math.toDegrees(most));
            is(Math.abs(f.speed - m.cruise) < 1e-6, n + "a clean drift keeps its speed");
            double turned = f.yaw;
            var g = fly(m, s);
            var gk = new MountFlight.Keys();
            gk.forward = true;
            run(g, gk, 0, 3);
            run(g, gk, Math.PI / 2, 1);              // the same second with the mouse alone
            is(turned > g.yaw * 1.1, n + "a drift turns the nose further");
            k.drift = k.right = false;
            double at = f.yaw;
            run(f, k, at, 0.3);
            is(Math.abs(MountFlight.between(f.way, f.yaw)) < most, n + "lines up again");
            run(f, k, at, 0.3);
            is(Math.abs(MountFlight.between(f.way, f.yaw)) < Math.toRadians(4), n + "lined up within 0.6 s");
            k.drift = k.right = true;
            run(f, k, 0, 0.5);
            double v = f.speed;
            f.hit(1, 2, 3);
            is(f.x == 1 && f.y == 2 && f.z == 3 && Math.abs(f.speed - v * 0.75) < 1e-6 && !f.drifting(), n + "a wall ends the drift and takes a quarter");
            k = new MountFlight.Keys();
            k.drift = k.right = true;
            f = fly(m, s);
            run(f, k, 0, 1);
            is(!f.drifting(), n + "no drift on the spot");
            // sideways, and looking around while it stands still
            f = fly(m, s);
            k = new MountFlight.Keys();
            run(f, k, 2, 3);
            is(f.yaw == 0 && f.x == 0 && f.z == 0, n + "standing still it doesn't follow the look");
            k.right = true;
            run(f, k, 0, 3);
            is(f.z > m.cruise && Math.abs(f.x) < 0.01 && Math.abs(f.yaw) < 0.01, n + "D goes to the right and keeps its nose, " + f.z);
            k.right = false;
            run(f, k, 0, 2);
            is(f.side == 0, n + "and stops");
            f.step(k, 2, 0.05);
            k.forward = true;
            run(f, k, 2, 6);
            is(Math.abs(MountFlight.between(f.yaw, 2)) < 0.1, n + "W turns it to the look");
            is(s.get(m, ALTITUDE) == 318 && s.get(m, SCALE) == 4, n + "flies to the top, size 4");
            is(MountSounds.beat(m, 1) < MountSounds.beat(m, 0) && MountSounds.beat(m, 1) >= 450, n + "a quicker beat with speed");
            int first = MountZoom.first(m);
            is(first == MountZoom.clamp(first) && MountZoom.LEVELS[first] >= 13, n + "the first camera is far enough");
            // energy
            f = fly(m, s);
            k = new MountFlight.Keys();
            k.forward = true;
            run(f, k, 0, m.stamina + 1);
            is(f.tired() && f.energy == 0, n + "tired after its seconds");
            y = f.y;
            k.boost = k.up = true;
            run(f, k, 0, 2);
            is(f.speed <= m.cruise && f.y < y && f.y > y - 10, n + "tired: no boost, sinks softly, " + (y - f.y));
            k = new MountFlight.Keys();
            run(f, k, 0, 12);
            is(!f.tired(), n + "rest wakes it up");
            run(f, k, 0, 40);
            is(Math.abs(f.energy - m.stamina) < 1e-6, n + "never more than full");
            k.back = true;
            run(f, k, 0, 5);
            is(f.speed < 0 && f.speed > -m.cruise / 2, n + "S goes back slowly");
            is(Math.abs(f.bob()) <= s.get(m, BOB), n + "bob stays small");
            is(m.role().startsWith("SkyIslands_Mount_") && MountKind.of(m.english) == m && MountKind.of(m.id) == m, n + "found by id and name");
        }
        // the wheel, the wind, the free first mount
        is(MountZoom.wheel(0, 1) == 1 && MountZoom.wheel(8, 0) == 1 && MountZoom.wheel(0, 8) == -1 && MountZoom.wheel(5, 4) == -1, "the wheel, also round the end");
        is(MountZoom.wheel(0, 4) == 0 && MountZoom.wheel(3, 3) == 0, "a number key stays a number key");
        is(MountZoom.clamp(-1) == 0 && MountZoom.clamp(99) == MountZoom.LEVELS.length - 1, "never past the last level");
        is(MountSounds.wind(279) == 0 && MountSounds.wind(285) > 0 && MountSounds.wind(318) <= 1 && MountSounds.wind(318) > MountSounds.wind(290), "wind only up high");
        int small = 0;
        for (MountKind m : MountKind.values()) if (m.size() == MountKind.Size.SMALL) small++;
        is(small == 3, "three small ones to pick from");
        // settings
        MountSettings s = new MountSettings();
        MountKind bat = MountKind.PENDULUM_BAT;
        is(s.why(bat, CRUISE, 25) != null, "cruise over boost is refused");
        is(s.why(bat, CRUISE, Double.NaN) != null && s.why(bat, TURN, 9999) != null, "no number, too high");
        is(s.set(bat, BOOST, 25).before() == 19, "set tells the old number");
        is(s.set(bat, BOOST, 25) == null, "the same number is no change");
        s.set(bat, CRUISE, 22);
        MountSettings t = new MountSettings();
        is(t.load(s.toMap()).isEmpty() && t.get(bat, CRUISE) == 22 && t.get(bat, BOOST) == 25, "saved and read back");
        is(t.load(Map.of("dragon", Map.of("cruise", 3.0), "pendulum_bat", Map.of("nose", 1.0, "turn", 150.0))).size() == 2 && t.get(bat, TURN) == 150, "bad lines are named, good ones count");
        is(s.reset(bat).size() == 2 && s.get(bat, CRUISE) == 14 && s.toMap().isEmpty(), "reset");
        s.set(bat, TURN, 150);
        s.set(bat, TURN, 140);
        is(s.toMap().isEmpty(), "back by hand leaves nothing in the file");
        is(MountKind.of("dragon") == null && MountKind.of(null) == null, "unknown mount");
        // the drive feels the change at once
        MountFlight f = fly(bat, s);
        var k = new MountFlight.Keys();
        k.forward = true;
        run(f, k, 0, 3);
        s.set(bat, CRUISE, 10);
        run(f, k, 0, 3);
        is(Math.abs(f.speed - 10) < 1e-6, "a live change reaches a flying mount");
        System.out.println(ok + " checks pass, " + bad + " fail");
        if (bad > 0) System.exit(1);
    }
}
