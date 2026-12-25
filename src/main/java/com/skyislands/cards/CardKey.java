package com.skyislands.cards;

import com.hypixel.hytale.server.core.event.events.player.PlayerInputActionEvent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;

import javax.annotation.Nonnull;
import java.util.logging.Level;

/**
 * Pull #29: a key that opens the island's card again, or makes it small. Sam wished for pointing at the small card with the
 * mouse, but a layer on the screen only takes drawing orders: Hytale has no mouse events for it. So it's a key of our own
 * (F9, {@code Server/InputActions/SkyIslands_Island_Card.json}); every player can change it in the game's Controls.
 */
final class CardKey {

    /** The name of the file in Server/InputActions. */
    static final String ACTION = "SkyIslands_Island_Card";

    private CardKey() {
    }

    static void install(@Nonnull JavaPlugin plugin) {
        try {
            plugin.getEventRegistry().register(PlayerInputActionEvent.Started.class, ACTION, event -> {
                PlayerRef player = event.getPlayerRefComponent();
                if (player != null) Cards.showAgain(player);
            });
        } catch (RuntimeException | LinkageError e) {
            Cards.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The Island Card's key is off. The button in the menu still works.");
        }
    }
}
