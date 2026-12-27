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
 * song, up to 5 minutes; it starts at 15 again each time the player joins. Plain Java.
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

    Turns() {
        this(java.util.concurrent.ThreadLocalRandom.current());
    }

    Turns(@Nonnull RandomGenerator dice) {
        this.dice = dice;
    }

    /**
     * What to hear now, or null for quiet. {@code pool}: every song that may come. {@code atOnce}: the pool is the song somebody picked for this
     * island, so it doesn't wait when it's new here.
     */
    @Nullable
    Track now(@Nonnull List<Track> pool, boolean atOnce, long time) {
        if (until == Long.MIN_VALUE) until = time + (atOnce ? 0 : FIRST_WAIT);
        if (playing != null && !pool.contains(playing)) {   // switched off, another place, or another song picked: it fades away
            playing = null;
            until = time + (atOnce ? 0 : FADE + FIRST_WAIT);
        } else if (playing != null && time >= until) {
            playing = null;
            until = time + quiet;
            quiet = Math.min(MOST_QUIET, quiet + QUIET);
        }
        if (playing != null) return playing;
        if (atOnce && pool.size() == 1 && !pool.get(0).id().equals(lately.peekLast())) until = Math.min(until, time);   // Play was pressed during the quiet
        if (pool.isEmpty()) {
            until = Math.min(until, time + FIRST_WAIT);   // one that's switched on starts soon
            return null;
        }
        if (time < until) return null;
        playing = pick(pool);
        lately.remove(playing.id());
        lately.addLast(playing.id());
        while (lately.size() > NOT_AGAIN) lately.removeFirst();
        until = time + Math.max(FADE, playing.seconds() * 1000L - FADE);
        return playing;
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

    /** Pressed Play on this very song again, or on another: it starts from its beginning. */
    void again() {
        playing = null;
        lately.clear();
        until = Long.MIN_VALUE;
    }

    /** Something else played (a film, a song an admin tries out, mute): a new song after the short wait. The quiet keeps its length. */
    void interrupted() {
        playing = null;
        until = Long.MIN_VALUE;
    }
}
