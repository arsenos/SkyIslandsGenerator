package com.skyislands.music;

import javax.annotation.Nullable;

/** How loud a player hears our music, in percent (Pull #42). Pull #49: a slider from 0 to 100; 100 = as loud as it was made. Plain Java. */
public final class Loudness {

    public static final int LOWEST = 0, NORMAL = 100, HIGHEST = 100, STEP = 5;

    private Loudness() {
    }

    /** What is saved (null = never changed; before Pull #49 it went up to 150) as a step we have. */
    public static int of(@Nullable Integer saved) {
        if (saved == null) return NORMAL;
        return Math.clamp(Math.round(saved / (float) STEP) * (long) STEP, LOWEST, HIGHEST);
    }

    /** Where the slider stands (0 to 1) as a percent. */
    public static int slid(float at) {
        return Float.isNaN(at) ? NORMAL : of(Math.round(Math.clamp(at, 0f, 1f) * 100));
    }

    /** The place of the slider for this percent. */
    public static float slider(int percent) {
        return of(percent) / 100f;
    }

    /** The game's volume of a sound category is a plain factor by the time it is sent (1 = 0 dB). */
    static float volume(float normal, int percent) {
        return normal * of(percent) / 100f;
    }
}
