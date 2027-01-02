package com.skyislands.checklist;

import com.hypixel.hytale.logger.HytaleLogger;
import com.skyislands.SkyIslandsPlugin;

import java.io.IOException;
import java.nio.file.Path;
import java.util.logging.Level;

/**
 * Plugin setup for the Testing Checklist: loads the built-in tests, the tests added in the game and the ticks,
 * registers /testlist, and starts the error tail. A broken list only leaves the command out.
 */
public final class ChecklistService {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    static final String PROGRESS_FILE = "testing-checklist.json";

    private ChecklistService() {
    }

    public static void install(SkyIslandsPlugin plugin, com.skyislands.IslandService service) {
        DebugInfo.install(service);
        BugKey.install(plugin);   // also when the list below is broken: the page sends to the staff without it
        try {
            ErrorTail.install();
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The Testing Checklist can't read the log, so its reports show no errors.");
        }
        Path dir = plugin.getDataDirectory();
        ChecklistData builtIn;
        try {
            builtIn = ChecklistData.load();
        } catch (IOException | RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The Testing Checklist's test list could not be read, so /testlist is off.");
            return;
        }
        CustomTests custom = new CustomTests(dir.resolve(CustomTests.FILE), builtIn);
        try {
            custom.load();
        } catch (IOException | RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The tests added in the game could not be read; starting with none.");
        }
        ChecklistProgress progress = new ChecklistProgress(dir.resolve(PROGRESS_FILE));
        try {
            progress.load();
        } catch (IOException | RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The Testing Checklist's ticks could not be read; starting empty.");
        }
        try {
            com.skyislands.command.OwnCommands.register(plugin, () -> new ChecklistCommand(dir, builtIn, custom, progress));
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not register /testlist (another plugin may have it).");
        }
        ChecklistKey.install(plugin, dir, builtIn, custom, progress);
        BugReports.install(dir, custom);   // BUG-004: the bug menu's reports go in the group Bug Report
    }
}
