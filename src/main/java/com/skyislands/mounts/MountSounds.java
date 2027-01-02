package com.skyislands.mounts;

/** When a mount's sounds play and how loud. Plain Java. The sounds themselves: tools/mount-sounds.py. */
final class MountSounds {

    /** The wind is 4 seconds long and fades in and out: each one starts as the one before fades. */
    static final long WIND_MS = 3_000L;
    static final double WIND_FROM = 280;

    private MountSounds() {
    }

    /** Milliseconds between two beats of its leading sound: each mount has its own pace, twice as quick at full speed. */
    static long beat(MountKind k, double speed) {
        double slow = switch (k) {
            case CLOCKSHEET_GHOST -> 1_500;
            case GEAR_ZOMBIE_BALLOON -> 1_700;
            case GHOST_PIRATE_BOAT -> 2_200;
            case PENDULUM_BAT -> 1_000;
            case TOY_TRAIN_WHALE -> 1_900;
            case CRYSTAL_COFFIN_KITE -> 2_000;
        };
        return Math.round(slow * (1 - 0.5 * Math.max(0, Math.min(1, speed))));
    }

    static double leadVolume(double speed) {
        return 0.45 + 0.35 * Math.max(0, Math.min(1, speed));
    }

    /** 0 under 280 blocks, then louder up to the top of the world. Only the riders hear it. */
    static double wind(double y) {
        return y < WIND_FROM ? 0 : Math.min(1, 0.35 + 0.65 * (y - WIND_FROM) / (318 - WIND_FROM));
    }
}
