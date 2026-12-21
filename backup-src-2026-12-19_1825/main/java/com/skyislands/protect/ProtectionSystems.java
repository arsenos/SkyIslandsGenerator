package com.skyislands.protect;

import com.hypixel.hytale.component.Archetype;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import org.joml.Vector3d;
import org.joml.Vector3i;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * ECS event systems that enforce island protection. Modelled on the server's own
 * TriggerVolumeRuleSystems (NoBuild / NoDestroy / NoDoorOpen / NoUseBlock / DamageRuleFilter):
 * the event is invoked on the acting entity's ref, and cancelling it stops the action.
 */
public final class ProtectionSystems {

    private ProtectionSystems() {
    }

    /** Register every protection system. Call once from the plugin's setup(). */
    public static void registerAll(@Nonnull ComponentRegistryProxy<EntityStore> registry,
                                   @Nonnull IslandProtection protection) {
        registry.registerSystem(new BreakBlock(protection));
        registry.registerSystem(new DamageBlock(protection));
        registry.registerSystem(new PlaceBlock(protection));
        registry.registerSystem(new UseBlock(protection));
        registry.registerSystem(new Pvp(protection));
        registry.registerSystem(new SoftLanding());
    }

    // ------------------------------------------------------------------ shared helpers

    /** The protected island at this block, if the event is in the sky world's main grid; else null. */
    @Nullable
    static IslandPlot protectedPlot(IslandProtection protection, CommandBuffer<EntityStore> buffer,
                                    @Nullable ChunkGrid grid, @Nullable Vector3i pos) {
        if (pos == null || (grid != null && !grid.isMainChunkGrid())) return null;
        World world = buffer.getExternalData().getWorld();
        if (!IslandService.isSkyWorld(world)) return null;
        return protection.plotAt(pos.x, pos.z);
    }

    @Nullable
    static PlayerRef actor(ArchetypeChunk<EntityStore> chunk, int index) {
        return chunk.getComponent(index, PlayerRef.getComponentType());
    }

    /** Does this block keep items (chest, barrel, ...)? Checked via its block-entity template. */
    static boolean isContainer(@Nullable BlockType type) {
        if (type == null) return false;
        Holder<ChunkStore> template = type.getBlockEntity();
        return template != null && template.getComponent(ItemContainerBlock.getComponentType()) != null;
    }

    private abstract static class Base<E extends com.hypixel.hytale.component.system.EcsEvent>
            extends EntityEventSystem<EntityStore, E> {
        final IslandProtection protection;

        Base(Class<E> type, IslandProtection protection) {
            super(type);
            this.protection = protection;
        }

        @Override
        public Query<EntityStore> getQuery() {
            return Archetype.empty(); // every entity; non-players are let through in handle()
        }
    }

    // ------------------------------------------------------------------ block systems

    static final class BreakBlock extends Base<BreakBlockEvent> {
        BreakBlock(IslandProtection p) {
            super(BreakBlockEvent.class, p);
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull BreakBlockEvent event) {
            if (event.isCancelled()) return;
            PlayerRef player = actor(chunk, index);
            if (player == null) return;
            IslandPlot plot = protectedPlot(protection, buffer, event.getChunkGrid(), event.getTargetBlock());
            if (plot != null && !IslandProtection.canBuild(player, plot)) {
                event.setCancelled(true);
                protection.deny(player, plot, "break blocks");
            }
        }
    }

    /** Stops mining progress (cracks) too, so the block isn't visibly damaged. */
    static final class DamageBlock extends Base<DamageBlockEvent> {
        DamageBlock(IslandProtection p) {
            super(DamageBlockEvent.class, p);
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull DamageBlockEvent event) {
            if (event.isCancelled()) return;
            PlayerRef player = actor(chunk, index);
            if (player == null) return;
            IslandPlot plot = protectedPlot(protection, buffer, event.getChunkGrid(), event.getTargetBlock());
            if (plot != null && !IslandProtection.canBuild(player, plot)) {
                event.setCancelled(true);
                protection.deny(player, plot, "break blocks");
            }
        }
    }

    static final class PlaceBlock extends Base<PlaceBlockEvent> {
        PlaceBlock(IslandProtection p) {
            super(PlaceBlockEvent.class, p);
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            if (event.isCancelled()) return;
            PlayerRef player = actor(chunk, index);
            if (player == null) return;
            IslandPlot plot = protectedPlot(protection, buffer, event.getChunkGrid(), event.getTargetBlock());
            if (plot != null && !IslandProtection.canBuild(player, plot)) {
                event.setCancelled(true);
                protection.deny(player, plot, "place blocks");
            }
        }
    }

    /**
     * The F-key "use" on a block. Doors and containers follow the island's flags; harvesting crops
     * is members-only; anything else (benches, signs, ...) stays usable by visitors.
     */
    static final class UseBlock extends Base<UseBlockEvent.Pre> {
        UseBlock(IslandProtection p) {
            super(UseBlockEvent.Pre.class, p);
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull UseBlockEvent.Pre event) {
            if (event.isCancelled()) return;
            PlayerRef player = actor(chunk, index);
            if (player == null) return;
            IslandPlot plot = protectedPlot(protection, buffer, event.getChunkGrid(), event.getTargetBlock());
            if (plot == null || IslandProtection.canBuild(player, plot)) return;
            BlockType type = event.getBlockType();
            if (type == null) return;
            IslandFlags flags = IslandFlags.get();
            String what = null;
            if (type.isDoor()) {
                if (plot.isStarter() || !flags.get(plot.id(), IslandFlags.Flag.VISITORS_CAN_OPEN_DOORS)) {
                    what = "open doors";
                }
            } else if (isContainer(type)) {
                if (plot.isStarter() || !flags.get(plot.id(), IslandFlags.Flag.VISITORS_CAN_USE_CONTAINERS)) {
                    what = "open containers";
                }
            } else if (type.getFarming() != null) {
                what = "harvest crops";
            }
            if (what != null) {
                event.setCancelled(true);
                protection.deny(player, plot, what);
            }
        }
    }

    // ------------------------------------------------------------------ PvP

    /**
     * Cancels player-vs-player damage when the victim stands on an island whose pvp flag is off
     * (default). The Starter Lobby never allows PvP. Runs in the damage "filter" group, like the
     * built-in DamageRuleFilter.
     */
    static final class Pvp extends DamageEventSystem {
        private final IslandProtection protection;

        Pvp(IslandProtection protection) {
            this.protection = protection;
        }

        @Override
        public SystemGroup<EntityStore> getGroup() {
            return DamageModule.get().getFilterDamageGroup();
        }

        @Override
        public Query<EntityStore> getQuery() {
            return TransformComponent.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull Damage damage) {
            if (damage.isCancelled()) return;
            if (chunk.getComponent(index, Player.getComponentType()) == null) return; // victim not a player
            if (!(damage.getSource() instanceof Damage.EntitySource src)) return;     // includes projectiles
            Ref<EntityStore> attacker = src.getRef();
            if (attacker == null || !attacker.isValid()) return;
            if (buffer.getComponent(attacker, Player.getComponentType()) == null) return;
            if (!IslandService.isSkyWorld(buffer.getExternalData().getWorld())) return;
            TransformComponent t = chunk.getComponent(index, TransformComponent.getComponentType());
            if (t == null) return;
            Vector3d pos = t.getPosition();
            IslandPlot plot = protection.plotAt((int) Math.floor(pos.x), (int) Math.floor(pos.z));
            if (plot == null) return;
            if (plot.isStarter() || !IslandFlags.get().get(plot.id(), IslandFlags.Flag.PVP)) {
                damage.setCancelled(true);
                PlayerRef who = buffer.getComponent(attacker, PlayerRef.getComponentType());
                if (who != null) protection.deny(who, plot, "fight other players");
            }
        }
    }

    /**
     * No fall damage near the bottom of the sky world (inside the coloured abyss fog), so players who
     * jump off an island and see the floor coming survive the landing.
     */
    static final class SoftLanding extends DamageEventSystem {
        static final java.util.Set<java.util.UUID> HINTED = java.util.concurrent.ConcurrentHashMap.newKeySet();

        @Override
        public SystemGroup<EntityStore> getGroup() {
            return DamageModule.get().getFilterDamageGroup();
        }

        @Override
        public Query<EntityStore> getQuery() {
            return TransformComponent.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull Damage damage) {
            if (damage.isCancelled()) return;
            if (damage.getCause() != com.hypixel.hytale.server.core.modules.entity.damage.DamageCause.FALL) return;
            if (chunk.getComponent(index, Player.getComponentType()) == null) return;
            if (!IslandService.isSkyWorld(buffer.getExternalData().getWorld())) return;
            TransformComponent t = chunk.getComponent(index, TransformComponent.getComponentType());
            if (t == null || t.getPosition().y > com.skyislands.worldgen.SkyIslandsWorldGen.CLOUD_MAX_TOP_Y + 3) return;
            // only a landing on the cloud bed is soft (fall damage stays normal everywhere else)
            var w = buffer.getExternalData().getWorld();
            int cloud = com.skyislands.portals.PortalFrames.blockIdByName(com.skyislands.worldgen.SkyIslandsWorldGen.CLOUD_BLOCKS);
            int bx = (int) Math.floor(t.getPosition().x), bz = (int) Math.floor(t.getPosition().z);
            int by = (int) Math.floor(t.getPosition().y + 0.01);
            boolean onCloud = false;
            for (int y = by; y >= by - 2 && !onCloud; y--) {
                if (cloud > 0 && com.skyislands.portals.PortalFrames.blockAt(w.getChunkStore(), bx, y, bz) == cloud) onCloud = true;
            }
            if (!onCloud) return;
            damage.setCancelled(true);
            PlayerRef pr = actor(chunk, index);
            if (pr != null && HINTED.add(pr.getUuid())) {
                pr.sendMessage(com.hypixel.hytale.server.core.Message.raw(
                        "[Sky Islands] The bottom of the sky caught you. Use /island home to fly back to your island, or /island lobby."));
            }
        }
    }
}
