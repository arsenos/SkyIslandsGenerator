package com.skyislands.portals;

import com.hypixel.hytale.builtin.worldgen.HytaleAssetsWorldGenProvider;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.WorldConfig;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.stream.Stream;

/**
 * Creating and deleting the two survival worlds (vanilla Hytale world generator).
 * <p>
 * Verified in the server jar: {@code Universe.makeWorld(name, path, config)} builds and starts the
 * world (World.init saves its config); {@code removeWorldAsync} only deletes the files when the
 * world's config has deleteOnRemove (they are moved to universe/worlds-deleted and wiped, and that
 * folder is also wiped at every server start). The vanilla generator is registered as
 * "HytaleAssets" (default priority; "Hytale" is the legacy alias).
 */
final class PortalWorlds {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();

    private PortalWorlds() {
    }

    /** Builds and starts a fresh survival world. The world's folder must not exist (see {@link #deleteFolder}). */
    @Nonnull
    static CompletableFuture<World> create(@Nonnull String name, long seed, @Nullable World host) {
        WorldConfig cfg = new WorldConfig();
        cfg.setSeed(seed);
        try {
            cfg.setWorldGenProvider(new HytaleAssetsWorldGenProvider());
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not select the vanilla world generator for "
                    + name + "; using the server default.");
        }
        // false: the server removes worlds at shutdown too, and with true it deleted the portal worlds on
        // every restart. The weekly reset deletes the folder itself (deleteFolder).
        cfg.setDeleteOnRemove(false);
        cfg.setDisplayName(name.replace('_', ' '));
        if (host != null) {
            try {
                GameMode gm = host.getWorldConfig().getGameMode();
                if (gm != null) cfg.setGameMode(gm);
            } catch (RuntimeException ignored) {
                // keep the default game mode
            }
        }
        Path path = Universe.get().validateWorldPath(name);
        LOG.at(Level.INFO).log("[SkyIslands] Creating portal world " + name + " (seed " + seed + ") at " + path);
        return Universe.get().makeWorld(name, path, cfg);
    }

    /**
     * Makes sure an unloaded world's folder is gone, so a new world with the same name starts empty.
     * Also prunes old copies of portal worlds from the deleted-worlds folder. True if the folder is gone.
     */
    static boolean deleteFolder(@Nonnull String name) {
        try {
            if (Universe.get().getWorld(name) != null) {
                LOG.at(Level.WARNING).log("[SkyIslands] " + name + " is still loaded; its folder was not deleted.");
                return false;
            }
            Path deleted = Universe.get().getWorldsDeletedPath();
            pruneDeleted(deleted);
            Path dir = Universe.get().validateWorldPath(name);
            if (!Files.exists(dir)) return true;
            Path dest = deleted.resolve(name + "-" + Long.toString(System.currentTimeMillis(), 36));
            Files.createDirectories(deleted);
            Files.move(dir, dest);
            deleteTree(dest);
            LOG.at(Level.INFO).log("[SkyIslands] Deleted the old folder of " + name);
            return !Files.exists(dir);
        } catch (IOException | RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not delete the folder of " + name);
            return false;
        }
    }

    private static void pruneDeleted(Path deleted) {
        if (!Files.isDirectory(deleted)) return;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(deleted)) {
            for (Path p : ds) {
                String n = p.getFileName().toString();
                if (n.startsWith(PortalService.WORLD_A) || n.startsWith(PortalService.WORLD_B)) {
                    deleteTree(p);
                }
            }
        } catch (IOException | RuntimeException e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not prune deleted portal worlds");
        }
    }

    private static void deleteTree(Path root) {
        if (!Files.exists(root)) return;
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // the server wipes worlds-deleted at the next start
                }
            });
        } catch (IOException | RuntimeException ignored) {
            // the server wipes worlds-deleted at the next start
        }
    }
}
