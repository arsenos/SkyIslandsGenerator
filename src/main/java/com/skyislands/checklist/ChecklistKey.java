package com.skyislands.checklist;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.event.events.player.PlayerInputActionEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.SkyIslandsPlugin;
import com.skyislands.protect.IslandProtection;

import java.nio.file.Path;
import java.util.logging.Level;

/**
 * Pull #24: a key that opens the Testing Checklist. Hytale lets a mod add keys: the file
 * {@code Server/InputActions/SkyIslands_Testing_Checklist.json} names the key (F10), the player's game shows it in its
 * Controls settings, where it can be changed, and the server hears about it with a {@link PlayerInputActionEvent}.
 *
 * <p>Every player's game gets the key, but it only does something for admins.
 */
final class ChecklistKey {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    /** The name of the file in Server/InputActions. */
    static final String ACTION = "SkyIslands_Testing_Checklist";

    private ChecklistKey() {
    }

    static void install(SkyIslandsPlugin plugin, Path dir, ChecklistData builtIn, CustomTests custom, ChecklistProgress progress) {
        try {
            plugin.getEventRegistry().register(PlayerInputActionEvent.Started.class, ACTION, event -> {
                Ref<EntityStore> ref = event.getPlayerRef();
                PlayerRef player = event.getPlayerRefComponent();
                if (ref == null || !ref.isValid() || player == null || !IslandProtection.isAdmin(player)) return;
                ChecklistPage.open(player, ref, ref.getStore(), dir, builtIn, custom, progress);
            });
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The Testing Checklist's key is off. /testlist still opens it.");
        }
    }
}
