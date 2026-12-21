package com.skyislands.moderation;

import com.hypixel.hytale.component.Archetype;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistry;
import com.skyislands.protect.IslandFlags;
import com.skyislands.protect.IslandProtection;
import org.joml.Vector3d;
import org.joml.Vector3i;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.logging.Level;

/**
 * ECS systems for moderation. None of them ever cancels anything:
 * <ul>
 *   <li>{@link GriefBreak} / {@link GriefPlace}: feed the grief log. Event order against the
 *       protection systems can't be set with the API we use, so they don't rely on it: the block is
 *       read at event time and again a moment later ({@link GriefLog#noteEdit}); only real changes
 *       are logged.</li>
 *   <li>{@link CombatTag}: remembers when a player was hurt by another player, so /island visit
 *       can refuse to fly them away mid-fight.</li>
 * </ul>
 */
public final class ModerationSystems {

    private ModerationSystems() {
    }

    static void registerAll(@Nonnull ComponentRegistryProxy<EntityStore> registry, @Nonnull IslandRegistry islands) {
        try {
            registry.registerSystem(new GriefBreak());
            registry.registerSystem(new GriefPlace());
        } catch (RuntimeException | LinkageError e) {
            ModIO.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Grief log is OFF: could not register its block systems.");
        }
        try {
            registry.registerSystem(new CombatTag(new IslandProtection(islands)));
        } catch (RuntimeException | LinkageError e) {
            ModIO.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] No-visit-during-fights check is OFF: could not register it.");
        }
    }

    /** The edited block position if this is a player edit in a sky world's main grid; else null. */
    @Nullable
    private static Vector3i where(CommandBuffer<EntityStore> buffer, @Nullable ChunkGrid grid, @Nullable Vector3i pos) {
        if (pos == null || (grid != null && !grid.isMainChunkGrid())) return null;
        World world = buffer.getExternalData().getWorld();
        return IslandService.isSkyWorld(world) ? pos : null;
    }

    static final class GriefBreak extends EntityEventSystem<EntityStore, BreakBlockEvent> {
        GriefBreak() {
            super(BreakBlockEvent.class);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return Archetype.empty();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull BreakBlockEvent event) {
            if (event.isCancelled()) return;
            PlayerRef player = chunk.getComponent(index, PlayerRef.getComponentType());
            if (player == null) return;
            Vector3i pos = where(buffer, event.getChunkGrid(), event.getTargetBlock());
            if (pos == null) return;
            try {
                GriefLog.noteEdit(buffer.getExternalData().getWorld(), player, "break", pos.x, pos.y, pos.z);
            } catch (RuntimeException e) {
                ModIO.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Grief log (break) failed");
            }
        }
    }

    static final class GriefPlace extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        GriefPlace() {
            super(PlaceBlockEvent.class);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return Archetype.empty();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            if (event.isCancelled()) return;
            PlayerRef player = chunk.getComponent(index, PlayerRef.getComponentType());
            if (player == null) return;
            Vector3i pos = where(buffer, event.getChunkGrid(), event.getTargetBlock());
            if (pos == null) return;
            try {
                GriefLog.noteEdit(buffer.getExternalData().getWorld(), player, "place", pos.x, pos.y, pos.z);
            } catch (RuntimeException e) {
                ModIO.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Grief log (place) failed");
            }
        }
    }

    /**
     * Player-hurts-player damage, in the damage filter group like the Pvp system. Damage that the
     * island's PvP rule will cancel (victim on the lobby or an island with pvp off) is ignored, so a
     * blocked hit never stops anyone from visiting.
     */
    static final class CombatTag extends DamageEventSystem {
        private final IslandProtection protection;

        CombatTag(IslandProtection protection) {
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
            if (chunk.getComponent(index, Player.getComponentType()) == null) return;
            if (!(damage.getSource() instanceof Damage.EntitySource src)) return;
            Ref<EntityStore> attacker = src.getRef();
            if (attacker == null || !attacker.isValid()) return;
            if (buffer.getComponent(attacker, Player.getComponentType()) == null) return;
            PlayerRef victim = chunk.getComponent(index, PlayerRef.getComponentType());
            if (victim == null) return;
            PlayerRef hitter = buffer.getComponent(attacker, PlayerRef.getComponentType());
            if (hitter != null && hitter.getUuid().equals(victim.getUuid())) return;
            if (IslandService.isSkyWorld(buffer.getExternalData().getWorld())) {
                TransformComponent t = chunk.getComponent(index, TransformComponent.getComponentType());
                if (t == null) return;
                Vector3d pos = t.getPosition();
                IslandPlot plot = protection.plotAt((int) Math.floor(pos.x), (int) Math.floor(pos.z));
                if (plot != null && (plot.isStarter() || !IslandFlags.get().get(plot.id(), IslandFlags.Flag.PVP))) return;
            }
            VisitGuard.recordPlayerHit(victim.getUuid());
        }
    }
}
