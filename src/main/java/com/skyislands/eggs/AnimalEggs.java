package com.skyislands.eggs;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.Inventory;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.skyislands.IslandService;
import com.skyislands.portals.PortalFrames;
import com.skyislands.protect.IslandProtection;
import com.skyislands.social.Fr;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Pull #21: animal eggs, for selling at the market. Hold one on an island where you may build and right click: the
 * animal comes out next to you and the egg is used up. Only staff can make them (/iadmin egg).
 *
 * <p>The right click works like the Island licence's: the item asks for a page, and the page answers with none after
 * starting the hatching. The animals' role names aren't confirmed against the server; the names below are tried in order,
 * and an egg whose animal doesn't exist can't be made (and says so) instead of being wasted.
 */
public final class AnimalEggs {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final String PREFIX = "[Sky Islands] ";
    public static final int MAX_STACK = 16;
    private static final long CLICK_MS = 700;
    /** Most animals from eggs (any animal of these kinds) on one island: too many of them slow the server down. animalsPerIsland in market-config.json. */
    public static volatile int mostPerIsland = 40;

    /** An animal: the end of its item and page id, its name, and the role names to try. */
    private record Animal(Class<?> tag, String id, String name, String... roles) {
        String item() {
            return "SkyIslands_Egg_" + id;
        }
    }

    /** One empty class per egg: the server keeps a page's id by its class, so eight pages can't share one. */
    private static final class Cow { }
    private static final class Pig { }
    private static final class Sheep { }
    private static final class Chicken { }
    private static final class Goat { }
    private static final class Horse { }
    private static final class Rabbit { }

    private static final List<Animal> ALL = List.of(
            new Animal(Cow.class, "Cow", "cow", "Cow", "Cow_Adult", "Livestock_Cow"),
            new Animal(Pig.class, "Pig", "pig", "Pig", "Pig_Adult", "Livestock_Pig"),
            new Animal(Sheep.class, "Sheep", "sheep", "Sheep", "Sheep_Adult", "Livestock_Sheep"),
            new Animal(Chicken.class, "Chicken", "chicken", "Chicken", "Chicken_Adult", "Livestock_Chicken"),
            new Animal(Goat.class, "Goat", "goat", "Goat", "Goat_Adult", "Livestock_Goat"),
            new Animal(Horse.class, "Horse", "horse", "Horse", "Horse_Adult", "Livestock_Horse"),
            new Animal(Rabbit.class, "Rabbit", "rabbit", "Rabbit", "Bunny", "Livestock_Rabbit"));

    private static final Map<UUID, Long> LAST_CLICK = new ConcurrentHashMap<>();
    private static IslandProtection protection;

    private AnimalEggs() {
    }

    /** Plugin setup(), before assets load: the right-click pages have to be known when the item files are read. */
    public static void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService service) {
        protection = new IslandProtection(service.registry());
        for (Animal a : ALL) {
            OpenCustomUIInteraction.registerCustomPageSupplier(plugin, a.tag(), a.item(),
                    (ref, accessor, player, context) -> {
                        onRightClick(player, a);
                        return null;
                    });
        }
    }

    /** "cow, pig, sheep, ..." */
    @Nonnull
    public static String names() {
        return String.join(", ", ALL.stream().map(Animal::name).toList());
    }

    /** Pull #38: an egg in the shop: the animal's English name and the item. */
    public record Egg(@Nonnull String name, @Nonnull String item) {
    }

    /** Pull #38: the eggs whose animal and item this server has. */
    @Nonnull
    public static List<Egg> onSale() {
        List<Egg> out = new ArrayList<>();
        for (Animal a : ALL) if (role(a) != null && Item.getAssetMap().getAsset(a.item()) != null) out.add(new Egg(a.name(), a.item()));
        return out;
    }

    /** Pull #38: one more of this egg fits in the bag. World thread. */
    public static boolean room(@Nonnull Ref<EntityStore> ref, @Nonnull Egg egg) {
        Player p = ref.getStore().getComponent(ref, Player.getComponentType());
        return p != null && p.getInventory() != null && p.getInventory().getCombinedHotbarFirst().canAddItemStack(new ItemStack(egg.item(), 1));
    }

    /** Pull #38: puts one bought egg in the bag; false when it isn't there. World thread. */
    public static boolean sell(@Nonnull Ref<EntityStore> ref, @Nonnull Egg egg) {
        Animal a = byName(egg.name());
        return a != null && give(ref, a, 1);
    }

    /** Pull #38: how many of this egg are in the bag. World thread. */
    public static int have(@Nonnull Ref<EntityStore> ref, @Nonnull Egg egg) {
        Player p = ref.getStore().getComponent(ref, Player.getComponentType());
        return p == null || p.getInventory() == null ? 0
                : p.getInventory().getCombinedHotbarFirst().countItemStacks(s -> egg.item().equals(s.getItemId()));
    }

    /** The animals this server doesn't have, for /iadmin egg list. */
    @Nonnull
    public static List<String> missing() {
        List<String> out = new ArrayList<>();
        for (Animal a : ALL) if (role(a) == null) out.add(a.name());
        return out;
    }

    @Nullable
    private static Animal byName(String s) {
        String t = com.skyislands.command.FrenchCommands.word(s).strip().toLowerCase(Locale.ROOT);
        for (Animal a : ALL) if (a.name().equals(t)) return a;
        return null;
    }

    @Nullable
    private static String role(Animal a) {
        try {
            NPCPlugin npc = NPCPlugin.get();
            for (String r : a.roles()) if (npc.hasRoleName(r)) return r;
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Animal eggs: role lookup failed");
        }
        return null;
    }

    /** /iadmin egg. World thread. Puts eggs in this staff member's inventory; returns what to tell them. */
    @Nonnull
    public static String make(@Nonnull PlayerRef player, @Nonnull String animal, int amount) {
        Animal a = byName(animal);
        if (a == null) return "There's no egg called " + animal + ". Pick one of: " + names() + ".";
        if (role(a) == null) return "This server has no animal called " + a.name() + ", so its egg can't be made.";
        if (Item.getAssetMap().getAsset(a.item()) == null) return "The egg items didn't load on this server.";
        Ref<EntityStore> ref = player.getReference();
        if (ref == null || !ref.isValid()) return "Try again in a moment.";
        int n = Math.clamp(amount, 1, MAX_STACK);
        return give(ref, a, n) ? "Made " + n + " egg(s): " + a.name() + "." : "Your inventory is full.";
    }

    private static boolean give(Ref<EntityStore> ref, Animal a, int n) {
        Player p = ref.getStore().getComponent(ref, Player.getComponentType());
        ItemStack stack = new ItemStack(a.item(), n);
        if (p == null || p.getInventory() == null || !p.getInventory().getCombinedHotbarFirst().canAddItemStack(stack)) return false;
        var tx = Player.giveItem(stack, ref, ref.getStore());
        return tx != null && tx.succeeded();
    }

    // ------------------------------------------------------------------ hatching

    private static void onRightClick(PlayerRef player, Animal a) {
        long now = System.currentTimeMillis();
        Long last = LAST_CLICK.put(player.getUuid(), now);
        if (last != null && now - last < CLICK_MS) return;
        Ref<EntityStore> ref = player.getReference();
        if (ref == null || !ref.isValid()) return;
        World world = ref.getStore().getExternalData().getWorld();
        // a moment later: nothing may be added to the world while the click itself is still being handled
        world.execute(() -> {
            try {
                String problem = hatch(player, world, a);
                if (problem != null) player.sendMessage(Fr.raw(player, PREFIX + problem));
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Animal egg failed for " + player.getUsername());
            }
        });
    }

    /** World thread. Null when the animal is out, else why not (the egg is kept then). */
    @Nullable
    private static String hatch(PlayerRef player, World world, Animal a) {
        Ref<EntityStore> ref = player.getReference();
        if (ref == null || !ref.isValid()) return null;
        Vector3d pos = player.getTransform().getPosition();
        int x = (int) Math.floor(pos.x), y = (int) Math.floor(pos.y), z = (int) Math.floor(pos.z);
        if (!IslandService.isSkyWorld(world) || protection.plotAt(x, z) == null || !protection.canBuildAt(player, x, z)) {
            return "An egg only hatches on an island where you may build.";
        }
        String role = role(a);
        if (role == null) return "This animal doesn't exist on this server. You keep the egg.";
        if (living(ref.getStore(), protection.plotAt(x, z)) >= mostPerIsland) return "This island has all the animals it can hold. You keep the egg.";
        Vector3d spot = freeSpot(player, world, x, y, z);
        if (spot == null) return "There's no room for an animal here. Stand on open, flat ground.";
        Store<EntityStore> store = ref.getStore();
        Player p = store.getComponent(ref, Player.getComponentType());
        if (p == null || p.getInventory() == null || !takeOne(p.getInventory(), a.item())) return null;   // already used
        boolean out = false;
        try {
            NPCPlugin npc = NPCPlugin.get();
            var pair = npc.spawnEntity(store, npc.getIndex(role), spot, Rotation3f.lookAt(pos.x - spot.x, 0.0, pos.z - spot.z), null,
                    (n, holder, st) -> {
                    }, null);
            out = pair != null && pair.first() != null && pair.first().isValid();
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not bring out a " + role);
        }
        if (!out) {
            give(ref, a, 1);
            return "The animal couldn't come out here. You keep the egg.";
        }
        LOG.at(Level.INFO).log("[SkyIslands] " + player.getUsername() + " hatched a " + a.name() + " at " + (int) spot.x + ", " + (int) spot.y + ", " + (int) spot.z);
        return null;
    }

    /** How many of our kinds of animals are on this island now (the loaded part of it). World thread. */
    private static int living(Store<EntityStore> store, com.skyislands.grid.IslandPlot plot) {
        int[] n = {0};
        java.util.Set<String> roles = new java.util.HashSet<>();
        for (Animal a : ALL) {
            String r = role(a);
            if (r != null) roles.add(r);
        }
        java.util.function.BiConsumer<com.hypixel.hytale.component.ArchetypeChunk<EntityStore>, com.hypixel.hytale.component.CommandBuffer<EntityStore>> visit = (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var npc = chunk.getComponent(i, com.hypixel.hytale.server.npc.components.NPCComponent.getComponentType());
                var at = chunk.getComponent(i, com.hypixel.hytale.server.core.modules.entity.component.TransformComponent.getComponentType());
                if (npc == null || at == null || !roles.contains(npc.getRoleName())) continue;
                com.skyislands.grid.IslandPlot here = protection.plotAt((int) Math.floor(at.getPosition().x), (int) Math.floor(at.getPosition().z));
                if (here != null && here.id().equals(plot.id())) n[0]++;
            }
        };
        try {
            store.forEachChunk(com.hypixel.hytale.server.npc.components.NPCComponent.getComponentType(), visit);
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not count an island's animals");
        }
        return n[0];
    }

    private static boolean takeOne(Inventory inv, String item) {
        for (ItemContainer c : new ItemContainer[]{inv.getCombinedHotbarFirst(), inv.getCombinedArmorHotbarUtilityStorage()}) {
            for (short i = 0; c != null && i < c.getCapacity(); i++) {
                ItemStack s = c.getItemStack(i);
                if (s == null || s.isEmpty() || !item.equals(s.getItemId())) continue;
                c.removeItemStackFromSlot(i, 1);
                return true;
            }
        }
        return false;
    }

    /** Two blocks from the player, on solid ground with two free blocks above it, still on land they may build on. */
    @Nullable
    private static Vector3d freeSpot(PlayerRef player, World world, int x, int y, int z) {
        ChunkStore cs = world.getChunkStore();
        for (int[] d : new int[][]{{0, 2}, {2, 0}, {0, -2}, {-2, 0}, {2, 2}, {-2, 2}, {2, -2}, {-2, -2}, {0, 1}, {1, 0}, {0, -1}, {-1, 0}, {0, 0}}) {
            int bx = x + d[0], bz = z + d[1];
            if (!protection.canBuildAt(player, bx, bz)) continue;
            for (int by = y + 1; by >= y - 1; by--) {
                if (solid(cs, bx, by - 1, bz) && open(cs, bx, by, bz) && open(cs, bx, by + 1, bz)) return new Vector3d(bx + 0.5, by + 0.05, bz + 0.5);
            }
        }
        return null;
    }

    private static boolean solid(ChunkStore cs, int x, int y, int z) {
        int b = PortalFrames.blockAt(cs, x, y, z);
        return b > 0 && !plant(b);
    }

    private static boolean open(ChunkStore cs, int x, int y, int z) {
        int b = PortalFrames.blockAt(cs, x, y, z);
        return b == 0 || b > 0 && plant(b);
    }

    private static boolean plant(int id) {
        BlockType t = BlockType.getAssetMap().getAsset(id);
        return t != null && t.getId() != null && t.getId().startsWith("Plant_");
    }
}
