package com.skyislands.moderation;

import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.skyislands.IslandService;

import javax.annotation.Nonnull;
import java.nio.file.Path;
import java.util.logging.Level;

/**
 * Batch 10 moderation: grief log + rollback, trust levels, island kick/ban, visit cooldown and
 * no-visit-during-fights, reports. Chat mutes stay in {@link ChatFilter} (installed separately).
 *
 * <p>Ranks: player (default), moderator ({@link #MODERATOR_PERMISSION}), admin
 * ({@code skyislands.admin}, or op).
 */
public final class Moderation {

    /**
     * Staff permission: sees and handles /reports, gets report notices and, since Pull #22, may mute and roll back with
     * /mod ({@link ModCommand}). Admins/ops have it implicitly.
     */
    public static final String MODERATOR_PERMISSION = "skyislands.moderator";

    private static DiscordTickets tickets;

    private Moderation() {
    }

    /** Call once from the plugin's setup(), after the IslandService exists. Never throws. */
    public static void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService service) {
        Path dir = plugin.getDataDirectory();
        run("trust levels", () -> IslandTrust.load(dir));
        run("island bans", () -> IslandBans.install(dir, service));
        run("grief log", () -> GriefLog.install(dir, service.registry()));
        run("reports", () -> Reports.install(dir));
        run("Discord tickets", () -> {   // Pull #38: off until there is a bot token in discord-tickets.json
            tickets = new DiscordTickets(dir, DiscordTickets.API, DiscordTickets.GATEWAY,
                    line -> ModIO.LOG.at(Level.INFO).log("[SkyIslands] " + line), Reports::tellStaff);
            if (!tickets.start()) ModIO.LOG.at(Level.INFO).log("[SkyIslands] Discord tickets are off: there is no bot token in " + DiscordTickets.FILE + ".");
        });
        run("moderation systems", () -> ModerationSystems.registerAll(plugin.getEntityStoreRegistry(), service.registry()));
    }

    /** Call from the plugin's shutdown(). */
    public static void stop() {
        run("stop", () -> {
            if (tickets != null) tickets.stop();
            IslandBans.stop();
            GriefLog.stop();
            ModIO.flush();
        });
    }

    private static void run(String what, Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            ModIO.LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Moderation: " + what + " failed to start; that part is off.");
        }
    }
}
