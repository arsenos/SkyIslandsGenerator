package com.skyislands.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.Page;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.command.system.CommandSender;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import javax.annotation.Nonnull;
import java.util.logging.Level;

/** Which menu is on the player's screen, and going from one menu to the next. */
public final class OpenPages {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();

    private OpenPages() {
    }

    /**
     * World thread: a button that stands for a command. Runs it in the player's name and closes the menu afterwards, unless
     * the command put another menu in its place (that one replaces this one by itself).
     *
     * <p>Never close a menu and open the next one in the same moment: the game answers the closing with "dismissed", the
     * server applies that answer to whatever menu is open by then, and the new menu stays on the screen with dead buttons.
     */
    public static void run(@Nonnull PlayerRef player, @Nonnull CommandSender sender, @Nonnull CustomUIPage page, @Nonnull String command) {
        try {
            CommandManager.get().handleCommand(sender, command).whenComplete((v, err) -> {
                try {
                    World w = player.getWorldUuid() == null ? null : Universe.get().getWorld(player.getWorldUuid());
                    if (w != null) w.execute(() -> close(player, page));   // after a page the command itself has queued
                } catch (RuntimeException ignored) {
                    // they left
                }
            });
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The menu couldn't run /" + command + " for " + player.getUsername());
            close(player, page);
        }
    }

    /** World thread: closes this page, but only while it's the one on the screen. */
    public static void close(@Nonnull PlayerRef player, @Nonnull CustomUIPage page) {
        if (!isOpen(player, page)) return;
        Ref<EntityStore> ref = player.getReference();
        Player p = ref.getStore().getComponent(ref, Player.getComponentType());
        p.getPageManager().setPage(ref, ref.getStore(), Page.None);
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
