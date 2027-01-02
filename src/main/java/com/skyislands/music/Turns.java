package com.skyislands.music;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Whose turn it is, for one player: a song, some quiet, then the next song (Pull #43). Pull #49 (Sam): as Hytale's own player does it: in a random
 * order, never one of the last 4 again, and it fades in and out. The quiet is 15 seconds after the first song and 15 seconds longer after every
 * song, up to 5 minutes; it starts at 15 again each time the player joins or joins another island. Plain Java.
 */
final class Turns {

    /** Before the first song, and after a change of place: walking past the market doesn't start one. */
    static final long FIRST_WAIT = 4000;
    /** Songs fade in and out this long. A song is told to stop this much before its end, so its last seconds are the fade. */
    static final long FADE = 4000;
    static final long QUIET = 15_000, MOST_QUIET = 300_000;
    static final int NOT_AGAIN = 4;

    /** Something to play: {@code id} is its music container. */
    record Track(@Nonnull String id, int seconds) {
    }

    private final RandomGenerator dice;
    private final ArrayDeque<String> lately = new ArrayDeque<>();
    private Track playing;
    private long until = Long.MIN_VALUE;
    private long quiet = QUIET;
    /** Pull #57: back on the same island this soon is the same visit: its first song doesn't come again. */
    static final long SAME_VISIT = 60_000;
    private String here = "", before = "";
    private long leftAt;
    /** The first song of this island still has to come. */
    private boolean due;
    /** Pull #59: the player pressed Play now: this song plays to its end, wherever they go. */
    private boolean asked;

    Turns() {
        this(java.util.concurrent.ThreadLocalRandom.current());
    }

    Turns(@Nonnull RandomGenerator dice) {
        this.dice = dice;
    }

    /**
     * What to hear now, or null for quiet. {@code pool}: every song that may come. Pull #57 (Sam): {@code first} is the song an island starts with: it
     * plays at once and once per visit, then the pool goes on at random. {@code place}: the island's id, or "" away from islands.
     */
    @Nullable
    Track now(@Nonnull List<Track> pool, @Nullable Track first, @Nonnull String place, long time) {
        if (!place.equals(here)) {
            if (!place.isEmpty()) quiet = QUIET;   // Pull #49 fix (Sam): joining another island starts the rising gaps at 15 seconds again
            due = !place.isEmpty() && !(place.equals(before) && time - leftAt < SAME_VISIT);
            before = here;
            leftAt = time;
            here = place;
        }
        boolean atOnce = due && first != null && !asked;
        if (until == Long.MIN_VALUE) until = time + (atOnce ? 0 : FIRST_WAIT);
        if (playing != null && !asked && !playing.equals(first) && (atOnce || !pool.contains(playing))) {   // switched off, another place, or another first song: it fades away
            playing = null;
            until = time + (atOnce ? 0 : FADE + FIRST_WAIT);
        } else if (playing != null && time >= until) {
            playing = null;
            asked = false;
            until = time + quiet;
            quiet = Math.min(MOST_QUIET, quiet + QUIET);
        }
        if (playing != null) {
            if (atOnce) due = false;   // it was playing already
            return playing;
        }
        if (atOnce) {
            until = time;   // also during the quiet
        } else if (pool.isEmpty()) {
            until = Math.min(until, time + FIRST_WAIT);   // one that's switched on starts soon
            return null;
        } else if (due && !asked) {
            until = Math.min(until, time + FIRST_WAIT);   // arriving on an island: its music starts soon, the quiet from the last place doesn't carry over
        }
        if (time < until) return null;
        playing = atOnce ? first : pick(pool);
        due = false;
        started(time);
        return playing;
    }

    private void started(long time) {
        lately.remove(playing.id());
        lately.addLast(playing.id());
        while (lately.size() > NOT_AGAIN) lately.removeFirst();
        until = time + Math.max(FADE, playing.seconds() * 1000L - FADE);
    }

    /** Pull #59 (Sam): Play now: this song at once, once, also when it's off or on an island. One that plays already just goes on. */
    void ask(@Nonnull Track song, long time) {
        asked = true;
        if (song.equals(playing)) return;
        playing = song;
        started(time);
    }

    /** The song they asked for was switched off: the turns decide again. */
    void unask(@Nonnull String song) {
        if (playing != null && playing.id().equals(song)) asked = false;
    }

    /** Any song but the last 4; with fewer songs, any but the ones that played last. */
    private Track pick(List<Track> pool) {
        List<Track> left = new ArrayList<>(pool);
        int skip = Math.min(NOT_AGAIN, pool.size() - 1);
        for (var it = lately.descendingIterator(); it.hasNext() && skip > 0; ) {
            String id = it.next();
            if (left.removeIf(t -> t.id().equals(id))) skip--;
        }
        return left.get(dice.nextInt(left.size()));
    }

    /** The owner picked another first song: it starts now, also for who is there already. */
    void again() {
        due = true;
        asked = false;
        playing = null;
        lately.clear();
        until = Long.MIN_VALUE;
    }

    /** Something else played (a film, a song an admin tries out, mute): a new song after the short wait. The quiet keeps its length. */
    void interrupted() {
        asked = false;
        playing = null;
        until = Long.MIN_VALUE;
    }
}
