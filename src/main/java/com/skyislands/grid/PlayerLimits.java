package com.skyislands.grid;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.annotation.Nonnull;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-player island limits set by admins with /islandadmin limit, plus the time of each player's
 * last island creation / deletion (for the creation cooldown). Players without a limit entry get
 * {@link SkyGrid#MAX_ISLANDS_PER_PLAYER}. Saved to player-limits.json next to islands.json, so the
 * cooldown survives restarts.
 */
public final class PlayerLimits {

    private final Path file;
    private final Map<String, Integer> limits = new ConcurrentHashMap<>();
    /** uuid -> epoch millis of the last island creation or deletion. */
    private final Map<String, Long> lastAction = new ConcurrentHashMap<>();

    public PlayerLimits(@Nonnull Path file) {
        this.file = file;
    }

    public void load() throws IOException {
        limits.clear();
        lastAction.clear();
        if (!Files.exists(file)) {
            return;
        }
        JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject obj = root.getAsJsonObject("limits");
        if (obj != null) {
            obj.entrySet().forEach(e -> limits.put(e.getKey(), e.getValue().getAsInt()));
        }
        JsonObject cd = root.getAsJsonObject("lastIslandAction");
        if (cd != null) {
            cd.entrySet().forEach(e -> lastAction.put(e.getKey(), e.getValue().getAsLong()));
        }
    }

    public int limitFor(@Nonnull String uuid) {
        return limits.getOrDefault(uuid, SkyGrid.MAX_ISLANDS_PER_PLAYER);
    }

    public boolean hasCustomLimit(@Nonnull String uuid) {
        return limits.containsKey(uuid);
    }

    /** Sets a player's limit; a negative value resets them to the default. */
    public synchronized void setLimit(@Nonnull String uuid, int limit) throws IOException {
        if (limit < 0) {
            limits.remove(uuid);
        } else {
            limits.put(uuid, limit);
        }
        write();
    }

    /** Milliseconds left before this player may create another island (0 = may create now). */
    public long cooldownRemainingMillis(@Nonnull String uuid, long cooldownMillis) {
        Long last = lastAction.get(uuid);
        if (last == null || cooldownMillis <= 0) return 0;
        long left = last + cooldownMillis - System.currentTimeMillis();
        return Math.max(0, Math.min(left, cooldownMillis)); // clock moved back: never more than one cooldown
    }

    /** Starts the creation cooldown now (called on island creation and deletion). Saved right away. */
    public synchronized void markIslandAction(@Nonnull String uuid) {
        lastAction.put(uuid, System.currentTimeMillis());
        try {
            write();
        } catch (IOException ignored) {
            // kept in memory; saved with the next change
        }
    }

    /** Clears a player's cooldown (admin use). */
    public synchronized void clearCooldown(@Nonnull String uuid) throws IOException {
        if (lastAction.remove(uuid) != null) write();
    }

    private void write() throws IOException {
        // Drop cooldowns older than a day so the file doesn't grow forever.
        long cutoff = System.currentTimeMillis() - 24L * 3600_000L;
        lastAction.values().removeIf(t -> t < cutoff);
        JsonObject root = new JsonObject();
        JsonObject obj = new JsonObject();
        limits.forEach(obj::addProperty);
        root.add("limits", obj);
        JsonObject cd = new JsonObject();
        lastAction.forEach(cd::addProperty);
        root.add("lastIslandAction", cd);
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(root), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
