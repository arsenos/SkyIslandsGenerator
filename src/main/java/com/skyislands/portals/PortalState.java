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

    /** Set false to switch the whole system off (no world, gate or resets). */
    boolean enabled = true;
    /** Weekly reset day, e.g. "MONDAY". */
    String resetDay = "MONDAY";
    /** Weekly reset hour in UTC, 0-23. */
    int resetHourUtc = 0;
    // Older files also hold minDistance/maxDistance/minWidth/maxWidth (portal island placement). They are
    // ignored when read and dropped at the next save: there are no portal islands any more.

    // ------------------------------------------------------------------ live state

    /** Changes at every reset. 0 = nothing set up yet. */
    long weekIndex = 0;
    /** Epoch millis of the next weekly reset. */
    long nextResetMillis = 0;
    /** The sky world whose Starter Lobby holds the survival gate. */
    String hostWorld;
    List<Portal> portals = new ArrayList<>();
    /**
     * 0 = older file (two worlds, gates on portal islands); {@link #LAYOUT_LOBBY} = one survival world
     * whose gate stands on the Starter Lobby. An older file is converted once at startup.
     */
    int layout = 0;
    /** Old gate frames (the lobby shortcut to world B) still to be taken down; retried until done. */
    List<StaleGate> staleGates = new ArrayList<>();

    static final int LAYOUT_LOBBY = 2;

    static final class StaleGate {
        String world;            // lower-case sky world name
        int x, y, z;

        StaleGate() {
        }

        StaleGate(String world, int x, int y, int z) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    static final class Portal {
        String key;              // "A" (older files also have "B")
        String gateName;         // "Survival Gate"
        String survivalWorld;    // "SkyPortal_A"
        long seed;               // survival world seed for this week
        // Older layout only: the portal island and the gate on it. Always null / false now.
        String plotId;
        String biome;
        int x, y, z;
        boolean frameBuilt;
        // Survival world spawn (where players arrive) and the return portal next to it.
        boolean spawnKnown;
        double spawnX, spawnY, spawnZ;
        int returnX, returnY, returnZ;
        boolean returnBuilt;
        /** Pull #15 (item 7): 15 once the return gate is built at standing level beside the spawn (older ones sat on a roof). */
        int returnGateVersion;
        // First player into the survival world this week, and the gate on the Starter Lobby
        // (shortcutX/Y/Z, kept under its old name so older files load; it stands at all times now).
        boolean found;
        String finder;
        String finderUuid;
        long foundAtMillis;
        int shortcutX, shortcutY, shortcutZ;
        boolean shortcutBuilt;
        // Copies of the lobby gate in the other sky worlds (same coordinates; shortcutBuilt is for the
        // host world). Lower-case world names; may be null in older files. frameWorlds: older layout only.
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
                    s.portals.removeIf(java.util.Objects::isNull);
                    for (Portal p : s.portals) {
                        if (p.key == null) p.key = "?";
                        if (p.survivalWorld == null) p.survivalWorld = "B".equalsIgnoreCase(p.key)
                                ? PortalService.WORLD_B : PortalService.WORLD_A;
                    }
                    if (s.staleGates == null) s.staleGates = new ArrayList<>();
                    s.staleGates.removeIf(g -> g == null || g.world == null);
                    if (s.resetDay == null) s.resetDay = "MONDAY";
                    return s;
                }
            }
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read " + file
                    + "; the survival portal starts fresh (old file kept as portals.json.bad).");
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
