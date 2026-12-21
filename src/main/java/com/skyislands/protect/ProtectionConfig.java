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

    /** Default width of the no-build ring just outside each player island's claim. 0 turns it off. */
    public static final int NO_BUILD_RING = 16;

    private static volatile ProtectionConfig instance = new ProtectionConfig();

    /** Blocks outside a player island's claim where only admins may build. 0 = off. */
    private int noBuildRing = NO_BUILD_RING;
    /** If true, the island's own owner/trusted players may also build in its ring (not where two rings overlap). */
    private boolean ringMembersCanBuild = false;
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
    public static void load(@Nonnull Path file) {
        ProtectionConfig c = new ProtectionConfig();
        try {
            if (Files.exists(file)) {
                JsonObject o = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                c.noBuildRing = Math.max(0, Math.min(256, intOr(o, "noBuildRing", c.noBuildRing)));
                c.ringMembersCanBuild = boolOr(o, "ringMembersCanBuild", c.ringMembersCanBuild);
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
        o.addProperty("noBuildRing", c.noBuildRing);
        o.addProperty("ringMembersCanBuild", c.ringMembersCanBuild);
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

    public int noBuildRing() {
        return noBuildRing;
    }

    public boolean ringMembersCanBuild() {
        return ringMembersCanBuild;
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
        return "noBuildRing=" + noBuildRing + ", ringMembersCanBuild=" + ringMembersCanBuild
                + ", protectCreatures=" + protectCreatures + ", protectMounts=" + protectMounts
                + ", creativeCheck=" + creativeCheck + ", forceAdventureForVisitors=" + forceAdventureForVisitors
                + ", blockBuckets=" + blockBuckets;
    }
}
