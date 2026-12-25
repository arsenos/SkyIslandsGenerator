package com.skyislands.cards;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.Entity;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.entity.entities.player.hud.HudManager;
import com.hypixel.hytale.server.core.event.events.player.PlayerInteractEvent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.ui.PatchStyle;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.social.Fr;

import javax.annotation.Nonnull;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Pull #22, item 2: the Character Card of a player, top right, when another player right-clicks them ({@code Use}).
 * Text only and read only. Shown for {@link #SHOW_MS}, then taken away; a newer card replaces it. Nothing is cancelled,
 * so the click still does what it did before. A player with no character card shows nothing.
 *
 * <p>Whether a click on a player arrives as {@code Use} (and not only as an attack, which is {@code Primary}) is not
 * confirmed in game: the report says what to try. Left-click attacks are not used.
 */
final class CharacterCard {

    static final String KEY = "SkyIslandsCharacter";
    static final long SHOW_MS = 10_000L;
    /** The viewer's latest card: a hide only takes away the card it was started for. */
    private static final Map<UUID, Long> SHOWN = new ConcurrentHashMap<>();
    private static final java.util.concurrent.atomic.AtomicLong COUNTER = new java.util.concurrent.atomic.AtomicLong();

    private CharacterCard() {
    }

    /** Called from {@link Cards#install} when the cards are on. Never throws. */
    static void install(@Nonnull JavaPlugin plugin) {
        try {
            plugin.getEventRegistry().registerGlobal(PlayerInteractEvent.class, CharacterCard::onInteract);
        } catch (RuntimeException | LinkageError e) {
            Cards.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Character Cards: the click on a player is not hooked; no card shows.");
        }
    }

    /** Runs on the clicking player's world thread. Does not cancel the event. */
    static void onInteract(PlayerInteractEvent e) {
        try {
            if (e.getActionType() != InteractionType.Use) return;
            if (!(e.getTargetEntity() instanceof Player target)) return;
            Player viewer = e.getPlayer();
            PlayerRef viewerRef = viewer.getPlayerRef();
            PlayerRef targetRef = target.getPlayerRef();
            if (viewerRef == null || targetRef == null || viewerRef.getUuid().equals(targetRef.getUuid())) return;
            CardStore.Card card = Cards.character(targetRef);
            if (card == null) return;   // nobody is forced to have a card
            long token = COUNTER.incrementAndGet();
            SHOWN.put(viewerRef.getUuid(), token);
            HudManager hud = viewer.getHudManager();
            hud.removeCustomHud(viewerRef, KEY);
            hud.addCustomHud(viewerRef, new CharHud(viewerRef, card));
            CompletableFuture.delayedExecutor(SHOW_MS, TimeUnit.MILLISECONDS).execute(() -> hide(viewerRef, token));
        } catch (RuntimeException | LinkageError ex) {
            Cards.LOG.at(Level.FINE).withCause(ex).log("[SkyIslands] Could not show a Character Card");
        }
    }

    /** Any thread: takes the card away on the viewer's world thread, unless a newer one is up. */
    private static void hide(PlayerRef viewer, long token) {
        if (!Long.valueOf(token).equals(SHOWN.get(viewer.getUuid()))) return;
        SHOWN.remove(viewer.getUuid());
        try {
            World w = Universe.get().getWorld(viewer.getWorldUuid());
            if (w == null) return;
            w.execute(() -> {
                Ref<EntityStore> ref = viewer.getReference();
                if (ref == null || !ref.isValid()) return;
                Store<EntityStore> store = ref.getStore();
                Player p = store.getComponent(ref, Player.getComponentType());
                if (p != null) p.getHudManager().removeCustomHud(viewer, KEY);
            });
        } catch (RuntimeException ignored) {
            // the world or the player is gone
        }
    }

    /** The card's layer: the .ui file, then the character's own text and frame colour. */
    static final class CharHud extends CustomUIHud {
        private final CardStore.Card card;

        CharHud(@Nonnull PlayerRef player, @Nonnull CardStore.Card card) {
            super(player, KEY, 11);
            this.card = card;
        }

        @Override
        protected void build(@Nonnull UICommandBuilder cmd) {
            cmd.append("Pages/SkyIslands/CharacterHud.ui");
            CardLook.Frame frame = card.frame == null ? CardLook.Frame.GOLDEN : card.frame;
            PlayerRef reader = getPlayerRef();
            String hex = String.format("#%06X", frame.color);
            cmd.setObject("#CharEdge.Background", new PatchStyle().setColor(Value.of(hex)));
            // Pull #22 item 3: our own pixel-art frame for this material; the colour above is the fallback.
            cmd.setObject("#CharBox.Background", new PatchStyle().setTexturePath(Value.of("CharFrame_" + frame.name() + ".png")).setBorder(Value.of(14)));
            cmd.set("#CharName.Text", line(0));
            cmd.set("#CharName.Style.TextColor", hex);
            String role = line(1);
            cmd.set("#CharRole.Text", role.isEmpty() ? "" : Fr.text(reader, "Role") + ": " + role);
            String home = line(2);
            cmd.set("#CharHome.Text", home.isEmpty() ? "" : Fr.text(reader, "From") + ": " + home);
            cmd.set("#CharStory.Text", line(3));
            cmd.set("#CharFrame.Text", Fr.text(reader, "Frame") + ": " + Fr.text(reader, frame.label));
        }

        private String line(int i) {
            return i < card.lines.length && card.lines[i] != null ? card.lines[i] : "";
        }
    }
}
