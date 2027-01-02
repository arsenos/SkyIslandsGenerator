package com.skyislands.util;

import javax.annotation.Nonnull;

/**
 * Pull #31: how far something is and which way, for players: "3349 blocks, west". Players never see coordinates.
 * North is -Z, east is +X. The French is in lang/fr-messages.txt, also when it stands inside a longer line (Fr.part).
 */
public final class Where {

    /** Closer than this is just "very close". */
    public static final int CLOSE = 10;
    private static final String[] WAYS = {"north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west"};

    private Where() {
    }

    /** From here to there. */
    @Nonnull
    public static String of(double fromX, double fromZ, double x, double z) {
        long far = Math.round(Math.hypot(x - fromX, z - fromZ));
        return far < CLOSE ? "very close" : far + " blocks, " + WAYS[way(x - fromX, z - fromZ)];
    }

    /** The way something points, in words: "north-east". */
    @Nonnull
    public static String facing(double dx, double dz) {
        return WAYS[way(dx, dz)];
    }

    /** 0 = north, then clockwise to 7 = north-west: also the number of the arrow's picture. */
    public static int way(double dx, double dz) {
        double turn = Math.toDegrees(Math.atan2(dx, -dz));
        return (int) Math.round((turn < 0 ? turn + 360 : turn) / 45.0) % 8;
    }

    /** The number of the arrow to show (ClockArrow0 to 7), or -1 when it's too close for one. */
    public static int arrow(double fromX, double fromZ, double x, double z) {
        return Math.round(Math.hypot(x - fromX, z - fromZ)) < CLOSE ? -1 : way(x - fromX, z - fromZ);
    }
}
