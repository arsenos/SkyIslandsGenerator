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

    /** Shows this border; a plain edge in the look's colour when the picture isn't in the mod's file. */
    static void border(UICommandBuilder cmd, String group, String edge, String file, String color) {
        if (CardHuds.class.getResource(FILES + file) != null) {
            cmd.set(group + ".Visible", true);
        } else {
            cmd.set(edge + ".Visible", true);
            cmd.setObject(edge + ".Background", new PatchStyle().setColor(Value.of(color)));
        }
    }

    /** Puts a text in the normal label, or in its small twin when it wouldn't fit. Line breaks go when even that is too small. */
    static void text(UICommandBuilder cmd, String label, String text, int size, int tiny, int width, int height) {
        boolean fits = TextFit.fits(text, size, width, height);
        if (!fits && !TextFit.fits(text, tiny, width, height)) text = text.replace('\n', ' ');
        String on = fits ? label : label + "Tiny";
        cmd.set(on + ".Text", text);
        cmd.set(on + ".Visible", !text.isEmpty());
    }
}
