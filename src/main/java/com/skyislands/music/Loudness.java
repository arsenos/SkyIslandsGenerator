package com.skyislands.music;

import javax.annotation.Nullable;

/** Pull #42: how loud a player hears the songs of islands, in steps of 25 percent. 100 = as before. Plain Java. */
public final class Loudness {

    public static final int LOWEST = 25, NORMAL = 100, HIGHEST = 150, STEP = 25;

    private Loudness() {
    }

    /** What is saved (null = never changed, or a number somebody typed in the file) as a step we have. */
    public static int of(@Nullable Integer saved) {
        if (saved == null) return NORMAL;
        return Math.clamp(Math.round(saved / (float) STEP) * (long) STEP, LOWEST, HIGHEST);
    }

    /** One step louder or quieter; stays where it is at the end. */
    public static int next(int percent, boolean louder) {
        return Math.clamp((long) of(percent) + (louder ? STEP : -STEP), LOWEST, HIGHEST);
    }

    /** The game's volume of a sound category is a plain factor by the time it is sent (1 = 0 dB). */
    static float volume(float normal, int percent) {
        return normal * of(percent) / 100f;
    }
}
