package com.skyislands.grid;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.annotation.Nonnull;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Server-owner settings in config.json (plugin data folder). Created with defaults on first run;
 * edit it and restart the server to apply. Values outside sane bounds are clamped.
 *
 * {
 *   "randomIslandWidthMin": 300,   // size picked when a player doesn't give a width
 *   "randomIslandWidthMax": 700,
 *   "maxPlayerIslandWidth": 800,   // biggest width /island create accepts
 *   "maxIslandsPerPlayer": 3,      // default limit (admins can change per player)
 *   "bufferBlocksPerSide": 500     // empty sky kept around every island
 * }
 */
public final class SkyConfig {

    private SkyConfig() {}

    public static void load(@Nonnull Path file) throws IOException {
        JsonObject o = Files.exists(file)
                ? JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject()
                : new JsonObject();

        int maxWidth = clamp(get(o, "maxPlayerIslandWidth", SkyGrid.MAX_PLAYER_ISLAND_WIDTH),
                SkyGrid.MIN_ISLAND_WIDTH, SkyGrid.MAX_ISLAND_WIDTH);
        int rMin = clamp(get(o, "randomIslandWidthMin", SkyGrid.RANDOM_WIDTH_MIN), SkyGrid.MIN_ISLAND_WIDTH, maxWidth);
        int rMax = clamp(get(o, "randomIslandWidthMax", SkyGrid.RANDOM_WIDTH_MAX), rMin, maxWidth);
        int perPlayer = clamp(get(o, "maxIslandsPerPlayer", SkyGrid.MAX_ISLANDS_PER_PLAYER), 0, 1000);
        int buffer = clamp(get(o, "bufferBlocksPerSide", SkyGrid.BUFFER_BLOCKS_PER_SIDE), 20, 5000);

        SkyGrid.MAX_PLAYER_ISLAND_WIDTH = maxWidth;
        SkyGrid.RANDOM_WIDTH_MIN = rMin;
        SkyGrid.RANDOM_WIDTH_MAX = rMax;
        SkyGrid.MAX_ISLANDS_PER_PLAYER = perPlayer;
        SkyGrid.BUFFER_BLOCKS_PER_SIDE = buffer;

        // Write back so the file always lists every setting with its effective value.
        JsonObject out = new JsonObject();
        out.addProperty("randomIslandWidthMin", rMin);
        out.addProperty("randomIslandWidthMax", rMax);
        out.addProperty("maxPlayerIslandWidth", maxWidth);
        out.addProperty("maxIslandsPerPlayer", perPlayer);
        out.addProperty("bufferBlocksPerSide", buffer);
        Files.createDirectories(file.getParent());
        Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(out), StandardCharsets.UTF_8);
    }

    private static int get(JsonObject o, String key, int fallback) {
        return o.has(key) ? o.get(key).getAsInt() : fallback;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
