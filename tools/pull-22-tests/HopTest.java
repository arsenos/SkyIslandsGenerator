package com.skyislands.ride;

import org.joml.Vector3d;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;

/** Pull #30: F on the platform of a balloon or a sky whale. Aiming at it, what is in the way, and the places to sit. */
public class HopTest {

    static int failures;
    /** Half the width of both platforms at the size they have on the server (scale 12): the whale's deck and the balloon's basket. */
    static final double WHALE = 16 * 12 / 64.0, BALLOON = 22 * 12 / 64.0;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    /** From the eyes towards a point: how far the platform is, or -1. */
    static double aim(Vector3d eye, Vector3d at, Vector3d middle, double yaw, double half) {
        Vector3d d = new Vector3d(at).sub(eye).normalize();
        return Hop.hit(eye.x, eye.y, eye.z, d.x, d.y, d.z, middle.x, middle.y, middle.z, yaw, half);
    }

    /** A point of the platform, turned the way the game (and RideService.seatPosition) turns a seat. */
    static Vector3d onIt(Vector3d middle, double yaw, double x, double y, double z) {
        return new Vector3d(x, y, z).rotateY(yaw).add(middle);
    }

    public static void main(String[] args) {
        Random r = new Random(30);
        Vector3d middle = new Vector3d(-1203.4, 171.25, 842.9);

        // from below and from the side
        for (double half : new double[]{WHALE, BALLOON}) {
            String who = half == WHALE ? "whale: " : "balloon: ";
            Vector3d under = new Vector3d(middle).add(0, -40, 0);
            double far = aim(under, middle, middle, 0.6, half);
            check(who + "seen from 40 blocks right below, " + Math.round(far * 10) / 10.0 + " blocks away", far > 36 && far < 40);
            check(who + "seen from the side and below", aim(new Vector3d(middle).add(25, -30, -12), middle, middle, 2.1, half) > 0);
            check(who + "seen from the side, at the same height", aim(new Vector3d(middle).add(6, 1.6, 0), middle, middle, 0.3, half) >= 0);
            check(who + "not when looking 10 blocks past it", aim(under, new Vector3d(middle).add(half + 10, 0, 0), middle, 0, half) < 0);
            check(who + "not when looking the other way", aim(under, new Vector3d(under).add(0, -5, 0), middle, 0, half) < 0);
            // on it
            Vector3d standing = onIt(middle, 0.8, 1, 1.6, -1);
            check(who + "standing on it, looking around: no", aim(standing, new Vector3d(standing).add(5, -0.2, 3), middle, 0.8, half) < 0
                    && aim(standing, new Vector3d(standing).add(0, 4, 1), middle, 0.8, half) < 0);
            check(who + "standing on it, looking at the floor: yes", aim(standing, new Vector3d(standing).add(0.5, -1.6, 0.5), middle, 0.8, half) >= 0);
            Vector3d head = onIt(middle, 0.8, 0.5, -0.7, 0.5);
            check(who + "with the head right under it, only looking up", aim(head, new Vector3d(head).add(2, 0.1, 0), middle, 0.8, half) < 0
                    && aim(head, new Vector3d(head).add(0.2, 1, 0), middle, 0.8, half) >= 0);
        }

        // every spot of a turned platform can be aimed at, and the answer is never farther than the spot
        int missed = 0, tooFar = 0;
        for (int i = 0; i < 20_000; i++) {
            double half = r.nextBoolean() ? WHALE : BALLOON, yaw = r.nextDouble() * 7 - 3.5;
            Vector3d spot = onIt(middle, yaw, (r.nextDouble() * 2 - 1) * half, 0, (r.nextDouble() * 2 - 1) * half);
            Vector3d eye = new Vector3d(middle).add(r.nextDouble() * 60 - 30, -4 - r.nextDouble() * 40, r.nextDouble() * 60 - 30);
            double far = aim(eye, spot, middle, yaw, half);
            if (far < 0) missed++;
            else if (far > eye.distance(spot) + 1e-6) tooFar++;
        }
        check("20000 looks at a spot of a turned platform all find it (" + missed + " missed, " + tooFar + " too far)", missed == 0 && tooFar == 0);

        // from the ground: the heights and distances of the real server, and a platform that has flown on a bit since the player's screen showed it
        missed = 0;
        int late = 0;
        for (int i = 0; i < 20_000; i++) {
            boolean whale = r.nextBoolean();
            double half = whale ? WHALE : BALLOON, yaw = r.nextDouble() * 7 - 3.5, side = r.nextDouble() * 7;
            double away = whale ? r.nextDouble() * 100 : r.nextDouble() * 120, up = whale ? 100 + r.nextDouble() * 90 : 34 + r.nextDouble() * 32;
            Vector3d eye = new Vector3d(middle).add(Math.cos(side) * away, -up, Math.sin(side) * away);
            if (aim(eye, middle, middle, yaw, half) < 0) missed++;
            double flown = (whale ? 15 : 20) * 0.15, way = r.nextDouble() * 7;
            if (aim(eye, new Vector3d(middle).add(Math.cos(way) * flown, 0, Math.sin(way) * flown), middle, yaw, half) < 0) late++;
        }
        check("20000 looks from the ground, up to 190 blocks high and 120 to the side, all find it (" + missed + " missed, " + late + " missed because it flew on)", missed == 0 && late == 0);

        // against a slow count along the look, in the platform's own turned space
        int wrong = 0, seen = 0;
        for (int i = 0; i < 3_000; i++) {
            double half = r.nextBoolean() ? WHALE : BALLOON, yaw = r.nextDouble() * 7 - 3.5;
            Vector3d eye = new Vector3d(middle).add(r.nextDouble() * 50 - 25, -5 - r.nextDouble() * 35, r.nextDouble() * 50 - 25);
            Vector3d at = onIt(middle, yaw, (r.nextDouble() * 2 - 1) * half * 2.5, 0, (r.nextDouble() * 2 - 1) * half * 2.5);
            Vector3d d = new Vector3d(at).sub(eye).normalize();
            double far = Hop.hit(eye.x, eye.y, eye.z, d.x, d.y, d.z, middle.x, middle.y, middle.z, yaw, half);
            double miss = 0.35 + 0.03 * eye.distance(middle), slow = -1;
            for (double t = 0; t < 90 && slow < 0; t += 0.01) {
                Vector3d p = new Vector3d(d).mul(t).add(eye).sub(middle).rotateY(-yaw);
                if (Math.abs(p.x) <= half + miss && Math.abs(p.z) <= half + miss && p.y >= -0.8 - miss && p.y <= 1.2 + miss) slow = t;
            }
            if (slow >= 0) seen++;
            if (slow >= 0 != far >= 0 ? !grazes(eye, d, middle, yaw, half, miss) : far >= 0 && Math.abs(far - slow) > 0.02) wrong++;
        }
        check("3000 looks give the same answer as counting along them (" + seen + " on the platform, " + wrong + " wrong)", wrong == 0 && seen > 500 && seen < 2_500);

        // what is in the way
        Vector3d eye = new Vector3d(-10.5, 100.6, 20.5);
        check("open sky: nothing in the way", Hop.clear(eye.x, eye.y, eye.z, 0, 1, 0, 40, (x, y, z) -> false));
        check("a block above the head is in the way", !Hop.clear(eye.x, eye.y, eye.z, 0, 1, 0, 40, (x, y, z) -> x == -11 && y == 103 && z == 20));
        check("a block next to the look isn't", Hop.clear(eye.x, eye.y, eye.z, 0, 1, 0, 40, (x, y, z) -> x == -10 && y == 103 && z == 20));
        check("a block behind the platform isn't", Hop.clear(eye.x, eye.y, eye.z, 0, 1, 0, 40, (x, y, z) -> y >= 141));
        check("the block around the eyes isn't", Hop.clear(eye.x, eye.y, eye.z, 0, 1, 0, 40, (x, y, z) -> x == -11 && y == 100 && z == 20));
        check("no distance, nothing in the way", Hop.clear(eye.x, eye.y, eye.z, 0, 1, 0, 0, (x, y, z) -> true));
        int skipped = 0, extra = 0;
        for (int i = 0; i < 2_000; i++) {
            Vector3d from = new Vector3d(r.nextDouble() * 40 - 20, r.nextDouble() * 40 - 20, r.nextDouble() * 40 - 20);
            Vector3d d = new Vector3d(r.nextGaussian(), r.nextGaussian(), r.nextGaussian()).normalize();
            double far = r.nextDouble() * 48;
            Set<String> asked = new HashSet<>(), crossed = new HashSet<>();
            Hop.clear(from.x, from.y, from.z, d.x, d.y, d.z, far, (x, y, z) -> !asked.add(x + "," + y + "," + z));
            for (double t = 0; t < far; t += 0.002) {
                Vector3d p = new Vector3d(d).mul(t).add(from);
                crossed.add((int) Math.floor(p.x) + "," + (int) Math.floor(p.y) + "," + (int) Math.floor(p.z));
            }
            crossed.remove((int) Math.floor(from.x) + "," + (int) Math.floor(from.y) + "," + (int) Math.floor(from.z));
            for (String c : crossed) if (!asked.contains(c)) skipped++;
            for (String c : asked) if (!crossed.contains(c)) extra++;
        }
        // the slow count can jump over the very corner of a block, so a few more than it saw are fine
        check("2000 lines of sight ask about every block they cross (" + skipped + " skipped, " + extra + " corners more)", skipped == 0 && extra < 400);

        // the places
        for (double half : new double[]{WHALE, BALLOON, 1.5}) {
            double close = 99, edge = 99;
            for (int i = 1; i <= Hop.SEATS; i++) {
                float[] s = Hop.seat(i, half);
                edge = Math.min(edge, half - Math.max(Math.abs(s[0]), Math.abs(s[1])));
                for (int j = 1; j < i; j++) {
                    float[] o = Hop.seat(j, half);
                    close = Math.min(close, Math.hypot(s[0] - o[0], s[1] - o[1]));
                }
            }
            check("platform " + 2 * half + " wide: " + Hop.SEATS + " places, " + Math.round(close * 100) / 100.0 + " apart, " + Math.round(edge * 100) / 100.0 + " from the edge",
                    close >= (half < 2 ? 0.45 : 1) && edge >= 0.49);
        }
        check("the first one sits in the middle", Hop.seat(1, WHALE)[0] == 0 && Hop.seat(1, WHALE)[1] == 0);
        check("a wrong number still gives a place", Hop.seat(0, WHALE).length == 2 && Hop.seat(99, WHALE).length == 2);

        System.out.println(failures == 0 ? "ALL OK" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }

    /** Does the look only touch a corner? Then the slow count (steps of 0.01) and the exact answer may differ. */
    static boolean grazes(Vector3d eye, Vector3d d, Vector3d middle, double yaw, double half, double miss) {
        double inside = 0;
        for (double t = 0; t < 90; t += 0.001) {
            Vector3d p = new Vector3d(d).mul(t).add(eye).sub(middle).rotateY(-yaw);
            if (Math.abs(p.x) <= half + miss + 0.01 && Math.abs(p.z) <= half + miss + 0.01 && p.y >= -0.81 - miss && p.y <= 1.21 + miss) inside += 0.001;
        }
        return inside < 0.05;
    }
}
