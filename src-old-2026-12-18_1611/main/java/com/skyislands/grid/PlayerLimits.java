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
 * Per-player island limits set by admins with /islandadmin limit. Players without an entry get
 * {@link SkyGrid#MAX_ISLANDS_PER_PLAYER}. Saved to player-limits.json next to islands.json.
 */
public final class PlayerLimits {

    private final Path file;
    private final Map<String, Integer> limits = new ConcurrentHashMap<>();

    public PlayerLimits(@Nonnull Path file) {
        this.file = file;
    }

    public void load() throws IOException {
        limits.clear();
        if (!Files.exists(file)) {
            return;
        }
        JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject obj = root.getAsJsonObject("limits");
        if (obj != null) {
            obj.entrySet().forEach(e -> limits.put(e.getKey(), e.getValue().getAsInt()));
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
        JsonObject root = new JsonObject();
        JsonObject obj = new JsonObject();
        limits.forEach(obj::addProperty);
        root.add("limits", obj);
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(root), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
