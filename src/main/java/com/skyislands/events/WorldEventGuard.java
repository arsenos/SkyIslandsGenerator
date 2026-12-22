package com.skyislands.events;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.skyislands.IslandService;

import javax.annotation.Nonnull;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Batch 13 (item 32): no goblin raids or other world events in the island world (Sam: off in the island world,
 * on in the survival world). The game turns world events on per world only through its own settings, so this
 * runs the server's /worldevent cancel command for the island world every so often. The exact command is a
 * template in world-events.json, because how /worldevent picks a world isn't confirmed yet: if the console
 * shows an error for it, change the template there (no restart needed: it's read again every run).
 */
public final class WorldEventGuard {
    private static final HytaleLogger LOG = HytaleLogger.getLogger();

    /** world-events.json */
    static final class Config {
        String help = "Cancels world events (goblin raids...) in the island world only. {asset} = each name below, "
                + "{world} = the island world's name. Set enabled to false to stop it.";
        boolean enabled = true;
        int everySeconds = 60;
        String command = "worldevent cancel asset {asset} --world={world}";
        List<String> assets = new ArrayList<>(List.of("Goblin_Breach_Prelude_Bootstrap", "Goblin_Breach_Prelude_Event",
                "Goblin_Breach_First_Event", "Goblin_Breach_Perpetual_Event", "Hunt_Breach", "Coffer_Goblin"));
    }

    private static ScheduledExecutorService scheduler;
    private static Path file;
    private static boolean logged;

    private WorldEventGuard() {
    }

    public static synchronized void install(@Nonnull JavaPlugin plugin) {
        stop();
        file = plugin.getDataDirectory().resolve("world-events.json");
        Config c = load();
        ScheduledExecutorService s = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-WorldEvents");
            t.setDaemon(true);
            return t;
        });
        scheduler = s;
        s.scheduleWithFixedDelay(WorldEventGuard::runSafe, 20, Math.max(10, c.everySeconds), TimeUnit.SECONDS);
    }

    public static synchronized void stop() {
        if (scheduler != null) scheduler.shutdownNow();
        scheduler = null;
    }

    private static Config load() {
        Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
        Config c = null;
        try {
            if (file != null && Files.exists(file)) c = gson.fromJson(Files.readString(file, StandardCharsets.UTF_8), Config.class);
        } catch (Exception e) {
            LOG.at(Level.WARNING).log("[SkyIslands] Could not read world-events.json: " + e);
        }
        if (c == null) {
            c = new Config();
            try {
                Files.createDirectories(file.getParent());
                Files.writeString(file, gson.toJson(c), StandardCharsets.UTF_8);
            } catch (Exception e) {
                LOG.at(Level.WARNING).log("[SkyIslands] Could not write world-events.json: " + e);
            }
        }
        if (c.assets == null) c.assets = new ArrayList<>();
        if (c.command == null || c.command.isBlank()) c.command = new Config().command;
        return c;
    }

    private static void runSafe() {
        try {
            Config c = load();
            if (!c.enabled) return;
            World w = IslandService.currentSkyWorld();
            if (w == null) return;
            var cm = com.hypixel.hytale.server.core.command.system.CommandManager.get();
            for (String a : c.assets) {
                if (a == null || a.isBlank()) continue;
                cm.handleCommand(com.hypixel.hytale.server.core.console.ConsoleSender.INSTANCE,
                        c.command.replace("{asset}", a.strip()).replace("{world}", w.getName()));
            }
            if (!logged) {
                logged = true;
                LOG.at(Level.INFO).log("[SkyIslands] World events: cancelling " + c.assets.size() + " event type(s) in "
                        + w.getName() + " every " + c.everySeconds + " s (world-events.json).");
            }
        } catch (Throwable t) {
            LOG.at(Level.FINE).withCause(t).log("[SkyIslands] World event guard failed");
        }
    }
}
