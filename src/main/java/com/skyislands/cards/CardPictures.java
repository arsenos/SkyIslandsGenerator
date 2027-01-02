package com.skyislands.cards;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.GetChunkFlags;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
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

    /** The heights an island's pictures show. */
    private static final int LOWEST = 12, HIGHEST = 300;
    private static final long LOAD_LAND_S = 30;
    /** When each island's pictures were made and when it was last changed, in card-pictures/. */
    private static final String TIMES = "times.properties";
    private static final PictureClock CLOCK = new PictureClock();

    private static volatile Path dir;
    private static volatile com.skyislands.IslandService service;
    private static ScheduledExecutorService worker;
    private static final Set<String> DRAWING = ConcurrentHashMap.newKeySet();
    /** Pull #35: who waits for the views that are being drawn: more than one may ask. */
    private static final Map<String, List<Runnable>> WAITING = new ConcurrentHashMap<>();
    private static final Map<String, Long> LAST_LOAD = new ConcurrentHashMap<>();

    private CardPictures() {
    }

    static synchronized void install(@Nonnull Path folder, @Nonnull com.skyislands.IslandService islands) {
        dir = folder;
        service = islands;
        loadClock();
        boolean first = worker == null;
        if (worker == null) worker = Executors.newScheduledThreadPool(2, r -> {
            Thread t = new Thread(r, "SkyIslands-CardPictures");
            t.setDaemon(true);
            return t;
        });
        if (first) worker.scheduleWithFixedDelay(CardPictures::next, 90, 20, TimeUnit.SECONDS);   // once the worlds are there
    }

    static synchronized void stop() {
        if (worker != null) worker.shutdownNow();
        saveClock();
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

    /** World map: map-top.png, map-side.png or map.txt of this island, or null when it isn't there yet. */
    @Nullable
    static Path mapFile(@Nonnull String plotId, @Nonnull String name) {
        Path f = dir == null ? null : folder(plotId).resolve(name);
        return f != null && Files.exists(f) ? f : null;
    }

    private static String viewName(int view) {
        return view == 0 ? "top.png" : "side-" + view + ".png";
    }

    // ------------------------------------------------------------------ the five views

    /**
     * Draws the five views of an island again. Pull #60: as it was saved, also what was built where nobody is now; land that was never
     * made yet is drawn from the island's own shape. Not before the island is completely built: its pictures came out empty.
     * {@code done} is called from a background thread, only when there are new pictures.
     */
    static void drawViews(@Nonnull World world, @Nonnull IslandPlot plot, @Nonnull Runnable done) {
        ScheduledExecutorService w = worker;
        if (w == null || !drawable(plot)) return;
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
        long started = System.currentTimeMillis();
        w.execute(() -> {
            try {
                IslandShaper shape = ShaperCache.get(plot);   // slow the first time, so not on the world thread
                int[] c = IslandProtection.claimBounds(plot);
                int x0 = Math.max(c[0], shape.minX() - 8), z0 = Math.max(c[1], shape.minZ() - 8);
                int x1 = Math.min(c[2], shape.maxX() + 8), z1 = Math.min(c[3], shape.maxZ() + 8);
                if (x1 <= x0 || z1 <= z0) {
                    failed(plot, new IllegalStateException("its shape is empty: " + x0 + ", " + z0 + " to " + x1 + ", " + z1));
                    return;
                }
                Reader reader = new Reader(world, shape);
                IslandViews views = new IslandViews(reader, x0, LOWEST, z0, x1, HIGHEST, z1);
                piece(world, plot, views, reader, views.land(), 0, started);
            } catch (RuntimeException e) {
                failed(plot, e);
            }
        });
    }

    /** Loads the next piece of land, looks at it, and goes on to the one after; after the last one the pictures are drawn. */
    private static void piece(World world, IslandPlot plot, IslandViews views, Reader reader, List<int[]> land, int n, long started) {
        if (n >= land.size()) {
            finish(plot, views, started);
            return;
        }
        int bx = land.get(n)[0] << 5, bz = land.get(n)[1] << 5;
        world.execute(() -> {
            try {
                List<CompletableFuture<Ref<ChunkStore>>> loads = new ArrayList<>();
                for (int y = LOWEST >> 5; y <= HIGHEST >> 5; y++) {
                    loads.add(world.getChunkStore().getChunkSectionReferenceAtBlockAsync(bx, y << 5, bz, GetChunkFlags.NO_GENERATE));
                }
                CompletableFuture.allOf(loads.toArray(CompletableFuture[]::new)).orTimeout(LOAD_LAND_S, TimeUnit.SECONDS).whenComplete((v, err) -> {
                    if (err != null) {   // never a picture with a piece missing over a good one
                        failed(plot, err);
                        return;
                    }
                    try {
                        world.execute(() -> {
                            try {
                                reader.take(loads);   // at once: land where nobody is goes away again quickly
                                look(world, plot, views, reader, land, n, started);
                            } catch (RuntimeException e) {
                                failed(plot, e);
                            }
                        });
                    } catch (RuntimeException e) {
                        failed(plot, e);
                    }
                });
            } catch (RuntimeException e) {
                failed(plot, e);
            }
        });
    }

    /** World thread. */
    private static void look(World world, IslandPlot plot, IslandViews views, Reader reader, List<int[]> land, int n, long started) {
        boolean finished = views.step(SLICE_NANOS);
        ScheduledExecutorService w = worker;
        if (w == null || w.isShutdown()) return;
        try {
            w.schedule(() -> {
                try {
                    if (finished) piece(world, plot, views, reader, land, n + 1, started);
                    else world.execute(() -> {
                        try {
                            look(world, plot, views, reader, land, n, started);
                        } catch (RuntimeException e) {
                            failed(plot, e);
                        }
                    });
                } catch (RuntimeException e) {
                    failed(plot, e);
                }
            }, 20, TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            forget(plot);   // the server is stopping
        }
    }

    /** Background thread. */
    private static void finish(IslandPlot plot, IslandViews views, long started) {
        try {
            if (com.skyislands.grid.IslandRegistry.DELETING.contains(plot.id()) || !Cards.exists(plot.id())) return;   // gone while we looked
            if (views.empty()) {
                CLOCK.failed(plot.id(), System.currentTimeMillis() + PictureClock.DAY - PictureClock.RETRY);   // not before tomorrow
                Cards.LOG.at(Level.INFO).log("[SkyIslands] No pictures of " + plot.id() + ": its land is saved, but it is all air");
                return;
            }
            for (int v = 0; v < 5; v++) write(folder(plot.id()).resolve(viewName(v)), views.draw(v));
            IslandViews.Cut top = views.cut(0), side = views.cut(3);   // 3: from the south, always (Sam's rule)
            if (top != null && side != null) {
                write(folder(plot.id()).resolve("map-top.png"), top.image());
                write(folder(plot.id()).resolve("map-side.png"), side.image());
                write(folder(plot.id()).resolve("map.txt"), (top.middleX() + " " + top.middleZ() + " " + top.width() + " " + top.height() + " " + side.height())
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                IslandPictures.changed(plot.id());
            }
            CLOCK.drawn(plot.id(), started);
            saveClock();
            List<Runnable> all = WAITING.remove(plot.id());
            if (all != null) all.forEach(Runnable::run);
        } catch (IOException | RuntimeException | LinkageError | OutOfMemoryError e) {
            failed(plot, e);
        } finally {
            forget(plot);
        }
    }

    private static boolean drawable(IslandPlot plot) {
        return (plot.built() || plot.isStarter()) && !com.skyislands.grid.IslandRegistry.DELETING.contains(plot.id());
    }

    // ------------------------------------------------------------------ Pull #60: pictures by themselves

    /** One island at a time, and never while islands are being built: looks every 20 seconds whether one needs new pictures. */
    private static void next() {
        try {
            com.skyislands.IslandService s = service;
            if (s == null || !Cards.pictures() || !DRAWING.isEmpty() || s.builder().queueSize() > 0) return;
            World world = com.skyislands.IslandService.currentSkyWorld();
            if (world == null) return;
            String realm = com.skyislands.IslandService.realmOf(world);
            List<PictureClock.Island> islands = new ArrayList<>();
            for (IslandPlot p : s.registry().allPlots()) {
                if (realm != null && !com.skyislands.grid.Realms.in(p, realm)) continue;
                islands.add(new PictureClock.Island(p.id(), drawable(p), view(p.id(), CardStore.Picture.SIDE_1) != null && mapFile(p.id(), "map.txt") != null));
            }
            String id = CLOCK.next(islands, System.currentTimeMillis());
            if (id != null) s.registry().findById(id).ifPresent(p -> drawViews(world, p, () ->
                    Cards.LOG.at(Level.INFO).log("[SkyIslands] New pictures of island " + p.id())));
            saveClock();
        } catch (RuntimeException | LinkageError e) {
            Cards.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not look for islands without pictures");
        }
    }

    /** /iadmin pictures <island>: false when another one is being drawn. */
    static boolean now(@Nonnull World world, @Nonnull IslandPlot plot, @Nonnull Runnable done) {
        if (!DRAWING.isEmpty() || !drawable(plot)) return false;
        drawViews(world, plot, done);
        return DRAWING.contains(plot.id());
    }

    /** A block changed on this island. Any thread. */
    static void changed(@Nonnull String plotId) {
        CLOCK.changed(plotId, System.currentTimeMillis());
    }

    private static synchronized void saveClock() {
        if (dir == null) return;
        java.util.Properties p = CLOCK.save();
        if (p == null) return;
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            p.store(out, "island = pictures made, last change (milliseconds)");
            write(dir.resolve(TIMES), out.toByteArray());
        } catch (IOException e) {
            CLOCK.unsaved();
            Cards.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save when the island pictures were made");
        }
    }

    private static void loadClock() {
        java.util.Properties p = new java.util.Properties();
        Path f = dir.resolve(TIMES);
        if (Files.exists(f)) {
            try (java.io.InputStream in = Files.newInputStream(f)) {
                p.load(in);
            } catch (IOException | IllegalArgumentException e) {
                Cards.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read when the island pictures were made: they are made again");
            }
        }
        CLOCK.load(p);
    }

    private static void forget(IslandPlot plot) {
        DRAWING.remove(plot.id());
        WAITING.remove(plot.id());
    }

    private static void failed(IslandPlot plot, Throwable e) {
        CLOCK.failed(plot.id(), System.currentTimeMillis());
        forget(plot);
        Cards.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not draw the pictures of " + plot.id());
    }

    /** World thread: a block's colour from the world as it was saved, or from the island's shape where there is no land yet. */
    private static final class Reader implements IslandViews.Blocks {
        private final ChunkStore cs;
        /** The piece of land we look at, from the lowest part up; null = never made yet. */
        private final BlockSection[] sections = new BlockSection[(HIGHEST >> 5) + 1];
        private final FluidSection[] waters = new FluidSection[sections.length];
        private final IslandShaper shape;
        private final Map<Integer, Integer> colors = new HashMap<>();
        /** The column read last: the views ask from top to bottom. */
        private int cx = Integer.MIN_VALUE, cz;
        private IslandShaper.Column column;
        private int tint = BlockPalette.DEFAULT_TINT;

        Reader(World world, IslandShaper shape) {
            this.cs = world.getChunkStore();
            this.shape = shape;
        }

        /** Holds the piece of land that was just loaded, so it can be looked at in several ticks. */
        void take(List<CompletableFuture<Ref<ChunkStore>>> loads) {
            for (int i = 0; i < loads.size(); i++) {
                Ref<ChunkStore> ref = loads.get(i).join();
                boolean there = ref != null && ref.isValid();
                sections[(LOWEST >> 5) + i] = there ? cs.getStore().getComponent(ref, BlockSection.getComponentType()) : null;
                waters[(LOWEST >> 5) + i] = there ? cs.getStore().getComponent(ref, FluidSection.getComponentType()) : null;
            }
        }

        @Override
        public int color(int x, int y, int z) {
            if (x != cx || z != cz) {
                cx = x;
                cz = z;
                column = shape.column(x, z);
                if (column != null) tint = shape.tintAt(column);
            }
            BlockSection section = sections[y >> 5];
            FluidSection fluids = waters[y >> 5];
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
        CLOCK.forget(plotId);
        if (dir == null) return;
        Path f = folder(plotId);
        if (!Files.isDirectory(f)) return;
        IslandPictures.changed(plotId);
        try (DirectoryStream<Path> files = Files.newDirectoryStream(f, "*.{png,txt}")) {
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
