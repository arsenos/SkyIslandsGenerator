package com.skyislands.cards;

import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.skyislands.social.Fr;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Pull #22, item 1: the Island Card on a player's screen, top left (the whole card for a while, then the small one), with
 * the border of its mood. {@link CardWatch} calls this from the cards' thread. The card's picture comes in a moment later,
 * when the player's game has it ({@link PictureSender}); until then, or when pictures are off, the card has none.
 */
final class CardScreen implements CardWatch.Screen {

    static final String KEY = "SkyIslandsCard";
    /** The picture is shown 96 wide: twice that is sharp on a big screen. */
    private static final int PICTURE_WIDTH = 192;

    @Override
    public void big(String playerUuid, String plotId, CardStore.Card card) {
        show(playerUuid, card, true, plotId);
    }

    @Override
    public void small(String playerUuid, String plotId, CardStore.Card card) {
        show(playerUuid, card, false, plotId);
    }

    @Override
    public void hide(String playerUuid) {
        show(playerUuid, null, false, null);
    }

    /** card == null takes the card off. */
    private static void show(String playerUuid, @Nullable CardStore.Card card, boolean big, @Nullable String plotId) {
        PlayerRef p;
        try {
            p = Universe.get().getPlayer(UUID.fromString(playerUuid));
        } catch (RuntimeException e) {
            Cards.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not draw an Island Card");
            return;
        }
        if (p == null) return;
        CardHuds.onScreen(p, hud -> {
            hud.removeCustomHud(p, KEY);
            if (card == null) return;
            CardHud layer = new CardHud(p, card, big);
            hud.addCustomHud(p, layer);
            if (!big || !Cards.pictures()) return;
            Runnable picture = () -> PictureSender.show(p, CardPictures.fileFor(plotId, card), PICTURE_WIDTH,
                    name -> CardHuds.change(p, layer, cmd -> layer.fill(cmd, name)));
            if (CardPictures.fileFor(plotId, card) != null) picture.run();
            else if (card.picture != CardStore.Picture.OWN) Cards.drawViews(plotId, Universe.get().getWorld(p.getWorldUuid()), picture);
        });
    }

    /** The card's layer: the .ui file, then the card's own border, text and colour. */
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
            String color = String.format("#%06X", mood.color), size = big ? "Big" : "Small";
            cmd.set("#" + size + ".Visible", true);
            CardHuds.border(cmd, "#" + size + mood.name(), "#" + size + "Edge", "Card" + size + "_" + mood.name() + ".png", color);
            cmd.set("#" + size + "Title.Text", line(0));
            cmd.set("#" + size + "Title.Style.TextColor", color);
            if (!big) return;
            for (String label : new String[]{"#PlainMood", "#PicMood"}) {
                cmd.set(label + ".Text", mood == CardLook.Mood.NONE ? "" : Fr.text(getPlayerRef(), mood.label));
                cmd.set(label + ".Style.TextColor", color);
            }
            fill(cmd, null);
        }

        /** The story and the roles, beside the picture with this name or without one. */
        void fill(UICommandBuilder cmd, @Nullable String picture) {
            String roles = line(2).isEmpty() ? "" : Fr.text(getPlayerRef(), "Roles wanted") + ": " + line(2);
            cmd.set("#Plain.Visible", picture == null);
            cmd.set("#Pictured.Visible", picture != null);
            if (picture == null) {
                CardHuds.text(cmd, "#PlainStory", line(1), 12, 376, 70);
                CardHuds.text(cmd, "#PlainRoles", roles, 12, 376, 35);
            } else {
                cmd.set("#CardPicture.Background", picture);
                CardHuds.text(cmd, "#PicStory", line(1), 11, 270, 92);
                CardHuds.text(cmd, "#PicRoles", roles, 11, 270, 31);
            }
        }

        private String line(int i) {
            return i < card.lines.length && card.lines[i] != null ? card.lines[i] : "";
        }
    }
}
