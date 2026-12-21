package com.skyislands.portals;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hypixel.hytale.logger.HytaleLogger;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.DayOfWeek;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

/**
 * Everything the weekly portal system remembers, stored as portals.json in the plugin data folder.
 * Plain mutable classes so Gson can read and write them. Guarded by {@link PortalService}'s lock.
 */
final class PortalState {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();

    // ------------------------------------------------------------------ settings (editable in the file)

    /** Set false to switch the whole system off (no worlds, islands or resets). */
    boolean enabled = true;
    /** Weekly reset day, e.g. "MONDAY". */
    String resetDay = "MONDAY";
    /** Weekly reset hour in UTC, 0-23. */
    int resetHourUtc = 0;
    /** Portal islands are placed this far (blocks, centre to centre) from the nearest other island. */
    int minDistance = 1500;
    int maxDistance = 3000;
    /** Portal island width range (rounded to 10). */
    int minWidth = 60;
    int maxWidth = 120;

    // ------------------------------------------------------------------ live state

    /** Changes at every reset. 0 = nothing set up yet. */
    long weekIndex = 0;
    /** Epoch millis of the next weekly reset. */
    long nextResetMillis = 0;
    /** The sky world that holds the portal islands (and the Starter Lobby the shortcuts go on). */
    String hostWorld;
    List<Portal> portals = new ArrayList<>();

    static final class Portal {
        String key;              // "A" or "B"
        String gateName;         // "Western Gate"
        String survivalWorld;    // "SkyPortal_A"
        long seed;               // survival world seed for this week
        String plotId;           // portal island in the registry (owner "system")
        String biome;            // CuratedBiome name
        // Portal frame on the portal island: centre column x/z, floor y. Valid once frameBuilt.
        int x, y, z;
        boolean frameBuilt;
        // Survival world spawn (where players arrive) and the return portal next to it.
        boolean spawnKnown;
        double spawnX, spawnY, spawnZ;
        int returnX, returnY, returnZ;
        boolean returnBuilt;
        // First finder this week and the shortcut portal on the Starter Lobby.
        boolean found;
        String finder;
        String finderUuid;
        long foundAtMillis;
        int shortcutX, shortcutY, shortcutZ;
        boolean shortcutBuilt;
        // Copies of the gate / lobby shortcut in the other sky worlds (same coordinates; frameBuilt and
        // shortcutBuilt are for the host world). Lower-case world names; may be null in older files.
        java.util.Set<String> frameWorlds;
        java.util.Set<String> shortcutWorlds;

        boolean frameIn(@Nonnull String world) {
            return frameWorlds != null && frameWorlds.contains(world.toLowerCase(Locale.ROOT));
        }

        boolean shortcutIn(@Nonnull String world) {
            return shortcutWorlds != null && shortcutWorlds.contains(world.toLowerCase(Locale.ROOT));
        }
    }

    @Nullable
    Portal portal(@Nonnull String key) {
        for (Portal p : portals) {
            if (p.key.equalsIgnoreCase(key)) return p;
        }
        return null;
    }

    /** Next reset strictly after {@code nowMillis}, from resetDay/resetHourUtc. */
    long computeNextReset(long nowMillis) {
        DayOfWeek day;
        try {
            day = DayOfWeek.valueOf(resetDay.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException e) {
            day = DayOfWeek.MONDAY;
        }
        int hour = Math.clamp(resetHourUtc, 0, 23);
        ZonedDateTime now = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(nowMillis), ZoneOffset.UTC);
        ZonedDateTime t = now.truncatedTo(ChronoUnit.HOURS).withHour(hour).with(TemporalAdjusters.nextOrSame(day));
        if (!t.isAfter(now)) {
            t = t.plusWeeks(1);
        }
        return t.toInstant().toEpochMilli();
    }

    // ------------------------------------------------------------------ persistence

    @Nonnull
    static PortalState load(@Nonnull Path file) {
        try {
            if (Files.exists(file)) {
                PortalState s = new Gson().fromJson(Files.readString(file, StandardCharsets.UTF_8), PortalState.class);
                if (s != null) {
                    if (s.portals == null) s.portals = new ArrayList<>();
                    if (s.resetDay == null) s.resetDay = "MONDAY";
                    s.minWidth = Math.max(60, s.minWidth);
                    s.maxWidth = Math.max(s.minWidth, s.maxWidth);
                    s.minDistance = Math.max(500, s.minDistance);
                    s.maxDistance = Math.max(s.minDistance + 100, s.maxDistance);
                    return s;
                }
            }
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read " + file
                    + "; weekly portals start fresh (old file kept as portals.json.bad).");
            try {
                Files.copy(file, file.resolveSibling(file.getFileName() + ".bad"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                // nothing more to do
            }
        }
        return new PortalState();
    }

    void save(@Nonnull Path file) {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(this), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save " + file);
        }
    }
}
