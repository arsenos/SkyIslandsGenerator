package com.skyislands.cards;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Pull #22: the picture of every player's avatar, as {@code avatars/<uuid>.png}. Fetched by itself the first time a player
 * without one is seen, and again when they ask. A saved picture is never deleted and only replaced by a good new one, so
 * it stays when the picture service is down (Sam's wish).
 *
 * <p>Plain Java on purpose (no server classes), so it can be tested outside the game. One picture at a time, on its own
 * thread.
 */
final class AvatarPictures {

    static final long UPDATE_WAIT_MS = 5 * 60_000L;

    private final Path dir;
    /** Waits for the internet; null = no picture. */
    private final Function<UUID, BufferedImage> source;
    private final long retryMs;
    /** Pull #29: true when the service answered, but has no look for this player. */
    volatile java.util.function.Predicate<UUID> unknown = id -> false;
    /** Pull #31: draws the player right here, or null. Used when they join, so a new look is on their card without asking. */
    volatile Function<UUID, BufferedImage> fresh = id -> null;
    private final Set<UUID> asked = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> updated = new ConcurrentHashMap<>();
    private final Map<UUID, Long> tried = new ConcurrentHashMap<>();
    /** Menus that show the plain figure and want to know when the picture is there. */
    private final Map<UUID, Runnable> waiting = new ConcurrentHashMap<>();
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "SkyIslands-Avatars");
        t.setDaemon(true);
        return t;
    });

    AvatarPictures(Path dir, Function<UUID, BufferedImage> source, long retryMs) {
        this.dir = dir;
        this.source = source;
        this.retryMs = retryMs;
    }

    void stop() {
        worker.shutdownNow();
    }

    /** This player's saved picture, or null when there never was one. */
    Path file(UUID player) {
        Path f = path(player);
        return Files.isRegularFile(f) ? f : null;
    }

    private Path path(UUID player) {
        return dir.resolve(player + ".png");
    }

    /** Everyone who is online now. Who left is forgotten, so the next join tries again when there is still no picture. */
    void online(Set<UUID> players) {
        asked.retainAll(players);
        waiting.keySet().retainAll(players);
        players.forEach(this::seen);
    }

    /** Runs this once, from a background thread, when this player's first picture has been saved. Only the last one asked for. */
    void whenSaved(UUID player, Runnable then) {
        waiting.put(player, then);
        if (file(player) != null) saved(player);
    }

    private void saved(UUID player) {
        Runnable then = waiting.remove(player);
        if (then != null) then.run();
    }

    /** A player is online. Fetches their picture if there is none yet; if that fails, once more later. Cheap to call often. */
    void seen(UUID player) {
        if (!asked.add(player)) return;
        if (file(player) != null) {
            try {
                worker.execute(() -> refresh(player));
            } catch (RejectedExecutionException ignored) {
                // the server is stopping
            }
            return;
        }
        long now = System.nanoTime();
        Long last = tried.put(player, now);
        // left and came back right away: the second try is still planned
        if (last != null && now - last < TimeUnit.MILLISECONDS.toNanos(Math.min(retryMs, 60_000L))) return;
        try {
            worker.execute(() -> {
                if (file(player) == null && !save(player, get(player))) {
                    worker.schedule(() -> {
                        if (file(player) == null) save(player, get(player));
                    }, retryMs, TimeUnit.MILLISECONDS);
                }
            });
        } catch (RejectedExecutionException ignored) {
            // the server is stopping
        }
    }

    /**
     * "Update my picture". {@code done} gets the answer in English, from a background thread, or at once when it's too
     * soon. Whatever happens, the picture that was saved stays until a good new one is there.
     */
    void update(UUID player, long now, Consumer<String> done) {
        Long last = updated.get(player);
        if (last != null && now - last < UPDATE_WAIT_MS) {
            long min = Math.max(1, (UPDATE_WAIT_MS - (now - last) + 59_999L) / 60_000L);
            done.accept("You can update your picture again in " + min + " min.");
            return;
        }
        updated.put(player, now);
        try {
            worker.execute(() -> done.accept(updateNow(player)));
        } catch (RejectedExecutionException e) {
            done.accept("The picture service didn't answer. Try again later.");
        }
    }

    private void refresh(UUID player) {
        try {
            BufferedImage img = fresh.apply(player);
            if (img != null && !Arrays.equals(Files.readAllBytes(path(player)), png(img))) save(player, img);
        } catch (IOException | RuntimeException e) {
            // the saved one stays
        }
    }

    private String updateNow(UUID player) {
        BufferedImage img = get(player);
        boolean had = file(player) != null;
        if (img == null && unknown.test(player)) return had ? "The picture service doesn't know your look right now. Your card keeps the picture it has."
                : "The picture service doesn't know your look yet, so your card shows the plain figure. Try again tomorrow.";
        if (img == null) return had ? "The picture service didn't answer. Your card keeps the picture it has." : "The picture service didn't answer. Try again later.";
        try {
            if (had && Arrays.equals(Files.readAllBytes(path(player)), png(img))) {
                return "The picture is still the same. Change your look first, then join again.";
            }
        } catch (IOException ignored) {
            // then it's written again
        }
        return save(player, img) ? "Your new picture is saved." : "The picture couldn't be saved. Tell the staff.";
    }

    private BufferedImage get(UUID player) {
        try {
            return source.apply(player);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private boolean save(UUID player, BufferedImage img) {
        if (img == null) return false;
        try {
            CardPictures.write(path(player), png(img));
            saved(player);
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    static byte[] png(BufferedImage img) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(img, "png", out)) throw new IOException("no PNG writer");
        return out.toByteArray();
    }
}
