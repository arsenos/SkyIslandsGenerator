package com.skyislands.build;

/**
 * Pull #37: how much of the world's time the island builder may take right now. The world has a fixed time for each tick (33 ms at 30 a
 * second). With little else to do the builder gets {@link #MOST}; the busier the world, the smaller its slices; when the world can't
 * keep up it waits. It never waits longer than {@link #PATIENCE} in a row, or an island would never be finished on a full server.
 *
 * <p>Plain Java, used from the world thread only, so it's tested outside the game (PaceTest).
 */
public final class BuildPace {

    static final long MS = 1_000_000L;
    /** As it always was: 12 ms every 40 ms. */
    static final long MOST = 12 * MS, LEAST = 2 * MS;
    static final long PATIENCE = 2_000 * MS;

    private long ourTick = Long.MIN_VALUE, ours;
    private double busy = -1;
    private long waitingSince;
    // for the line in the log at the end
    private long samples, worst, waits;
    private double sum;

    /**
     * The time for the next slice, or 0 = wait.
     *
     * @param lastWork what the world's last tick took (nanoseconds of work, not of sleep), with our own slice in it
     * @param step     the time one tick may take
     * @param tick     the number of the tick we're in
     */
    public long next(long lastWork, long step, long tick, long now) {
        if (lastWork > 0) {
            samples++;
            sum += lastWork;
            worst = Math.max(worst, lastWork);
        }
        long others = Math.max(0, tick - ourTick <= 1 ? lastWork - ours : lastWork);
        busy = busy < 0 ? others : others > busy ? (busy + others) / 2 : busy * 0.8 + others * 0.2;   // quick to step back, slow to speed up again
        double free = step - busy;
        if (free < step * 0.1) {
            if (waitingSince == 0) waitingSince = now;
            if (now - waitingSince < PATIENCE) {
                waits++;
                return 0;
            }
            waitingSince = now;
            return LEAST;
        }
        waitingSince = 0;
        return Math.clamp((long) (free * 0.45), LEAST, MOST);
    }

    /** What the slice in this tick really took. */
    public void spent(long tick, long nanos) {
        ours = tick == ourTick ? ours + nanos : nanos;
        ourTick = tick;
    }

    /** How many pieces of land to ask for ahead: fewer while the world is busy. */
    public int ahead(int most, long step) {
        return busy > step * 0.5 ? Math.min(2, most) : most;
    }

    public String report() {
        return samples == 0 ? "" : String.format(java.util.Locale.ROOT, "the world's work per tick was %.1f ms on average, %.1f ms at worst; waited %d times for a busy world",
                sum / samples / MS, worst / (double) MS, waits);
    }
}
