package com.skyislands.checklist;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerInputActionEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.SkyIslandsPlugin;
import com.skyislands.moderation.ReportPage;

import java.util.logging.Level;

/**
 * BUG-004: the key that reports a bug (Ctrl+F8), the same as typing /bug. The file {@code Server/InputActions/SkyIslands_Bug_Report.json}
 * names the key; each player can change it in the game's Controls settings. It works over another menu too: that may be where the bug is.
 */
final class BugKey {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    /** The name of the file in Server/InputActions. */
    static final String ACTION = "SkyIslands_Bug_Report";

    private BugKey() {
    }

    static void install(SkyIslandsPlugin plugin) {
        try {
            plugin.getEventRegistry().register(PlayerInputActionEvent.Started.class, ACTION, event -> {
                Ref<EntityStore> ref = event.getPlayerRef();
                PlayerRef player = event.getPlayerRefComponent();
                if (ref == null || !ref.isValid() || player == null) return;
                Player p = ref.getStore().getComponent(ref, Player.getComponentType());
                if (p == null || p.getPageManager().getCustomPage() instanceof ReportPage) return;   // open already: what they typed stays
                ReportPage.openBug(player, ref, ref.getStore());
            });
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The bug report key is off. /bug still opens the page.");
        }
    }
}
