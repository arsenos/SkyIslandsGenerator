package com.skyislands.music;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Pull #43: whose turn it is, for one player: a song, a pause with the game's own music, then the next song. Plain Java. */
final class Turns {

    /** Before the first song in a new place: walking past the market doesn't start one. */
    static final long FIRST_WAIT = 4000;
    /** A song's last notes fade before the game's own music comes back. */
    static final long TAIL = 1500;

    private OurSongs.Place place;
    private OurSongs.Tune playing;
    /** The last one that started: the next one is another. */
    private OurSongs.Tune last;
    private long until;

    /** The song to hear now, or null for the game's own music. {@code list}: the songs of this place that are switched on. */
    @Nullable
    OurSongs.Tune now(@Nonnull OurSongs.Place where, @Nonnull List<OurSongs.Tune> list, long pause, long time) {
        if (where != place) {
            place = where;
            playing = null;
            until = time + FIRST_WAIT;
        }
        if (playing != null && (time >= until || !list.contains(playing))) {
            playing = null;
            until = time + pause;
        }
        if (playing != null) return playing;
        if (list.isEmpty()) {
            until = Math.min(until, time + FIRST_WAIT);   // one that's switched on starts soon
            return null;
        }
        if (time < until) return null;
        int at = last == null ? -1 : list.indexOf(last);
        playing = last = list.get(at >= 0 ? (at + 1) % list.size() : ThreadLocalRandom.current().nextInt(list.size()));
        until = time + playing.seconds() * 1000L + TAIL;
        return playing;
    }

    /** Something else played (a film, the island's own song): start again with a pause as short as in a new place. */
    void interrupted() {
        place = null;
        playing = null;
    }
}
