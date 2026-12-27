package com.skyislands.social;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.packets.interface_.HudComponent;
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
import com.skyislands.arrival.ArrivalService;
import com.skyislands.film.Films;

import javax.annotation.Nonnull;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Pull #22: which chat you talk in, on the screen under the chat box. Pull #49 (Sam): the seven tabs stand there all the time, the one you talk in lit; the line
 * under them is bright for a moment after a switch, faint after a message, and gone when the chat is quiet. {@code chatLineOnScreen} in social.json switches it all
 * off. A look twice a second keeps it right after a switch of chat or language and after a change of world (which takes every layer off the screen).
 *
 * <p>The game doesn't tell a server when a player opens the chat to type, and has no message to fade its own chat box. "Hide the quiet chat" in My settings takes the
 * whole box off the screen instead and puts it back at the next message ({@link #box}); off until a player turns it on.
 */
final class ChatLine {

    static final String KEY = "SkyIslandsChatLine";
    private static final int WIDTH = 508, HEIGHT = 58;
    /** How long the line stays bright after a switch, and faint after a message; and when a quiet chat box goes away. */
    static final long BRIGHT_MS = 5_000L, FAINT_MS = 10_000L, BOX_MS = 20_000L;
    private static final Map<UUID, Long> SWITCHED = new ConcurrentHashMap<>();
    /** Whose chat box we took off the screen: only theirs is put back. */
    private static final Set<UUID> HID = ConcurrentHashMap.newKeySet();
    private static ScheduledExecutorService worker;

    private ChatLine() {
    }

    static synchronized void install() {
        stop();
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
                SWITCHED.keySet().retainAll(here);
                HID.retainAll(here);
                ChatWindow.keep(here);
                ChatLog.keep(here);
            } catch (RuntimeException | LinkageError e) {
                SocialStore.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Chat line failed");
            }
        }, 5_000, 500, TimeUnit.MILLISECONDS);
    }

    static synchronized void stop() {
        if (worker != null) worker.shutdownNow();
        worker = null;
    }

    /** 2 bright, 1 faint, 0 gone. */
    static int light(long sinceSwitch, long sinceMessage) {
        return sinceSwitch < BRIGHT_MS ? 2 : sinceMessage < FAINT_MS ? 1 : 0;
    }

    /** Any thread: how this player's screen should be now. */
    static void look(@Nonnull PlayerRef p) {
        World world = p.getWorldUuid() == null ? null : Universe.get().getWorld(p.getWorldUuid());
        if (world == null) return;
        world.execute(() -> {
            try {
                Ref<EntityStore> ref = p.getReference();
                if (!p.isValid() || ref == null || !ref.isValid()) return;
                Player player = ref.getStore().getComponent(ref, Player.getComponentType());
                if (player != null) show(p, player.getHudManager());
            } catch (RuntimeException | LinkageError e) {
                SocialStore.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not show the chat line");
            }
        });
    }

    /** World thread. */
    private static void show(PlayerRef p, HudManager hud) {
        UUID id = p.getUuid();
        if (Films.isWatching(id)) return;   // the film took everything off, and puts it back
        box(p, hud);
        if (!SocialConfig.get().chatLineOnScreen || Films.busy(id) || ArrivalService.isArriving(id) || ChatWindow.isOpen(id)) {
            if (hud.getCustomHud(KEY) != null) hud.removeCustomHud(p, KEY);
            return;
        }
        String text = Fr.text(p, ChatTabs.where(p));
        Look was = hud.getCustomHud(KEY) instanceof Line on ? on.look : null;
        long now = System.currentTimeMillis();
        if (was == null || !was.text.equals(text)) SWITCHED.put(id, now);
        Look next = new Look(ChatTabs.talks(p), ChatTabs.both(p), ChatTabs.staff(p), ChatLog.label(id, ChatTab.PSST), text, light(now - SWITCHED.getOrDefault(id, 0L), ChatTabs.quiet(id)));
        if (next.equals(was)) return;
        if (hud.getCustomHud(KEY) instanceof Line on) {   // the same layer, no blink
            on.look = next;
            UICommandBuilder cmd = new UICommandBuilder();
            on.fill(cmd);
            on.update(false, cmd);
        } else hud.addCustomHud(p, new Line(p, next));
    }

    /** World thread. Hytale's own chat box, for who wants it hidden while it's quiet. Not tried in the game: whether Enter still opens the chat while it's off. */
    private static void box(PlayerRef p, HudManager hud) {
        boolean away = SocialStore.player(p.getUuid().toString()).chatFades && ChatTabs.quiet(p.getUuid()) > BOX_MS;
        boolean seen = hud.getVisibleHudComponents().contains(HudComponent.Chat);
        if (away && seen) {
            HID.add(p.getUuid());
            hud.hideHudComponents(p, HudComponent.Chat);
        } else if (!away && !seen && HID.remove(p.getUuid())) hud.showHudComponents(p, HudComponent.Chat);
    }

    private record Look(ChatTab tab, boolean both, boolean staff, String psst, String text, int light) {
    }

    private static final class Line extends CustomUIHud {
        private Look look;

        Line(@Nonnull PlayerRef player, @Nonnull Look look) {
            super(player, KEY, 9);
            this.look = look;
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
            fill(cmd);
        }

        void fill(UICommandBuilder cmd) {
            for (ChatTab t : ChatTab.values()) {
                boolean on = t == look.tab || look.both && (t == ChatTab.FR || t == ChatTab.EN);
                cmd.set("#On" + t.id() + ".Visible", on);
                cmd.set("#Off" + t.id() + ".Visible", !on);
                cmd.set("#Bright" + t.id() + ".Visible", t == look.tab);
                cmd.set("#Faint" + t.id() + ".Visible", t == look.tab);
            }
            cmd.set("#TabAdmin.Visible", look.staff);
            cmd.set("#OnTextPsst.Text", look.psst);
            cmd.set("#OffTextPsst.Text", look.psst);
            cmd.set("#Bright" + look.tab.id() + ".Text", look.text);
            cmd.set("#Faint" + look.tab.id() + ".Text", look.text);
            cmd.set("#Bright.Visible", look.light == 2);
            cmd.set("#Faint.Visible", look.light == 1);
        }
    }
}
