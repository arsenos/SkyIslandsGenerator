package com.skyislands.checklist;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.protect.IslandProtection;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Path;
import java.util.logging.Level;

/**
 * BUG-004: the bug reports in the Testing Checklist's group Bug Report. Opening the bug menu starts one, with what the game shows at that
 * moment ({@link DebugInfo}); sending it adds the words and the number of the staff's report ({@code moderation/Reports}).
 *
 * <p>An admin gets a new one each time. Another player has at most one that isn't sent: opening the menu again brings it up to date,
 * so nobody can fill the list by pressing a key.
 */
public final class BugReports {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static volatile Path dir;
    private static volatile CustomTests custom;

    private BugReports() {
    }

    static void install(@Nonnull Path dataDir, @Nonnull CustomTests tests) {
        dir = dataDir;
        custom = tests;
    }

    /** World thread, before the menu opens. The id of the report in the checklist, or null when it could not be made (the menu still works). */
    @Nullable
    public static String start(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        CustomTests tests = custom;
        if (tests == null) return null;
        try {
            ChecklistReport.Snapshot s = DebugInfo.take(player, ref, store);
            ChecklistData.Test t = tests.startBug(player.getUuid().toString(), player.getUsername(), !IslandProtection.isAdmin(player),
                    DebugInfo.heldItemId(ref, store), DebugInfo.place(player, store), ChecklistReport.lines(s), s.time);
            ChecklistReport.writeAdded(dir, t);
            return t.id;
        } catch (IOException | RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not start a bug report in the Testing Checklist");
            return null;
        }
    }

    /**
     * World thread: the staff's report {@code report} was sent. Without a started one ({@code /bug} and some words), it is made now.
     * Returns the id of the report in the checklist, or null.
     */
    @Nullable
    public static String sent(@Nonnull PlayerRef player, @Nullable String id, int report, @Nonnull String what, @Nonnull String expected, @Nonnull String again) {
        CustomTests tests = custom;
        if (tests == null) return null;
        try {
            ChecklistData.Test t = id == null ? null : tests.sentBug(id, report, what, expected, again);
            if (t == null) {   // none yet, or an admin deleted it meanwhile
                Ref<EntityStore> ref = player.getReference();
                String made = ref == null || !ref.isValid() ? null : start(player, ref, ref.getStore());
                t = made == null ? null : tests.sentBug(made, report, what, expected, again);
            }
            if (t == null) return null;
            ChecklistReport.writeAdded(dir, t);
            return t.id;
        } catch (IOException | RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not put bug report #" + report + " in the Testing Checklist");
            return null;
        }
    }
}
