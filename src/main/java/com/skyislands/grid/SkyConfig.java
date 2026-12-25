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
 *   "maxIslandsPerPlayer": 1,      // default limit (admins can change per player)
 *   "islandCreateCooldownSeconds": 600, // wait between island creations / after a delete (ops exempt)
 *   "bufferBlocksPerSide": 500,    // empty sky kept around every island
 *   "terrainV7SinceMillis": ...,   // filled in automatically: islands made after this get shore slopes
 *   "cavesV9SinceMillis": ...,     // filled in automatically: islands made after this get the batch 9 caves
 *   "cavePoolsSinceMillis": ...,   // filled in automatically: islands made after this get batch 11 cave pools
 *   "terrainV17SinceMillis": ...,  // filled in automatically: islands made after this get the Pull #17 shapes
 *   "terrainV18SinceMillis": ...,  // filled in automatically: islands made after this get the Pull #18 land options
 *   "terrainV19SinceMillis": ...,  // filled in automatically: islands made after this get the Pull #19 water and structures
 *   "terrainV21SinceMillis": ...,  // filled in automatically: islands made after this get the Pull #21 water and cave fixes
 *   "terrainV27SinceMillis": ...,  // filled in automatically: islands made after this get the Pull #27 towers, gears and veins
 *   "autoIslandOnFirstJoin": false, // true = new players get a random island right away (old behaviour)
 *   "operatorAllowlist": ["YourName"], // ops lockdown: only these players get full rights from the op sync
 *   "tiers": [                     // rank tiers; a player gets the highest tier whose permission
 *     {"name":"default","maxWidth":600,"maxIslands":3},   // "skyislands.tier.<name>" they hold.
 *     {"name":"tier2","maxWidth":1000,"maxIslands":4}     // The first entry is the default tier.
 *   ]   // If missing, the default tier takes maxPlayerIslandWidth / maxIslandsPerPlayer (migration).
 * }
 */
public final class SkyConfig {

    /** Seconds a player must wait between island creations (and after a deletion). Ops are exempt. */
    public static volatile int CREATE_COOLDOWN_SECONDS = 600;

    public static long createCooldownMillis() {
        return CREATE_COOLDOWN_SECONDS * 1000L;
    }

    /** Pull #21: the shorter wait when the last island was at most {@link #SMALL_ISLAND_WIDTH} blocks wide. */
    public static volatile int CREATE_COOLDOWN_SMALL_SECONDS = 300;
    public static final int SMALL_ISLAND_WIDTH = 600;

    /** The wait after making an island this wide. 0 = the width isn't known: the long wait. */
    public static long createCooldownMillis(int lastWidth) {
        boolean small = lastWidth > 0 && lastWidth <= SMALL_ISLAND_WIDTH;
        return small ? Math.min(CREATE_COOLDOWN_SMALL_SECONDS, CREATE_COOLDOWN_SECONDS) * 1000L : createCooldownMillis();
    }

    /**
     * Ops lockdown: if not empty, only these players (UUIDs or usernames, lower case) get full operator
     * rights from the plugin's op sync, even if someone else ends up on the server's op list.
     */
    public static volatile java.util.Set<String> OPERATOR_ALLOWLIST = java.util.Set.of();
    /** New players get a random island built on their first join (old behaviour) instead of starting in the lobby. */
    public static volatile boolean AUTO_ISLAND_ON_FIRST_JOIN = false;

    /** Bumped when a release must change a setting in existing config files once (6: public launch, 7: half buffer). */
    private static final int CONFIG_VERSION = 8;

    private SkyConfig() {}

    public static void load(@Nonnull Path file) throws IOException {
        JsonObject o = Files.exists(file)
                ? JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject()
                : new JsonObject();

        int maxWidth = clamp(get(o, "maxPlayerIslandWidth", SkyGrid.MAX_PLAYER_ISLAND_WIDTH),
                SkyGrid.MIN_ISLAND_WIDTH, SkyGrid.MAX_NEW_ISLAND_WIDTH);
        int rMin = clamp(get(o, "randomIslandWidthMin", SkyGrid.RANDOM_WIDTH_MIN), SkyGrid.MIN_ISLAND_WIDTH, maxWidth);
        int rMax = clamp(get(o, "randomIslandWidthMax", SkyGrid.RANDOM_WIDTH_MAX), rMin, maxWidth);
        int perPlayer = clamp(get(o, "maxIslandsPerPlayer", 1), 0, 1000);
        int cooldown = clamp(get(o, "islandCreateCooldownSeconds", 600), 0, 7 * 24 * 3600);
        CREATE_COOLDOWN_SECONDS = cooldown;
        int cooldownSmall = clamp(get(o, "islandCreateCooldownSmallSeconds", 300), 0, 7 * 24 * 3600);
        CREATE_COOLDOWN_SMALL_SECONDS = cooldownSmall;
        int buffer = clamp(get(o, "bufferBlocksPerSide", SkyGrid.BUFFER_BLOCKS_PER_SIDE), 20, 5000);
        // Top height of NEW islands. Sky left above = 319 - top; depth for the underside = top - 8.
        int elevMin = clamp(get(o, "elevationMin", IslandSettings.ELEVATION_MIN),
                IslandSettings.ELEVATION_HARD_MIN, IslandSettings.ELEVATION_HARD_MAX);
        int elevMax = clamp(get(o, "elevationMax", IslandSettings.ELEVATION_MAX), elevMin, IslandSettings.ELEVATION_HARD_MAX);
        int adminMax = clamp(get(o, "adminMaxWidth", SkyGrid.ADMIN_MAX_ISLAND_WIDTH), SkyGrid.MAX_NEW_ISLAND_WIDTH, SkyGrid.MAX_ISLAND_WIDTH);
        SkyGrid.ADMIN_MAX_ISLAND_WIDTH = adminMax;
        // V7 terrain (shore slopes) for islands created from the first start of this version on.
        java.util.Set<String> allow = new java.util.LinkedHashSet<>();
        if (o.has("operatorAllowlist") && o.get("operatorAllowlist").isJsonArray()) {
            for (com.google.gson.JsonElement e : o.getAsJsonArray("operatorAllowlist")) {
                String v = e.getAsString().trim().toLowerCase(java.util.Locale.ROOT);
                if (!v.isEmpty()) allow.add(v);
            }
        }
        OPERATOR_ALLOWLIST = java.util.Set.copyOf(allow);
        boolean autoIsland = o.has("autoIslandOnFirstJoin") && o.get("autoIslandOnFirstJoin").getAsBoolean();
        AUTO_ISLAND_ON_FIRST_JOIN = autoIsland;
        long v7Since = o.has("terrainV7SinceMillis") ? o.get("terrainV7SinceMillis").getAsLong() : System.currentTimeMillis();
        SkyGrid.TERRAIN_V7_SINCE_MILLIS = v7Since;
        long v9Caves = o.has("cavesV9SinceMillis") ? o.get("cavesV9SinceMillis").getAsLong() : System.currentTimeMillis();
        SkyGrid.CAVES_V9_SINCE_MILLIS = v9Caves;
        long poolsSince = o.has("cavePoolsSinceMillis") ? o.get("cavePoolsSinceMillis").getAsLong() : System.currentTimeMillis();
        SkyGrid.CAVE_POOLS_SINCE_MILLIS = poolsSince;
        long v17Since = o.has("terrainV17SinceMillis") ? o.get("terrainV17SinceMillis").getAsLong() : System.currentTimeMillis();
        SkyGrid.TERRAIN_V17_SINCE_MILLIS = v17Since;
        long v18Since = o.has("terrainV18SinceMillis") ? o.get("terrainV18SinceMillis").getAsLong() : System.currentTimeMillis();
        SkyGrid.TERRAIN_V18_SINCE_MILLIS = v18Since;
        long v19Since = o.has("terrainV19SinceMillis") ? o.get("terrainV19SinceMillis").getAsLong() : System.currentTimeMillis();
        SkyGrid.TERRAIN_V19_SINCE_MILLIS = v19Since;
        long v21Since = o.has("terrainV21SinceMillis") ? o.get("terrainV21SinceMillis").getAsLong() : System.currentTimeMillis();
        SkyGrid.TERRAIN_V21_SINCE_MILLIS = v21Since;
        long v27Since = o.has("terrainV27SinceMillis") ? o.get("terrainV27SinceMillis").getAsLong() : System.currentTimeMillis();
        SkyGrid.TERRAIN_V27_SINCE_MILLIS = v27Since;
        IslandSettings.ELEVATION_MIN = elevMin;
        IslandSettings.ELEVATION_MAX = elevMax;

        java.util.List<Tiers.Tier> tierList = readTiers(o, maxWidth, perPlayer);
        // Public launch (config version 6): base-rank players own 1 island. Applied once to an older
        // config.json; after that the value in the file is respected, so it can be raised again later.
        int version = o.has("configVersion") ? o.get("configVersion").getAsInt() : 0;
        if (version < 6) {
            Tiers.Tier base = tierList.get(0);
            tierList.set(0, new Tiers.Tier(base.name(), base.maxWidth(), 1));
        }
        // Batch 7 (config version 7): half the open sky kept between islands, applied once to an
        // older config.json. Existing islands don't move; new islands may be placed closer.
        if (version < 7) {
            buffer = Math.max(20, buffer / 2);
        }
        // Batch 11 (config version 8): the base rank is called Starter and makes islands up to 800 wide
        // (Sam, Dec 21). Applied once; after that the value in config.json is respected.
        if (version < 8) {
            Tiers.Tier base = tierList.get(0);
            String name = "default".equalsIgnoreCase(base.name()) ? "starter" : base.name();
            tierList.set(0, new Tiers.Tier(name, 800, base.maxIslands()));
        }
        maxWidth = tierList.get(0).maxWidth();
        perPlayer = tierList.get(0).maxIslands();
        rMin = clamp(rMin, SkyGrid.MIN_ISLAND_WIDTH, maxWidth);
        rMax = clamp(rMax, rMin, maxWidth);
        Tiers.set(tierList);

        SkyGrid.MAX_PLAYER_ISLAND_WIDTH = maxWidth;
        SkyGrid.RANDOM_WIDTH_MIN = rMin;
        SkyGrid.RANDOM_WIDTH_MAX = rMax;
        SkyGrid.MAX_ISLANDS_PER_PLAYER = perPlayer;
        SkyGrid.BUFFER_BLOCKS_PER_SIDE = buffer;

        // Write back so the file always lists every setting with its effective value.
        JsonObject out = new JsonObject();
        out.addProperty("configVersion", Math.max(version, CONFIG_VERSION));
        out.addProperty("randomIslandWidthMin", rMin);
        out.addProperty("randomIslandWidthMax", rMax);
        out.addProperty("maxPlayerIslandWidth", maxWidth);
        out.addProperty("maxIslandsPerPlayer", perPlayer);
        out.addProperty("bufferBlocksPerSide", buffer);
        out.addProperty("adminMaxWidth", adminMax);
        out.addProperty("elevationMin", elevMin);
        out.addProperty("elevationMax", elevMax);
        out.addProperty("islandCreateCooldownSeconds", cooldown);
        out.addProperty("islandCreateCooldownSmallSeconds", cooldownSmall);
        out.addProperty("terrainV7SinceMillis", v7Since);
        out.addProperty("cavesV9SinceMillis", v9Caves);
        out.addProperty("cavePoolsSinceMillis", poolsSince);
        out.addProperty("terrainV17SinceMillis", v17Since);
        out.addProperty("terrainV18SinceMillis", v18Since);
        out.addProperty("terrainV19SinceMillis", v19Since);
        out.addProperty("terrainV21SinceMillis", v21Since);
        out.addProperty("terrainV27SinceMillis", v27Since);
        out.addProperty("autoIslandOnFirstJoin", autoIsland);
        com.google.gson.JsonArray allowArr = new com.google.gson.JsonArray();
        allow.forEach(allowArr::add);
        out.add("operatorAllowlist", allowArr);
        com.google.gson.JsonArray arr = new com.google.gson.JsonArray();
        for (Tiers.Tier tier : tierList) {
            JsonObject jt = new JsonObject();
            jt.addProperty("name", tier.name());
            jt.addProperty("maxWidth", tier.maxWidth());
            jt.addProperty("maxIslands", tier.maxIslands());
            arr.add(jt);
        }
        out.add("tiers", arr);
        Files.createDirectories(file.getParent());
        Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(out), StandardCharsets.UTF_8);
    }

    private static java.util.List<Tiers.Tier> readTiers(JsonObject o, int legacyWidth, int legacyIslands) {
        java.util.List<Tiers.Tier> list = new java.util.ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        if (o.has("tiers") && o.get("tiers").isJsonArray()) {
            for (com.google.gson.JsonElement e : o.getAsJsonArray("tiers")) {
                if (!e.isJsonObject()) continue;
                JsonObject jt = e.getAsJsonObject();
                String name = jt.has("name") ? jt.get("name").getAsString().trim().toLowerCase(java.util.Locale.ROOT) : "";
                if (name.isEmpty() || !seen.add(name)) continue;
                list.add(new Tiers.Tier(name,
                        clamp(get(jt, "maxWidth", legacyWidth), SkyGrid.MIN_ISLAND_WIDTH, SkyGrid.MAX_NEW_ISLAND_WIDTH),
                        clamp(get(jt, "maxIslands", legacyIslands), 0, 1000)));
            }
        }
        if (list.isEmpty()) {
            // Migration: no tiers yet. The old single settings become the default tier.
            list.add(new Tiers.Tier("default", legacyWidth, legacyIslands));
            list.add(new Tiers.Tier("tier2", Math.max(legacyWidth, 650), 4));
            list.add(new Tiers.Tier("tier3", Math.max(legacyWidth, 800), 5));
            list.add(new Tiers.Tier("tier4", Math.max(legacyWidth, 1000), 8));
        } else if (!"default".equals(list.get(0).name()) && !"starter".equals(list.get(0).name())) {
            // the base rank is "starter" since batch 11 ("default" before)
            list.add(0, new Tiers.Tier("default", legacyWidth, legacyIslands));
        }
        return list;
    }

    private static int get(JsonObject o, String key, int fallback) {
        return o.has(key) ? o.get(key).getAsInt() : fallback;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}

