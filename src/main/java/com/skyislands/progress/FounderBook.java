package com.skyislands.progress;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Draft 18 (Sam, job 83): who is a Founder. The first 50 players with 20 active hours get it free. Until all 50 places are gone nobody can buy it; after that it
 * is for sale, without a limit. Kept in founders.json, in the order they got it. Plain Java. Nothing here takes money: an admin adds somebody who paid.
 */
public final class FounderBook {

    public static final int FREE = 50, MINUTES = 20 * 60;
    /** What a Founder gets on top of the rank they have. Sam, Jan 2, 2027 (job 117): 400 blocks wider, so 1800 on the highest rank. A later pack can
     * add to it in {@code Founders.moreWidth}. */
    public static final int MORE_WIDTH = 400, MORE_ISLANDS = 1, MORE_STALLS = 1;

    public record Founder(String id, String name, boolean free, long since) {
    }

    public enum Answer { DONE, ALREADY, NOT_YET, FREE_PLACES_LEFT, FULL, NOT_SAVED }

    private static final class Saved {
        List<Founder> founders = new ArrayList<>();
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Path file;
    private final List<Founder> all = new ArrayList<>();
    private volatile java.util.Set<String> ids = java.util.Set.of();

    private FounderBook(Path file) {
        this.file = file;
    }

    /** A file that can't be read stops everything here: starting empty would give the 50 places away a second time. */
    public static FounderBook load(Path file) throws IOException {
        FounderBook b = new FounderBook(file);
        if (Files.exists(file)) {
            try {
                Saved s = GSON.fromJson(Files.readString(file), Saved.class);
                if (s == null || s.founders == null) throw new IOException("founders.json is empty");
                for (Founder f : s.founders) if (f != null && f.id != null) b.all.add(f);
            } catch (RuntimeException e) {
                throw new IOException("founders.json can't be read", e);
            }
        }
        b.index();
        return b;
    }

    private void index() {
        ids = all.stream().map(Founder::id).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    public boolean is(String id) {
        return ids.contains(id);
    }

    public synchronized List<Founder> all() {
        return List.copyOf(all);
    }

    public synchronized int freeLeft() {
        return Math.max(0, FREE - (int) all.stream().filter(Founder::free).count());
    }

    /** True once the 50 free places are gone. */
    public boolean forSale() {
        return freeLeft() == 0;
    }

    /** A free place, for a player with enough active minutes. */
    public synchronized Answer earn(String id, String name, int activeMinutes, long now) {
        if (is(id)) return Answer.ALREADY;
        if (activeMinutes < MINUTES) return Answer.NOT_YET;
        if (freeLeft() == 0) return Answer.FULL;
        return add(new Founder(id, name, true, now));
    }

    /** Somebody who paid. Refused while a free place is left. */
    public synchronized Answer bought(String id, String name, long now) {
        if (is(id)) return Answer.ALREADY;
        if (freeLeft() > 0) return Answer.FREE_PLACES_LEFT;
        return add(new Founder(id, name, false, now));
    }

    private Answer add(Founder f) {
        all.add(f);
        try {
            save();
        } catch (IOException e) {
            all.remove(f);
            return Answer.NOT_SAVED;   // asked again a minute later
        }
        index();
        return Answer.DONE;
    }

    private void save() throws IOException {
        Saved s = new Saved();
        s.founders = all;
        Path part = file.resolveSibling(file.getFileName() + ".part");
        Files.writeString(part, GSON.toJson(s));
        Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
    }
}
