package com.skyislands.cards;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pull #22: which pictures one player's game already has, and which still have to go there. Each new batch makes the
 * player's game put its UI pictures together again, so they go in small batches with a pause between them, each picture
 * once, and never more than a fixed amount until the player logs in again.
 *
 * <p>Plain Java on purpose, so it can be tested outside the game. Not thread safe: {@link PictureSender} uses one thread.
 */
final class PictureQueue {

    /** Pixels a player's game gets at most until the next login: about four islands with their five sides, or 60 faces. */
    static final int MAX_PIXELS = 1_000_000;
    /** Pull #35: all five sides of an island and a face go together, so the player's game rebuilds its pictures once. */
    static final int BATCH = 8;
    /** Pictures sent ahead stop here, so there is room left for the ones somebody really asks for. */
    static final int AHEAD_PIXELS = 600_000;
    static final long PAUSE_MS = 3_000L;

    record Picture(String hash, byte[] png, int pixels) {
    }

    private final Set<String> there = new HashSet<>();
    private final Map<String, Picture> waiting = new LinkedHashMap<>();
    private final Map<String, List<Runnable>> ready = new LinkedHashMap<>();
    private int pixels;
    private boolean urgent, asked;
    private long lastBatch = Long.MIN_VALUE / 2;

    boolean has(String hash) {
        return there.contains(hash);
    }

    /** Pull #35: somebody looks at an empty place on an open page right now, so what waits may go although a page is open. */
    void hurry() {
        if (!waiting.isEmpty()) urgent = true;
    }

    /** Pull #55: somebody waits for one of them, they aren't all sent just in case. */
    boolean asked() {
        return asked;
    }

    boolean urgent() {
        return urgent;
    }

    /** Pull #35: a picture nobody asked for yet, so it's there when somebody does. */
    void ahead(Picture p) {
        if (!there.contains(p.hash()) && !ready.containsKey(p.hash()) && pixels + p.pixels() <= AHEAD_PIXELS) {
            boolean was = asked;
            add(p, () -> { });
            asked = was;
        }
    }

    /** False when this player's game has had enough pictures; then {@code whenThere} is never called. */
    boolean add(Picture p, Runnable whenThere) {
        if (there.contains(p.hash())) {
            whenThere.run();
            return true;
        }
        if (!ready.containsKey(p.hash())) {
            if (pixels + p.pixels() > MAX_PIXELS) return false;
            pixels += p.pixels();
            waiting.put(p.hash(), p);
            ready.put(p.hash(), new ArrayList<>());
        }
        if (waiting.containsKey(p.hash())) asked = true;
        ready.get(p.hash()).add(whenThere);
        return true;
    }

    /** How long until the next batch may go, or -1 when nothing waits. */
    long delay(long now) {
        return waiting.isEmpty() ? -1 : Math.max(0, lastBatch + PAUSE_MS - now);
    }

    /** The next few pictures to send. */
    List<Picture> next(long now) {
        List<Picture> out = new ArrayList<>();
        for (Picture p : waiting.values()) {
            if (out.size() == BATCH) break;
            out.add(p);
        }
        for (Picture p : out) waiting.remove(p.hash());
        lastBatch = now;
        if (waiting.isEmpty()) urgent = asked = false;
        return out;
    }

    /** These have been sent and had time to arrive: who waited for them is told. */
    void arrived(List<Picture> batch) {
        for (Picture p : batch) {
            there.add(p.hash());
            List<Runnable> r = ready.remove(p.hash());
            if (r != null) r.forEach(Runnable::run);
        }
    }
}
