package com.skyislands.wind;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Pull #60 (Sam, Dec 28): two layers of wind over the whole island world, without an end and without gaps. The top layer blows north and south,
 * the one below it east and west; every corridor is 100 wide, and the next one beside it blows the other way. Two rising winds, at the lobby and
 * at the market, lift a glider up to them. Plain Java: {@code WindTest} flies through it.
 */
final class WindField {

    /** The highest block is 319: the top layer is 270 to 319, the lower one 220 to 269. */
    static final int CEILING = 320, HIGH = 50, WIDE = 100;
    static final int TOP = CEILING - HIGH, LOW = TOP - HIGH;
    /** Near a border the push gets weaker and is gone on the line itself, so nobody shakes between two winds. */
    private static final double SOFT_SIDE = 8, SOFT_LAYER = 4;

    /** Blocks a second. {@code speed}: how fast the wind carries; {@code gain}: how much faster you get each second. */
    record Force(double speed, double gain, double lift, double rise) {
    }

    /** {@code x}, {@code z}: which way it blows, length 1. {@code share}: 1 in the middle, 0 on a border. {@code middle}: the height of the layer's middle. */
    record Wind(boolean top, int x, int z, double share, double middle) {
    }

    /** A column of rising air. */
    record Rising(double x, double ground, double z, double radius) {
        /** It carries a little into the lower layer. */
        static final double UP_TO = LOW + 10;

        /** 1 inside, less near its edge and its top, 0 outside. */
        double share(double px, double py, double pz) {
            if (py < ground - 4 || py > UP_TO) return 0;
            return Math.clamp((radius - Math.hypot(px - x, pz - z)) / 2, 0.0, 1.0) * Math.clamp((UP_TO - py) / 4, 0.0, 1.0);
        }
    }

    private WindField() {
    }

    /** The wind at a place, or null below and above the two layers. */
    @Nullable
    static Wind at(double x, double y, double z) {
        if (y < LOW || y >= CEILING) return null;
        boolean top = y >= TOP;
        double across = top ? x : z, in = across - WIDE * Math.floor(across / WIDE);
        boolean even = Math.floorMod((long) Math.floor(across / WIDE), 2L) == 0;
        double up = y - (top ? TOP : LOW), side = Math.min(in, WIDE - in) / SOFT_SIDE, layer = (top ? up : Math.min(up, HIGH - up)) / SOFT_LAYER;
        double share = Math.clamp(side, 0.0, 1.0) * Math.clamp(layer, 0.0, 1.0);
        // north is -z, east is +x: the first corridor of the top layer goes south to north, the first of the lower one west to east
        return top ? new Wind(true, 0, even ? -1 : 1, share, TOP + HIGH / 2.0) : new Wind(false, even ? 1 : -1, 0, share, LOW + HIGH / 2.0);
    }

    /** What to add to a glider's speed for the next {@code dt} seconds, {x, y, z}. {@code v}: how fast they go now. */
    @Nonnull
    static double[] push(@Nonnull Wind w, @Nonnull Force f, @Nonnull double[] v, double dt) {
        double along = v[0] * w.x + v[2] * w.z, most = f.gain * dt;
        double k = Math.clamp((f.speed - along) * 2 * dt, 0.0, most) * w.share;   // softly up to full speed, never a brake
        double lift = v[1] < 0 ? Math.min(-v[1] / 2, f.lift * dt) * w.share : 0;   // holds a level glide, a real dive still goes down
        return new double[]{w.x * k, lift, w.z * k};
    }

    /** The same inside a rising wind: up only. */
    static double lift(@Nonnull Rising r, @Nonnull Force f, double x, double y, double z, double vy, double dt) {
        return Math.clamp((f.rise - vy) * 3 * dt, 0.0, 20 * dt) * r.share(x, y, z);
    }

    /** "north", "south", "east" or "west". */
    @Nonnull
    static String way(@Nonnull Wind w) {
        return com.skyislands.util.Where.facing(w.x, w.z);
    }
}
