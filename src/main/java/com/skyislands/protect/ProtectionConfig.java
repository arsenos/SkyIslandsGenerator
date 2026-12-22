package com.skyislands.protect;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.logger.HytaleLogger;

import javax.annotation.Nonnull;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.logging.Level;

/**
 * Server-wide anti-grief switches, in protection.json in the plugin data folder (written with the
 * defaults on first start). Each feature can be turned off there without a rebuild.
 *
 * <p>Call {@link #load(Path)} once in setup; until then (or if the file is broken) the defaults apply.
 */
public final class ProtectionConfig {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** Permission that lets a non-admin player use Creative / the creator tools. Nobody has it by default. */
    public static final String CREATIVE_PERMISSION = "skyislands.creative";

    private static volatile ProtectionConfig instance = new ProtectionConfig();

    /** Players may only build inside claims they own/are trusted on (and partner strips); open sky is admin-only. */
    private boolean buildOnlyInClaims = true;
    /**
     * Creator tools that may be allowed later, one by one (tool item ids). Not enforced yet: the server's
     * tool API isn't confirmed. Today Creative itself is off for anyone without skyislands.creative.
     */
    private java.util.List<String> allowedCreatorTools = new java.util.ArrayList<>();
    /** Visitors can't hurt animals, pets, mounts or other creatures inside someone else's claim. */
    private boolean protectCreatures = true;
    /** Visitors are taken off creatures/mounts that stand inside someone else's claim. */
    private boolean protectMounts = true;
    /** Visitors in Creative inside someone else's claim are warned (and switched to Adventure, below). */
    private boolean creativeCheck = true;
    /** Switch such visitors to Adventure, if this server version allows it from a plugin. */
    private boolean forceAdventureForVisitors = true;
    /** Visitors can't empty buckets (water, lava, ...) inside someone else's claim. */
    private boolean blockBuckets = true;

    private ProtectionConfig() {
    }

    @Nonnull
    public static ProtectionConfig get() {
        return instance;
    }

    /** Reads protection.json (writes it with the defaults if missing). Errors are logged, defaults kept. */
    /** Folder of protection.json (batch 13: creative-kept.txt sits next to it). */
    static volatile Path dir;

    public static void load(@Nonnull Path file) {
        dir = file.getParent();
        ProtectionConfig c = new ProtectionConfig();
        try {
            if (Files.exists(file)) {
                JsonObject o = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                c.buildOnlyInClaims = boolOr(o, "buildOnlyInClaims", c.buildOnlyInClaims);
                if (o.has("allowedCreatorTools") && o.get("allowedCreatorTools").isJsonArray()) {
                    for (var e : o.getAsJsonArray("allowedCreatorTools")) c.allowedCreatorTools.add(e.getAsString());
                }
                c.protectCreatures = boolOr(o, "protectCreatures", c.protectCreatures);
                c.protectMounts = boolOr(o, "protectMounts", c.protectMounts);
                c.creativeCheck = boolOr(o, "creativeCheck", c.creativeCheck);
                c.forceAdventureForVisitors = boolOr(o, "forceAdventureForVisitors", c.forceAdventureForVisitors);
                c.blockBuckets = boolOr(o, "blockBuckets", c.blockBuckets);
            }
            instance = c;
            save(file, c); // adds any new keys with their defaults
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read " + file + "; using the default protection settings.");
        }
    }

    private static void save(Path file, ProtectionConfig c) {
        JsonObject o = new JsonObject();
        o.addProperty("buildOnlyInClaims", c.buildOnlyInClaims);
        com.google.gson.JsonArray tools = new com.google.gson.JsonArray();
        c.allowedCreatorTools.forEach(tools::add);
        o.add("allowedCreatorTools", tools);
        o.addProperty("protectCreatures", c.protectCreatures);
        o.addProperty("protectMounts", c.protectMounts);
        o.addProperty("creativeCheck", c.creativeCheck);
        o.addProperty("forceAdventureForVisitors", c.forceAdventureForVisitors);
        o.addProperty("blockBuckets", c.blockBuckets);
        String json = GSON.toJson(o);
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, json, StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save " + file);
        }
    }

    private static int intOr(JsonObject o, String key, int def) {
        try {
            return o.has(key) ? o.get(key).getAsInt() : def;
        } catch (RuntimeException e) {
            return def;
        }
    }

    private static boolean boolOr(JsonObject o, String key, boolean def) {
        try {
            return o.has(key) ? o.get(key).getAsBoolean() : def;
        } catch (RuntimeException e) {
            return def;
        }
    }

    public boolean buildOnlyInClaims() {
        return buildOnlyInClaims;
    }

    @Nonnull
    public java.util.List<String> allowedCreatorTools() {
        return java.util.List.copyOf(allowedCreatorTools);
    }

    public boolean protectCreatures() {
        return protectCreatures;
    }

    public boolean protectMounts() {
        return protectMounts;
    }

    public boolean creativeCheck() {
        return creativeCheck;
    }

    public boolean forceAdventureForVisitors() {
        return forceAdventureForVisitors;
    }

    public boolean blockBuckets() {
        return blockBuckets;
    }

    /** One line for logs / admin info. */
    @Nonnull
    public String describe() {
        return "buildOnlyInClaims=" + buildOnlyInClaims + ", allowedCreatorTools=" + allowedCreatorTools
                + ", protectCreatures=" + protectCreatures + ", protectMounts=" + protectMounts
                + ", creativeCheck=" + creativeCheck + ", forceAdventureForVisitors=" + forceAdventureForVisitors
                + ", blockBuckets=" + blockBuckets;
    }
}
