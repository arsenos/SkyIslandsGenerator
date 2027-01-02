package com.skyislands.ghosts;

import javax.annotation.Nonnull;
import java.util.List;
import java.util.Random;

/**
 * What a wild ghost does (job 103, option C). Plain Java. It floats around its own place at night. Who walks slowly is met: it comes to five
 * blocks and looks at them for a while. Who runs, or flies past, frightens it: it fades away and comes back later.
 */
final class GhostMind {

    /** The three, and how shy they are: how fast a player may go and how far it sees them. */
    enum Ghost {
        TICK("Tick", "Tic", 5.2, 16), TOCK("Tock", "Tac", 5.2, 16), DONG("Dong", "Dong", 2.6, 20);

        final String english, french;
        /** Blocks a second: faster than this frightens it. */
        final double calm;
        final double sees;

        Ghost(String english, String french, double calm, double sees) {
            this.english = english;
            this.french = french;
            this.calm = calm;
            this.sees = sees;
        }

        static Ghost of(String text) {
            if (text != null) for (Ghost g : values()) if (g.name().equalsIgnoreCase(text.strip()) || g.french.equalsIgnoreCase(text.strip())) return g;
            return null;
        }
    }

    enum Mood { AWAY, FLOATS, COMES, LOOKS }

    /** A player: where, how fast (blocks a second), and a number to know them by. */
    record Seen(int who, double x, double y, double z, double speed) {
    }

    static final double ROAMS = 6, COMES_TO = 5, FLOATS_AT = 0.8, COMES_AT = 2, LOOKS_FOR = 8;
    /** Seconds away after a fright, and after a visit. */
    static final double FRIGHT = 45, GOODBYE = 90;

    final Ghost ghost;
    final double homeX, homeY, homeZ;
    double x, z, angle;
    Mood mood = Mood.AWAY;
    private final Random random;
    private double away, looked, toX, toZ, clock;

    GhostMind(@Nonnull Ghost ghost, double x, double y, double z, long seed) {
        this.ghost = ghost;
        this.homeX = this.x = this.toX = x;
        this.homeY = y;
        this.homeZ = this.z = this.toZ = z;
        this.random = new Random(seed);
    }

    /** One step. The number of the player it has met now, or -1. */
    int step(double dt, boolean night, @Nonnull List<Seen> players) {
        clock += dt;
        if (!night) {
            mood = Mood.AWAY;
            away = 0;
            return -1;
        }
        Seen near = null;
        double d = ghost.sees;
        for (Seen p : players) {
            double far = Math.hypot(p.x - x, p.z - z);
            if (far > ghost.sees || Math.abs(p.y - homeY) > 8) continue;
            if (p.speed > ghost.calm && mood != Mood.AWAY) {   // anybody running near it is enough
                mood = Mood.AWAY;
                away = FRIGHT;
                return -1;
            }
            if (far < d) {
                d = far;
                near = p;
            }
        }
        if (mood == Mood.AWAY) {
            away -= dt;
            if (away > 0 || near != null && d < 4) return -1;   // never right into somebody
            x = toX = homeX;
            z = toZ = homeZ;
            mood = Mood.FLOATS;
            looked = 0;
        }
        if (near == null) {
            looked = 0;
            mood = Mood.FLOATS;
            if (Math.hypot(toX - x, toZ - z) < 0.3) {
                double a = random.nextDouble() * 2 * Math.PI, r = ROAMS * Math.sqrt(random.nextDouble());
                toX = homeX + Math.cos(a) * r;
                toZ = homeZ + Math.sin(a) * r;
            }
            go(toX, toZ, FLOATS_AT * dt);
            return -1;
        }
        angle = Math.atan2(near.x - x, near.z - z);
        boolean reach = Math.hypot(near.x - homeX, near.z - homeZ) < ROAMS + ghost.sees;
        if (d > COMES_TO && reach && looked == 0) {
            mood = Mood.COMES;
            go(near.x, near.z, Math.min(d - COMES_TO + 0.01, COMES_AT * dt));
            return -1;
        }
        if (d > COMES_TO + 2) return -1;
        mood = Mood.LOOKS;
        boolean first = looked == 0;
        looked += dt;
        if (looked > LOOKS_FOR) {
            mood = Mood.AWAY;
            away = GOODBYE;
        }
        return first ? near.who : -1;
    }

    private void go(double tx, double tz, double step) {
        double dx = tx - x, dz = tz - z, d = Math.hypot(dx, dz);
        if (d < 1e-6) return;
        angle = Math.atan2(dx, dz);
        x += dx / d * Math.min(d, step);
        z += dz / d * Math.min(d, step);
    }

    /** It floats: added to its height. */
    double bob() {
        return 0.5 + 0.18 * Math.sin(clock * 2.1);
    }
}
