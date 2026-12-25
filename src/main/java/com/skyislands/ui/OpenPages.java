package com.skyislands.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import javax.annotation.Nonnull;

/** Pull #22: whether a menu is still the one on the player's screen. */
public final class OpenPages {

    private OpenPages() {
    }

    /**
     * World thread: true while this very page is open. Ask before an update that comes late (a payment, a picture): the
     * server counts every update of a page and waits for the player's game to confirm it. One sent to a page that is
     * closed is never confirmed, and then the buttons of the next menu don't answer.
     */
    public static boolean isOpen(@Nonnull PlayerRef player, @Nonnull CustomUIPage page) {
        try {
            Ref<EntityStore> ref = player.getReference();
            if (!player.isValid() || ref == null || !ref.isValid()) return false;
            Player p = ref.getStore().getComponent(ref, Player.getComponentType());
            return p != null && p.getPageManager().getCustomPage() == page;
        } catch (RuntimeException e) {
            return false;   // on their way to another world, or gone
        }
    }
}
