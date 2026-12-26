package com.skyislands.cards;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.entity.entities.player.hud.HudManager;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import javax.annotation.Nonnull;
import java.util.function.Consumer;
import java.util.logging.Level;

/** Pull #22: what the Island Card and the Character Card share: reaching the player's screen, borders, text sizes. */
final class CardHuds {

    private static final String FILES = "/Common/UI/Custom/Pages/SkyIslands/";

    private CardHuds() {
    }

    /** Any thread: does something with the player's screen on their world's thread. Nothing for a player who has left. */
    static void onScreen(@Nonnull PlayerRef p, @Nonnull Consumer<HudManager> work) {
        try {
            World world = Universe.get().getWorld(p.getWorldUuid());
            if (world == null) return;
            world.execute(() -> {
                try {
                    Ref<EntityStore> ref = p.getReference();
                    if (!p.isValid() || ref == null || !ref.isValid()) return;
                    Player player = ref.getStore().getComponent(ref, Player.getComponentType());
                    if (player != null) work.accept(player.getHudManager());
                } catch (RuntimeException | LinkageError e) {
                    Cards.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not draw a card");
                }
            });
        } catch (RuntimeException | LinkageError e) {
            Cards.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not reach a player's screen");
        }
    }

    /** Changes a card that is on screen, only if it's still that very card. */
    static void change(@Nonnull PlayerRef p, @Nonnull CustomUIHud card, @Nonnull Consumer<UICommandBuilder> what) {
        onScreen(p, hud -> {
            if (hud.getCustomHud(card.getKey()) != card) return;
            UICommandBuilder cmd = new UICommandBuilder();
            what.accept(cmd);
            card.update(false, cmd);
        });
    }


    static boolean has(String picture) {
        return CardHuds.class.getResource(FILES + picture) != null;
    }

    /** A plain edge in the look's color, for when a border's picture isn't in the mod's file. */
    static void edge(UICommandBuilder cmd, String edge, String color) {
        cmd.set(edge + ".Visible", true);
        cmd.setObject(edge + ".Background", new PatchStyle().setColor(Value.of(color)));
    }
}
