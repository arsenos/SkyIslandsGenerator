package com.skyislands.prompts;

import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.protocol.packets.interface_.HudComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.entity.entities.player.hud.HudManager;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.Spectating;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.skyislands.arrival.ArrivalService;
import com.skyislands.build.BuildSpectator;
import com.skyislands.cards.Cards;
import com.skyislands.film.Films;
import com.skyislands.grid.IslandRegistry;
import com.skyislands.grid.IslandRegistryHolder;
import com.skyislands.protect.IslandProtection;
import com.skyislands.ride.RideService;
import com.skyislands.social.Fr;
import com.skyislands.social.SocialConfig;
import com.skyislands.social.SocialStore;
import com.skyislands.util.HeldItem;

import javax.annotation.Nonnull;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Pull #45 (Sam): small, half see-through key hints at the bottom right of the screen, which change with what the player is doing. They take the
 * place of the game's own two lines there (Inventory, Map); while the game's list has more to say, it stays and ours goes above it.
 *
 * <p>The keys are the game's own from the start: a server can't read which keys a player picked in the game's Controls. Each player can turn the
 * hints off in My settings ({@code actionPrompts} in social.json does it for everybody), and the game's list comes back.
 */
public final class ActionPrompts {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    static final String KEY = "SkyIslandsPrompts";
    /** As far as F opens a Character Card (cards/CharacterCard). */
    private static final float CARD_REACH = 8f;
    private static final long EVERY_MS = 400L;
    private static final Map<UUID, PromptPlan.Steady<PromptPlan.Doing>> STEADY = new ConcurrentHashMap<>();
    /** Whose game list we took off the screen: only theirs is put back. */
    private static final Map<UUID, Boolean> HID = new ConcurrentHashMap<>();
    private static ScheduledExecutorService worker;

    private ActionPrompts() {
    }

    public static synchronized void install() {
        stop();
        if (!SocialConfig.get().actionPrompts) return;
        worker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Prompts");
            t.setDaemon(true);
            return t;
        });
        worker.scheduleWithFixedDelay(() -> {
            try {
                java.util.Collection<PlayerRef> here = Universe.get().getPlayers();
                java.util.Set<UUID> ids = new java.util.HashSet<>();
                for (PlayerRef p : here) {
                    ids.add(p.getUuid());
                    look(p);
                }
                STEADY.keySet().retainAll(ids);
                HID.keySet().retainAll(ids);
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Key hints failed");
            }
        }, 5_000, EVERY_MS, TimeUnit.MILLISECONDS);
    }

    public static synchronized void stop() {
        if (worker != null) worker.shutdownNow();
        worker = null;
        STEADY.clear();
        HID.clear();
    }

    /** False when the server has them off for everybody. */
    public static boolean enabled() {
        return SocialConfig.get().actionPrompts;
    }

    public static boolean wants(@Nonnull PlayerRef p) {
        return !SocialStore.player(p.getUuid().toString()).promptsOff;
    }

    /** World thread: on or off for this player only. */
    public static void set(@Nonnull PlayerRef p, boolean on) {
        SocialStore.player(p.getUuid().toString()).promptsOff = !on;
        SocialStore.savePlayers();
        look(p);
    }

    private static void look(PlayerRef p) {
        World world = Universe.get().getWorld(p.getWorldUuid());
        if (world == null) return;
        world.execute(() -> {
            try {
                Ref<EntityStore> ref = p.getReference();
                if (!p.isValid() || ref == null || !ref.isValid()) return;
                Store<EntityStore> store = ref.getStore();
                Player player = store.getComponent(ref, Player.getComponentType());
                if (player != null) show(p, player.getHudManager(), store, ref, player);
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not show the key hints");
            }
        });
    }

    /** World thread. */
    private static void show(PlayerRef p, HudManager hud, Store<EntityStore> store, Ref<EntityStore> ref, Player player) {
        UUID id = p.getUuid();
        if (Films.isWatching(id)) return;   // the film took everything off, and puts it back
        boolean quiet = !wants(p) || Films.busy(id) || ArrivalService.isArriving(id) || BuildSpectator.isWatching(id)
                || store.getComponent(ref, DeathComponent.getComponentType()) != null || store.getComponent(ref, Spectating.getComponentType()) != null;
        if (quiet) {
            if (hud.getCustomHud(KEY) != null) hud.removeCustomHud(p, KEY);
            STEADY.remove(id);
            gameList(p, hud, true);
            return;
        }
        PromptPlan.Doing d = STEADY.computeIfAbsent(id, k -> new PromptPlan.Steady<>()).see(doing(p, store, ref, player));
        gameList(p, hud, d.gameList());
        Layer now = new Layer(p, PromptPlan.of(d), PromptPlan.bottom(d), Fr.isFrench(p));
        if (hud.getCustomHud(KEY) instanceof Layer on) {
            if (on.same(now)) return;
            if (on.french == now.french) {   // the same layer, other lines: no blink
                on.hints = now.hints;
                on.bottom = now.bottom;
                UICommandBuilder cmd = new UICommandBuilder();
                on.lines(cmd);
                on.update(false, cmd);
                return;
            }
            hud.removeCustomHud(p, KEY);
        }
        hud.addCustomHud(p, now);
    }

    /** The game's own list, in the same corner. Only what we took away is given back. */
    private static void gameList(PlayerRef p, HudManager hud, boolean there) {
        boolean seen = hud.getVisibleHudComponents().contains(HudComponent.InputBindings);
        if (there && !seen && HID.remove(p.getUuid()) != null) hud.showHudComponents(p, HudComponent.InputBindings);
        else if (!there && seen) {
            HID.put(p.getUuid(), true);
            hud.hideHudComponents(p, HudComponent.InputBindings);
        }
    }

    private static PromptPlan.Doing doing(PlayerRef p, Store<EntityStore> store, Ref<EntityStore> ref, Player player) {
        MovementStatesComponent msc = store.getComponent(ref, MovementStatesComponent.getComponentType());
        MovementStates ms = msc == null ? null : msc.getMovementStates();
        ItemStack stack = InventoryComponent.getItemInHand(store, ref);
        var item = stack == null || ItemStack.isEmpty(stack) ? null : stack.getItem();
        boolean riding = RideService.isRiding(p);
        boolean mounted = !riding && (player.getMountEntityId() != 0 || store.getComponent(ref, MountedComponent.getComponentType()) != null);
        boolean falling = ms != null && ms.falling && !ms.onGround && !ms.gliding && !ms.flying && !ms.inFluid;
        boolean person = false;
        if (!riding && !mounted && !HeldItem.usesF(store, ref)) {
            Ref<EntityStore> other = TargetUtil.getTargetEntity(ref, CARD_REACH, store);
            PlayerRef them = other == null || !other.isValid() ? null : store.getComponent(other, PlayerRef.getComponentType());
            person = them != null && !them.getUuid().equals(p.getUuid()) && Cards.character(them) != null;
        }
        IslandRegistry islands = IslandRegistryHolder.get();
        return new PromptPlan.Doing(falling && item != null && item.getGlider() != null, riding, person, ms != null && ms.swimming,
                mounted || ms != null && ms.gliding || item != null && item.hasBlockType(), item != null && item.getWeapon() != null,
                IslandProtection.isAdmin(p), islands == null || !islands.findAllByOwner(p.getUuid().toString()).isEmpty());
    }

    private static final class Layer extends CustomUIHud {
        private List<PromptPlan.Hint> hints;
        private int bottom;
        private final boolean french;

        Layer(@Nonnull PlayerRef player, @Nonnull List<PromptPlan.Hint> hints, int bottom, boolean french) {
            super(player, KEY, 8);
            this.hints = hints;
            this.bottom = bottom;
            this.french = french;
        }

        boolean same(Layer o) {
            return hints.equals(o.hints) && bottom == o.bottom && french == o.french;
        }

        @Override
        protected void build(@Nonnull UICommandBuilder cmd) {
            cmd.append("Pages/SkyIslands/ActionPromptsHud.ui");
            Fr.ui(cmd, getPlayerRef(), "#TextGlider.Text", "Open the glider", "#TextOff.Text", "Step off", "#TextCard.Text", "See their card", "#TextSwim.Text", "Swim up",
                    "#TextTests.Text", "Testing Checklist", "#TextMake.Text", "Make your island", "#TextMenu.Text", "Menu", "#TextBag.Text", "Inventory", "#TextMap.Text", "Map", "#TextChat.Text", "Chat",
                    "#KeyChat.Text", com.skyislands.social.ChatMode.now() == com.skyislands.social.ChatMode.OURS ? "T" : "Enter", "#KeySwim.Text", "Space", "#KeyBag.Text", "Tab", "#KeyTests.Text", "F10");
            lines(cmd);
        }

        void lines(UICommandBuilder cmd) {
            Anchor a = new Anchor();
            a.setRight(Value.of(18));   // Pull #49 (Sam): closer to the edge of the screen; it was 44
            a.setBottom(Value.of(bottom));
            a.setWidth(Value.of(420));
            a.setHeight(Value.of(260));
            cmd.setObject("#ActionPrompts.Anchor", a);
            for (PromptPlan.Hint h : PromptPlan.Hint.values()) cmd.set("#Row" + h.row + ".Visible", hints.contains(h));
        }
    }
}
