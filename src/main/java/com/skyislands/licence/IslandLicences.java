package com.skyislands.licence;

import com.hypixel.hytale.component.Archetype;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.DropItemEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.InventoryUtils;
import com.hypixel.hytale.server.core.inventory.Inventory;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.social.Fr;
import com.skyislands.ui.IslandCreatorPage;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Pull #17: the Island licence. One licence = the right to build one island.
 *
 * <p>How it works: a player holds as many licences as islands they may still build, which is their island limit (rank or
 * /iadmin limit) minus the islands they own. Nothing else is stored. Every few seconds, and right after a build,
 * the licences in the inventory are set to that number, so without any special case:
 * <ul>
 * <li>pressing the final Build button uses one up (they own one more island);</li>
 * <li>cancelling costs nothing, and deleting an island gives one back;</li>
 * <li>a lost, destroyed or stored-away licence comes back, and one taken from somebody else disappears, which is what
 * ties them to the account. Dropping one is refused straight away.</li>
 * </ul>
 * Right click with a licence in hand opens the creator menu. If the item isn't loaded on the server (broken or missing
 * asset pack) the whole thing switches itself off and islands are made as before.
 */
public final class IslandLicences {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final String PREFIX = "[Sky Islands] ";

    /** Item id = the name of Server/Item/Items/SkyIslands/SkyIslands_Island_Licence.json. */
    public static final String ITEM = "SkyIslands_Island_Licence";
    /** Page id named by the item's right click (Secondary) action. */
    private static final String PAGE = "SkyIslands_Licence";
    /** Same number as MaxStack in the item file: licences always fit in one slot. */
    private static final int MAX = 99;
    private static final long CHECK_SECONDS = 5;
    private static final long FULL_NOTICE_MS = 300_000;

    private static final Map<UUID, Integer> LAST_DUE = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> FULL_NOTICE = new ConcurrentHashMap<>();
    private static ScheduledExecutorService scheduler;
    private static volatile IslandService islands;
    private static boolean warnedMissing;

    private IslandLicences() {
    }

    /** Plugin setup(), before assets load: the right-click page has to be known when the item file is read. */
    public static void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService service,
                               @Nonnull ComponentRegistryProxy<EntityStore> registry) {
        OpenCustomUIInteraction.registerCustomPageSupplier(plugin, IslandLicences.class, PAGE,
                (ref, accessor, player, context) -> onRightClick(service, player));
        islands = service;
        registry.registerSystem(new NoDropRequest());
        registry.registerSystem(new NoDrop());
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Licences");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(() -> checkAll(service), CHECK_SECONDS, CHECK_SECONDS, TimeUnit.SECONDS);
    }

    public static void stop() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
    }

    // ------------------------------------------------------------------ rules

    /** Set in the plugin's start(): before that the game's items aren't read yet, so a missing one means nothing. */
    private static volatile boolean loaded;

    /** Plugin start: every item is read by now, so the log can say if the licence is missing. */
    public static void itemsLoaded() {
        loaded = true;
        enabled();
    }

    /** False when the licence item didn't load; then no licence is asked for. */
    public static boolean enabled() {
        try {
            if (Item.getAssetMap().getAsset(ITEM) != null) return true;
        } catch (RuntimeException e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Licence item lookup failed");
        }
        if (loaded && !warnedMissing) {
            warnedMissing = true;
            LOG.at(Level.WARNING).log("[SkyIslands] The item " + ITEM + " didn't load: islands can be made without a licence.");
        }
        return false;
    }

    /** How many licences this player should hold now. Players without an island limit (ops) always hold one. */
    public static int due(@Nonnull IslandService service, @Nonnull PlayerRef player) {
        int max = service.maxIslandsFor(player);
        if (max == Integer.MAX_VALUE) return 1;
        return Math.clamp(max - service.registry().findAllByOwner(player.getUuid().toString()).size(), 0, MAX);
    }

    /** Pull #31: how many licences this player has left, or -1 when none is used up (no island limit, or licences are off). */
    public static int left(@Nonnull IslandService service, @Nonnull PlayerRef player) {
        return !enabled() || service.maxIslandsFor(player) == Integer.MAX_VALUE ? -1 : due(service, player);
    }

    /** Pull #33: My licences, and "Learn more" of the window without one. World thread. */
    public static void openPage(@Nonnull IslandService service, @Nonnull PlayerRef player) {
        int have = service.registry().findAllByOwner(player.getUuid().toString()).size(), max = service.maxIslandsFor(player), left = left(service, player);
        com.skyislands.ui.Sheet sheet = new com.skyislands.ui.Sheet("My licences").sign(com.skyislands.ui.Sheet.Sign.HOME)
                .hint("One licence lets you make one island. It is tied to your account.")
                .fact(com.skyislands.ui.Sheet.Sign.CHECK, "Island licences", left < 0 ? "No limit" : String.valueOf(left))
                .fact(com.skyislands.ui.Sheet.Sign.HOME, "Your islands", max == Integer.MAX_VALUE ? String.valueOf(have) : have + " / " + max);
        long wait = service.waitLeft(player);
        if (wait > 0) sheet.fact(com.skyislands.ui.Sheet.Sign.LOG, "Wait before the next island", IslandService.formatWait(wait));
        sheet.head("How to get more")
                .line("Delete one of your islands: its licence comes back to you.")
                .line("A higher rank can own more islands, so it comes with more licences.")
                .line("The staff can give a player more licences.");
        if (have > 0) sheet.go("My islands", "island delete");
        sheet.open(player);
    }

    /** Why this player can't use a licence now, or null if they have one on them. World thread. */
    @Nullable
    public static String missingReason(@Nonnull IslandService service, @Nonnull PlayerRef player) {
        if (!enabled()) return null;
        refresh(service, player);   // someone who just joined may not have had theirs yet
        if (held(player) > 0) return null;
        return due(service, player) > 0
                ? "You need an Island licence in your inventory. Free up a slot and it comes back within a few seconds."
                : "You need an Island licence to make an island, and you have none left.";
    }

    /** True if the licence is the item in the player's hand (or licences are off). World thread. */
    public static boolean inHand(@Nonnull PlayerRef player) {
        if (!enabled()) return true;
        Ref<EntityStore> ref = player.getReference();
        if (ref == null || !ref.isValid()) return false;
        try {
            return isLicence(InventoryComponent.getItemInHand(ref.getStore(), ref));
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Can't read the held item");
            return true;    // never lock a player out over this
        }
    }

    /** The licence line at the top of the creator menu, in the player's language. World thread. */
    @Nonnull
    public static String menuLine(@Nonnull IslandService service, @Nonnull PlayerRef player) {
        if (!enabled()) return "";
        if (service.maxIslandsFor(player) == Integer.MAX_VALUE) {
            return Fr.text(player, "Island licence: no limit for you.");
        }
        return Fr.text(player, "Island licences: " + held(player) + ". One is used only when you press the final Build button.");
    }

    // ------------------------------------------------------------------ right click

    @Nullable
    private static IslandCreatorPage onRightClick(IslandService service, PlayerRef player) {
        try {
            return IslandCreatorPage.forLicence(service, player);
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Licence right click failed for " + player.getUsername());
            return null;
        }
    }

    /**
     * Pull #24, "Get it" of the Testing Checklist: a licence handed out loose is taken back within seconds, because the count
     * no longer fits the account. So this asks for the player's own one. Returns what to tell the tester. World thread.
     */
    @Nonnull
    public static String forTester(@Nonnull PlayerRef player) {
        IslandService service = islands;
        if (service == null || !enabled()) return "The licence item isn't in the game. The log has why.";
        int before = held(player);
        if (before == 0) refresh(service, player);
        int now = held(player);
        if (before > 0) return "You already have your Island licence. It's in your inventory.";
        if (now > 0) return "Got your Island licence.";
        return due(service, player) > 0 ? "Your inventory is full. Make room, then press Get it again."
                : "You have no licence left: delete one of your islands first, then press Get it again.";
    }

    // ------------------------------------------------------------------ keeping the count right

    private static void checkAll(IslandService service) {
        try {
            if (!enabled()) return;
            for (World w : Universe.get().getWorlds().values()) {
                if (w.getPlayerCount() == 0) continue;
                w.execute(() -> {
                    for (PlayerRef p : new ArrayList<>(w.getPlayerRefs())) refresh(service, p);
                });
            }
        } catch (RuntimeException e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Licence check skipped");
        }
    }

    /** Sets the number of licences in this player's inventory to what they are due. World thread of the player. */
    public static void refresh(@Nonnull IslandService service, @Nonnull PlayerRef player) {
        if (!enabled()) return;
        Ref<EntityStore> ref = player.getReference();
        if (ref == null || !ref.isValid()) return;
        try {
            Store<EntityStore> store = ref.getStore();
            Player p = store.getComponent(ref, Player.getComponentType());
            if (p == null || p.getInventory() == null) return;
            Inventory inv = p.getInventory();
            int due = due(service, player);
            Integer before = LAST_DUE.put(player.getUuid(), due);
            int have = held(inv);
            if (have > due) {
                int left = take(inv.getCombinedArmorHotbarUtilityStorage(), have - due);
                take(inv.getBackpack(), left);
                if (before != null && before == due) {
                    player.sendMessage(Fr.raw(player, PREFIX + "Island licences are tied to their owner's account, so the extra one is gone."));
                }
            } else if (have < due) {
                give(service, player, inv, ref, store, due - have);
            }
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Licence check failed for " + player.getUsername());
        }
    }

    private static void give(IslandService service, PlayerRef player, Inventory inv, Ref<EntityStore> ref, Store<EntityStore> store, int amount) {
        ItemStack stack = new ItemStack(ITEM, amount);
        boolean given = false;
        if (inv.getCombinedHotbarFirst().canAddItemStack(stack)) {
            var tx = Player.giveItem(stack, ref, store);
            given = tx != null && tx.succeeded();
        }
        if (given) {
            FULL_NOTICE.remove(player.getUuid());
            // Pull #21: after a delete the licence comes back at once, but the wait still counts, so say how long
            long wait = service.waitLeft(player);
            player.sendMessage(Fr.raw(player, PREFIX + (wait > 0
                    ? "You have an Island licence again. You can make your next island in " + IslandService.formatWait(wait)
                    + ": take it in your hand and right click."
                    : "You have an Island licence. Take it in your hand and right click to make your island.")));
            return;
        }
        long now = System.currentTimeMillis();
        Long last = FULL_NOTICE.get(player.getUuid());
        if (last == null || now - last > FULL_NOTICE_MS) {
            FULL_NOTICE.put(player.getUuid(), now);
            player.sendMessage(Fr.raw(player, PREFIX + "Your inventory is full. Free up a slot to get your Island licence."));
        }
    }

    private static int held(PlayerRef player) {
        Ref<EntityStore> ref = player.getReference();
        if (ref == null || !ref.isValid()) return 0;
        Player p = ref.getStore().getComponent(ref, Player.getComponentType());
        return p == null || p.getInventory() == null ? 0 : held(p.getInventory());
    }

    private static int held(Inventory inv) {
        return count(inv.getCombinedArmorHotbarUtilityStorage()) + count(inv.getBackpack());
    }

    private static int count(@Nullable ItemContainer c) {
        int n = 0;
        for (short i = 0; c != null && i < c.getCapacity(); i++) {
            ItemStack s = c.getItemStack(i);
            if (isLicence(s)) n += s.getQuantity();
        }
        return n;
    }

    /** Removes up to {@code amount} licences; returns how many are still to remove. */
    private static int take(@Nullable ItemContainer c, int amount) {
        for (short i = 0; c != null && amount > 0 && i < c.getCapacity(); i++) {
            ItemStack s = c.getItemStack(i);
            if (!isLicence(s)) continue;
            int n = Math.min(amount, s.getQuantity());
            c.removeItemStackFromSlot(i, n);
            amount -= n;
        }
        return amount;
    }

    public static boolean isLicence(@Nullable ItemStack s) {
        return s != null && !s.isEmpty() && ITEM.equals(s.getItemId());
    }

    // ------------------------------------------------------------------ no dropping

    /** The player presses the drop key or drags a licence out of the inventory. */
    static final class NoDropRequest extends EntityEventSystem<EntityStore, DropItemEvent.PlayerRequest> {
        NoDropRequest() {
            super(DropItemEvent.PlayerRequest.class);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return Archetype.empty();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull DropItemEvent.PlayerRequest event) {
            if (event.isCancelled()) return;
            ItemContainer c = InventoryUtils.getSectionById(chunk.getReferenceTo(index), event.getInventorySectionId(), buffer);
            if (c == null || event.getSlotId() < 0 || event.getSlotId() >= c.getCapacity()) return;
            if (!isLicence(c.getItemStack(event.getSlotId()))) return;
            event.setCancelled(true);
            PlayerRef player = chunk.getComponent(index, PlayerRef.getComponentType());
            if (player != null) {
                player.sendMessage(Fr.raw(player, PREFIX + "Island licences are tied to your account and can't be dropped."));
            }
        }
    }

    /** Any other way an item ends up on the ground. */
    static final class NoDrop extends EntityEventSystem<EntityStore, DropItemEvent.Drop> {
        NoDrop() {
            super(DropItemEvent.Drop.class);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return Archetype.empty();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull DropItemEvent.Drop event) {
            if (!event.isCancelled() && isLicence(event.getItemStack())) event.setCancelled(true);
        }
    }
}
