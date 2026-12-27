package com.skyislands.command;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.event.events.player.PlayerInputActionEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.SkyIslandsPlugin;
import com.skyislands.social.SocialConfig;
import com.skyislands.ui.OpenPages;

import javax.annotation.Nonnull;
import java.util.logging.Level;

/**
 * Pull #30: the I key opens the island menu, the same as typing /i (Sam: "Since the i hotkey does nothing in game we will assign
 * it to open /i"). The file {@code Server/InputActions/SkyIslands_Island_Menu.json} names the key; each player can change it in the game's
 * Controls settings. {@code menuKey} in social.json switches it off for the whole server.
 */
public final class MenuKey {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    /** The name of the file in Server/InputActions. */
    static final String ACTION = "SkyIslands_Island_Menu";

    private MenuKey() {
    }

    public static void install(@Nonnull SkyIslandsPlugin plugin, @Nonnull IslandService service) {
        try {
            plugin.getEventRegistry().register(PlayerInputActionEvent.Started.class, ACTION, event -> {
                Ref<EntityStore> ref = event.getPlayerRef();
                PlayerRef player = event.getPlayerRefComponent();
                if (ref == null || !ref.isValid() || player == null || !SocialConfig.get().menuKey) return;
                Player p = ref.getStore().getComponent(ref, Player.getComponentType());
                if (p == null) return;
                CustomUIPage open = p.getPageManager().getCustomPage();
                if (open instanceof IslandMenuPage) OpenPages.close(player, open);   // the same key again
                else if (open == null) IslandMenuPage.open(service, player, ref, ref.getStore(), player);   // Pull #49: straight to the menu, no command and no permission in between
                // another page is open: maybe an i typed in one of its text boxes, so nothing happens
            });
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The I key is off. The menu still opens with /i.");
        }
    }
}
