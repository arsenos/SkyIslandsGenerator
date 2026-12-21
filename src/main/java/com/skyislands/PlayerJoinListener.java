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
            return;
        }
        String uuid = player.getUuid().toString();
        Optional<IslandPlot> existing = service.registry().findByOwner(uuid);
        // Welcome (first join) or a short reminder, and the one-time starter kit for new players.
        try {
            com.skyislands.welcome.WelcomeService.onJoin(player, player.getReference(), world, existing.isEmpty());
        } catch (RuntimeException e) {
            com.hypixel.hytale.logger.HytaleLogger.getLogger().at(java.util.logging.Level.WARNING).withCause(e)
                    .log("[SkyIslands] Welcome message / starter kit failed for " + player.getUsername());
        }
        if (existing.isEmpty()) {
            // Public server: new players start in the Starter Lobby and design their island with
            // /island create (1 island per player). The old "random island on first join" is a config option.
            if (com.skyislands.grid.SkyConfig.AUTO_ISLAND_ON_FIRST_JOIN && service.canCreateAnother(player)) {
                player.sendMessage(Message.raw("[Sky Islands] Welcome! Your own floating island is being built "
                        + "out in the sky. You'll be taken there when it's ready."));
                service.createIsland(player, world, IslandService.randomWidth(), null, true);
            }
            return;
        }
        IslandPlot plot = existing.get();
        if (!plot.ownerName().equals(player.getUsername())) {
            service.registry().replace(plot.withOwnerName(player.getUsername()));
        }
        service.resumeBuildIfNeeded(world, plot, false);
        com.skyislands.protect.ChestDelivery.resumeIfPending(world, plot);
    }
}
