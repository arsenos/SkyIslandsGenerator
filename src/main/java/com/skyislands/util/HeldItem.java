package com.skyislands.util;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.UnarmedInteractions;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Pull #31: what the player holds or wears, for our own F key. */
public final class HeldItem {

    private HeldItem() {
    }

    /**
     * World thread. True when something in the hand, in the off hand or worn does its own thing on F (a glider): then F is
     * for that, and not for a Character Card or a ride. An item that only has the bare hand's F doesn't count.
     */
    public static boolean usesF(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        try {
            if (ownUse(InventoryComponent.getItemInHand(store, ref))) return true;
            InventoryComponent.Utility off = store.getComponent(ref, InventoryComponent.Utility.getComponentType());
            if (off != null && ownUse(off.getActiveItem())) return true;
            InventoryComponent.Armor worn = store.getComponent(ref, InventoryComponent.Armor.getComponentType());
            if (worn == null || worn.getInventory() == null) return false;
            for (short i = 0; i < worn.getInventory().getCapacity(); i++) if (ownUse(worn.getInventory().getItemStack(i))) return true;
        } catch (RuntimeException | LinkageError e) {
            // can't be read: our key works as before
        }
        return false;
    }

    private static boolean ownUse(@Nullable ItemStack stack) {
        if (stack == null || ItemStack.isEmpty(stack) || stack.getItem() == null) return false;
        Object use = stack.getItem().getInteractions().get(InteractionType.Use);
        if (use == null) return false;
        UnarmedInteractions hand = UnarmedInteractions.getAssetMap().getAsset(UnarmedInteractions.DEFAULT_UNARMED_ID);
        return hand == null || !use.equals(hand.getInteractions().get(InteractionType.Use));
    }
}
