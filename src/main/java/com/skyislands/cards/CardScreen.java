package com.skyislands.cards;

import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;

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
    /** The picture is shown 192 wide; the drawn ones are 320. */
    static final int PICTURE_WIDTH = 256;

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
            if (!big) return;
            CardArt.grow(part -> CardHuds.change(p, layer, cmd -> layer.grow(cmd, part)));
            if (!Cards.pictures()) return;
            Runnable picture = () -> PictureSender.show(p, CardPictures.fileFor(plotId, card), PICTURE_WIDTH,
                    name -> CardHuds.change(p, layer, cmd -> layer.pictured(cmd, name)));
            if (CardPictures.fileFor(plotId, card) != null) picture.run();
            else if (card.picture != CardStore.Picture.OWN) Cards.drawViews(plotId, Universe.get().getWorld(p.getWorldUuid()), picture);
        });
    }

    /** The card's layer: the .ui file, then the card's own border, text and colour. */
    static final class CardHud extends CustomUIHud {
        private final CardStore.Card card;
        private final boolean big;
        /** World thread: the picture's name once it's there, and whether the card has its full size. */
        private String picture;
        private boolean grown;

        CardHud(@Nonnull PlayerRef player, @Nonnull CardStore.Card card, boolean big) {
            super(player, KEY, 10);
            this.card = card;
            this.big = big;
        }

        @Override
        protected void build(@Nonnull UICommandBuilder cmd) {
            cmd.append(CardArt.file(true));
            if (big) {
                CardArt.draw(cmd, getPlayerRef(), "", card, true);
                CardArt.size(cmd, getPlayerRef(), "", card, true, CardArt.STEPS[0]);
                return;
            }
            CardLook.Mood mood = card.mood == null ? CardLook.Mood.NONE : card.mood;
            String color = String.format("#%06X", mood.color);
            cmd.set("#Small.Visible", true);
            if (CardHuds.has("CardSmall_" + mood.name() + ".png")) cmd.set("#Small" + mood.name() + ".Visible", true);
            else CardHuds.edge(cmd, "#SmallEdge", color);
            cmd.set("#SmallTitle.Text", line(0));
            cmd.set("#SmallTitle.Style.TextColor", color);
        }

        void grow(UICommandBuilder cmd, double part) {
            CardArt.size(cmd, getPlayerRef(), "", card, true, part);
            if (part < 1) return;
            grown = true;
            CardArt.fill(cmd, getPlayerRef(), "", card, true, picture);
        }

        void pictured(UICommandBuilder cmd, String name) {
            picture = name;
            if (grown) CardArt.fill(cmd, getPlayerRef(), "", card, true, name);
        }

        private String line(int i) {
            return i < card.lines.length && card.lines[i] != null ? card.lines[i] : "";
        }
    }
}
