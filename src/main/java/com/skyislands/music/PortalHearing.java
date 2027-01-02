package com.skyislands.music;

/**
 * What a player hears near the World portal (Pull #60). Plain Java. Sam: on the grass before the stairs the big clock, the hum, and the seven isles that pulse with it
 * while the gate is closed; the island's music fades out on the way up; three blocks below the top of the stairs the spin and the portal's song, together. The song has
 * the clock in it, so who hears it doesn't hear the other one.
 */
public final class PortalHearing {

    public static final int AWAY = 0, CLOCK = 1, SONG = 2;
    /** In blocks from the swirl, along the ground. The grass before the stairs, where the old music is gone, and where the gate opens and the song starts (Samuel's two pictures, and 8 for the longer walkway). */
    static final double FOOT = 53, GONE = 37, TOP = 33.6;
    /** The locks open on the landing in the middle of the stairs: they need two seconds. */
    private static final double LOCKS = 41;
    /** Everybody further away than this: it closes. The circle of the goblins lies within it. */
    private static final double HOLDS = 37.5;
    /** Walking along an edge doesn't switch again and again. */
    static final double EDGE = 2.5;
    /** The clock has sixteen ticks, one a second. */
    public static final int TICKS = 16;
    public static final int SONG_SECONDS = 76;
    /** Seven isles pulse, one a tick, then one tick of rest. */
    private static final int ISLES = 7;
    /** Which of the nine chords sounds in each second of the song: the gate's sounds come in nine versions, so they are never out of tune. */
    private static final String CHORDS = "5256825825341034234173742256825825568258257733223322341034225682582558255552";
    /** For who doesn't hear the song: D major. */
    private static final int PLAIN = 5;

    private PortalHearing() {
    }

    /** Where a player is now. {@code before}: where they were. {@code blocks}: from the swirl, along the ground. {@code up}: their feet above the walkway. */
    public static int zone(int before, double blocks, double up) {
        double more = before == SONG ? EDGE : 0;
        if (blocks <= TOP + more && up >= -4 - more && up <= 40) return SONG;
        return blocks <= FOOT + (before != AWAY ? EDGE : 0) && up >= -30 && up <= 50 ? CLOCK : AWAY;
    }

    /** Close enough for the gate to open. */
    public static boolean opens(double blocks, double up) {
        return blocks <= TOP && up >= -4 && up <= 12;
    }

    /** Close enough for its locks. */
    public static boolean unlocks(double blocks, double up) {
        return blocks <= LOCKS && up >= -10 && up <= 12;
    }

    /** Who keeps it open: on the walkway, on the paths, on the island. */
    public static boolean holds(double blocks, double up) {
        return blocks <= HOLDS && up >= -12 && up <= 45;
    }

    /** How much of the other music is left here, in percent: all at the foot of the stairs, nothing near the top. */
    public static int left(int zone, double blocks) {
        if (zone == AWAY) return 100;
        return zone == SONG ? 0 : (int) Math.round(100 * Math.clamp((blocks - GONE) / (FOOT - 3 - GONE), 0, 1));
    }

    /** How far away the clock is heard: its files reach 22 blocks, the stairs are longer. Clear from the grass on. */
    public static double heard(double blocks) {
        return Math.clamp(9 + (blocks - TOP) * 4 / (FOOT - TOP), 3, 14);
    }

    /** The gate's hum is a loop in two halves of this many ticks, heard as far as the clock. */
    public static final int HUM = 6;

    /** Which half of the hum starts on this tick, 0 or 1, or -1: none does. */
    public static int hum(long tick) {
        return tick % HUM == 0 ? (int) (tick / HUM % 2) : -1;
    }

    /** The gate closes: how far away it is heard, in blocks, or 0: too far. Its file reaches 40. */
    public static double closing(double blocks) {
        return blocks > 85 ? 0 : Math.clamp(12 + (blocks - HOLDS) * 0.55, 12, 38);
    }

    /** Which isle pulses on this tick, 1 to 7, or 0: they rest. */
    public static int isle(int tick) {
        int i = tick % (ISLES + 1);
        return i < ISLES ? i + 1 : 0;
    }

    /** The chord in this second since the song started, or below 0: no song. */
    public static int chord(long second) {
        return second < 0 ? PLAIN : CHORDS.charAt((int) (second % SONG_SECONDS)) - '0';
    }
}
