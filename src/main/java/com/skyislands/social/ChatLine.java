package com.skyislands.social;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.packets.interface_.HudComponent;
import com.hypixel.hytale.protocol.packets.interface_.UpdateVisibleHudComponents;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.entity.entities.player.hud.HudManager;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketFilter;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.arrival.ArrivalService;
import com.skyislands.film.Films;

import javax.annotation.Nonnull;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Pull #51 (Sam: "Replace the normal chat with this chat BY DEFAULT for everyone"): the chat as it stands on the screen, in place of Hytale's. A layer takes no clicks,
 * so T opens {@link ChatWindow}, which looks the same and lies in the same place; meanwhile this one steps aside. It shows the newest messages that fit.
 *
 * <p>"Auto-hide chat" (on until a player turns it off): {@link #FULL_MS} after the last message everything fades away in {@link #FADE_MS}, until nothing is left (Pull #53, Sam).
 * The game can't make a whole layer see-through, so there is one file per step, ChatHudFade1.ui (98%) to 49 (2%), and then the layer is taken off.
 *
 * <p>Hytale's own chat box ({@link #withoutChat}): the server tells the game which parts of the screen to show, on joining, after a change of world, of game mode, after a
 * film... "Chat" is taken out of every one of those messages on its way out, so it never shows, not even for a moment. What Hytale and other mods write there still
 * comes to us ({@link ChatTabs}).
 */
public final class ChatLine {

    static final String KEY = "SkyIslandsChatLine";
    /** Sam, Dec 27: 6 seconds after each new message (it was 10). */
    static final long FULL_MS = 6_000L;
    /** Sam, Dec 27: "start to fade for 6 seconds after 6 seconds wait". */
    static final long FADE_MS = 6_000L;
    /** The step where nothing is left to see. */
    static final int GONE = 50;
    private static final long LOOK_MS = 500L, SOON_MS = 60L;
    /** Which chat box each player's game was last told to show. */
    private static final Map<UUID, ChatMode> TOLD = new ConcurrentHashMap<>();
    /** A look is on its way already: many messages at once are one update. */
    private static final Set<UUID> SOON = ConcurrentHashMap.newKeySet();
    /** The next step of the fade is on its way already. */
    private static final Set<UUID> STEP = ConcurrentHashMap.newKeySet();
    /** Whose game shows our chat now, and who needs it drawn once more. */
    private static final Set<UUID> ON = ConcurrentHashMap.newKeySet(), AGAIN = ConcurrentHashMap.newKeySet();
    /** When the chat is drawn again after new pictures: a slow computer needs the later ones. */
    private static final long[] AGAIN_MS = {120, 500, 1_500};
    private static volatile ScheduledExecutorService worker;
    private static PacketFilter screen;

    private ChatLine() {
    }

    static synchronized void install() {
        stop();
        try {
            screen = (handler, packet) -> {
                withoutChat(packet, ChatMode.now());
                return false;   // it always goes on
            };
            PacketAdapters.registerOutbound(screen);
        } catch (RuntimeException | LinkageError e) {
            screen = null;
            SocialStore.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Hytale's own chat box can't be hidden, so it stays next to ours");
        }
        worker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-ChatLine");
            t.setDaemon(true);
            return t;
        });
        worker.scheduleWithFixedDelay(() -> {
            try {
                Set<UUID> here = new java.util.HashSet<>();
                for (PlayerRef p : Universe.get().getPlayers()) {
                    here.add(p.getUuid());
                    look(p);
                }
                TOLD.keySet().retainAll(here);
                SOON.retainAll(here);
                STEP.retainAll(here);
                ON.retainAll(here);
                AGAIN.retainAll(here);
                ChatWindow.keep(here);
                ChatLog.keep(here);
                ChatTabs.keep(here);
            } catch (RuntimeException | LinkageError e) {
                SocialStore.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] The chat on the screen failed");
            }
        }, 1_000, LOOK_MS, TimeUnit.MILLISECONDS);
    }

    static synchronized void stop() {
        if (worker != null) worker.shutdownNow();
        worker = null;
        if (screen != null) {
            try {
                PacketAdapters.deregisterOutbound(screen);
            } catch (RuntimeException e) {
                // gone already
            }
        }
        screen = null;
    }

    /** Takes Hytale's chat box out of the list of what the game shows, while ours stands in its place. */
    static void withoutChat(@Nonnull Packet packet, @Nonnull ChatMode mode) {
        if (mode != ChatMode.OURS || !(packet instanceof UpdateVisibleHudComponents u) || u.visibleComponents == null) return;
        if (Arrays.asList(u.visibleComponents).contains(HudComponent.Chat)) u.visibleComponents = Arrays.stream(u.visibleComponents).filter(c -> c != HudComponent.Chat).toArray(HudComponent[]::new);
    }

    /** How far the chat has faded: 0 full, 1 to 49 a step of 2%, {@link #GONE}. */
    static int fade(boolean alwaysFull, long quietMs) {
        if (alwaysFull || quietMs < FULL_MS) return 0;
        return (int) Math.min(GONE, 1 + (quietMs - FULL_MS) * (GONE - 1) / FADE_MS);
    }

    /** How long until the next step, in ms, or -1 when there is none. */
    static long nextStep(boolean alwaysFull, long quietMs) {
        int now = fade(alwaysFull, quietMs);
        if (alwaysFull || now == GONE) return -1;
        return FULL_MS + Math.ceilDiv(now * FADE_MS, GONE - 1) - quietMs;
    }

    /** The regular look comes twice a second, the fade takes five steps in that time: the next one gets a look of its own, one at a time. */
    private static void stepSoon(PlayerRef p, boolean alwaysFull) {
        long wait = nextStep(alwaysFull, ChatTabs.quiet(p.getUuid()));
        ScheduledExecutorService w = worker;
        if (w == null || wait < 0 || wait > LOOK_MS || !STEP.add(p.getUuid())) return;
        try {
            w.schedule(() -> {
                STEP.remove(p.getUuid());
                look(p);
            }, wait + 1, TimeUnit.MILLISECONDS);
        } catch (RuntimeException e) {   // the server is stopping
            STEP.remove(p.getUuid());
        }
    }

    /** Any thread: this player got a message. */
    static void changed(@Nonnull PlayerRef p) {
        ScheduledExecutorService w = worker;
        if (w == null || !SOON.add(p.getUuid())) return;
        try {
            w.schedule(() -> {
                SOON.remove(p.getUuid());
                look(p);
            }, SOON_MS, TimeUnit.MILLISECONDS);
        } catch (RuntimeException e) {   // the server is stopping
            SOON.remove(p.getUuid());
        }
    }

    /** Any thread: is our chat on this player's screen? */
    public static boolean isOn(@Nonnull UUID player) {
        return ON.contains(player);
    }

    /**
     * Any thread, Pull #55 (Sam's video of a join): this player's game was just sent new pictures and puts all of them together again. What stands on the screen then loses
     * its frame and every background, only the words stay, until it is drawn again. It took 3.4 seconds, now as good as nothing.
     */
    public static void again(@Nonnull PlayerRef p) {
        ScheduledExecutorService w = worker;
        if (w == null) return;
        try {
            for (long ms : AGAIN_MS) w.schedule(() -> {
                AGAIN.add(p.getUuid());
                look(p);
            }, ms, TimeUnit.MILLISECONDS);
        } catch (RuntimeException e) {
            // the server is stopping
        }
    }

    /** Any thread: how this player's screen should be now. */
    static void look(@Nonnull PlayerRef p) {
        try {
            World world = p.getWorldUuid() == null ? null : Universe.get().getWorld(p.getWorldUuid());
            if (world == null) return;
            world.execute(() -> {
                try {
                    Ref<EntityStore> ref = p.getReference();
                    if (!p.isValid() || ref == null || !ref.isValid()) return;
                    Player player = ref.getStore().getComponent(ref, Player.getComponentType());
                    if (player != null) show(p, player.getHudManager());
                } catch (RuntimeException | LinkageError e) {
                    SocialStore.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not show the chat");
                }
            });
        } catch (RuntimeException e) {
            // on their way to another world, or that world is closing
        }
    }

    /** World thread. */
    private static void show(PlayerRef p, HudManager hud) {
        UUID id = p.getUuid();
        ChatMode mode = ChatMode.now(), told = TOLD.put(id, mode);
        if (told != null && told != mode) hud.setVisibleHudComponents(p, Set.copyOf(hud.getVisibleHudComponents()));   // /iadmin chat: say it again, withoutChat does the rest
        if (Films.isWatching(id)) return;   // the film took everything off, and puts it back
        int fade = fade(SocialStore.player(id.toString()).chatFull, ChatTabs.quiet(id));
        if (fade == GONE || !mode.shows() || Films.busy(id) || ArrivalService.isArriving(id) || ChatWindow.isOpen(id)) {
            if (hud.getCustomHud(KEY) != null) hud.removeCustomHud(p, KEY);
            ON.remove(id);
            return;
        }
        ON.add(id);
        boolean again = AGAIN.remove(id);
        stepSoon(p, SocialStore.player(id.toString()).chatFull);
        ChatRows.Look look = ChatRows.Look.of(id);
        List<ChatRows.Row> rows = ChatRows.fitting(ChatRead.of(id), ChatSize.rowsWide(look.wide()), ChatSize.rowsHigh(look.high()), look.font());
        Now next = new Now(look, ChatRows.Tabs.of(p, null, look.wide()), rows, fade, Fr.isFrench(p), mode);
        if (!(hud.getCustomHud(KEY) instanceof Line on)) {
            hud.addCustomHud(p, new Line(p, next));
            return;
        }
        Now was = on.now;
        if (next.equals(was) && !again) return;
        on.now = next;
        UICommandBuilder cmd = new UICommandBuilder();
        boolean anew = again || was.fade != fade || was.french != next.french || was.mode != mode || !was.look.equals(look);
        if (anew) on.build(cmd);   // the other file: all of it in one go, so nothing blinks
        else on.fill(cmd);
        on.update(anew, cmd);
    }

    private record Now(ChatRows.Look look, ChatRows.Tabs tabs, List<ChatRows.Row> rows, int fade, boolean french, ChatMode mode) {
    }

    private static final class Line extends CustomUIHud {
        private Now now;

        Line(@Nonnull PlayerRef player, @Nonnull Now now) {
            super(player, KEY, 9);
            this.now = now;
        }

        @Override
        protected void build(@Nonnull UICommandBuilder cmd) {
            cmd.append(ChatRows.UI + "ChatHud" + ChatRows.step(now.fade) + ".ui");
            now.look.draw(cmd);
            Fr.ui(cmd, getPlayerRef(), "#Send.Text", "Send");
            cmd.set("#Write.Text", Fr.text(getPlayerRef(), now.mode == ChatMode.HYTALE ? "Enter: write. The key left of Enter: the tabs" : "Press T to write"));
            fill(cmd);
        }

        void fill(UICommandBuilder cmd) {
            now.tabs.draw(cmd);
            cmd.clear("#Rows");
            for (int i = 0; i < now.rows.size(); i++) ChatRows.add(cmd, i, now.rows.get(i), now.look.font(), now.look.dark(), now.fade, now.french);
        }
    }
}
