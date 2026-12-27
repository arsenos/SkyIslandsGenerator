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

import javax.annotation.Nonnull;
import java.util.logging.Level;

/**
 * The keys and the commands of the chat. Pull #52 (Sam): T opens it, ready to type, while {@link ChatMode#OURS} (and Enter too, once the player took it off Toggle Chat: until then it opens Hytale's box, no server can stop that; Pull #53); the key left of Enter (\\) opens it whatever the
 * mode, to click the tabs while people write in Hytale's box. Ctrl+F1 to Ctrl+F7 pick the chat you talk in. The files are in Server/InputActions; each player can change
 * the keys in the game's Controls. Right Alt (Pull #49) is gone.
 */
public final class ChatKeys {

    private static final String WRITE = "SkyIslands_Chat_Write", ENTER = "SkyIslands_Chat_Enter", MOUSE = "SkyIslands_Chat_Mouse", TAB = "SkyIslands_Chat_Tab_";

    private ChatKeys() {
    }

    public static void install(@Nonnull JavaPlugin plugin) {
        try {
            for (String key : new String[]{WRITE, ENTER, MOUSE}) plugin.getEventRegistry().register(PlayerInputActionEvent.Started.class, key, e -> {
                if (!key.equals(MOUSE) && ChatMode.now() != ChatMode.OURS) return;   // Hytale's own box opens
                PlayerRef p = e.getPlayerRefComponent();
                Player player = free(e);
                if (player == null || player.getPageManager().getCustomPage() != null || ChatWindow.justClosed(p.getUuid())) return;   // a page is open: it may be a t in a text box
                ChatWindow.open(p, e.getPlayerRef(), e.getPlayerRef().getStore(), null);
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

    /** /chatbox: the chat with the mouse free. /chatbox psst: and you talk there. */
    public static final class WindowCmd extends AbstractPlayerCommand {
        public WindowCmd() {
            super("chatbox", "Open the chat / Ouvrir le chat");
            setPermissionGroup(GameMode.Adventure);
            MultiWord.addTo(this, "Open the chat and talk in this one", "tab", 1, (ctx, store, ref, player, world, text) -> {
                ChatTab t = ChatTab.named(text);
                if (t == null || t == ChatTab.ADMIN && !ChatTabs.staff(player)) player.sendMessage(Tone.NO.raw(player, "There's no tab with that name."));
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
        static final String[] NAMES = {"pst", "psst", "psst!", "whisper", "tell", "pv", "hey", "mp", "prive", "privé", "shh", "coucou", "allo", "allô", "chut", "murmure", "chuchoter", "hé", "he"};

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
