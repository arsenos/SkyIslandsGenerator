package com.skyislands.cards;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.packets.interaction.SyncInteractionChain;
import com.hypixel.hytale.protocol.packets.interaction.SyncInteractionChains;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketFilter;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketWatcher;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.skyislands.social.Fr;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Pull #22, item 2: the Character Card of a player, top right, when another player looks at them and presses the Use key
 * (F), or right-clicks with an item that has a right-click action. Read only. Shown for {@link #SHOW_MS}, then taken away;
 * a newer card replaces it. A player with no character card shows nothing.
 *
 * <p>The server has a {@code PlayerInteractEvent}, but nothing in it ever fires it, and an entity event only comes for
 * things that have an interaction of their own, which players don't. So this reads the message a player's game sends for
 * each use or click. It only watches: the message goes on to the server as always. With empty hands the game has no
 * right-click action, so then only the Use key sends one.
 */
final class CharacterCard {

    static final String KEY = "SkyIslandsCharacter";
    static final long SHOW_MS = 10_000L;
    /** One press can send more than one message. */
    private static final long SAME_PRESS_MS = 400L;
    private static final float REACH = 8f;
    /** The viewer's latest card: a hide only takes away the card it was started for. */
    private static final Map<UUID, CharHud> SHOWN = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> PRESSED = new ConcurrentHashMap<>();
    private static PacketFilter watching;

    private CharacterCard() {
    }

    /** Called from {@link Cards#install} when the cards are on. Never throws. */
    static synchronized void install() {
        stop();
        try {
            PlayerPacketWatcher watcher = CharacterCard::onPacket;
            watching = PacketAdapters.registerInbound(watcher);
        } catch (RuntimeException | LinkageError e) {
            Cards.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Character Cards: the click on a player is not hooked; no card shows.");
        }
    }

    static synchronized void stop() {
        PacketFilter w = watching;
        watching = null;
        SHOWN.clear();
        PRESSED.clear();
        if (w == null) return;
        try {
            PacketAdapters.deregisterInbound(w);
        } catch (RuntimeException | LinkageError ignored) {
            // the server is stopping
        }
    }

    /** Network thread, for every message of every player: quick, never throws, changes nothing. */
    private static void onPacket(PlayerRef viewer, Packet packet) {
        if (!(packet instanceof SyncInteractionChains chains) || viewer == null || chains.updates == null) return;
        try {
            for (SyncInteractionChain c : chains.updates) {
                if (c == null || !c.initial || c.interactionType != InteractionType.Use && c.interactionType != InteractionType.Secondary) continue;
                int entity = c.data == null ? -1 : c.data.entityId;
                if (entity < 0 && c.data != null && c.data.blockPosition != null) continue;   // used a block
                long now = System.currentTimeMillis();
                Long last = PRESSED.put(viewer.getUuid(), now);
                if (last != null && now - last < SAME_PRESS_MS) return;
                World world = Universe.get().getWorld(viewer.getWorldUuid());
                if (world != null) world.execute(() -> pressed(viewer, entity));
                return;
            }
        } catch (RuntimeException | LinkageError e) {
            Cards.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not read a click");
        }
    }

    /** World thread: who was used? The one the player's game named, else the one the player looks at. */
    private static void pressed(PlayerRef viewer, int entity) {
        try {
            Ref<EntityStore> me = viewer.getReference();
            if (me == null || !me.isValid()) return;
            Store<EntityStore> store = me.getStore();
            Ref<EntityStore> other = entity >= 0 ? store.getExternalData().getRefFromNetworkId(entity) : TargetUtil.getTargetEntity(me, REACH, store);
            if (other == null || !other.isValid()) return;
            PlayerRef target = store.getComponent(other, PlayerRef.getComponentType());
            if (target == null || target.getUuid().equals(viewer.getUuid())) return;
            CardStore.Card card = Cards.character(target);
            if (card != null) show(viewer, target, card);   // nobody is forced to have a card
        } catch (RuntimeException | LinkageError e) {
            Cards.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not show a Character Card");
        }
    }

    private static void show(PlayerRef viewer, PlayerRef target, CardStore.Card card) {
        CharHud layer = new CharHud(viewer, card);
        SHOWN.put(viewer.getUuid(), layer);
        CardHuds.onScreen(viewer, hud -> {
            hud.removeCustomHud(viewer, KEY);
            hud.addCustomHud(viewer, layer);
            PictureSender.show(viewer, Cards.avatar(target.getUuid()), AvatarSource.SIZE,
                    name -> CardHuds.change(viewer, layer, cmd -> layer.fill(cmd, name)));
        });
        CompletableFuture.delayedExecutor(SHOW_MS, TimeUnit.MILLISECONDS).execute(() -> {
            if (!SHOWN.remove(viewer.getUuid(), layer)) return;   // a newer one is up
            CardHuds.onScreen(viewer, hud -> {
                if (hud.getCustomHud(KEY) == layer) hud.removeCustomHud(viewer, KEY);
            });
        });
    }

    /** The card's layer: the .ui file, then the character's own text, frame and colour. */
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
            String color = String.format("#%06X", frame.color);
            CardHuds.border(cmd, "#Frame" + frame.name(), "#CharEdge", "CharFrame_" + frame.name() + ".png", color);
            cmd.set("#CharName.Text", line(0));
            cmd.set("#CharName.Style.TextColor", color);
            fill(cmd, null);
        }

        /** Role, homeland and story, with the picture of this name; null = the plain figure, or no picture while they're off. */
        void fill(UICommandBuilder cmd, @Nullable String picture) {
            String role = named("Role", 1), home = named("From", 2);
            boolean plain = picture == null && !Cards.pictures();
            cmd.set("#Plain.Visible", plain);
            cmd.set("#Pictured.Visible", !plain);
            String at = plain ? "#Plain" : "#Pic";
            cmd.set(at + "Role.Text", role);
            cmd.set(at + "Home.Text", home);
            if (plain) {
                CardHuds.text(cmd, "#PlainStory", line(3), 11, 194, 118);
            } else {
                cmd.set("#CharNobody.Visible", picture == null);
                if (picture != null) cmd.set("#CharPicture.Background", picture);
                CardHuds.text(cmd, "#PicStory", line(3), 10, 194, 87);
            }
        }

        private String named(String label, int i) {
            return line(i).isEmpty() ? "" : Fr.text(getPlayerRef(), label) + ": " + line(i);
        }

        private String line(int i) {
            return i < card.lines.length && card.lines[i] != null ? card.lines[i] : "";
        }
    }
}
