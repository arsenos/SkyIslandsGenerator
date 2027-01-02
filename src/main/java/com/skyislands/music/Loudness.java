package com.skyislands.music;

import javax.annotation.Nullable;

/**
 * How loud a player hears our music, in percent (Pull #42). Pull #49: a slider. Pull #59 (Sam: "music level is too low", "it plays louder in the trailer"):
 * 100 = as loud as the trailer (5 times louder than before), and up to 200. Plain Java.
 */
public final class Loudness {

    public static final int LOWEST = 0, NORMAL = 100, HIGHEST = 200, STEP = 5;

    private Loudness() {
    }

    /** What is saved (null = never changed) as a step we have. */
    public static int of(@Nullable Integer saved) {
        if (saved == null) return NORMAL;
        return Math.clamp(Math.round(saved / (float) STEP) * (long) STEP, LOWEST, HIGHEST);
    }

    /** Where the slider stands (0 to 1) as a percent. */
    public static int slid(float at) {
        return Float.isNaN(at) ? NORMAL : of(Math.round(Math.clamp(at, 0f, 1f) * HIGHEST));
    }

    /** The place of the slider for this percent. */
    public static float slider(int percent) {
        return of(percent) / (float) HIGHEST;
    }

    /**
     * The game's volume of a sound category is a plain factor by the time it is sent (1 = 0 dB; Hytale's files allow up to 10 dB, about 3). Our category stands
     * beside Hytale's in-game music, not below it: that one is at -14 dB.
     */
    static float volume(float normal, int percent) {
        return normal * Math.clamp(percent, LOWEST, HIGHEST) / 100f;   // Pull #60: also between the steps of the slider, for a fade
    }
}
