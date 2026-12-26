package com.skyislands.cards;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.skyislands.grid.IslandPlot;
import com.skyislands.protect.IslandProtection;
import com.skyislands.worldgen.BlockPalette;
import com.skyislands.worldgen.IslandShaper;
import com.skyislands.worldgen.ShaperCache;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Pull #22: the pictures of the Island Cards, as PNG files of 320 x 240 in card-pictures/ in the plugin folder, one folder
 * per island: the five views the mod draws, and one own-*.png per card with a picture from Discord.
 */
final class CardPictures {

    /** A view that is younger than this isn't drawn again. */
    private static final long FRESH_MS = 60_000L;
    /** Work per world tick, so a big island never makes the server stutter. */
    private static final long SLICE_NANOS = 3_000_000L;
    private static final long LOAD_WAIT_MS = 10_000L;

    private static volatile Path dir;
    private static ScheduledExecutorService worker;
    private static final Set<String> DRAWING = ConcurrentHashMap.newKeySet();
    /** Pull #35: who waits for the views that are being drawn: more than one may ask. */
    private static final Map<String, List<Runnable>> WAITING = new ConcurrentHashMap<>();
    private static final Map<String, Long> LAST_LOAD = new ConcurrentHashMap<>();

    private CardPictures() {
    }

    static synchronized void install(@Nonnull Path folder) {
        dir = folder;
        if (worker == null) worker = Executors.newScheduledThreadPool(2, r -> {
            Thread t = new Thread(r, "SkyIslands-CardPictures");
            t.setDaemon(true);
            return t;
        });
    }

    static synchronized void stop() {
        if (worker != null) worker.shutdownNow();
        worker = null;
        DRAWING.clear();
        WAITING.clear();
    }

    private static Path folder(String plotId) {
        return dir.resolve(plotId.replaceAll("[^A-Za-z0-9_-]", "_"));
    }

    /** The PNG a card shows, or null when it isn't there yet. */
    @Nullable
    static Path fileFor(@Nonnull String plotId, @Nonnull CardStore.Card card) {
        if (dir == null || card.picture == null) return null;
        Path f = folder(plotId).resolve(card.picture == CardStore.Picture.OWN ? "own-" + card.id + ".png" : viewName(card.picture.ordinal()));
        return Files.exists(f) ? f : null;
    }

    /** One of the five views, or null when it isn't drawn yet. */
    @Nullable
    static Path view(@Nonnull String plotId, @Nonnull CardStore.Picture which) {
        Path f = dir == null ? null : folder(plotId).resolve(viewName(which.ordinal()));
        return f != null && Files.exists(f) ? f : null;
    }

    private static String viewName(int view) {
        return view == 0 ? "top.png" : "side-" + view + ".png";
    }

    // ------------------------------------------------------------------ the five views

    /**
     * Draws the five views of an island again. Parts that aren't loaded right now are drawn from the island's own shape
     * (without what was built there). {@code done} is called from a background thread, only when there are new pictures.
     */
    static void drawViews(@Nonnull World world, @Nonnull IslandPlot plot, @Nonnull Runnable done) {
        ScheduledExecutorService w = worker;
        if (w == null) return;
        WAITING.computeIfAbsent(plot.id(), k -> new java.util.concurrent.CopyOnWriteArrayList<>()).add(done);
        if (!DRAWING.add(plot.id())) return;
        try {
            Path top = folder(plot.id()).resolve(viewName(0));
            if (Files.exists(top) && System.currentTimeMillis() - Files.getLastModifiedTime(top).toMillis() < FRESH_MS) {
                forget(plot);
                return;
            }
        } catch (IOException ignored) {
            // draw it
        }
        w.execute(() -> {
            try {
                IslandShaper shape = ShaperCache.get(plot);   // slow the first time, so not on the world thread
                int[] c = IslandProtection.claimBounds(plot);
                int x0 = Math.max(c[0], shape.minX() - 8), z0 = Math.max(c[1], shape.minZ() - 8);
                int x1 = Math.min(c[2], shape.maxX() + 8), z1 = Math.min(c[3], shape.maxZ() + 8);
                if (x1 <= x0 || z1 <= z0) {
                    forget(plot);
                    return;
                }
                IslandViews views = new IslandViews(new Reader(world, shape), x0, 12, z0, x1, 300, z1);
                slice(world, plot, views);
            } catch (RuntimeException e) {
                failed(plot, e);
            }
        });
    }

    private static void slice(World world, IslandPlot plot, IslandViews views) {
        world.execute(() -> {
            boolean finished;
            try {
                finished = views.step(SLICE_NANOS);
            } catch (RuntimeException e) {
                failed(plot, e);
                return;
            }
            ScheduledExecutorService w = worker;
            if (w == null || w.isShutdown()) return;
            try {
                if (!finished) {
                    w.schedule(() -> slice(world, plot, views), 50, TimeUnit.MILLISECONDS);
                    return;
                }
                w.execute(() -> {
                    try {
                        if (views.empty()) return;
                        for (int v = 0; v < 5; v++) write(folder(plot.id()).resolve(viewName(v)), views.draw(v));
                        List<Runnable> all = WAITING.remove(plot.id());
                        if (all != null) all.forEach(Runnable::run);
                    } catch (IOException | RuntimeException e) {
                        failed(plot, e);
                    } finally {
                        forget(plot);
                    }
                });
            } catch (java.util.concurrent.RejectedExecutionException e) {
                forget(plot);   // the server is stopping
            }
        });
    }

    private static void forget(IslandPlot plot) {
        DRAWING.remove(plot.id());
        WAITING.remove(plot.id());
    }

    private static void failed(IslandPlot plot, Exception e) {
        forget(plot);
        Cards.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not draw the pictures of " + plot.id());
    }

    /** World thread: a block's colour from the world, or from the island's shape where the world isn't loaded. */
    private static final class Reader implements IslandViews.Blocks {
        private final ChunkStore cs;
        private final IslandShaper shape;
        private final Map<Integer, Integer> colors = new HashMap<>();
        /** The section and the column read last: the views ask from top to bottom. */
        private int sx = Integer.MIN_VALUE, sy, sz, cx = Integer.MIN_VALUE, cz;
        private BlockSection section;
        private FluidSection fluids;
        private IslandShaper.Column column;
        private int tint = BlockPalette.DEFAULT_TINT;

        Reader(World world, IslandShaper shape) {
            this.cs = world.getChunkStore();
            this.shape = shape;
        }

        @Override
        public int color(int x, int y, int z) {
            if (x != cx || z != cz) {
                cx = x;
                cz = z;
                column = shape.column(x, z);
                if (column != null) tint = shape.tintAt(column);
                sx = Integer.MIN_VALUE;   // a later slice may find other sections loaded
            }
            if (x >> 5 != sx || y >> 5 != sy || z >> 5 != sz) {
                sx = x >> 5;
                sy = y >> 5;
                sz = z >> 5;
                Ref<ChunkStore> ref = cs.getChunkSectionReferenceAtBlock(x, y, z);
                boolean there = ref != null && ref.isValid();
                section = there ? cs.getStore().getComponent(ref, BlockSection.getComponentType()) : null;
                fluids = there ? cs.getStore().getComponent(ref, FluidSection.getComponentType()) : null;
            }
            int block, fluid;
            if (section != null) {
                block = section.get(x, y, z);
                fluid = fluids == null ? 0 : fluids.getFluidId(x, y, z);
            } else {
                if (column == null || y < column.minY || y > column.maxY) return 0;
                block = shape.blockAt(x, y, z, column);
                fluid = shape.hasFluid(column) ? shape.fluidAt(x, y, z, column) : 0;
            }
            int c = block <= 0 ? 0 : blockColor(block);
            return c != 0 || fluid <= 0 ? c : fluidColor(fluid);
        }

        private int blockColor(int id) {
            BlockType t = BlockPalette.blockType(id);
            return t == null ? 0 : IslandViews.colorOf(t.getId(), tint);   // not kept: the grass colour changes over the island
        }

        private int fluidColor(int id) {
            return colors.computeIfAbsent(id, k -> k == BlockPalette.fluidId("Lava_Source", "Lava") ? IslandViews.LAVA : IslandViews.WATER);
        }
    }

    // ------------------------------------------------------------------ the owner's own picture

    /**
     * Loads a Discord picture for one card and keeps a copy. {@code done} gets null when the card shows it now, else the
     * reason in English; from a background thread.
     */
    static void loadOwn(@Nonnull String plotId, @Nonnull String cardId, @Nonnull String link, @Nonnull String byUuid,
                        @Nonnull String byName, @Nonnull Consumer<String> done) {
        ScheduledExecutorService w = worker;
        long now = System.currentTimeMillis();
        Long last = LAST_LOAD.get(byUuid);
        if (w == null || last != null && now - last < LOAD_WAIT_MS) {
            done.accept("Wait a few seconds before you load another picture.");
            return;
        }
        if (com.skyislands.social.SocialConfig.get().discordPictureChannel.isBlank()) {
            // staff have to be able to see every picture: only the server's own pictures channel counts
            done.accept("Your own pictures aren't open yet: the staff still have to pick the Discord channel for them.");
            return;
        }
        LAST_LOAD.put(byUuid, now);
        w.execute(() -> {
            String answer;
            try {
                DiscordPicture.Result r = DiscordPicture.load(link, com.skyislands.social.SocialConfig.get().discordPictureChannel);
                answer = r.problem();
                if (answer == null) {
                    write(folder(plotId).resolve("own-" + cardId + ".png"), r.image());
                    if (Cards.store().ownPicture(plotId, cardId, byUuid, r.from())) {
                        Cards.changed();
                        Cards.LOG.at(Level.INFO).log("[SkyIslands] " + byName + " put a Discord picture on a card of " + plotId + ": " + r.from());
                    } else {
                        answer = "That card is gone.";
                    }
                }
            } catch (IOException | RuntimeException e) {
                Cards.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not keep a card picture of " + plotId);
                answer = "The picture couldn't be saved. Tell the staff.";
            }
            done.accept(answer);
        });
    }

    static void forgetOwn(@Nonnull String plotId, @Nonnull String cardId) {
        if (dir == null) return;
        try {
            Files.deleteIfExists(folder(plotId).resolve("own-" + cardId + ".png"));
        } catch (IOException ignored) {
            // an unused file stays behind
        }
    }

    /** The island is gone: its pictures too. */
    static void forget(@Nonnull String plotId) {
        if (dir == null) return;
        Path f = folder(plotId);
        if (!Files.isDirectory(f)) return;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(f, "*.png")) {
            for (Path p : files) Files.deleteIfExists(p);
            Files.deleteIfExists(f);
        } catch (IOException ignored) {
            // unused files stay behind
        }
    }

    private static void write(Path file, BufferedImage img) throws IOException {
        write(file, AvatarPictures.png(img));
    }

    /** Temp file and move: the old picture stays until the new one is complete. */
    static void write(Path file, byte[] png) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + "." + Thread.currentThread().threadId() + ".tmp");
        Files.write(tmp, png);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
