package com.skyislands.checklist;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.portals.PortalFrames;
import com.skyislands.protect.IslandProtection;
import com.skyislands.util.Where;
import org.joml.Vector3d;
import org.joml.Vector3i;

import javax.annotation.Nonnull;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * BUG-004: what the game shows about one player at this moment, for a bug report, a test added in the game and an X. World thread.
 * Every part is read on its own: one that can't be read says so, and the rest still comes.
 */
final class DebugInfo {

    /** How far away the block a player looks at may be, in a report. */
    private static final double FAR = 30.0;
    private static volatile IslandService service;

    private DebugInfo() {
    }

    static void install(@Nonnull IslandService islands) {
        service = islands;
    }

    @Nonnull
    static ChecklistReport.Snapshot take(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        ChecklistReport.Snapshot s = new ChecklistReport.Snapshot();
        s.time = now();
        s.version = com.skyislands.SkyIslandsPlugin.VERSION;
        s.player = player.getUsername();
        s.world = world(store);
        s.position = position(player);
        s.facing = facing(player);
        s.heldItem = heldItem(ref, store);
        s.lookedAt = lookedAt(ref, store, FAR);
        s.island = island(player, store);
        s.menu = menu(ref, store);
        s.recentErrors = ErrorTail.recent();
        return s;
    }

    static String now() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
    }

    private static String world(Store<EntityStore> store) {
        try {
            World w = store.getExternalData().getWorld();
            return w == null ? "none" : w.getName();
        } catch (RuntimeException | LinkageError e) {
            return "could not read";
        }
    }

    static String position(PlayerRef player) {
        try {
            Vector3d p = player.getTransform().getPosition();
            return String.format(Locale.ROOT, "%.1f %.1f %.1f", p.x, p.y, p.z);
        } catch (RuntimeException | LinkageError e) {
            return "could not read";
        }
    }

    private static String facing(PlayerRef player) {
        try {
            Rotation3f look = player.getHeadRotation();
            Vector3d d = new Transform(player.getTransform().getPosition(), look).getDirection();
            return String.format(Locale.ROOT, "%s (yaw %.0f, pitch %.0f)", Where.facing(d.x, d.z), Math.toDegrees(look.yaw()), Math.toDegrees(look.pitch()));
        } catch (RuntimeException | LinkageError e) {
            return "could not read";
        }
    }

    /** The item in the hand as "id xN", or "nothing". */
    static String heldItem(Ref<EntityStore> ref, Store<EntityStore> store) {
        try {
            ItemStack s = InventoryComponent.getItemInHand(store, ref);
            if (s == null || s.isEmpty()) return "nothing";
            return s.getItemId() + " x" + s.getQuantity();
        } catch (RuntimeException | LinkageError e) {
            return "could not read";
        }
    }

    /** The item id in the hand, or null when there is none. */
    static String heldItemId(Ref<EntityStore> ref, Store<EntityStore> store) {
        try {
            ItemStack s = InventoryComponent.getItemInHand(store, ref);
            return s == null || s.isEmpty() ? null : s.getItemId();
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }

    static String lookedAt(Ref<EntityStore> ref, Store<EntityStore> store, double reach) {
        try {
            Vector3i b = TargetUtil.getTargetBlock(ref, reach, store);
            if (b == null) return "nothing within " + (int) reach + " blocks";
            World world = store.getExternalData().getWorld();
            int id = PortalFrames.blockAt(world.getChunkStore(), b.x, b.y, b.z);
            BlockType type = id < 0 ? null : BlockType.getAssetMap().getAsset(id);
            return (type == null ? "a block that could not be read" : type.getId()) + " (" + b.x + " " + b.y + " " + b.z + ")";
        } catch (RuntimeException | LinkageError e) {
            return "could not read";
        }
    }

    private static String island(PlayerRef player, Store<EntityStore> store) {
        try {
            IslandService islands = service;
            if (islands == null || !IslandService.isSkyWorld(store.getExternalData().getWorld())) return "none";
            Vector3d p = player.getTransform().getPosition();
            IslandPlot plot = new IslandProtection(islands.registry()).plotAt((int) Math.floor(p.x), (int) Math.floor(p.z));
            return plot == null ? "none" : plot.id() + " (" + (plot.isStarter() ? "the server's" : "owner " + plot.ownerName()) + ")";
        } catch (RuntimeException | LinkageError e) {
            return "could not read";
        }
    }

    /** The menu that was open, by the name of its class: a bug is often in a menu. */
    private static String menu(Ref<EntityStore> ref, Store<EntityStore> store) {
        try {
            Player p = store.getComponent(ref, Player.getComponentType());
            CustomUIPage open = p == null ? null : p.getPageManager().getCustomPage();
            return open == null ? "none" : open.getClass().getSimpleName();
        } catch (RuntimeException | LinkageError e) {
            return "could not read";
        }
    }

    /** The place where the player stands, in this world. Null when it can't be read. */
    static ChecklistData.Place place(PlayerRef player, Store<EntityStore> store) {
        try {
            World world = store.getExternalData().getWorld();
            Vector3d p = player.getTransform().getPosition();
            ChecklistData.Place place = new ChecklistData.Place();
            place.world = world == null ? "" : world.getName();
            place.x = p.x;
            place.y = p.y;
            place.z = p.z;
            return place;
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
    }
}
