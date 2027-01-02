package com.skyislands.mounts;

/** How far the camera stands behind a mount. Plain Java: {@code MountCamera} sends it. */
public final class MountZoom {

    /** Blocks between the camera and the rider, from close to far. */
    static final double[] LEVELS = {4, 6, 8, 10, 13, 16, 20, 25, 31, 38};
    /** Two turns of the wheel this close together ask for the same slot twice: counted from the last one asked. */
    private static final int SLOTS = 9;

    private MountZoom() {
    }

    /** The first time: far enough that the whole mount, its pilot and the rider are in the picture. */
    static int first(MountKind k) {
        return switch (k.size()) {
            case SMALL -> 4;
            case MEDIUM -> 6;
            case BIG -> 7;
        };
    }

    static int clamp(int level) {
        return Math.max(0, Math.min(LEVELS.length - 1, level));
    }

    /**
     * The wheel moves the hotbar by one: the next slot is further away, the one before is closer, also round the end.
     * 0 for a number key that jumps further: that one stays a hotbar key.
     */
    static int wheel(int before, int asked) {
        int d = Math.floorMod(asked - before, SLOTS);
        return d == 1 ? 1 : d == SLOTS - 1 ? -1 : 0;
    }
}
