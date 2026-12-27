package com.skyislands.cards;

import com.hypixel.hytale.common.util.ArrayUtil;
import com.hypixel.hytale.protocol.ToClientPacket;
import com.hypixel.hytale.protocol.packets.setup.AssetFinalize;
import com.hypixel.hytale.protocol.packets.setup.AssetInitialize;
import com.hypixel.hytale.protocol.packets.setup.AssetPart;
import com.hypixel.hytale.protocol.packets.setup.RequestCommonAssetsRebuild;
import com.hypixel.hytale.server.core.asset.common.CommonAsset;
import com.hypixel.hytale.server.core.io.PacketHandler;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.skyislands.social.ChatLine;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Pull #22: gives a player's game a picture that was made while the server runs (an avatar, an Island Card's picture), so
 * a card can show it. Only the player who is about to see it gets it, not the whole server, and nothing is added to what
 * players download when they log in.
 *
 * <p>A card must never name a picture the game doesn't have yet (that shows as a red cross), so the name is only handed
 * out when the picture has been sent and has had time to arrive; until then the card shows without it. How often and how
 * much is sent: {@link PictureQueue}.
 */
final class PictureSender {

    /** Time for the game to put the new pictures in place before a card uses them. */
    private static final long SETTLE_MS = 1_000L;
    /** How often a player with an open page is looked at again. */
    private static final long LOOK_AGAIN_MS = 500L;
    /** Pull #55: pictures nobody asked for yet wait this long for the chat to be off the screen. */
    private static final long CHAT_MS = 15_000L;
    private static final int PART_BYTES = 2_621_440;
    private static final int KEEP = 128;

    /** A picture file as it's sent. {@code time}: the file's date, so a new picture is read again. */
    private record Loaded(long time, PictureQueue.Picture picture) {
    }

    private static ScheduledExecutorService worker;
    // only on the worker's thread:
    private static final Map<PacketHandler, PictureQueue> PLAYERS = new HashMap<>();
    private static final Map<Path, Loaded> FILES = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Path, Loaded> e) {
            return size() > KEEP;
        }
    };

    private PictureSender() {
    }

    static synchronized void install() {
        if (worker == null) worker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-PictureSender");
            t.setDaemon(true);
            return t;
        });
    }

    static synchronized void stop() {
        if (worker != null) worker.shutdownNow();
        worker = null;
    }

    /**
     * Gets this picture to the player's game. {@code ready} is called from a background thread with the name a card can use,
     * right away when the game already has it; never when it can't be sent. The picture is at most {@code width} wide.
     */
    static void show(@Nonnull PlayerRef player, @Nullable Path file, int width, @Nonnull Consumer<String> ready) {
        show(player, file, width, false, ready);
    }

    /**
     * Pull #35: new pictures make the player's game put its pictures together again, and an open page flashes or goes black
     * while that happens. So they wait until no page is open, unless {@code now}: the page is about this very picture.
     */
    static void show(@Nonnull PlayerRef player, @Nullable Path file, int width, boolean now, @Nonnull Consumer<String> ready) {
        if (file == null) return;
        with(player, (to, q) -> {
            PictureQueue.Picture p = load(file, width);
            q.add(p, () -> ready.accept("Pages/SkyIslands/" + name(p)));
            if (now) q.hurry();
        });
    }

    /** Pull #35: pictures this player may look at soon, all in one go. */
    static void ahead(@Nonnull PlayerRef player, @Nonnull Map<Path, Integer> widths) {
        with(player, (to, q) -> {
            for (Map.Entry<Path, Integer> e : widths.entrySet()) {
                try {
                    q.ahead(load(e.getKey(), e.getValue()));
                } catch (IOException gone) {
                    // being drawn again: the next round has it
                }
            }
        });
    }

    private interface Work {
        void run(PacketHandler to, PictureQueue q) throws IOException;
    }

    private static void with(PlayerRef player, Work work) {
        ScheduledExecutorService w;
        synchronized (PictureSender.class) {
            w = worker;
        }
        if (w == null) return;
        try {
            w.execute(() -> {
                try {
                    PacketHandler to = player.getPacketHandler();
                    PLAYERS.keySet().removeIf(h -> !h.stillActive());
                    if (to == null || !to.stillActive()) return;
                    PictureQueue q = PLAYERS.computeIfAbsent(to, k -> new PictureQueue());
                    boolean idle = q.delay(0) < 0;
                    work.run(to, q);
                    if (idle) plan(w, player, to, q);
                } catch (IOException | RuntimeException | LinkageError e) {
                    Cards.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not send a card picture");
                }
            });
        } catch (RejectedExecutionException ignored) {
            // the server is stopping
        }
    }

    private static String name(PictureQueue.Picture p) {
        return "live_" + p.hash() + ".png";
    }

    private static PictureQueue.Picture load(Path file, int width) throws IOException {
        long time = Files.getLastModifiedTime(file).toMillis();
        Loaded l = FILES.get(file);
        if (l != null && l.time() == time) return l.picture();
        BufferedImage img = ImageIO.read(file.toFile());
        if (img == null) throw new IOException("not a picture: " + file.getFileName());
        if (img.getWidth() > width) img = IslandViews.fit(img, width, Math.max(1, img.getHeight() * width / img.getWidth()));
        byte[] png = AvatarPictures.png(img);
        PictureQueue.Picture p = new PictureQueue.Picture(CommonAsset.hash(png), png, img.getWidth() * img.getHeight());
        FILES.put(file, new Loaded(time, p));
        return p;
    }

    private static void plan(ScheduledExecutorService w, PlayerRef player, PacketHandler to, PictureQueue q) {
        long wait = q.delay(System.currentTimeMillis());
        if (wait < 0) return;
        // a moment, so pictures asked for together go together
        w.schedule(() -> whenFree(w, player, to, q, System.currentTimeMillis() + CHAT_MS), Math.max(100L, wait), TimeUnit.MILLISECONDS);
    }

    /** Sends the next batch once the player has no page open. */
    private static void whenFree(ScheduledExecutorService w, PlayerRef player, PacketHandler to, PictureQueue q, long until) {
        if (!to.stillActive()) return;
        if (q.urgent()) {
            send(w, player, to, q);
            return;
        }
        CompletableFuture<Boolean> open = new CompletableFuture<>();
        try {
            World world = player.getWorldUuid() == null ? null : Universe.get().getWorld(player.getWorldUuid());
            if (world != null) world.execute(() -> open.complete(com.skyislands.ui.OpenPages.anyOpen(player)));
        } catch (RuntimeException e) {
            // on their way to another world: asked again below
        }
        open.completeOnTimeout(true, 2, TimeUnit.SECONDS).whenComplete((busy, err) -> {
            try {
                boolean chat = !q.asked() && System.currentTimeMillis() < until && ChatLine.isOn(player.getUuid());
                if (busy == null || busy || chat) w.schedule(() -> whenFree(w, player, to, q, until), LOOK_AGAIN_MS, TimeUnit.MILLISECONDS);
                else w.execute(() -> send(w, player, to, q));
            } catch (RejectedExecutionException ignored) {
                // the server is stopping
            }
        });
    }

    private static void send(ScheduledExecutorService w, PlayerRef player, PacketHandler to, PictureQueue q) {
        if (!to.stillActive()) return;
        try {
            List<PictureQueue.Picture> batch = q.next(System.currentTimeMillis());
            for (PictureQueue.Picture p : batch) to.write(packets(p));
            to.writeNoCache(new RequestCommonAssetsRebuild());   // once for the whole batch: this is the part that costs
            ChatLine.again(player);
            w.schedule(() -> q.arrived(batch), SETTLE_MS, TimeUnit.MILLISECONDS);
            plan(w, player, to, q);
        } catch (RuntimeException | LinkageError e) {
            Cards.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not send card pictures; the cards show without them.");
        }
    }

    private static ToClientPacket[] packets(PictureQueue.Picture p) {
        byte[] png = p.png();
        CommonAsset asset = new CommonAsset("UI/Custom/Pages/SkyIslands/" + name(p), p.hash(), png) {
            @Override
            protected CompletableFuture<byte[]> getBlob0() {
                return CompletableFuture.completedFuture(png);
            }

            @Override
            protected MemorySegment readBlobPrefix(int n) {
                return MemorySegment.ofArray(png).asSlice(0, Math.min(n, png.length));
            }
        };
        byte[][] parts = ArrayUtil.split(png, PART_BYTES);
        ToClientPacket[] out = new ToClientPacket[parts.length + 2];
        out[0] = new AssetInitialize(asset.toPacket(), png.length);
        for (int i = 0; i < parts.length; i++) out[i + 1] = new AssetPart(parts[i]);
        out[out.length - 1] = new AssetFinalize();
        return out;
    }
}
