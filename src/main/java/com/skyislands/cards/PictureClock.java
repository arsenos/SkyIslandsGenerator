package com.skyislands.cards;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

/**
 * Pull #60: which island's pictures are made next, by themselves. An island that is completely built and has none yet comes first;
 * then one where something was built since its pictures were made, at most once a day. Pictures from before Pull #60 count as none:
 * some were taken before the island stood there, and all left out what was built where nobody was at that moment.
 *
 * <p>Plain Java, tested outside the game (PictureClockTest).
 */
final class PictureClock {

    static final long DAY = 24 * 3_600_000L, RETRY = 3_600_000L;

    /** {@code ready}: completely built and not being deleted. {@code there}: its picture files exist. */
    record Island(String id, boolean ready, boolean there) {
    }

    private static final class Times {
        long drawn, changed, failed;
    }

    private final Map<String, Times> all = new HashMap<>();
    private boolean unsaved;

    /** Somebody changed a block there. */
    synchronized void changed(@Nonnull String id, long now) {
        Times t = all.computeIfAbsent(id, k -> new Times());
        if (t.changed <= t.drawn) unsaved = true;   // the first change since the pictures is enough to remember in the file
        t.changed = Math.max(t.changed, now);
    }

    /** Its pictures are saved; what was built after {@code started} may be missing on them. */
    synchronized void drawn(@Nonnull String id, long started) {
        Times t = all.computeIfAbsent(id, k -> new Times());
        t.drawn = started;
        t.failed = 0;
        unsaved = true;
    }

    /** It didn't work: not again for an hour. */
    synchronized void failed(@Nonnull String id, long now) {
        all.computeIfAbsent(id, k -> new Times()).failed = now;
    }

    synchronized void forget(@Nonnull String id) {
        if (all.remove(id) != null) unsaved = true;
    }

    /** The island to draw now, or null. */
    @Nullable
    synchronized String next(@Nonnull Collection<Island> islands, long now) {
        return islands.stream().filter(Island::ready).filter(i -> due(i, now))
                .min(Comparator.comparingLong((Island i) -> i.there() ? drawnAt(i.id()) : -1).thenComparing(Island::id))
                .map(Island::id).orElse(null);
    }

    private long drawnAt(String id) {
        Times t = all.get(id);
        return t == null ? 0 : t.drawn;
    }

    private boolean due(Island i, long now) {
        Times t = all.get(i.id());
        if (t == null) return true;
        if (t.failed > 0 && now - t.failed < RETRY) return false;
        return !i.there() || t.drawn == 0 || t.changed >= t.drawn && now - t.drawn >= DAY;
    }

    /** The lines for the file when something changed since the last time, else null. */
    @Nullable
    synchronized Properties save() {
        if (!unsaved) return null;
        unsaved = false;
        Properties p = new Properties();
        all.forEach((id, t) -> {
            if (t.drawn > 0 || t.changed > 0) p.setProperty(id, t.drawn + "," + t.changed);
        });
        return p;
    }

    /** The file couldn't be written: try again next time. */
    synchronized void unsaved() {
        unsaved = true;
    }

    /** A line that can't be read counts as an island without pictures. */
    synchronized void load(@Nonnull Properties p) {
        all.clear();
        for (String id : p.stringPropertyNames()) {
            try {
                String[] s = p.getProperty(id).split(",");
                Times t = new Times();
                t.drawn = Long.parseLong(s[0].trim());
                t.changed = Long.parseLong(s[1].trim());
                all.put(id, t);
            } catch (RuntimeException e) {
                // drawn again
            }
        }
    }
}
