package com.skyislands.market;

import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.skyislands.portals.PortalFrames;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;
import java.util.logging.Level;

/**
 * Stall chest access (world thread only). Reading a container's contents and taking items use methods
 * looked up at runtime (countItemStacks, removeItemStack, ItemStack quantity), the same way Bounties takes
 * turn-in items, so a renamed method only switches the feature off with one log line.
 */
public final class ChestAccess {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static volatile boolean warnedRead, warnedQty;

    private ChestAccess() {
    }

    /** Does this block keep items (chest, barrel, ...)? Same check as the island protection. */
    static boolean isContainer(@Nullable BlockType type) {
        if (type == null) return false;
        Holder<ChunkStore> template = type.getBlockEntity();
        return template != null && template.getComponent(ItemContainerBlock.getComponentType()) != null;
    }

    /** True if the block at (x, y, z) is a container block. False if not, or not loaded. */
    public static boolean isContainerAt(@Nonnull World world, int x, int y, int z) {
        int id = PortalFrames.blockAt(world.getChunkStore(), x, y, z);
        if (id <= 0) return false;
        BlockType t = BlockType.getAssetMap().getAsset(id);
        return isContainer(t);
    }

    /** The item container of the block at (x, y, z), or null (no container there, or not loaded). */
    @Nullable
    public static SimpleItemContainer container(@Nonnull World world, int x, int y, int z) {
        try {
            ItemContainerBlock box = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x, y, z);
            return box == null ? null : box.getItemContainer();
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static void markDirty(@Nonnull World world, int x, int y, int z) {
        try {
            BlockModule.BlockStateInfo info = BlockModule.getComponent(BlockModule.BlockStateInfo.getComponentType(), world, x, y, z);
            if (info != null) info.markNeedsSaving();
        } catch (RuntimeException ignored) {
            // cosmetic
        }
    }

    /** Item id -> total amount in the container. Null if the contents can't be read on this server. */
    @Nullable
    public static Map<String, Integer> contents(@Nonnull Object container) {
        Method count = null;
        for (Method m : container.getClass().getMethods()) {
            if (m.getName().equals("countItemStacks") && m.getParameterCount() == 1
                    && m.getParameterTypes()[0].isAssignableFrom(Predicate.class)) {
                count = m;
                break;
            }
        }
        if (count == null) {
            if (!warnedRead) LOG.at(Level.WARNING).log("[SkyIslands] Market: containers have no countItemStacks(Predicate) on this server; stall stock can't be read.");
            warnedRead = true;
            return null;
        }
        Map<String, Integer> out = new LinkedHashMap<>();
        Predicate<ItemStack> visit = s -> {
            if (s == null || s.isEmpty()) return false;
            String id = s.getItemId();
            if (id == null) return false;
            out.merge(id, quantity(s), Integer::sum);
            return true;
        };
        try {
            count.trySetAccessible();
            count.invoke(container, visit);
            return out;
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Market: could not read a stall chest");
            return null;
        }
    }

    /** Amount in a stack (getQuantity / getAmount / getCount, looked up at runtime); 1 if unknown. */
    static int quantity(@Nonnull ItemStack s) {
        for (String name : new String[]{"getQuantity", "getAmount", "getCount"}) {
            try {
                Method m = s.getClass().getMethod(name);
                Object v = m.invoke(s);
                if (v instanceof Number n) return Math.max(0, n.intValue());
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // next name
            }
        }
        if (!warnedQty) LOG.at(Level.WARNING).log("[SkyIslands] Market: item stacks have no quantity getter; each stack counts as 1.");
        warnedQty = true;
        return 1;
    }

    /** Takes exactly amount of item from the container, or nothing (same reflection as Bounties' turn-in). */
    static boolean take(@Nonnull Object container, @Nonnull String item, int amount) {
        try {
            ItemStack stack = new ItemStack(item, amount);
            Method can = stackMethod(container, "canRemoveItemStack");
            Method remove = stackMethod(container, "removeItemStack");
            if (remove == null) return false;
            if (can != null && Boolean.FALSE.equals(can.invoke(container, stack))) return false;
            Object tx = remove.invoke(container, stack);
            if (tx == null) return false;
            Method ok = tx.getClass().getMethod("succeeded");
            ok.trySetAccessible();
            return Boolean.TRUE.equals(ok.invoke(tx));
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Market: could not take " + item + " from a stall chest");
            return false;
        }
    }

    /** Puts a stack back into a stall chest (after a failed sale). True if it all went in. */
    public static boolean put(@Nonnull SimpleItemContainer container, @Nonnull ItemStack stack) {
        try {
            var tx = container.addItemStack(stack);
            return tx != null && tx.succeeded();
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Nullable
    private static Method stackMethod(Object target, String name) {
        for (Method m : target.getClass().getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == 1
                    && m.getParameterTypes()[0].isAssignableFrom(ItemStack.class)) {
                m.trySetAccessible();
                return m;
            }
        }
        return null;
    }
}
