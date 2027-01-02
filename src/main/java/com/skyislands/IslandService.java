package com.skyislands;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.build.IslandBuilder;
import com.skyislands.grid.CuratedBiome;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistry;
import com.skyislands.grid.IslandStorage;
import com.skyislands.grid.PlayerLimits;
import com.skyislands.grid.SkyGrid;
import com.skyislands.worldgen.IslandShaper;
import com.skyislands.worldgen.SkyIslandsWorldGenProvider;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;

/** The plugin's main logic: creating islands, building them, and moving players around. */
public final class IslandService {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();

    private final IslandRegistry registry;
    private final IslandStorage storage;
    private final IslandBuilder builder;
    private final PlayerLimits limits;
    /** Pull #21: the last island each player made, for the "Use my last island" button. Null until the plugin sets it. */
    @Nullable
    private com.skyislands.grid.LastIslands lastIslands;

    public IslandService(@Nonnull IslandRegistry registry, @Nonnull IslandStorage storage,
                         @Nonnull IslandBuilder builder, @Nonnull PlayerLimits limits) {
        this.registry = registry;
        this.storage = storage;
        this.builder = builder;
        this.limits = limits;
        IslandBuilder.setOthers(registry::allPlots);   // Pull #21
    }

    public void setLastIslands(@Nonnull com.skyislands.grid.LastIslands store) {
        lastIslands = store;
    }

    /**
     * Pull #21: the last island this player made, also when it's deleted by now. Someone who made none since this was
     * added gets the newest island they still have. Null if there's nothing to go by.
     */
    @Nullable
    public com.skyislands.grid.LastIslands.Last lastIslandOf(@Nonnull PlayerRef player) {
        String uuid = player.getUuid().toString();
        com.skyislands.grid.LastIslands.Last last = lastIslands == null ? null : lastIslands.of(uuid);
        if (last != null) return last;
        java.util.List<IslandPlot> mine = registry.findAllByOwner(uuid);
        if (mine.isEmpty()) return null;
        IslandPlot p = mine.get(mine.size() - 1);
        return new com.skyislands.grid.LastIslands.Last(p.settingsOrDefault().normalized(), p.seed(), p.settings() == null ? -1 : p.terrainMillis());
    }

    /** Pull #21: everything that has to happen once an island was made, whichever way it was made. */
    public void islandMade(@Nonnull PlayerRef player, @Nonnull IslandPlot plot) {
        limits.markIslandAction(plot.ownerUuid(), plot.islandWidth());   // the wait before the next one starts
        if (lastIslands != null) {
            try {
                lastIslands.remember(plot);
            } catch (IOException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save last-islands.json");
            }
        }
        com.skyislands.ui.IslandCreatorPage.applyPendingPvp(player, plot);   // batch 13 (item 33)
    }

    public PlayerLimits limits() {
        return limits;
    }

    public IslandRegistry registry() {
        return registry;
    }

    public IslandBuilder builder() {
        return builder;
    }

    /** True if this world uses the SkyIslands generator (other worlds are left alone). */
    public static boolean isSkyWorld(@Nullable World world) {
        return world != null && world.getWorldConfig().getWorldGenProvider() instanceof SkyIslandsWorldGenProvider;
    }

    /** Realm of a sky world ("" = an old world, Realms.CURRENT = the new SkyIslands world), or null. */
    @Nullable
    public static String realmOf(@Nullable World world) {
        if (world == null) return null;
        return world.getWorldConfig().getWorldGenProvider() instanceof SkyIslandsWorldGenProvider p ? p.realm() : null;
    }

    /** The loaded sky world of the current realm (where everyone plays now), or null. */
    @Nullable
    public static World currentSkyWorld() {
        World any = null;
        int best = -1;
        for (World w : com.hypixel.hytale.server.core.universe.Universe.get().getWorlds().values()) {
            if (com.skyislands.grid.Realms.CURRENT.equals(realmOf(w))) return w;
            // batch 13 (items 20, 39): a world made with the SkyIslands generator but without "Realm": "v2"
            // (a fresh world such as IslandTest1) is used when it's the island world there is
            if (isSkyWorld(w)) {
                int n;
                try {
                    n = w.getPlayerCount();
                } catch (RuntimeException e) {
                    n = 0;
                }
                if (n > best) {
                    best = n;
                    any = w;
                }
            }
        }
        return any;
    }

    public void save() {
        try {
            storage.save(registry.allPlots());
        } catch (IOException e) {
            LOG.at(Level.SEVERE).withCause(e).log("[SkyIslands] Could not save " + storage.file());
        }
    }

    /**
     * Claims a spot for a new island for this player and starts building it.
     * Callers check the per-player limit first (see {@link #canCreateAnother}).
     */
    @Nonnull
    public IslandPlot createIsland(@Nonnull PlayerRef player, @Nonnull World world, int width,
                                   @Nullable CuratedBiome biome, boolean teleportWhenDone) {
        String owner = player.getUuid().toString();
        CuratedBiome chosen = biome != null ? biome
                : CuratedBiome.values()[ThreadLocalRandom.current().nextInt(CuratedBiome.values().length)];
        long seed = ThreadLocalRandom.current().nextLong();
        int clamped = Math.clamp(width, SkyGrid.MIN_ISLAND_WIDTH, maxWidthFor(player));
        String id = "island-" + owner.substring(0, 8) + "-" + Long.toString(System.currentTimeMillis(), 36);
        IslandPlot plot = registry.createAndRegisterPlot(id, owner, player.getUsername(), clamped, chosen, seed);
        LOG.at(Level.INFO).log("[SkyIslands] " + player.getUsername() + " claimed " + id + " at "
                + plot.centerWorldX() + ", " + plot.centerWorldZ() + " (" + clamped + " wide, " + chosen + ")");
        islandMade(player, plot);
        startBuild(world, plot, teleportWhenDone);
        return plot;
    }

    /** Creates an island from the creator menu's settings. Width is capped like createIsland. */
    @Nonnull
    public IslandPlot createIsland(@Nonnull PlayerRef player, @Nonnull World world,
                                   @Nonnull com.skyislands.grid.IslandSettings settings, boolean teleportWhenDone) {
        return createIsland(player, world, settings, teleportWhenDone, null);
    }

    /** Same, with a fixed seed (copied from an island code) instead of a random one. */
    @Nonnull
    public IslandPlot createIsland(@Nonnull PlayerRef player, @Nonnull World world,
                                   @Nonnull com.skyislands.grid.IslandSettings settings, boolean teleportWhenDone,
                                   @Nullable Long fixedSeed) {
        String owner = player.getUuid().toString();
        com.skyislands.grid.IslandSettings.Builder b = settings.normalized().toBuilder();
        b.width = Math.clamp(b.width, SkyGrid.MIN_ISLAND_WIDTH, maxWidthFor(player));
        com.skyislands.grid.IslandSettings s = b.build();
        long seed = fixedSeed != null ? fixedSeed : ThreadLocalRandom.current().nextLong();
        String id = "island-" + owner.substring(0, 8) + "-" + Long.toString(System.currentTimeMillis(), 36);
        IslandPlot plot = registry.createAndRegisterPlot(id, owner, player.getUsername(), s.width(),
                s.primaryBiome(), seed, s);
        LOG.at(Level.INFO).log("[SkyIslands] " + player.getUsername() + " claimed " + id + " at "
                + plot.centerWorldX() + ", " + plot.centerWorldZ() + " with creator settings " + s);
        islandMade(player, plot);
        startBuild(world, plot, teleportWhenDone);
        return plot;
    }

    /**
     * Creates an island on the map cell the player picked (cell = SkyGrid.PLACEMENT_STEP blocks).
     * Returns null if that spot was taken in the meantime.
     */
    @Nullable
    public IslandPlot createIslandAt(@Nonnull PlayerRef player, @Nonnull World world,
                                     @Nonnull com.skyislands.grid.IslandSettings settings, boolean teleportWhenDone,
                                     @Nullable Long fixedSeed, int cellX, int cellZ) {
        String owner = player.getUuid().toString();
        com.skyislands.grid.IslandSettings.Builder b = settings.normalized().toBuilder();
        b.width = Math.clamp(b.width, SkyGrid.MIN_ISLAND_WIDTH, maxWidthFor(player));
        com.skyislands.grid.IslandSettings s = b.build();
        long seed = fixedSeed != null ? fixedSeed : ThreadLocalRandom.current().nextLong();
        String id = "island-" + owner.substring(0, 8) + "-" + Long.toString(System.currentTimeMillis(), 36);
        IslandPlot plot = registry.createAndRegisterPlotAt(id, owner, player.getUsername(), seed, s, cellX, cellZ);
        if (plot == null) {
            return null;
        }
        LOG.at(Level.INFO).log("[SkyIslands] " + player.getUsername() + " picked " + id + " at "
                + plot.centerWorldX() + ", " + plot.centerWorldZ() + " on the map, settings " + s);
        islandMade(player, plot);
        startBuild(world, plot, teleportWhenDone);
        return plot;
    }

    /**
     * Deletes one of the player's own islands: its blocks (and builds up to 48 above) are cleared,
     * then it's removed from the registry. It stops counting towards their limit right away.
     */
    public void deleteIsland(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull IslandPlot plot) {
        if (!plot.ownerUuid().equals(player.getUuid().toString()) || plot.isStarter()) {
            throw new IllegalArgumentException("not your island");
        }
        if (com.skyislands.hub.Spots.heldBy(plot.id()) != null) {   // Pull #31: every player goes there
            player.sendMessage(com.skyislands.social.Fr.raw(player, "[Sky Islands] The server's lobby, market or landing is on this island. Move it first: /iadmin set"));
            return;
        }
        com.skyislands.grid.IslandRegistry.DELETING.add(plot.id());
        save();   // Pull #21: the "being deleted" mark is saved, so a restart halfway doesn't bring half an island back
        LOG.at(Level.INFO).log("[SkyIslands] " + player.getUsername() + " is deleting " + plot.id());
        // batch 13 (item 37): deleting no longer restarts the creation cooldown; it counts from the last creation only
        sendEveryoneOff(world, plot);   // Pull #14 (item 7)
        clear(world, plot);
    }

    /** Pull #21: finishes the deletes a restart cut short. Called once an island world is up; safe to call again. */
    public void resumeDeletes(@Nonnull World world) {
        for (IslandPlot plot : registry.allPlots()) {
            if (plot.isStarter() || !com.skyislands.grid.IslandRegistry.DELETING.contains(plot.id()) || builder.isQueued(plot.id())) continue;
            LOG.at(Level.INFO).log("[SkyIslands] The server stopped while " + plot.id() + " was being deleted; deleting the rest now");
            clear(world, plot);
        }
    }

    private void clear(@Nonnull World world, @Nonnull IslandPlot plot) {
        builder.enqueueClear(world, plot, done -> {
            registry.remove(done.id());
            com.skyislands.worldgen.ShaperCache.forget(done.id());
            try {
                // partnerships and chest/visit trust of a deleted island go with it
                com.skyislands.protect.Partners.forgetIsland(done.id());
                com.skyislands.social.SocialStore.forgetIsland(done.id());
                com.skyislands.social.GuestBook.forgetIsland(done.id());   // Pull #39
                com.skyislands.moderation.IslandTrust.forgetIsland(done.id());
                com.skyislands.cards.Cards.forgetIsland(done.id());   // Pull #22
            } catch (Throwable t) {
                LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Could not clear partners/trust of " + done.id());
            }
            LOG.at(Level.INFO).log("[SkyIslands] Deleted " + done.id());
        });
    }

    /**
     * Pull #14 (item 7): everyone standing on an island that is being deleted (owner, visitors, trusted) goes to the
     * Starter Lobby first, so nobody falls when the island goes.
     */
    private void sendEveryoneOff(@Nonnull World world, @Nonnull IslandPlot plot) {
        try {
            int[] b = com.skyislands.protect.IslandProtection.claimBounds(plot);
            for (PlayerRef p : new java.util.ArrayList<>(world.getPlayerRefs())) {
                try {
                    var pos = p.getTransform().getPosition();
                    int x = (int) Math.floor(pos.x), z = (int) Math.floor(pos.z);
                    if (x < b[0] || x > b[2] || z < b[1] || z > b[3]) continue;
                    com.skyislands.hub.Spots.toLobby(this, p);
                    p.sendMessage(com.skyislands.social.Fr.raw(p, "[Sky Islands] The island you were on is being deleted. You're back in the Starter Lobby."));
                } catch (RuntimeException ignored) {
                    // left mid-check
                }
            }
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not move players off " + plot.id());
        }
    }

    /** Admins (the admin rank too, Pull #62) may go up to the hard cap, for giant islands. */
    public static int maxWidthFor(@Nonnull PlayerRef player) {
        if (com.skyislands.protect.IslandProtection.isAdmin(player)) {
            return SkyGrid.ADMIN_MAX_ISLAND_WIDTH;
        }
        return Math.min(SkyGrid.MAX_NEW_ISLAND_WIDTH, com.skyislands.grid.Tiers.tierFor(player).maxWidth()) + com.skyislands.progress.Founders.moreWidth(player);   // a Founder's 400 come on top: 1800 at most
    }

    /** Name of the rank tier the player belongs to ("default", "tier2", ...). */
    public static String tierNameFor(@Nonnull PlayerRef player) {
        return com.skyislands.grid.Tiers.tierFor(player).name();
    }

    /** How many islands the player may own: admin override, else their tier (and skyislands.limit.N nodes may raise it). Integer.MAX_VALUE for unlimited. */
    public int maxIslandsFor(@Nonnull PlayerRef player) {
        if (player.hasPermission(SkyGrid.UNLIMITED_PERMISSION)) {
            return Integer.MAX_VALUE;
        }
        String uuid = player.getUuid().toString();
        int limit = limits.hasCustomLimit(uuid) ? limits.limitFor(uuid) : com.skyislands.grid.Tiers.tierFor(player).maxIslands();
        for (int n = 50; n > limit; n--) {
            if (player.hasPermission("skyislands.limit." + n)) {
                limit = n;
                break;
            }
        }
        limit += com.skyislands.progress.Founders.moreIslands(player);   // draft 18
        return limit;
    }

    /** A random island width for when the player didn't choose one. */
    public static int randomWidth() {
        int steps = (SkyGrid.RANDOM_WIDTH_MAX - SkyGrid.RANDOM_WIDTH_MIN) / 10;
        return SkyGrid.RANDOM_WIDTH_MIN + 10 * ThreadLocalRandom.current().nextInt(steps + 1);
    }

    /** True if the player may claim one more island now (island limit and creation cooldown). */
    public boolean canCreateAnother(@Nonnull PlayerRef player) {
        return createBlockedReason(player) == null;
    }

    /**
     * Why this player can't create an island right now (their rank's island limit, or the wait between
     * creations), or null if they can. Players with the unlimited permission (ops) are never blocked.
     */
    @Nullable
    public String createBlockedReason(@Nonnull PlayerRef player) {
        if (player.hasPermission(SkyGrid.UNLIMITED_PERMISSION)) {
            return null;
        }
        String uuid = player.getUuid().toString();
        int owned = registry.findAllByOwner(uuid).size();
        int max = maxIslandsFor(player);
        if (owned >= max) {
            if (max <= 0) return "Your rank can't own islands.";
            return max == 1
                    ? "You already have your island (1 per player). Use /i home to go there, or /i delete 1 to start over."
                    : "You already have the maximum of " + max + " islands. Use /i home <number> to visit them.";
        }
        long left = waitLeft(player);
        if (left > 0) {
            // Pull #21: 5 minutes after an island of up to 600 blocks, 10 after a wider one
            int width = limits.lastWidth(uuid);
            long wait = com.skyislands.grid.SkyConfig.createCooldownMillis(width) / 60_000L;
            return width > 0
                    ? "Please wait " + formatWait(left) + " before making another island. Your last one was " + width
                    + " blocks wide, so the wait is " + wait + " minutes: up to " + com.skyislands.grid.SkyConfig.SMALL_ISLAND_WIDTH
                    + " wide it's shorter, because building a wide island is heavy for the server."
                    : "Please wait " + formatWait(left) + " before creating another island (there's a short wait "
                    + "between island creations to keep the server smooth).";
        }
        return null;
    }

    /** Pull #21: milliseconds this player still has to wait before making another island (0 = none). */
    public long waitLeft(@Nonnull PlayerRef player) {
        if (player.hasPermission(SkyGrid.UNLIMITED_PERMISSION)) return 0;
        String uuid = player.getUuid().toString();
        return limits.cooldownRemainingMillis(uuid, com.skyislands.grid.SkyConfig.createCooldownMillis(limits.lastWidth(uuid)));
    }

    /** "4 min 10 s", "35 s". */
    @Nonnull
    public static String formatWait(long millis) {
        long sec = Math.max(1, (millis + 999) / 1000);
        long min = sec / 60;
        sec %= 60;
        if (min >= 60) return (min / 60) + " h " + (min % 60) + " min";
        return min > 0 ? min + " min" + (sec > 0 ? " " + sec + " s" : "") : sec + " s";
    }

    /** Queues a build for an island that was claimed but never finished (e.g. server restarted mid-build). */
    public void resumeBuildIfNeeded(@Nonnull World world, @Nonnull IslandPlot plot, boolean teleportWhenDone) {
        if (!plot.built() && !builder.isQueued(plot.id()) && !com.skyislands.grid.IslandRegistry.DELETING.contains(plot.id())) {
            startBuild(world, plot, teleportWhenDone);
        }
    }

    /** Runs the builder again over a built island (fills chunks that came out empty). Overwrites terrain blocks. */
    public boolean rebuild(@Nonnull World world, @Nonnull IslandPlot plot) {
        if (builder.isQueued(plot.id())) return false;
        builder.enqueue(world, plot, done -> {
            LOG.at(Level.INFO).log("[SkyIslands] Rebuilt " + done.id());
            com.skyislands.cards.Cards.blockChanged(done.id());   // Pull #60
            try {
                world.execute(() -> com.skyislands.util.MapRefresh.afterBuild(world));
            } catch (RuntimeException e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Map redraw request failed");
            }
        });
        return true;
    }

    private void startBuild(World world, IslandPlot plot, boolean teleportWhenDone) {
        builder.enqueue(world, plot, done -> {
            registry.replace(done.withBuilt(true));
            try {
                world.execute(() -> com.skyislands.util.MapRefresh.afterBuild(world));   // redraw the in-game map (M)
            } catch (RuntimeException e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Map redraw request failed");
            }
            try {
                com.skyislands.protect.ChestDelivery.start(world, done); // pterodactyl drops it; falls back to direct placement
                com.skyislands.social.Achievements.grant(done.ownerUuid(), com.skyislands.social.Achievements.FIRST_FLIGHT);
                com.skyislands.social.Checklist.tick(done.ownerUuid(), com.skyislands.social.Checklist.CREATE);
            } catch (Throwable t) {
                LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Starter chest failed for " + done.id());
            }
            try {   // Pull #26: fireworks over a finished island, three of them
                double[] at = com.skyislands.worldgen.ShaperCache.get(done).spawnPoint();
                for (int i = 0; i < 3; i++) {
                    com.skyislands.util.Bursts.at(world, com.skyislands.util.Bursts.FIREWORK, at[0] + (i - 1) * 7, at[1] + 11 + (i % 2) * 4, at[2] + (i % 2) * 6 - 3, 2f);
                }
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Fireworks skipped");
            }
            PlayerRef watcher = null;
            try {
                // watching it being built: set them down on it now (the teleport releases the hold)
                watcher = com.skyislands.build.BuildSpectator.buildFinished(done.id());
            } catch (Throwable t) {
                LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Watch-it-build release failed for " + done.id());
            }
            if (watcher != null) {
                teleportToIsland(watcher, done);
            } else if (teleportWhenDone) {
                PlayerRef owner = onlinePlayer(done.ownerUuid());
                if (owner != null) {
                    teleportToIsland(owner, done);
                }
            }
        });
    }

    @Nullable
    public static PlayerRef onlinePlayer(@Nonnull String uuid) {
        try {
            return Universe.get().getPlayer(UUID.fromString(uuid));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Sends the player to the island's spawn point. Safe to call from any thread. */
    public void teleportToIsland(@Nonnull PlayerRef player, @Nonnull IslandPlot plot) {
        World target = skyWorldFor(player);
        if (target == null) {
            player.sendMessage(com.skyislands.social.Fr.raw(player, "[Sky Islands] Couldn't find the sky world."));
            return;
        }
        double[] p = com.skyislands.worldgen.ShaperCache.get(plot).spawnPoint();
        teleport(player, target, spawnTransform(plot, p));
    }

    /**
     * The island's spawn position, turned to face the most open view (not into a hill), looking very
     * slightly down so the island edge and sky are in view. Teleport.createForPlayer uses the yaw for
     * the body and the full rotation for the head.
     */
    @Nonnull
    public static Transform spawnTransform(@Nonnull IslandPlot plot, @Nonnull double[] p) {
        try {
            double[] d = com.skyislands.protect.StarterChest.openViewDirection(plot);
            com.hypixel.hytale.math.vector.Rotation3f rot =
                    com.hypixel.hytale.math.vector.Rotation3f.lookAt(d[0], -0.12, d[1]);
            return new Transform(new org.joml.Vector3d(p[0], p[1], p[2]), rot);
        } catch (RuntimeException | LinkageError e) {
            return new Transform(p[0], p[1], p[2]);
        }
    }

    public static void teleport(@Nonnull PlayerRef player, @Nonnull World targetWorld, @Nonnull Transform where) {
        World current = Universe.get().getWorld(player.getWorldUuid());
        World runOn = current != null ? current : targetWorld;
        runOn.execute(() -> {
            Ref<EntityStore> ref = player.getReference();
            if (ref == null || !ref.isValid()) {
                return;
            }
            Store<EntityStore> store = ref.getStore();
            try {
                // held above an island being built (watch it build): let go first, in this same tick
                com.skyislands.build.BuildSpectator.releaseHold(player);
                com.skyislands.film.Films.movedAway(player, where.getPosition());   // Pull #39
            } catch (Throwable t) {
                LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Could not release a build watcher before teleporting");
            }
            store.putComponent(ref, Teleport.getComponentType(), Teleport.createForPlayer(targetWorld, where));
        });
    }

    /** The sky world: the player's current world if it's a sky world, else the first sky world found. */
    @Nullable
    public static World skyWorldFor(@Nonnull PlayerRef player) {
        World current = Universe.get().getWorld(player.getWorldUuid());
        if (isSkyWorld(current)) {
            return current;
        }
        for (World w : Universe.get().getWorlds().values()) {
            if (isSkyWorld(w)) {
                return w;
            }
        }
        return null;
    }
}

