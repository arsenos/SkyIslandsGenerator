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
import com.hypixel.hytale.protocol.GameMode;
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
import java.util.logging.Level;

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
        registry.registerSystem(new EnvironmentDamageBlock(protection));
        registry.registerSystem(new CreatureGuard(protection));
        registry.registerSystem(new VisitorWatch(protection));
        registerPickupGuard(registry, protection);
        try {
            registry.registerSystem(new ItemShield(protection));   // batch 13 (item 27): walking over items too
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Could not register the dropped-item shield");
        }
        try {
            if (com.hypixel.hytale.server.npc.components.NPCComponent.getComponentType() != null) {
                registry.registerSystem(new NoMobsOnServerIslands(protection));
            } else {
                LOG.at(Level.WARNING).log("[SkyIslands] NPC module not ready: mobs are not kept off the lobby / trading island");
            }
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Could not register the no-mobs system for the lobby / trading island");
        }
    }

    private static final com.hypixel.hytale.logger.HytaleLogger LOG = com.hypixel.hytale.logger.HytaleLogger.getLogger();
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

    /** True when the event happens in the sky world's main chunk grid (where islands live). */
    static boolean inSkyGrid(CommandBuffer<EntityStore> buffer, @Nullable ChunkGrid grid) {
        if (grid != null && !grid.isMainChunkGrid()) return false;
        return IslandService.isSkyWorld(buffer.getExternalData().getWorld());
    }

    /**
     * The shared rule for a player changing a block (break / damage / place / use). Returns true when
     * the action must be cancelled; the player has been told why. Order: market rule (stalls), then
     * the island claim, then the no-build ring in open sky.
     */
    static boolean blockDenied(IslandProtection protection, CommandBuffer<EntityStore> buffer,
                               @Nullable ChunkGrid grid, @Nonnull PlayerRef player, @Nullable IslandPlot plot,
                               @Nullable Vector3i pos, @Nonnull String what, boolean use) {
        if (pos == null) return false;
        if (!inSkyGrid(buffer, grid)) {
            // batch 11: the survival world's spawn stays clear (nobody can wall it in)
            if (!use && SurvivalSpawn.denied(buffer, player, pos)) {
                protection.tell(player, "The survival world's spawn is protected: build at least "
                        + com.skyislands.social.SocialConfig.get().survivalSpawnRadius + " blocks away from it.");
                return true;
            }
            return false;
        }
        Boolean market = IslandProtection.marketDecision(player, pos.x, pos.y, pos.z);
        if (market != null) {
            if (market) return false;
            if (plot != null) protection.deny(player, plot, what);
            else protection.tell(player, "This market stall isn't yours: you can't " + what + " here.");
            return true;
        }
        if (plot != null) {
            if (IslandProtection.canBuild(player, plot)) return false;
            if (!use) protection.deny(player, plot, what);
            return !use; // uses are sorted out by UseBlock (doors, chests, ... have their own rules)
        }
        if (use) return false; // only building is limited outside claims
        // Sam (batch 10): players only build inside a claim they own or are trusted on, or in a
        // partner strip between two partnered islands. Open sky is admin-only (no floating blocks).
        if (!ProtectionConfig.get().buildOnlyInClaims() || IslandProtection.isAdmin(player)) return false;
        if (Partners.canBuildInStrip(player, pos.x, pos.z)) return false;
        protection.tell(player, "You can only " + what + " on your own island (or one you're trusted on). "
                + "Open sky stays clear; neighbours can share the gap with /i ally, so both can build in the gap between their islands.");
        return true;
    }

    /** The block type's id (e.g. "Furniture_Oak_Chest"), or "" if unknown. */
    @Nonnull
    static String blockId(@Nullable BlockType type) {
        if (type == null) return "";
        try {
            String id = type.getId();
            return id == null ? "" : id;
        } catch (RuntimeException e) {
            return "";
        }
    }

    static boolean containsAny(@Nonnull String id, @Nonnull String[] words) {
        for (String w : words) {
            if (id.contains(w)) return true;
        }
        return false;
    }

    /** Ids of blocks that keep items even when the block-entity check can't tell (decoration mods). */
    static final String[] CONTAINER_WORDS = {"Chest", "Barrel", "Crate", "Coffer", "Trunk", "Drawer", "Cabinet",
            "Cupboard", "Wardrobe", "Dresser", "Storage", "Locker", "Basket"};
    /** Seats: always usable by visitors. */
    static final String[] SEAT_WORDS = {"Chair", "Stool", "Seat", "Sofa", "Couch", "Throne", "Pew"};
    /** Furniture that toggles (lights, switches, ...): visitors use it only if the island's furniture flag is on. */
    static final String[] TOGGLE_WORDS = {"Lamp", "Lantern", "Light", "Candle", "Chandelier", "Switch", "Lever",
            "Button", "Curtain", "Blind", "Shutter", "Music", "Piano", "Radio", "Gramophone",
            "Jukebox", "Faucet", "Sink", "Shower", "Trapdoor", "Hatch"};
    /** Fluids a visitor must not scoop up or pour out inside someone else's claim. */
    static final String[] FLUID_WORDS = {"Fluid_"}; // Fluid_Water, Fluid_Lava, ... (the game's own naming)

    static boolean isSeat(@Nonnull String id) {
        // "Bench_*" ids are crafting benches; a bench elsewhere in the id is something to sit on
        return containsAny(id, SEAT_WORDS) || (id.contains("Bench") && !id.startsWith("Bench_"));
    }

    static boolean isSign(@Nonnull String id) {
        return id.contains("Sign");
    }

    /** Block type id -> keeps items (cached: the reflection below runs once per block type). */
    private static final java.util.Map<String, Boolean> CONTAINER_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile boolean componentScanWarned;

    /**
     * Does this block keep items (chest, barrel, a decoration mod's cupboard, ...)? True if its
     * block-entity template has the server's item container component, or any component whose class
     * name says container / inventory / storage, or its id has a storage word (and isn't a seat).
     */
    static boolean isContainer(@Nullable BlockType type) {
        if (type == null) return false;
        Holder<ChunkStore> template = type.getBlockEntity();
        if (template != null && template.getComponent(ItemContainerBlock.getComponentType()) != null) return true;
        String id = blockId(type);
        if (id.isEmpty()) return template != null && hasContainerLikeComponent(template);
        return CONTAINER_CACHE.computeIfAbsent(id, k ->
                (template != null && hasContainerLikeComponent(template)) || (!isSeat(k) && containsAny(k, CONTAINER_WORDS)));
    }

    /** Looks through the template's components by reflection (no compile-time API for listing them). */
    private static boolean hasContainerLikeComponent(@Nonnull Holder<ChunkStore> template) {
        try {
            java.lang.reflect.Method m = null;
            for (String name : new String[]{"getComponents", "getAllComponents"}) {
                try {
                    m = template.getClass().getMethod(name);
                    break;
                } catch (NoSuchMethodException ignored) {
                    // try the next name
                }
            }
            if (m == null) {
                warnScanOnce("no getComponents() on " + template.getClass().getName());
                return false;
            }
            m.trySetAccessible();
            Object all = m.invoke(template);
            Iterable<?> items = all instanceof Object[] arr ? java.util.Arrays.asList(arr)
                    : all instanceof Iterable<?> it ? it : null;
            if (items == null) return false;
            for (Object c : items) {
                if (c == null) continue;
                String n = c.getClass().getSimpleName();
                if (n.contains("Container") || n.contains("Inventory") || n.contains("Storage")) return true;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            warnScanOnce(e.toString());
        }
        return false;
    }

    private static void warnScanOnce(String why) {
        if (componentScanWarned) return;
        componentScanWarned = true;
        LOG.at(Level.INFO).log("[SkyIslands] Container check: can't list block-entity components on this server ("
                + why + "); decoration-mod storage is recognised by its name only (Chest, Barrel, Cabinet, ...).");
    }

    /** The exact id of the item in the player's active hand, or "" (reflection, cached). */
    @Nonnull
    static String heldItemId(@Nullable Player p) {
        if (p == null) return "";
        try {
            Object inv = p.getInventory();
            if (inv == null) return "";
            java.lang.reflect.Method m = HELD_ITEM.computeIfAbsent(inv.getClass(), ProtectionSystems::findHeldItemMethod)
                    .orElse(null);
            if (m == null) return "";
            Object stack = m.invoke(inv);
            if (stack instanceof com.hypixel.hytale.server.core.inventory.ItemStack is && !is.isEmpty()) {
                String id = is.getItemId();
                return id == null ? "" : id;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            // no hand item info on this server version: buckets are judged by place events only
        }
        return "";
    }

    private static final java.util.Map<Class<?>, java.util.Optional<java.lang.reflect.Method>> HELD_ITEM =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static java.util.Optional<java.lang.reflect.Method> findHeldItemMethod(Class<?> c) {
        for (String name : new String[]{"getItemInHand", "getActiveHotbarItem", "getActiveItem", "getHeldItem", "getItemInMainHand", "getMainHandItem"}) {   // Pull #15 (item 18): more names tried
            try {
                java.lang.reflect.Method m = c.getMethod(name);
                m.trySetAccessible();
                return java.util.Optional.of(m);
            } catch (NoSuchMethodException ignored) {
                // try the next name
            }
        }
        LOG.at(Level.INFO).log("[SkyIslands] Bucket check: can't read the item in hand on this server version; "
                + "buckets on other islands are stopped only where they fire a place-block event.");
        return java.util.Optional.empty();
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

    /** Batch 13 (item 18): market stall setup and rent signs answer before the protection. True = handled. */
    static boolean stallFirst(Store<EntityStore> store, PlayerRef player, @Nullable Vector3i pos, boolean use) {
        if (pos == null) return false;
        try {
            World w = store.getExternalData().getWorld();
            return w != null && com.skyislands.market.StallSetup.intercept(player, w, pos, use);
        } catch (RuntimeException e) {
            return false;
        }
    }

    static final class BreakBlock extends Base<BreakBlockEvent> {
        BreakBlock(IslandProtection p) {
            super(BreakBlockEvent.class, p);
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull BreakBlockEvent event) {
            if (event.isCancelled()) return;
            PlayerRef player = actor(chunk, index);
            if (player != null && stallFirst(store, player, event.getTargetBlock(), false)) {
                event.setCancelled(true);   // batch 13: stall corner picking (Creative instant break) or a rent sign
                return;
            }
            IslandPlot plot = protectedPlot(protection, buffer, event.getChunkGrid(), event.getTargetBlock());
            if (plot != null && player == null) {
                event.setCancelled(true); // mobs never break island blocks
                return;
            }
            if (player != null && blockDenied(protection, buffer, event.getChunkGrid(), player, plot,
                    event.getTargetBlock(), "break blocks", false)) {
                event.setCancelled(true);
            } else if (player != null) {
                com.skyislands.social.Stats.broken(player);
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
            if (player != null && stallFirst(store, player, event.getTargetBlock(), false)) {
                event.setCancelled(true);   // batch 13: stall corner picking or a rent sign, before the protection check
                return;
            }
            IslandPlot plot = protectedPlot(protection, buffer, event.getChunkGrid(), event.getTargetBlock());
            if (plot != null && player == null) {
                event.setCancelled(true); // mobs never damage island blocks
                return;
            }
            if (player != null && blockDenied(protection, buffer, event.getChunkGrid(), player, plot,
                    event.getTargetBlock(), "break blocks", false)) {
                event.setCancelled(true);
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
            IslandPlot plot = protectedPlot(protection, buffer, event.getChunkGrid(), event.getTargetBlock());
            if (plot != null && player == null) {
                event.setCancelled(true); // mobs never place blocks on islands
                return;
            }
            if (player != null && blockDenied(protection, buffer, event.getChunkGrid(), player, plot,
                    event.getTargetBlock(), "place blocks", false)) {
                event.setCancelled(true);
            } else if (player != null) {
                com.skyislands.social.Stats.placed(player);   // batch 11: stats and builder achievements
            }
        }
    }

    /**
     * The F-key "use" on a block. On someone else's island: doors and containers (any block that keeps
     * items, decoration mods included) follow the island's flags; signs, crops, fluids and buckets are
     * members-only; toggling furniture (lamps, switches, ...) follows the furniture flag; seats and
     * everything else stay usable by visitors. The market rule (stalls) is asked first.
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
            Vector3i pos = event.getTargetBlock();
            if (stallFirst(store, player, pos, true)) {
                event.setCancelled(true);   // batch 13: rent sign (F)
                return;
            }
            IslandPlot plot = protectedPlot(protection, buffer, event.getChunkGrid(), pos);
            if (pos != null && IslandProtection.marketDecision(player, pos.x, pos.y, pos.z) != null) {
                // the market decides inside its stalls (true = allowed, false = refused and told)
                if (blockDenied(protection, buffer, event.getChunkGrid(), player, plot, pos, "use that", true)) {
                    event.setCancelled(true);
                }
                return;
            }
            BlockType type = event.getBlockType();
            if (plot == null) {
                // a partner strip: only the two partners (and their build-trusted players) open its containers
                if (pos != null && type != null && isContainer(type) && inSkyGrid(buffer, event.getChunkGrid())
                        && !IslandProtection.isAdmin(player) && Partners.pairAt(pos.x, pos.z) != null
                        && !Partners.canBuildInStrip(player, pos.x, pos.z)) {
                    event.setCancelled(true);
                    protection.tell(player, "That belongs to the island allies here: you can't open containers.");
                }
                return;
            }
            // owner picking chests for a chest-trusted player (/island trust <player> chest): opening a chest
            // on their island gives or takes it instead of opening it
            if (pos != null && type != null && isContainer(type)) {
                com.skyislands.moderation.IslandTrust.Pick pick = com.skyislands.moderation.IslandTrust.picking(player.getUuid());
                if (pick != null && pick.islandId().equals(plot.id())) {
                    boolean given = com.skyislands.moderation.IslandTrust.toggleChest(plot.id(), pick.uuid(), pos.x, pos.y, pos.z);
                    event.setCancelled(true);
                    player.sendMessage(com.skyislands.social.Fr.raw(player, "[Sky Islands] " + pick.name()
                            + (given ? " can now open this chest." : " can no longer open this chest.")
                            + " Open more, or /i chest done."));
                    return;
                }
            }
            if (IslandProtection.canBuild(player, plot)) return;
            String id = blockId(type);
            IslandFlags flags = IslandFlags.get();
            String what = null;
            if (ProtectionConfig.get().blockBuckets()
                    && heldItemId(chunk.getComponent(index, Player.getComponentType())).contains("Bucket")) {
                what = "use buckets";
            } else if (type == null) {
                return;
            } else if (type.isDoor()) {
                if (plot.isStarter() || !flags.get(plot.id(), IslandFlags.Flag.VISITORS_CAN_OPEN_DOORS)) {
                    what = "open doors";
                }
            } else if (isSign(id)) {
                what = "edit signs";
            } else if (isContainer(type)) {
                if (pos != null && com.skyislands.moderation.IslandTrust.canUseChest(plot, player.getUuid().toString(), pos.x, pos.y, pos.z)) {
                    return; // a chest the owner shared with this player
                }
                if (plot.isStarter() || !flags.get(plot.id(), IslandFlags.Flag.VISITORS_CAN_USE_CONTAINERS)) {
                    what = "open containers";
                }
            } else if (type.getFarming() != null) {
                what = "harvest crops";
            } else if (containsAny(id, FLUID_WORDS)) {
                what = "take fluids";
            } else if (!isSeat(id) && containsAny(id, TOGGLE_WORDS)
                    && !flags.get(plot.id(), IslandFlags.Flag.VISITORS_CAN_USE_FURNITURE)) {
                what = "use furniture";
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
            if (plot == null) {
                // Pull #21: the world's PvP switch is on now, so the open sky between islands has to be closed here
                damage.setCancelled(true);
                PlayerRef who = buffer.getComponent(attacker, PlayerRef.getComponentType());
                if (who != null) protection.tell(who, "You can't fight in the open sky, only on islands with PvP on.");
                return;
            }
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
                pr.sendMessage(com.skyislands.social.Fr.raw(pr, 
                        "[Sky Islands] The bottom of the sky caught you. Use /i home to fly back to your island, or /i lobby."));
            }
        }
    }

    // ------------------------------------------------------------------ explosions

    /**
     * Block damage with no acting entity (explosions: ExplosionUtils -> BlockHarvestUtils.performBlockDamage
     * with a null source, which invokes DamageBlockEvent as a world event). Never allowed inside a claim.
     */
    static final class EnvironmentDamageBlock
            extends com.hypixel.hytale.component.system.WorldEventSystem<EntityStore, DamageBlockEvent> {
        private final IslandProtection protection;

        EnvironmentDamageBlock(IslandProtection protection) {
            super(DamageBlockEvent.class);
            this.protection = protection;
        }

        @Override
        public void handle(@Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer,
                           @Nonnull DamageBlockEvent event) {
            if (event.isCancelled()) return;
            if (protectedPlot(protection, buffer, event.getChunkGrid(), event.getTargetBlock()) != null) {
                event.setCancelled(true);
            }
        }
    }

    // ------------------------------------------------------------------ no mobs on server islands

    /**
     * Keeps the Starter Lobby and the trading island free of mobs: any NPC inside their claim (rounded to
     * chunks, every height) is removed the tick it appears. The plugin's own NPCs are kept: anything
     * invulnerable or not saved (merchants, waypoint board, balloons, whales, clouds), and the roles
     * Sky_*, Pterodactyl (chest delivery / sky event) and *Merchant*.
     */
    static final class NoMobsOnServerIslands
            extends com.hypixel.hytale.component.system.tick.EntityTickingSystem<EntityStore> {
        static final String TRADING_ID = "hub-trading";
        private static final long REFRESH_MS = 5000;

        private final IslandProtection protection;
        private final Query<EntityStore> query;
        private volatile int[][] zones = new int[0][];
        private volatile long nextRefresh;

        NoMobsOnServerIslands(IslandProtection protection) {
            this.protection = protection;
            this.query = Query.and(com.hypixel.hytale.server.npc.components.NPCComponent.getComponentType(),
                    TransformComponent.getComponentType());
        }

        @Override
        public Query<EntityStore> getQuery() {
            return query;
        }

        @Override
        public boolean isParallel(int archetypeChunkSize, int taskCount) {
            return false;
        }

        private int[][] zones() {
            long now = System.currentTimeMillis();
            if (now >= nextRefresh) {
                nextRefresh = now + REFRESH_MS;
                java.util.List<int[]> z = new java.util.ArrayList<>(2);
                for (String id : new String[]{com.skyislands.grid.IslandRegistry.STARTER_ID, TRADING_ID}) {
                    protection.registry().findById(id).ifPresent(p -> z.add(IslandProtection.chunkClaimBounds(p)));
                }
                for (var kind : new com.skyislands.hub.Spots.Kind[]{com.skyislands.hub.Spots.Kind.LOBBY, com.skyislands.hub.Spots.Kind.MARKET}) {   // Pull #58
                    com.skyislands.hub.Spots.Spot s = com.skyislands.hub.Spots.get(kind);
                    if (s != null) protection.registry().findById(s.island()).filter(com.skyislands.grid.IslandPlot::isStarter).ifPresent(p -> z.add(IslandProtection.chunkClaimBounds(p)));
                }
                zones = z.toArray(new int[0][]);
            }
            return zones;
        }

        @Override
        public void tick(float dt, int index, @Nonnull ArchetypeChunk<EntityStore> chunk,
                         @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
            int[][] zs = zones();
            if (zs.length == 0) return;
            TransformComponent t = chunk.getComponent(index, TransformComponent.getComponentType());
            if (t == null) return;
            Vector3d pos = t.getPosition();
            int x = (int) Math.floor(pos.x), z = (int) Math.floor(pos.z);
            boolean inside = false;
            for (int[] b : zs) {
                if (x >= b[0] && x <= b[2] && z >= b[1] && z <= b[3]) {
                    inside = true;
                    break;
                }
            }
            if (!inside) return;
            if (!IslandService.isSkyWorld(store.getExternalData().getWorld())) return;
            var arch = chunk.getArchetype();
            if (arch.contains(com.hypixel.hytale.server.core.modules.entity.component.Invulnerable.getComponentType())
                    || arch.contains(EntityStore.REGISTRY.getNonSerializedComponentType())
                    || chunk.getComponent(index, Player.getComponentType()) != null) {
                return;
            }
            var npc = chunk.getComponent(index, com.hypixel.hytale.server.npc.components.NPCComponent.getComponentType());
            String role = null;
            try {
                role = npc == null ? null : npc.getRoleName();
            } catch (RuntimeException ignored) {
                // role not ready yet: treat as a wild mob
            }
            if (role != null && (role.startsWith("Sky_") || role.equals("Pterodactyl") || role.equals("Empty_Role")
                    || role.contains("Merchant"))) {
                return;
            }
            Ref<EntityStore> ref = chunk.getReferenceTo(index);
            if (ref != null && ref.isValid()) {
                buffer.tryRemoveEntity(ref, com.hypixel.hytale.component.RemoveReason.REMOVE);
            }
        }
    }

    // ------------------------------------------------------------------ creatures (plan items 1, 11, 13)

    /**
     * Visitors can't hurt creatures (animals, pets, mounts, villagers, any non-player entity) standing
     * inside someone else's claim: melee and projectiles alike (Damage.EntitySource, like Pvp). A
     * creature that attacked a player in the last {@value #HOSTILE_MS} ms may be fought back. Damage
     * from mobs, pets and the environment is left alone.
     */
    static final class CreatureGuard extends DamageEventSystem {
        static final long HOSTILE_MS = 15_000;
        private final IslandProtection protection;
        private final java.util.Map<Ref<EntityStore>, Long> hostile = new java.util.concurrent.ConcurrentHashMap<>();
        private volatile long nextPrune;

        CreatureGuard(IslandProtection protection) {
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
            if (!(damage.getSource() instanceof Damage.EntitySource src)) return; // includes projectiles
            Ref<EntityStore> attacker = src.getRef();
            if (attacker == null || !attacker.isValid()) return;
            boolean victimIsPlayer = chunk.getComponent(index, Player.getComponentType()) != null;
            boolean attackerIsPlayer = buffer.getComponent(attacker, Player.getComponentType()) != null;
            long now = System.currentTimeMillis();
            if (victimIsPlayer) {
                if (!attackerIsPlayer) { // remember mobs that attack players: anyone may fight them back
                    hostile.put(attacker, now);
                    prune(now);
                }
                return; // player victims: Pvp decides
            }
            if (!attackerIsPlayer || !ProtectionConfig.get().protectCreatures()) return;
            if (!IslandService.isSkyWorld(buffer.getExternalData().getWorld())) return;
            TransformComponent t = chunk.getComponent(index, TransformComponent.getComponentType());
            if (t == null) return;
            Vector3d pos = t.getPosition();
            IslandPlot plot = protection.plotAt((int) Math.floor(pos.x), (int) Math.floor(pos.z));
            if (plot == null) return;
            PlayerRef who = buffer.getComponent(attacker, PlayerRef.getComponentType());
            if (who == null || IslandProtection.canBuild(who, plot)) return;
            Ref<EntityStore> victim = chunk.getReferenceTo(index);
            Long last = victim == null ? null : hostile.get(victim);
            if (last != null && now - last < HOSTILE_MS) return;
            damage.setCancelled(true);
            protection.deny(who, plot, "hurt creatures");
        }

        private void prune(long now) {
            if (now < nextPrune) return;
            nextPrune = now + HOSTILE_MS;
            hostile.entrySet().removeIf(e -> now - e.getValue() > HOSTILE_MS || !e.getKey().isValid());
        }
    }

    // ------------------------------------------------------------------ visitors: mounts and Creative (items 2, 3)

    /**
     * Once a second per player in the sky world:
     * <ul>
     *   <li>A visitor who gets on a creature or mount inside someone else's claim is taken off it
     *       (riding your own mount in from outside is fine). The plugin's own rides are never touched.</li>
     *   <li>A visitor in Creative inside someone else's claim is warned and, if this server version
     *       lets a plugin do it, switched to Adventure (builder tools can skip the block events).</li>
     * </ul>
     */
    static final class VisitorWatch extends com.hypixel.hytale.component.system.tick.EntityTickingSystem<EntityStore> {
        private static final long CHECK_MS = 1000;

        private final IslandProtection protection;
        private final Query<EntityStore> query;
        private final java.util.Map<java.util.UUID, Long> nextCheck = new java.util.concurrent.ConcurrentHashMap<>();
        private final java.util.Map<java.util.UUID, Ref<EntityStore>> allowedMount = new java.util.concurrent.ConcurrentHashMap<>();
        private final java.util.Set<java.util.UUID> creativeWarned = java.util.concurrent.ConcurrentHashMap.newKeySet();
        private volatile boolean mountsBroken;

        // game mode, by reflection (no compile-time API): Player#getGameMode(), static Player.setGameMode(Ref, GameMode, store)
        private static volatile boolean reflectionDone;
        private static volatile java.lang.reflect.Method getGameMode;
        private static volatile java.lang.reflect.Method setGameMode;

        VisitorWatch(IslandProtection protection) {
            this.protection = protection;
            this.query = Query.and(Player.getComponentType(), TransformComponent.getComponentType());
        }

        @Override
        public Query<EntityStore> getQuery() {
            return query;
        }

        @Override
        public boolean isParallel(int archetypeChunkSize, int taskCount) {
            return false;
        }

        @Override
        public void tick(float dt, int index, @Nonnull ArchetypeChunk<EntityStore> chunk,
                         @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
            PlayerRef player = actor(chunk, index);
            if (player == null) return;
            java.util.UUID id = player.getUuid();
            long now = System.currentTimeMillis();
            ItemShield.note(store, chunk, index, player, now);
            Long next = nextCheck.get(id);
            if (next != null && now < next) return;
            if (nextCheck.size() > 2000) nextCheck.clear(); // players who left; cheap to rebuild
            nextCheck.put(id, now + CHECK_MS);
            World world = store.getExternalData().getWorld();
            if (!IslandService.isSkyWorld(world)) {
                allowedMount.remove(id);
                // creator tools are off for regular players in every world (Sam, batch 10)
                if (ProtectionConfig.get().creativeCheck()) checkCreative(index, chunk, world, player, null, creativeNotAllowed(player));
                return;
            }
            TransformComponent t = chunk.getComponent(index, TransformComponent.getComponentType());
            if (t == null) return;
            Vector3d pos = t.getPosition();
            IslandPlot plot = protection.plotAt((int) Math.floor(pos.x), (int) Math.floor(pos.z));
            boolean visitor = plot != null && !IslandProtection.canBuild(player, plot);
            FluidSweep.check(world, player, plot, visitor, pos, protection);   // batch 13 (item 28)
            ProtectionConfig cfg = ProtectionConfig.get();
            if (cfg.protectMounts() && !mountsBroken) checkMount(index, chunk, buffer, world, player, plot, visitor);
            if (cfg.creativeCheck()) checkCreative(index, chunk, world, player, plot, creativeNotAllowed(player));
        }

        private void checkMount(int index, ArchetypeChunk<EntityStore> chunk, CommandBuffer<EntityStore> buffer,
                                World world, PlayerRef player, @Nullable IslandPlot plot, boolean visitor) {
            java.util.UUID id = player.getUuid();
            try {
                com.hypixel.hytale.builtin.mounts.MountedComponent mc =
                        chunk.getComponent(index, com.hypixel.hytale.builtin.mounts.MountedComponent.getComponentType());
                Ref<EntityStore> mount = mc == null ? null : mc.getMountedToEntity();
                if (mount == null || !mount.isValid() || com.skyislands.ride.RideService.isRiding(player)
                        || isPluginEntity(buffer, mount)) {
                    allowedMount.remove(id);
                    return;
                }
                if (mount.equals(allowedMount.get(id))) return; // got on outside someone else's claim
                if (!visitor || plot == null) {
                    allowedMount.put(id, mount);
                    return;
                }
                Ref<EntityStore> pref = chunk.getReferenceTo(index);
                world.execute(() -> {
                    try {
                        if (pref == null || !pref.isValid()) return;
                        Store<EntityStore> st = pref.getStore();
                        com.hypixel.hytale.builtin.mounts.MountedComponent cur =
                                st.getComponent(pref, com.hypixel.hytale.builtin.mounts.MountedComponent.getComponentType());
                        if (cur != null && mount.equals(cur.getMountedToEntity())) {
                            st.tryRemoveComponent(pref, com.hypixel.hytale.builtin.mounts.MountedComponent.getComponentType());
                        }
                    } catch (Throwable e) {
                        LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not take a visitor off a creature");
                    }
                });
                protection.deny(player, plot, "ride creatures");
            } catch (LinkageError | RuntimeException e) {
                mountsBroken = true;
                LOG.at(Level.WARNING).log("[SkyIslands] Mount protection off: the mount system isn't available ("
                        + e + "). Visitors can still ride creatures on other islands.");
            }
        }

        /** The plugin's own NPCs (balloons, whales, pterodactyls, build-watch anchors): never touched. */
        private static boolean isPluginEntity(CommandBuffer<EntityStore> buffer, Ref<EntityStore> ref) {
            try {
                if (buffer.getComponent(ref, com.hypixel.hytale.server.core.modules.entity.component.Invulnerable.getComponentType()) != null) {
                    return true;
                }
                var npc = buffer.getComponent(ref, com.hypixel.hytale.server.npc.components.NPCComponent.getComponentType());
                String role = npc == null ? null : npc.getRoleName();
                return role != null && (role.startsWith("Sky_") || role.equals("Pterodactyl") || role.equals("Empty_Role"));
            } catch (Throwable e) {
                return true; // can't tell: leave it alone
            }
        }

        /** Creative / creator tools are for admins and players given skyislands.creative only. */
        private static boolean creativeNotAllowed(PlayerRef player) {
            return !IslandProtection.isAdmin(player) && !player.hasPermission(ProtectionConfig.CREATIVE_PERMISSION);
        }

        /** Batch 13 (item 24): players put in Creative by an operator while online keep it (saved across restarts). */
        private static final java.util.Set<String> OP_CREATIVE = java.util.concurrent.ConcurrentHashMap.newKeySet();
        /** "uuid|world" of players seen out of Creative in that world since the server started. */
        private static final java.util.Set<String> SEEN_OTHER_MODE = java.util.concurrent.ConcurrentHashMap.newKeySet();
        private static volatile boolean opCreativeLoaded;

        private static java.nio.file.Path opCreativeFile() {
            java.nio.file.Path d = ProtectionConfig.dir;
            return d == null ? null : d.resolve("creative-kept.txt");
        }

        private static synchronized void loadOpCreative() {
            if (opCreativeLoaded) return;
            opCreativeLoaded = true;
            java.nio.file.Path f = opCreativeFile();
            try {
                if (f != null && java.nio.file.Files.exists(f)) {
                    for (String l : java.nio.file.Files.readAllLines(f)) if (!l.isBlank() && !l.startsWith("#")) OP_CREATIVE.add(l.strip());
                }
            } catch (java.io.IOException | RuntimeException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read creative-kept.txt");
            }
        }

        private static void saveOpCreative() {
            java.nio.file.Path f = opCreativeFile();
            if (f == null) return;
            try {
                java.util.List<String> lines = new java.util.ArrayList<>();
                lines.add("# Players an operator put in Creative (they keep it). Remove a line to lock them again.");
                lines.addAll(OP_CREATIVE);
                java.nio.file.Files.write(f, lines);
            } catch (java.io.IOException | RuntimeException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save creative-kept.txt");
            }
        }

        private void checkCreative(int index, ArchetypeChunk<EntityStore> chunk, World world, PlayerRef player,
                                   @Nullable IslandPlot plot, boolean notAllowed) {
            loadOpCreative();
            java.util.UUID id = player.getUuid();
            Player p = chunk.getComponent(index, Player.getComponentType());
            if (!notAllowed || p == null) {
                creativeWarned.remove(id);
                return;
            }
            String key = id + "|" + (world == null ? "" : world.getName());
            if (!isCreative(p)) {
                creativeWarned.remove(id);
                SEEN_OTHER_MODE.add(key);
                if (OP_CREATIVE.remove(id.toString())) saveOpCreative();   // an operator took Creative away again
                return;
            }
            if (OP_CREATIVE.contains(id.toString())) return;
            if (SEEN_OTHER_MODE.contains(key)) {
                // they were out of Creative in this world and now are in it: someone with the right to do it
                // (an operator's /gamemode) changed it; Sam: "that's my say so"
                OP_CREATIVE.add(id.toString());
                saveOpCreative();
                LOG.at(Level.INFO).log("[SkyIslands] " + player.getUsername() + " was put in Creative while online; keeping it "
                        + "(remove them from creative-kept.txt to lock them again).");
                return;
            }
            boolean switchIt = ProtectionConfig.get().forceAdventureForVisitors() && setGameMode != null;
            boolean first = creativeWarned.add(id);
            if (first || switchIt) {
                protection.tell(player, "Creative and the creator tools are for staff only on this server."
                        + (switchIt ? " Switching you to Adventure." : " Please switch to Adventure."));
            }
            if (first) {
                LOG.at(Level.INFO).log("[SkyIslands] " + player.getUsername() + " is in Creative without permission"
                        + (plot != null ? " on " + IslandProtection.whose(plot) : "") + ".");
            }
            if (switchIt) {
                Ref<EntityStore> pref = chunk.getReferenceTo(index);
                world.execute(() -> setAdventure(pref, player));
            }
        }

        private static boolean isCreative(Player p) {
            resolveGameMode();
            java.lang.reflect.Method m = getGameMode;
            if (m == null) return false;
            try {
                Object gm = m.invoke(p);
                return gm != null && (gm == GameMode.Creative || "Creative".equals(gm.toString()));
            } catch (ReflectiveOperationException | RuntimeException e) {
                getGameMode = null;
                LOG.at(Level.WARNING).log("[SkyIslands] Creative check off: reading the game mode failed (" + e + ").");
                return false;
            }
        }

        private static synchronized void resolveGameMode() {
            if (reflectionDone) return;
            reflectionDone = true;
            for (java.lang.reflect.Method m : Player.class.getMethods()) {
                Class<?>[] pt = m.getParameterTypes();
                if (m.getName().equals("getGameMode") && pt.length == 0) {
                    m.trySetAccessible();
                    getGameMode = m;
                } else if (m.getName().equals("setGameMode") && pt.length == 3
                        && java.lang.reflect.Modifier.isStatic(m.getModifiers())
                        && pt[0].isAssignableFrom(Ref.class) && pt[1] == GameMode.class) {
                    m.trySetAccessible();
                    setGameMode = m;
                }
            }
            if (getGameMode == null) {
                LOG.at(Level.WARNING).log("[SkyIslands] Creative check off: this server version has no Player.getGameMode().");
            } else {
                LOG.at(Level.INFO).log("[SkyIslands] Creative check on; visitors in Creative on other islands are "
                        + (setGameMode != null ? "switched to Adventure." : "warned (no game mode switch found on this server)."));
            }
        }

        /** World thread. Static Player.setGameMode(ref, Adventure, store); disables itself on any failure. */
        private static void setAdventure(@Nullable Ref<EntityStore> pref, PlayerRef player) {
            java.lang.reflect.Method m = setGameMode;
            if (m == null || pref == null || !pref.isValid()) return;
            try {
                Store<EntityStore> st = pref.getStore();
                if (!m.getParameterTypes()[2].isInstance(st)) {
                    throw new IllegalStateException("setGameMode wants a " + m.getParameterTypes()[2].getSimpleName());
                }
                Player p = st.getComponent(pref, Player.getComponentType());
                if (p == null || !isCreative(p)) return;
                m.invoke(null, pref, GameMode.Adventure, st);
                LOG.at(Level.INFO).log("[SkyIslands] Switched " + player.getUsername() + " to Adventure (no Creative permission).");
            } catch (ReflectiveOperationException | RuntimeException e) {
                setGameMode = null;
                LOG.at(Level.WARNING).log("[SkyIslands] Can't switch game modes on this server version (" + e
                        + "); visitors in Creative are only warned.");
            }
        }
    }

    // ------------------------------------------------------------------ dropped items (item 8)

    /** The server's "pick up an item" ECS event; hooked by reflection so a missing class only turns this off. */
    static final String PICKUP_EVENT = "com.hypixel.hytale.server.core.event.events.ecs.InteractivelyPickupItemEvent";

    @SuppressWarnings("unchecked")
    private static void registerPickupGuard(@Nonnull ComponentRegistryProxy<EntityStore> registry,
                                            @Nonnull IslandProtection protection) {
        try {
            Class<?> c = Class.forName(PICKUP_EVENT);
            if (!com.hypixel.hytale.component.system.EcsEvent.class.isAssignableFrom(c)) {
                throw new IllegalStateException(c.getName() + " is not an ECS event");
            }
            java.lang.reflect.Method cancel = c.getMethod("setCancelled", boolean.class);
            java.lang.reflect.Method cancelled = null;
            try {
                cancelled = c.getMethod("isCancelled");
            } catch (NoSuchMethodException ignored) {
                // optional
            }
            registry.registerSystem(new PickupGuard(
                    (Class<com.hypixel.hytale.component.system.EcsEvent>) c, cancel, cancelled, protection));
            LOG.at(Level.INFO).log("[SkyIslands] Pickup protection on (" + c.getSimpleName() + ").");
        } catch (Throwable t) {
            LOG.at(Level.WARNING).log("[SkyIslands] Pickup protection off: no usable item pickup event on this server ("
                    + t + "). Visitors can pick up items on other islands.");
        }
    }

    /**
     * Visitors can't pick up items while standing inside someone else's claim, unless the island's
     * "pickup" flag is on. Server islands are exempt (dropping items to trade on the lobby still works).
     */
    static final class PickupGuard extends Base<com.hypixel.hytale.component.system.EcsEvent> {
        private final java.lang.reflect.Method cancel;
        @Nullable
        private final java.lang.reflect.Method cancelled;

        PickupGuard(Class<com.hypixel.hytale.component.system.EcsEvent> type, java.lang.reflect.Method cancel,
                    @Nullable java.lang.reflect.Method cancelled, IslandProtection p) {
            super(type, p);
            this.cancel = cancel;
            this.cancelled = cancelled;
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer,
                           @Nonnull com.hypixel.hytale.component.system.EcsEvent event) {
            try {
                if (cancelled != null && Boolean.TRUE.equals(cancelled.invoke(event))) return;
                PlayerRef player = actor(chunk, index);
                if (player == null) return;
                if (!IslandService.isSkyWorld(buffer.getExternalData().getWorld())) return;
                TransformComponent t = chunk.getComponent(index, TransformComponent.getComponentType());
                if (t == null) return;
                Vector3d pos = t.getPosition();
                IslandPlot plot = protection.plotAt((int) Math.floor(pos.x), (int) Math.floor(pos.z));
                if (plot == null || plot.isStarter() || IslandProtection.canBuild(player, plot)) return;
                if (IslandFlags.get().get(plot.id(), IslandFlags.Flag.VISITORS_CAN_PICK_UP)) return;
                cancel.invoke(event, true);
                protection.deny(player, plot, "pick up items");
            } catch (ReflectiveOperationException | RuntimeException e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Pickup check failed");
            }
        }
    }

    // ------------------------------------------------------------------ dropped items, walking over them (batch 13)

    /**
     * Batch 13 (item 27): the pickup event above only covers picking an item up with a key; walking over an
     * item picks it up with no event. So items lying on someone else's island get the game's "no pickup" mark
     * while a visitor (not owner, trusted, partner-builder or staff) is close and nobody who may build there
     * is, and lose it again once the visitor walks away. Islands with the pickup flag on and the server islands
     * are left alone. Only marks this system added are taken off (delivery chests keep theirs).
     */
    static final class ItemShield extends com.hypixel.hytale.component.system.tick.EntityTickingSystem<EntityStore> {
        // Pull #14 (item 14): a wider reach and a faster check; with Sam standing beside Poluxa the items stayed open
        private static final double VISITOR_R = 8.0;
        private static final long ITEM_CHECK_MS = 50;
        private static final long STALE_MS = 3000;

        record Seen(PlayerRef player, String world, double x, double y, double z, long at) {
        }

        private static final java.util.Map<java.util.UUID, Seen> PLAYERS = new java.util.concurrent.ConcurrentHashMap<>();

        static java.util.Map<java.util.UUID, Seen> PLAYERS_VIEW() {
            return PLAYERS;
        }
        private static final java.util.Map<Ref<EntityStore>, Long> NEXT = new java.util.concurrent.ConcurrentHashMap<>();
        private static final java.util.Set<Ref<EntityStore>> SHIELDED = java.util.concurrent.ConcurrentHashMap.newKeySet();

        private final IslandProtection protection;
        private final Query<EntityStore> query;

        ItemShield(IslandProtection protection) {
            this.protection = protection;
            this.query = Query.and(com.hypixel.hytale.server.core.modules.entity.item.ItemComponent.getComponentType(),
                    TransformComponent.getComponentType());
        }

        /** Called by VisitorWatch every tick for every player: where they are now. */
        static void note(Store<EntityStore> store, ArchetypeChunk<EntityStore> chunk, int index, PlayerRef player, long now) {
            try {
                World w = store.getExternalData().getWorld();
                TransformComponent t = chunk.getComponent(index, TransformComponent.getComponentType());
                if (w == null || t == null) return;
                Vector3d p = t.getPosition();
                PLAYERS.put(player.getUuid(), new Seen(player, w.getName(), p.x, p.y, p.z, now));
                if (PLAYERS.size() > 2000) PLAYERS.values().removeIf(s -> now - s.at() > STALE_MS);
            } catch (RuntimeException ignored) {
                // never break the player tick
            }
        }

        @Override
        public Query<EntityStore> getQuery() {
            return query;
        }

        @Override
        public boolean isParallel(int archetypeChunkSize, int taskCount) {
            return false;
        }

        @Override
        public void tick(float dt, int index, @Nonnull ArchetypeChunk<EntityStore> chunk,
                         @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
            Ref<EntityStore> ref = chunk.getReferenceTo(index);
            if (ref == null) return;
            long now = System.currentTimeMillis();
            Long next = NEXT.get(ref);
            if (next != null && now < next) return;
            if (NEXT.size() > 20000) NEXT.keySet().removeIf(r -> !r.isValid());
            NEXT.put(ref, now + ITEM_CHECK_MS);
            World world = store.getExternalData().getWorld();
            if (world == null || !IslandService.isSkyWorld(world)) return;
            TransformComponent t = chunk.getComponent(index, TransformComponent.getComponentType());
            if (t == null) return;
            Vector3d pos = t.getPosition();
            boolean shield = false;
            IslandPlot plot = protection.plotAt((int) Math.floor(pos.x), (int) Math.floor(pos.z));
            if (plot != null && !plot.isStarter() && !"hub-trading".equals(plot.id())
                    && !IslandFlags.get().get(plot.id(), IslandFlags.Flag.VISITORS_CAN_PICK_UP)) {
                double visitorD2 = Double.MAX_VALUE, builderD2 = Double.MAX_VALUE;
                for (Seen s : PLAYERS.values()) {
                    if (now - s.at() > STALE_MS || !world.getName().equals(s.world())) continue;
                    double dx = s.x() - pos.x, dy = s.y() - pos.y, dz = s.z() - pos.z;
                    double d2 = dx * dx + dy * dy + dz * dz;
                    if (d2 > VISITOR_R * VISITOR_R) continue;
                    if (IslandProtection.canBuild(s.player(), plot)) builderD2 = Math.min(builderD2, d2);
                    else visitorD2 = Math.min(visitorD2, d2);
                }
                // Pull #15 (item 17): the no-pickup mark stopped Sam too (the game can't tell who picks it up). It's on
                // while a visitor is close, and comes off as soon as the owner, a trusted player or staff is closer to
                // the item than every visitor, so they can pick it up (walking over it or with the key).
                shield = visitorD2 != Double.MAX_VALUE && !(builderD2 < visitorD2);
            }
            boolean has = SHIELDED.contains(ref);
            if (shield == has) return;
            var type = com.hypixel.hytale.server.core.modules.entity.item.PreventPickup.getComponentType();
            if (shield) {
                if (chunk.getArchetype().contains(type)) return;   // someone else's mark (a delivery chest): leave it
                SHIELDED.add(ref);
                world.execute(() -> {
                    try {
                        if (ref.isValid()) store.putComponent(ref, type,
                                com.hypixel.hytale.server.core.modules.entity.item.PreventPickup.INSTANCE);
                    } catch (RuntimeException e) {
                        LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Item shield failed");
                    }
                });
            } else {
                SHIELDED.remove(ref);
                world.execute(() -> {
                    try {
                        if (ref.isValid()) store.tryRemoveComponent(ref, type);
                    } catch (RuntimeException e) {
                        LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Item shield removal failed");
                    }
                });
            }
        }
    }

    // ------------------------------------------------------------------ fluids placed by visitors (batch 13)

    /**
     * Batch 13 (item 28): placing a water or lava block goes into the game's separate fluid layer and sends
     * no block-placed event, so the normal refusal never runs. Backup until that event is found: once a second,
     * around each visitor standing in someone else's claim, a new full (source) fluid block that wasn't there
     * when they arrived is removed again, unless someone who may build there is close. Fluid already on the
     * island and water flowing from it are left alone. Not tested on a live server yet.
     */
    static final class FluidSweep {
        private static final int R = 6;
        private static final java.util.Map<java.util.UUID, java.util.Set<Long>> BASELINE = new java.util.concurrent.ConcurrentHashMap<>();
        private static final java.util.Map<java.util.UUID, String> BASE_PLOT = new java.util.concurrent.ConcurrentHashMap<>();
        private static volatile java.lang.reflect.Method getId, getLevel, setFluid;
        private static volatile boolean broken, reflected;

        private FluidSweep() {
        }

        private static long key(int x, int y, int z) {
            return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
        }

        private static synchronized boolean reflect() {
            if (reflected) return !broken;
            reflected = true;
            try {
                Class<?> c = com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection.class;
                for (java.lang.reflect.Method m : c.getMethods()) {
                    Class<?>[] pt = m.getParameterTypes();
                    if (pt.length == 3 && pt[0] == int.class && pt[1] == int.class && pt[2] == int.class) {
                        if (m.getName().equals("getFluidId")) getId = m;
                        else if (m.getName().equals("getFluidLevel")) getLevel = m;
                    } else if (pt.length == 5 && m.getName().equals("setFluid") && pt[0] == int.class && pt[3] == int.class) {
                        setFluid = m;
                    }
                }
                if (getId == null || setFluid == null) throw new NoSuchMethodException("FluidSection getFluidId/setFluid");
            } catch (Throwable t) {
                broken = true;
                LOG.at(Level.WARNING).log("[SkyIslands] Visitor fluid cleanup off: " + t);
            }
            return !broken;
        }

        static void check(World world, PlayerRef player, @Nullable IslandPlot plot, boolean visitor, Vector3d pos,
                          IslandProtection protection) {
            java.util.UUID id = player.getUuid();
            if (!visitor || plot == null || plot.isStarter() || world == null) {
                BASELINE.remove(id);
                BASE_PLOT.remove(id);
                KINDS.remove(id);
                REMOVED_SOURCES.remove(id);
                return;
            }
            if (!reflect()) return;
            int px = (int) Math.floor(pos.x), py = (int) Math.floor(pos.y), pz = (int) Math.floor(pos.z);
            boolean fresh = !plot.id().equals(BASE_PLOT.put(id, plot.id()));
            world.execute(() -> scan(world, player, plot, px, py, pz, fresh, protection));
        }

        /**
         * Pull #14 (item 15): the fluid near a visitor when they came close is remembered with its kind and level.
         * New fluid they place is removed, and now also the water that already flowed out of it (new flowing water
         * within 8 blocks of a source removed in the last 20 s). A remembered source that disappears (scooped up with
         * a bucket) is put back right away, unless someone who may build there is close.
         */
        private static final java.util.Map<java.util.UUID, java.util.List<int[]>> REMOVED_SOURCES = new java.util.concurrent.ConcurrentHashMap<>();
        private static final java.util.Map<java.util.UUID, java.util.Map<Long, Integer>> KINDS = new java.util.concurrent.ConcurrentHashMap<>();

        private static void scan(World world, PlayerRef player, IslandPlot plot, int px, int py, int pz, boolean fresh,
                                 IslandProtection protection) {
            try {
                java.util.UUID id = player.getUuid();
                java.util.Set<Long> base = fresh ? new java.util.HashSet<>() : BASELINE.get(id);
                java.util.Map<Long, Integer> kinds = fresh ? new java.util.HashMap<>() : KINDS.get(id);
                if (base == null || kinds == null) {
                    base = new java.util.HashSet<>();
                    kinds = new java.util.HashMap<>();
                    fresh = true;
                }
                long nowMs = System.currentTimeMillis();
                java.util.List<int[]> recent = REMOVED_SOURCES.computeIfAbsent(id, k -> new java.util.concurrent.CopyOnWriteArrayList<>());
                recent.removeIf(r -> nowMs / 1000L - r[3] > 20);
                com.hypixel.hytale.server.core.universe.world.storage.ChunkStore cs = world.getChunkStore();
                Store<com.hypixel.hytale.server.core.universe.world.storage.ChunkStore> st = cs.getStore();
                int removed = 0, restored = 0;
                for (int x = px - R; x <= px + R; x++) {
                    for (int z = pz - R; z <= pz + R; z++) {
                        IslandPlot here = protection.plotAt(x, z);
                        if (here == null || !here.id().equals(plot.id())) continue;
                        for (int y = py - 3; y <= py + 4; y++) {
                            Ref<com.hypixel.hytale.server.core.universe.world.storage.ChunkStore> ref =
                                    cs.getChunkSectionReferenceAtBlock(x, y, z);
                            if (ref == null || !ref.isValid()) continue;
                            Object sec = st.getComponent(ref,
                                    com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection.getComponentType());
                            if (sec == null) continue;
                            int fid = ((Number) getId.invoke(sec, x & 31, y & 31, z & 31)).intValue();
                            long k = key(x, y, z);
                            Class<?>[] pt = setFluid.getParameterTypes();
                            if (fid <= 0) {
                                // was there a source here a moment ago? (scooped with a bucket): put it back
                                Integer was = fresh ? null : kinds.get(k);
                                if (was != null && base.contains(k)) {
                                    if (builderNear(world, plot, x, y, z)) {
                                        base.remove(k);
                                        kinds.remove(k);
                                        continue;
                                    }
                                    int wfid = was >> 8, wlevel = was & 0xFF;
                                    Object lv = pt[4] == byte.class ? (Object) (byte) wlevel : (Object) wlevel;
                                    setFluid.invoke(sec, x & 31, y & 31, z & 31, wfid, lv);
                                    restored++;
                                }
                                continue;
                            }
                            int level = getLevel == null ? -1 : ((Number) getLevel.invoke(sec, x & 31, y & 31, z & 31)).intValue();
                            int full = com.skyislands.worldgen.BlockPalette.fluidLevel(fid);
                            boolean source = level < 0 || full <= 0 || level >= full;
                            if (fresh || base.contains(k)) {
                                // Pull #15 (item 18): a visitor scooped a pool's source and the water around flowed
                                // straight back in, so the spot held flowing water, not nothing, and the old check
                                // took that as normal. A remembered source that is now only flowing water is put back.
                                Integer was = fresh ? null : kinds.get(k);
                                if (was != null && !source) {
                                    if (builderNear(world, plot, x, y, z)) {
                                        kinds.remove(k);
                                        continue;
                                    }
                                    int wfid = was >> 8, wlevel = was & 0xFF;
                                    Object lv = pt[4] == byte.class ? (Object) (byte) wlevel : (Object) wlevel;
                                    setFluid.invoke(sec, x & 31, y & 31, z & 31, wfid, lv);
                                    restored++;
                                    continue;
                                }
                                base.add(k);
                                if (source) kinds.put(k, (fid << 8) | ((full > 0 ? full : Math.max(level, 0)) & 0xFF));
                                else kinds.remove(k);
                                continue;
                            }
                            if (!source) {
                                // new flowing water: only the flow from a source removed here recently
                                boolean fromRemoved = false;
                                for (int[] r : recent) {
                                    int ddx = r[0] - x, ddy = r[1] - y, ddz = r[2] - z;
                                    if (ddx * ddx + ddy * ddy + ddz * ddz <= 64) {
                                        fromRemoved = true;
                                        break;
                                    }
                                }
                                if (!fromRemoved) continue;
                            }
                            if (builderNear(world, plot, x, y, z)) {
                                base.add(k);
                                continue;
                            }
                            Object zeroLevel = pt[4] == byte.class ? (Object) (byte) 0 : (Object) 0;
                            setFluid.invoke(sec, x & 31, y & 31, z & 31, 0, zeroLevel);
                            if (source) recent.add(new int[]{x, y, z, (int) (nowMs / 1000L)});
                            removed++;
                        }
                    }
                }
                BASELINE.put(id, base);
                KINDS.put(id, kinds);
                if (removed > 0) {
                    protection.deny(player, plot, "place water or lava");
                    LOG.at(Level.INFO).log("[SkyIslands] Removed " + removed + " fluid block(s) placed by visitor "
                            + player.getUsername() + " on " + IslandProtection.whose(plot) + ".");
                }
                if (restored > 0) {
                    protection.deny(player, plot, "take water or lava");
                    LOG.at(Level.INFO).log("[SkyIslands] Put back " + restored + " fluid block(s) visitor "
                            + player.getUsername() + " scooped up on " + IslandProtection.whose(plot) + ".");
                }
            } catch (ReflectiveOperationException | RuntimeException e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Fluid sweep failed");
            }
        }

        private static boolean builderNear(World world, IslandPlot plot, int x, int y, int z) {
            for (var e : ItemShield.PLAYERS_VIEW().values()) {
                if (!world.getName().equals(e.world())) continue;
                double dx = e.x() - x, dy = e.y() - y, dz = e.z() - z;
                if (dx * dx + dy * dy + dz * dz <= 64 && IslandProtection.canBuild(e.player(), plot)) return true;
            }
            return false;
        }
    }
}
