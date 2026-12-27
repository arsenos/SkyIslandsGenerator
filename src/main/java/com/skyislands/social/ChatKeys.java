package com.skyislands.social;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerInputActionEvent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.command.MultiWord;
import com.skyislands.moderation.CommandText;
import com.skyislands.ui.OpenPages;

import javax.annotation.Nonnull;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Pull #49: the keys and the commands of the chat window. Right Alt frees the mouse and opens it: tap to keep it open, or hold it and let go to close it again. Ctrl+F1 to
 * Ctrl+F7 pick a tab. The files are in Server/InputActions; each player can change the keys in the game's Controls. Left Alt is Hytale's own (walking), so it isn't used.
 */
public final class ChatKeys {

    private static final String WINDOW = "SkyIslands_Chat", TAB = "SkyIslands_Chat_Tab_";
    /** Held at least this long, letting go closes the window. */
    private static final long HELD_MS = 600L;
    private static final Map<UUID, Long> DOWN = new ConcurrentHashMap<>();

    private ChatKeys() {
    }

    public static void install(@Nonnull JavaPlugin plugin) {
        try {
            plugin.getEventRegistry().register(PlayerInputActionEvent.Started.class, WINDOW, e -> {
                PlayerRef p = e.getPlayerRefComponent();
                Player player = free(e);
                if (player == null || player.getPageManager().getCustomPage() != null) return;   // a page is open: it may be Alt for a sign in a text box
                DOWN.put(p.getUuid(), System.currentTimeMillis());
                ChatWindow.open(p, e.getPlayerRef(), e.getPlayerRef().getStore(), null);
            });
            plugin.getEventRegistry().register(PlayerInputActionEvent.Completed.class, WINDOW, e -> {
                PlayerRef p = e.getPlayerRefComponent();
                Long since = p == null ? null : DOWN.remove(p.getUuid());
                Player player = free(e);
                if (since == null || player == null || System.currentTimeMillis() - since < HELD_MS) return;
                if (player.getPageManager().getCustomPage() instanceof ChatWindow w) OpenPages.close(p, w);
            });
            for (ChatTab t : ChatTab.values()) {
                plugin.getEventRegistry().register(PlayerInputActionEvent.Started.class, TAB + (t.ordinal() + 1), e -> {
                    Player player = free(e);
                    PlayerRef p = e.getPlayerRefComponent();
                    if (player == null || player.getPageManager().getCustomPage() != null || t == ChatTab.ADMIN && !ChatTabs.staff(p)) return;
                    String no = ChatTabs.pick(p, t);
                    if (no != null) p.sendMessage(Tone.HELP.raw(p, no));
                    ChatLine.look(p);
                });
            }
        } catch (RuntimeException | LinkageError e) {
            SocialStore.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The chat keys are off. The chat window still opens with /chatbox.");
        }
    }

    private static Player free(PlayerInputActionEvent e) {
        Ref<EntityStore> ref = e.getPlayerRef();
        return ref == null || !ref.isValid() || e.getPlayerRefComponent() == null ? null : ref.getStore().getComponent(ref, Player.getComponentType());
    }

    /** /chatbox: the window. /chatbox psst: on that tab. */
    public static final class WindowCmd extends AbstractPlayerCommand {
        public WindowCmd() {
            super("chatbox", "Open the chat window / Ouvrir la fenêtre du chat");
            setPermissionGroup(GameMode.Adventure);
            MultiWord.addTo(this, "Open the chat window on a tab", "tab", 1, (ctx, store, ref, player, world, text) -> {
                ChatTab t = ChatTab.named(text);
                if (t == null || t == ChatTab.ADMIN && !ChatTabs.staff(player)) player.sendMessage(Tone.NO.raw(player, "The tabs are fr, en, party, island, psst and world."));
                else ChatWindow.open(player, ref, store, t);
            });
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            ChatWindow.open(player, ref, store, null);
        }
    }

    /** /dm name message: a private message (Sam's list of names for it). /dm alone opens the PSST! tab. */
    public static final class DmCmd extends AbstractPlayerCommand {
        static final String[] NAMES = {"pst", "psst", "psst!", "whisper", "tell", "msg", "pv", "hey", "mp", "prive", "privé", "shh", "coucou", "allo", "allô", "chut", "murmure", "chuchoter", "hé", "he"};

        public DmCmd() {
            super("dm", "Write to one player: /dm <name> <message> / Écrire à un seul joueur");
            setPermissionGroup(GameMode.Adventure);
            addAliases(NAMES);
            CommandText.allowExtraWords(this);   // the whole line, however long
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            String[] w = ctx.getInputString().strip().split("\\s+", 3);
            if (w.length < 2) ChatWindow.open(player, ref, store, ChatTab.PSST);
            else ChatTabs.command(player, w[1], w.length < 3 ? "" : w[2]);
        }
    }
}
