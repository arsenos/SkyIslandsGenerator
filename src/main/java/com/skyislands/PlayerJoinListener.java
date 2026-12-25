package com.skyislands;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.SkyGrid;

import javax.annotation.Nonnull;
import java.util.Optional;

/** Gives every new player their own island the first time they enter the sky world. */
public final class PlayerJoinListener {

    private final IslandService service;

    public PlayerJoinListener(@Nonnull IslandService service) {
        this.service = service;
    }

    /**
     * Sam's rule: operator rights override everything. LuckPerms ignores Hytale's own op list
     * (permissions.json group hytale:Admin), so every op is put in the LuckPerms "operator" group (* = true).
     */
    private static void syncOperator(@Nonnull String uuid, @Nonnull String username) {
        try {
            java.nio.file.Path p = java.nio.file.Path.of("permissions.json");
            if (!java.nio.file.Files.exists(p)) return;
            String json = java.nio.file.Files.readString(p);
            int i = json.indexOf("\"" + uuid + "\"");
            if (i < 0) return;
            int end = json.indexOf('}', i);
            String entry = json.substring(i, end < 0 ? json.length() : end);
            if (!entry.contains("hytale:Admin") && !entry.contains("\"OP\"")) return;
            // Ops lockdown: with an allowlist in config.json, nobody else gets full rights from this sync.
            java.util.Set<String> allow = com.skyislands.grid.SkyConfig.OPERATOR_ALLOWLIST;
            if (!allow.isEmpty() && !allow.contains(uuid.toLowerCase(java.util.Locale.ROOT))
                    && !allow.contains(username.toLowerCase(java.util.Locale.ROOT))) {
                com.hypixel.hytale.logger.HytaleLogger.getLogger().at(java.util.logging.Level.WARNING).log(
                        "[SkyIslands] " + username + " (" + uuid + ") is an operator in permissions.json but is not in "
                                + "operatorAllowlist (config.json): NOT given full rights. Remove them from the op list (op remove " + username + ")");
                return;
            }
            com.hypixel.hytale.server.core.command.system.CommandSender console =
                    com.hypixel.hytale.server.core.console.ConsoleSender.INSTANCE;
            var cm = com.hypixel.hytale.server.core.command.system.CommandManager.get();
            if (!OPERATOR_GROUP_READY) {
                OPERATOR_GROUP_READY = true;
                cm.handleCommand(console, "lp creategroup operator");
                cm.handleCommand(console, "lp group operator permission set * true");
            }
            cm.handleCommand(console, "lp user " + uuid + " parent add operator");
        } catch (Throwable ignored) {
            // LuckPerms not installed or file unreadable: Hytale's own op handling applies
        }
    }

    private static volatile boolean OPERATOR_GROUP_READY;

    public void onPlayerReady(@Nonnull PlayerReadyEvent event) {
        PlayerRef player = event.getPlayer().getPlayerRef();
        if (player == null) {
            return;
        }
        syncOperator(player.getUuid().toString(), player.getUsername());
        World world = Universe.get().getWorld(player.getWorldUuid());
        if (!IslandService.isSkyWorld(world)) {
            firstJoinElsewhere(player);
            return;
        }
        handleSkyJoin(player, world);
    }

    /**
     * Batch 13 (item 20): a brand-new player who arrives in another world (the survival world, when it is the
     * server's default) is moved to the island world's Starter Lobby, and the normal first join runs there.
     */
    private void firstJoinElsewhere(PlayerRef player) {
        try {
            if (!com.skyislands.welcome.WelcomeService.isFirstJoin(player)) return;
            if (service.registry().findByOwner(player.getUuid().toString()).isPresent()) return;
            World sky = IslandService.currentSkyWorld();
            if (sky == null) return;
            double[] sp = com.skyislands.worldgen.ShaperCache.get(service.registry().starter()).spawnPoint();
            IslandService.teleport(player, sky, IslandService.spawnTransform(service.registry().starter(), sp));
            com.hypixel.hytale.logger.HytaleLogger.getLogger().at(java.util.logging.Level.INFO)
                    .log("[SkyIslands] " + player.getUsername() + " joined for the first time outside the island world; moved to the Starter Lobby.");
            // the ready event may not fire again after the move: run the first join once they're there
            java.util.concurrent.CompletableFuture.delayedExecutor(4, java.util.concurrent.TimeUnit.SECONDS).execute(() -> {
                try {
                    World now = Universe.get().getWorld(player.getWorldUuid());
                    if (IslandService.isSkyWorld(now) && com.skyislands.welcome.WelcomeService.isFirstJoin(player)) {
                        now.execute(() -> handleSkyJoin(player, now));
                    }
                } catch (RuntimeException | LinkageError ignored) {
                    // left again
                }
            });
        } catch (RuntimeException | LinkageError e) {
            com.hypixel.hytale.logger.HytaleLogger.getLogger().at(java.util.logging.Level.WARNING).withCause(e)
                    .log("[SkyIslands] Could not move a new player to the island world");
        }
    }

    private void handleSkyJoin(PlayerRef player, World world) {
        com.skyislands.worldgen.IslandWorldMaker.ready(world);   // Pull #21
        String uuid = player.getUuid().toString();
        Optional<IslandPlot> existing = service.registry().findByOwner(uuid);
        // Welcome (first join) or a short reminder, and the one-time starter kit for new players.
        // New players without an island arrive on the flying boat (arrival.json) and get the Welcome page.
        boolean firstJoin = false;
        boolean arrival = false;
        try {
            firstJoin = com.skyislands.welcome.WelcomeService.isFirstJoin(player);
            arrival = firstJoin && existing.isEmpty() && !com.skyislands.grid.SkyConfig.AUTO_ISLAND_ON_FIRST_JOIN
                    && com.skyislands.arrival.ArrivalService.enabledForFirstJoin();
        } catch (RuntimeException | LinkageError e) {
            com.hypixel.hytale.logger.HytaleLogger.getLogger().at(java.util.logging.Level.WARNING).withCause(e)
                    .log("[SkyIslands] Arrival check failed for " + player.getUsername());
        }
        try {
            com.skyislands.welcome.WelcomeService.onJoin(player, player.getReference(), world, existing.isEmpty(), arrival);
        } catch (RuntimeException e) {
            com.hypixel.hytale.logger.HytaleLogger.getLogger().at(java.util.logging.Level.WARNING).withCause(e)
                    .log("[SkyIslands] Welcome message / starter kit failed for " + player.getUsername());
        }
        // Arrival ride (first join, no island), or plaza + Welcome page after a ride cut short by a disconnect.
        try {
            com.skyislands.arrival.ArrivalService.onJoin(player, world,
                    firstJoin && !com.skyislands.grid.SkyConfig.AUTO_ISLAND_ON_FIRST_JOIN, existing.isPresent());
        } catch (RuntimeException | LinkageError e) {
            com.hypixel.hytale.logger.HytaleLogger.getLogger().at(java.util.logging.Level.WARNING).withCause(e)
                    .log("[SkyIslands] Arrival failed for " + player.getUsername());
        }
        // Batch 11: welcome line to others, daily reward, what's new, survival reset, visits while away.
        com.skyislands.social.SocialService.onJoin(player, firstJoin, existing.isPresent());
        if (existing.isEmpty()) {
            // Public server: new players start in the Starter Lobby and design their island with
            // /island create (1 island per player). The old "random island on first join" is a config option.
            if (com.skyislands.grid.SkyConfig.AUTO_ISLAND_ON_FIRST_JOIN && service.canCreateAnother(player)) {
                player.sendMessage(com.skyislands.social.Fr.raw(player, "[Sky Islands] Welcome! Your own floating island is being built "
                        + "out in the sky. You'll be taken there when it's ready."));
                service.createIsland(player, world, IslandService.randomWidth(), null, true);
            }
            return;
        }
        IslandPlot plot = existing.get();
        if (!plot.ownerName().equals(player.getUsername())) {
            service.registry().replace(plot.withOwnerName(player.getUsername()));
        }
        // Pull #21: every island of theirs, not only the first (a restart during a build left a 2nd one unfinished)
        for (IslandPlot mine : service.registry().findAllByOwner(uuid)) {
            service.resumeBuildIfNeeded(world, mine, false);
            com.skyislands.protect.ChestDelivery.resumeIfPending(world, mine);
        }
    }
}
