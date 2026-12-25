package com.skyislands.cards;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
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
import com.skyislands.social.Fr;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Pull #22, item 1: the Island Card on a player's screen, top left (the whole card for a while, then the small one).
 *
 * <p>Drawn with a HUD layer ({@link HudManager#addCustomHud}) of plain navy with a thin edge in the mood's colour. Pictures
 * from the card menu aren't shown yet: a picture a server makes while it runs can't be sent to the UI (only static
 * textures from the mod's own files work), so the picture is left out. The frames and the look's ornaments need artists'
 * files first (see the report).
 *
 * <p>{@link CardWatch} calls this from the cards' thread. Each call hops to the player's world thread, and does nothing
 * for a player who has left.
 */
final class CardScreen implements CardWatch.Screen {

    static final String KEY = "SkyIslandsCard";

    @Override
    public void big(String playerUuid, String plotId, CardStore.Card card) {
        show(playerUuid, card, true);
    }

    @Override
    public void small(String playerUuid, String plotId, CardStore.Card card) {
        show(playerUuid, card, false);
    }

    @Override
    public void hide(String playerUuid) {
        show(playerUuid, null, false);
    }

    /** card == null takes the card off. */
    private static void show(String playerUuid, @Nullable CardStore.Card card, boolean big) {
        try {
            PlayerRef p = Universe.get().getPlayer(UUID.fromString(playerUuid));
            if (p == null) return;
            World world = Universe.get().getWorld(p.getWorldUuid());
            if (world == null) return;
            world.execute(() -> apply(p, card, big));
        } catch (RuntimeException | LinkageError e) {
            Cards.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not draw an Island Card");
        }
    }

    private static void apply(PlayerRef p, @Nullable CardStore.Card card, boolean big) {
        if (!p.isValid()) return;
        Ref<EntityStore> ref = p.getReference();
        if (ref == null || !ref.isValid()) return;
        Store<EntityStore> store = ref.getStore();
        Player player = store.getComponent(ref, Player.getComponentType());
        if (player == null) return;
        HudManager hud = player.getHudManager();
        hud.removeCustomHud(p, KEY);
        if (card != null) hud.addCustomHud(p, new CardHud(p, card, big));
    }

    /** The card's layer: the .ui file, then the card's own text and colour. */
    static final class CardHud extends CustomUIHud {
        private final CardStore.Card card;
        private final boolean big;

        CardHud(@Nonnull PlayerRef player, @Nonnull CardStore.Card card, boolean big) {
            super(player, KEY, 10);
            this.card = card;
            this.big = big;
        }

        @Override
        protected void build(@Nonnull UICommandBuilder cmd) {
            cmd.append("Pages/SkyIslands/CardHud.ui");
            CardLook.Mood mood = card.mood == null ? CardLook.Mood.NONE : card.mood;
            PlayerRef reader = getPlayerRef();
            String hex = String.format("#%06X", mood.color);
            cmd.setObject("#CardEdge.Background", new PatchStyle().setColor(Value.of(hex)));
            // Pull #22 item 3: our own pixel-art frame (navy inside, mood band, gold line) and ornament; the colour above is the fallback.
            cmd.setObject("#CardBox.Background", new PatchStyle().setTexturePath(Value.of("Card" + (big ? "Big_" : "Small_") + mood.name() + ".png")).setBorder(Value.of(12)));
            cmd.setObject("#CardOrnament.Background", new PatchStyle().setTexturePath(Value.of("CardOrnament_" + mood.name() + ".png")));
            cmd.set("#CardTitle.Text", line(0));
            cmd.set("#CardTitle.Style.TextColor", hex);
            cmd.set("#CardMood.Text", Fr.text(reader, mood.label));
            cmd.set("#CardMood.Style.TextColor", hex);
            cmd.set("#CardStory.Visible", big);
            cmd.set("#CardRoles.Visible", big);
            if (big) {
                cmd.set("#CardStory.Text", line(1));
                String roles = line(2);
                cmd.set("#CardRoles.Text", roles.isEmpty() ? "" : Fr.text(reader, "Roles wanted") + ": " + roles);
            }
        }

        private String line(int i) {
            return i < card.lines.length && card.lines[i] != null ? card.lines[i] : "";
        }
    }
}
