package com.skyislands.social;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.entity.entities.player.hud.HudManager;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import javax.annotation.Nonnull;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Pull #22: the blue line on screen that says which chat you talk in, just under the chat box. On since
 * Pull #38; {@code chatLineOnScreen} in social.json switches it off, and its place is there too. A look every second keeps it right after a
 * switch of chat or language and after a change of world (which takes every layer off the screen); it's only sent again
 * when it changed.
 */
final class ChatLine {

    static final String KEY = "SkyIslandsChatLine";
    private static final int WIDTH = 500, HEIGHT = 40;
    private static ScheduledExecutorService worker;

    private ChatLine() {
    }

    static synchronized void install() {
        stop();
        if (!SocialConfig.get().chatLineOnScreen || !ChatChannels.enabled()) return;
        worker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-ChatLine");
            t.setDaemon(true);
            return t;
        });
        worker.scheduleWithFixedDelay(() -> {
            try {
                for (PlayerRef p : Universe.get().getPlayers()) look(p);
            } catch (RuntimeException | LinkageError e) {
                SocialStore.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Chat line failed");
            }
        }, 5, 1, TimeUnit.SECONDS);
    }

    static synchronized void stop() {
        if (worker != null) worker.shutdownNow();
        worker = null;
    }

    private static void look(PlayerRef p) {
        World world = Universe.get().getWorld(p.getWorldUuid());
        if (world == null) return;
        world.execute(() -> {
            try {
                Ref<EntityStore> ref = p.getReference();
                if (!p.isValid() || ref == null || !ref.isValid()) return;
                Player player = ref.getStore().getComponent(ref, Player.getComponentType());
                if (player == null) return;
                HudManager hud = player.getHudManager();
                String text = Fr.text(p, Chat.inIslandChat(p.getUuid()) ? "You're in the island chat. Leave it with /ic." : ChatChannels.where(p));
                if (hud.getCustomHud(KEY) instanceof Line on && on.text.equals(text)) return;
                hud.removeCustomHud(p, KEY);
                hud.addCustomHud(p, new Line(p, text));
            } catch (RuntimeException | LinkageError e) {
                SocialStore.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not show the chat line");
            }
        });
    }

    private static final class Line extends CustomUIHud {
        private final String text;

        Line(@Nonnull PlayerRef player, @Nonnull String text) {
            super(player, KEY, 9);
            this.text = text;
        }

        @Override
        protected void build(@Nonnull UICommandBuilder cmd) {
            cmd.append("Pages/SkyIslands/ChatLineHud.ui");
            Anchor a = new Anchor();
            a.setLeft(Value.of(Math.max(0, SocialConfig.get().chatLineLeft)));
            a.setBottom(Value.of(Math.max(0, SocialConfig.get().chatLineBottom)));
            a.setWidth(Value.of(WIDTH));
            a.setHeight(Value.of(HEIGHT));
            cmd.setObject("#ChatLineBox.Anchor", a);
            cmd.set("#ChatLineText.Text", text);
        }
    }
}
