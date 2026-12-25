package com.skyislands.checklist;

import com.hypixel.hytale.logger.HytaleLogger;
import com.skyislands.SkyIslandsPlugin;

import java.io.IOException;
import java.nio.file.Path;
import java.util.logging.Level;

/** Plugin setup for the Testing Checklist: loads the tests and the ticks, registers /testlist, starts the error tail. */
public final class ChecklistService {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    static final String PROGRESS_FILE = "testing-checklist.json";

    private ChecklistService() {
    }

    /** Plugin setup. A broken test list only leaves the command out; the rest of the mod starts as usual. */
    public static void install(SkyIslandsPlugin plugin) {
        ErrorTail.install();
        Path dir = plugin.getDataDirectory();
        ChecklistData data;
        try {
            data = ChecklistData.load();
        } catch (IOException | RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The Testing Checklist's test list could not be read, so /testlist is off.");
            return;
        }
        ChecklistProgress progress = new ChecklistProgress(dir.resolve(PROGRESS_FILE));
        try {
            progress.load();
        } catch (IOException | RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The Testing Checklist's ticks could not be read; starting empty.");
        }
        try {
            plugin.getCommandRegistry().registerCommand(new ChecklistCommand(dir, data, progress));
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not register /testlist (another plugin may have it).");
        }
    }
}
