package com.skyislands.grid;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.annotation.Nonnull;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Saves and loads the island list as a readable JSON file in the plugin's data folder. */
public final class IslandStorage {

    private static final int FORMAT_VERSION = 1;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file;

    public IslandStorage(@Nonnull Path file) {
        this.file = file;
    }

    @Nonnull
    public Path file() {
        return file;
    }

    @Nonnull
    public List<IslandPlot> load() throws IOException {
        List<IslandPlot> result = new ArrayList<>();
        if (!Files.exists(file)) {
            return result;
        }
        JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        for (JsonElement el : root.getAsJsonArray("islands")) {
            JsonObject o = el.getAsJsonObject();
            Set<String> trusted = new HashSet<>();
            if (o.has("trustedPlayers")) {
                o.getAsJsonArray("trustedPlayers").forEach(t -> trusted.add(t.getAsString()));
            }
            // Pull #21: it was being deleted when the server stopped; IslandService.resumeDeletes finishes that
            if (o.has("deleting") && o.get("deleting").getAsBoolean()) IslandRegistry.DELETING.add(o.get("id").getAsString());
            result.add(new IslandPlot(
                    o.get("id").getAsString(),
                    o.get("ownerUuid").getAsString(),
                    str(o, "ownerName", ""),
                    o.get("originTileX").getAsInt(),
                    o.get("originTileZ").getAsInt(),
                    o.get("footprintTiles").getAsInt(),
                    o.get("islandWidth").getAsInt(),
                    o.get("topElevationY").getAsInt(),
                    o.has("seed") ? o.get("seed").getAsLong() : o.get("id").getAsString().hashCode(),
                    parse(IslandShapePreset.class, str(o, "shapePreset", null), IslandShapePreset.ROUND),
                    parse(CuratedBiome.class, str(o, "primaryBiome", null), CuratedBiome.EMERALD_FOREST),
                    parse(CuratedBiome.class, str(o, "secondaryBiome", null), null),
                    parse(HydrologyMode.class, str(o, "hydrologyMode", null), HydrologyMode.NONE),
                    trusted,
                    o.has("built") && o.get("built").getAsBoolean(),
                    o.has("createdAtMillis") ? o.get("createdAtMillis").getAsLong() : 0L,
                    readSettings(o),
                    o.has("offsetX") ? o.get("offsetX").getAsInt() : 0,
                    o.has("offsetZ") ? o.get("offsetZ").getAsInt() : 0
            ));
        }
        return result;
    }

    public synchronized void save(@Nonnull List<IslandPlot> plots) throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("formatVersion", FORMAT_VERSION);
        JsonArray arr = new JsonArray();
        for (IslandPlot p : plots) {
            JsonObject o = new JsonObject();
            o.addProperty("id", p.id());
            o.addProperty("ownerUuid", p.ownerUuid());
            o.addProperty("ownerName", p.ownerName());
            o.addProperty("originTileX", p.originTileX());
            o.addProperty("originTileZ", p.originTileZ());
            o.addProperty("footprintTiles", p.footprintTiles());
            o.addProperty("islandWidth", p.islandWidth());
            o.addProperty("topElevationY", p.topElevationY());
            o.addProperty("seed", p.seed());
            o.addProperty("shapePreset", p.shapePreset().name());
            o.addProperty("primaryBiome", p.primaryBiome().name());
            if (p.secondaryBiome() != null) {
                o.addProperty("secondaryBiome", p.secondaryBiome().name());
            }
            o.addProperty("hydrologyMode", p.hydrologyMode().name());
            JsonArray trusted = new JsonArray();
            p.trustedPlayers().forEach(trusted::add);
            o.add("trustedPlayers", trusted);
            o.addProperty("built", p.built());
            o.addProperty("createdAtMillis", p.createdAtMillis());
            if (!p.isStarter() && IslandRegistry.DELETING.contains(p.id())) o.addProperty("deleting", true);
            if (p.offsetX() != 0 || p.offsetZ() != 0) {
                o.addProperty("offsetX", p.offsetX());
                o.addProperty("offsetZ", p.offsetZ());
            }
            if (p.settings() != null) {
                o.add("settings", GSON.toJsonTree(p.settings()));
            }
            arr.add(o);
        }
        root.add("islands", arr);

        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, GSON.toJson(root), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private static IslandSettings readSettings(JsonObject o) {
        if (!o.has("settings") || !o.get("settings").isJsonObject()) {
            return null;
        }
        try {
            IslandSettings s = GSON.fromJson(o.get("settings"), IslandSettings.class);
            return s == null ? null : s.normalized();
        } catch (RuntimeException e) {
            return null; // unreadable settings: fall back to the classic look
        }
    }

    private static String str(JsonObject o, String key, String fallback) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : fallback;
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String value, E fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }
}
