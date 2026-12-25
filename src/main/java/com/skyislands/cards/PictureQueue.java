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

    /** Pixels a player's game gets at most until the next login: about 36 pictures of 192 x 144. */
    static final int MAX_PIXELS = 1_000_000;
    static final int BATCH = 4;
    static final long PAUSE_MS = 3_000L;

    record Picture(String hash, byte[] png, int pixels) {
    }

    private final Set<String> there = new HashSet<>();
    private final Map<String, Picture> waiting = new LinkedHashMap<>();
    private final Map<String, List<Runnable>> ready = new LinkedHashMap<>();
    private int pixels;
    private long lastBatch = Long.MIN_VALUE / 2;

    boolean has(String hash) {
        return there.contains(hash);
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
