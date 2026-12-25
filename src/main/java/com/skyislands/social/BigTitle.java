package com.skyislands.social;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.packets.interface_.EventTitleStyle;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.entity.entities.player.hud.HudManager;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.EventTitleUtil;

import javax.annotation.Nonnull;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Pull #25: the big title in the middle of the screen, on a gold plate with a turning gear. Hytale's own title has no place
 * for a picture, so this is a layer of ours that goes away after a few seconds. {@code clockworkTitles: false} in
 * social.json brings Hytale's title back; it's also shown when ours can't be.
 */
public final class BigTitle {

    private static final String KEY = "SkyIslandsTitle";
    private static final long SHOWN_MS = 5_500L;

    private BigTitle() {
    }

    /** Any thread. Both texts in English; a French player reads them in French. */
    public static void show(@Nonnull PlayerRef player, @Nonnull String title, @Nonnull String second) {
        String a = Fr.text(player, title), b = Fr.text(player, second);
        if (!SocialConfig.get().clockworkTitles) {
            plain(player, a, b);
            return;
        }
        Layer layer = new Layer(player, a, b);
        onScreen(player, hud -> {
            try {
                hud.removeCustomHud(player, KEY);
                hud.addCustomHud(player, layer);
            } catch (RuntimeException | LinkageError e) {
                SocialStore.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Our big title failed; Hytale's own is shown");
                plain(player, a, b);
            }
        });
        CompletableFuture.delayedExecutor(SHOWN_MS, TimeUnit.MILLISECONDS).execute(() -> onScreen(player, hud -> {
            if (hud.getCustomHud(KEY) == layer) hud.removeCustomHud(player, KEY);   // a newer title stays
        }));
    }

    private static void plain(PlayerRef player, String title, String second) {
        try {
            EventTitleUtil.showEventTitleToPlayer(player, com.hypixel.hytale.server.core.Message.raw(title),
                    com.hypixel.hytale.server.core.Message.raw(second), EventTitleStyle.Major);
        } catch (RuntimeException | LinkageError e) {
            SocialStore.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Title failed");
        }
    }

    private static void onScreen(PlayerRef player, Consumer<HudManager> work) {
        try {
            World world = player.getWorldUuid() == null ? null : Universe.get().getWorld(player.getWorldUuid());
            if (world == null) return;
            world.execute(() -> {
                Ref<EntityStore> ref = player.getReference();
                if (!player.isValid() || ref == null || !ref.isValid()) return;
                Player p = ref.getStore().getComponent(ref, Player.getComponentType());
                if (p != null) work.accept(p.getHudManager());
            });
        } catch (RuntimeException | LinkageError e) {
            SocialStore.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not reach a player's screen");
        }
    }

    private static final class Layer extends CustomUIHud {
        private final String title, second;

        Layer(PlayerRef player, String title, String second) {
            super(player, KEY, 12);
            this.title = title;
            this.second = second;
        }

        @Override
        protected void build(@Nonnull UICommandBuilder cmd) {
            cmd.append("Pages/SkyIslands/TitleHud.ui");
            cmd.set("#BigTitle.Text", title);
            cmd.set("#BigTitleSecond.Text", second);
        }
    }
}
