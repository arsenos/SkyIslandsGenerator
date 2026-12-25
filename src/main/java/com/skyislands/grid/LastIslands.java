package com.skyislands.grid;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pull #21: the last island each player made (settings, seed and terrain version), for the "Use my last island" button of
 * the island creator. Kept in last-islands.json next to islands.json, so it still works after the island is deleted and
 * after a restart. One entry per player.
 */
public final class LastIslands {

    /** Everything needed to make the same island again. */
    public record Last(@Nonnull IslandSettings settings, long seed, long terrainMillis) {
        /** The island's code: the same as while it existed. */
        @Nonnull
        public String code() {
            return IslandCodes.of(seed);
        }
    }

    private static final Gson GSON = new GsonBuilder().create();

    private final Path file;
    private final Map<String, Last> byPlayer = new ConcurrentHashMap<>();

    public LastIslands(@Nonnull Path file) {
        this.file = file;
    }

    /** A broken file only costs the button its memory, so it never stops the server. */
    public void load() throws IOException {
        byPlayer.clear();
        if (!Files.exists(file)) return;
        JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        for (Map.Entry<String, JsonElement> e : root.entrySet()) {
            try {
                Last l = GSON.fromJson(e.getValue(), Last.class);
                if (l != null && l.settings() != null) byPlayer.put(e.getKey(), new Last(l.settings().normalized(), l.seed(), l.terrainMillis()));
            } catch (RuntimeException ignored) {
                // one unreadable entry: leave it out
            }
        }
    }

    /** Remembers an island that was just made. Islands from before the creator have no settings and are left out. */
    public synchronized void remember(@Nonnull IslandPlot plot) throws IOException {
        if (plot.settings() == null || plot.isStarter()) return;
        byPlayer.put(plot.ownerUuid(), new Last(plot.settings().normalized(), plot.seed(), plot.terrainMillis()));
        JsonObject root = new JsonObject();
        byPlayer.forEach((k, v) -> root.add(k, GSON.toJsonTree(v)));
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    @Nullable
    public Last of(@Nonnull String playerUuid) {
        return byPlayer.get(playerUuid);
    }
}
