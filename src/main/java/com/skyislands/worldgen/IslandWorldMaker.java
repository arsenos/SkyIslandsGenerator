package com.skyislands.worldgen;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.WorldConfig;
import com.skyislands.IslandService;

import javax.annotation.Nonnull;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Pull #14 (item 20): when the server starts and no sky world is loaded (Sam wiped the world files), the mod makes
 * a fresh island world, "SkyIslands", with the Sky Islands generator. It checks 45 seconds after start-up, when the
 * server has loaded every world it has; a folder called SkyIslands that exists but isn't loaded is loaded instead.
 */
public final class IslandWorldMaker {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    public static final String NAME = "SkyIslands";
    private static final long CHECK_AFTER_S = 45;
    private static ScheduledExecutorService timer;

    private IslandWorldMaker() {
    }

    private static IslandService service;

    public static synchronized void install(@Nonnull IslandService islands) {
        service = islands;
        stop();
        timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-WorldMaker");
            t.setDaemon(true);
            return t;
        });
        timer.schedule(IslandWorldMaker::check, CHECK_AFTER_S, TimeUnit.SECONDS);
    }

    public static synchronized void stop() {
        if (timer != null) timer.shutdownNow();
        timer = null;
    }

    private static void check() {
        try {
            Universe u = Universe.get();
            if (u == null) return;
            for (World w : u.getWorlds().values()) {
                if (!IslandService.isSkyWorld(w)) continue;
                ready(w);
                return;   // there is an island world: nothing to make
            }
            Path path = u.validateWorldPath(NAME);
            if (Files.exists(path)) {
                LOG.at(Level.INFO).log("[SkyIslands] No island world is loaded; loading the " + NAME + " world folder.");
                u.loadWorld(NAME).whenComplete((w, err) -> done(w, err));
                return;
            }
            WorldConfig cfg = new WorldConfig();
            cfg.setSeed(System.currentTimeMillis());
            cfg.setWorldGenProvider(new SkyIslandsWorldGenProvider(com.skyislands.grid.Realms.CURRENT));
            cfg.setDeleteOnRemove(false);
            cfg.setDisplayName("The Floating Isles");
            try {
                cfg.setGameMode(GameMode.Adventure);
            } catch (RuntimeException ignored) {
                // keep the server's default game mode
            }
            LOG.at(Level.INFO).log("[SkyIslands] No island world found (were the world files wiped?). Making a new one: "
                    + NAME + " at " + path);
            u.makeWorld(NAME, path, cfg).whenComplete((w, err) -> done(w, err));
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not check for or make the island world");
        }
    }

    /** Pull #21: what has to happen once there is an island world: its PvP switch, and deletes a restart cut short. */
    public static void ready(@Nonnull World w) {
        IslandService s = service;
        if (s == null) return;
        try {
            com.skyislands.protect.WorldPvp.turnOn(w);
            World now = IslandService.currentSkyWorld();
            if (w == now) w.execute(() -> s.resumeDeletes(w));
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not finish setting up " + w.getName());
        }
    }

    private static void done(World w, Throwable err) {
        if (err != null || w == null) {
            LOG.at(Level.WARNING).withCause(err).log("[SkyIslands] The new island world " + NAME + " didn't start");
        } else {
            LOG.at(Level.INFO).log("[SkyIslands] Island world " + w.getName() + " is up. New players are sent there"
                    + " from the server's default world; the Starter Lobby, market and boards are built in it.");
            ready(w);
        }
    }
}
