package com.skyislands.command;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.Inventory;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.protect.StarterChest;

import javax.annotation.Nonnull;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Former /island glider. No longer registered (IslandCommand skips ShrineService.addTo); kept only so
 * ShrineService still compiles. Safe to delete together with ShrineService.addTo and its import.
 */
public final class GliderCommand extends AbstractPlayerCommand {

    private static final long COOLDOWN_MS = 10L * 60L * 1000L;
    private static final Map<UUID, Long> LAST_GIVEN = new ConcurrentHashMap<>();

    public GliderCommand() {
        super("glider", "Get a glider for flying between islands");
        setPermissionGroup(GameMode.Adventure);
    }

    @Override
    protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                           @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
        Player p = store.getComponent(ref, Player.getComponentType());
        if (p == null || p.getInventory() == null) {
            IslandCommand.say(ctx, "Your inventory is not available right now.");
            return;
        }
        Inventory inv = p.getInventory();
        if (hasGlider(inv)) {
            IslandCommand.say(ctx, "You already carry a glider. Hold it and press the primary action while falling to open it.");
            return;
        }
        long now = System.currentTimeMillis();
        Long last = LAST_GIVEN.get(player.getUuid());
        if (last != null && now - last < COOLDOWN_MS) {
            long secs = (COOLDOWN_MS - (now - last) + 999) / 1000;
            IslandCommand.say(ctx, "A new glider can be issued in " + (secs / 60) + "m " + (secs % 60) + "s.");
            return;
        }
        ItemStack glider = new ItemStack(StarterChest.GLIDER_ID, 1);
        if (!inv.getCombinedHotbarFirst().canAddItemStack(glider)) {
            IslandCommand.say(ctx, "Your inventory is full. Make room and try again.");
            return;
        }
        var tx = Player.giveItem(glider, ref, store);
        if (tx == null || !tx.succeeded()) {
            IslandCommand.say(ctx, "Could not issue a glider. Make room in your inventory and try again.");
            return;
        }
        LAST_GIVEN.put(player.getUuid(), now);
        IslandCommand.say(ctx, "A glider has been issued. Hold it, jump, and press the primary action in the air to open it.");
    }

    private static boolean hasGlider(Inventory inv) {
        try {
            return inv.getCombinedArmorHotbarUtilityStorage().countItemStacks(s -> isUsableGlider(s)) > 0
                    || inv.getBackpack().countItemStacks(s -> isUsableGlider(s)) > 0;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean isUsableGlider(ItemStack s) {
        return s != null && !s.isEmpty() && StarterChest.GLIDER_ID.equals(s.getItemId()) && !s.isBroken();
    }
}
