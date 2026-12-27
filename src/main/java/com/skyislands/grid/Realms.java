package com.skyislands.grid;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.hypixel.hytale.logger.HytaleLogger;

import javax.annotation.Nonnull;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Level;

/**
 * Which sky world (realm) each island lives in. All islands that existed before the new world was
 * made are LEGACY (generated in the old sky worlds); every island created since belongs to CURRENT,
 * the fresh "SkyIslands" world. The starter lobby and the portal / hub islands are in every realm.
 * Stored in realms.json (plot id -> realm).
 */
public final class Realms {
    public static final String LEGACY = "";
    public static final String CURRENT = "v2";
    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final Map<String, String> BY_ID = new HashMap<>();
    private static Path file;

    private Realms() {
    }

    /** Loads realms.json; on the very first run every existing island is recorded as legacy. */
    public static synchronized void init(@Nonnull Path dataDir, @Nonnull Collection<IslandPlot> existing) {
        file = dataDir.resolve("realms.json");
        BY_ID.clear();
        try {
            if (Files.exists(file)) {
                Map<String, String> m = new Gson().fromJson(Files.readString(file, StandardCharsets.UTF_8),
                        new TypeToken<Map<String, String>>() { }.getType());
                if (m != null) BY_ID.putAll(m);
            } else {
                for (IslandPlot p : existing) BY_ID.put(p.id(), LEGACY);
                save();
                LOG.at(Level.INFO).log("[SkyIslands] Realms: " + BY_ID.size() + " existing island(s) kept in the old sky worlds");
            }
        } catch (IOException | RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read realms.json");
        }
    }

    @Nonnull
    public static synchronized String of(@Nonnull String plotId) {
        return BY_ID.getOrDefault(plotId, CURRENT);
    }

    /** True for islands that appear in every sky world (lobby, weekly portals, hub). By id: a player's island that became the lobby (Pull #58) stays in its own world. */
    public static boolean shared(@Nonnull IslandPlot p) {
        return p.id().equals(IslandRegistry.STARTER_ID) || p.id().startsWith("portal-") || p.id().startsWith("hub-");
    }

    /** True if this island is generated in / belongs to a world of this realm. */
    public static boolean in(@Nonnull IslandPlot p, @Nonnull String realm) {
        return shared(p) || of(p.id()).equals(realm);
    }

    /** Islands players see and own now (home, list, visit, limits): the current realm. */
    public static boolean current(@Nonnull IslandPlot p) {
        return in(p, CURRENT);
    }

    private static void save() {
        if (file == null) return;
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, new Gson().toJson(BY_ID), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not write realms.json");
        }
    }
}
