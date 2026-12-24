package com.skyislands.market;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.skyislands.grid.IslandPlot;
import com.skyislands.protect.IslandProtection;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.logging.Level;

/**
 * Pull #21: finds the chests (and barrels, and anything else that keeps items) on an island by looking through its
 * blocks, a few milliseconds at a time so the server doesn't feel it. Only the loaded part of the island is looked at.
 */
public final class ChestFinder {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final long SLICE_NANOS = TimeUnit.MILLISECONDS.toNanos(6);
    private static final long PAUSE_MS = 30;
    private static final int MAX_FOUND = 500;

    /** One chest: its kind in plain words and where it is. */
    public record Found(String name, int x, int y, int z) {
        /** The form chests are saved in (moderation.IslandTrust). */
        @Nonnull
        public String key() {
            return x + "," + y + "," + z;
        }

        /** A saved chest whose block can't be looked at now. */
        @Nonnull
        public static Found of(@Nonnull String key) {
            String[] p = key.split(",");
            return new Found("", Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()), Integer.parseInt(p[2].trim()));
        }
    }

    private ChestFinder() {
    }

    /** Calls {@code done} on the island world's thread with the chests, and true if part of the island wasn't loaded. */
    public static void find(@Nullable World world, @Nonnull IslandPlot plot, @Nonnull BiConsumer<List<Found>, Boolean> done) {
        if (world == null) {
            done.accept(List.of(), true);
            return;
        }
        int[] b = IslandProtection.claimBounds(plot);
        List<int[]> sections = new ArrayList<>();
        for (int sx = b[0] >> 5; sx <= b[2] >> 5; sx++) {
            for (int sz = b[1] >> 5; sz <= b[3] >> 5; sz++) {
                for (int sy = 0; sy < 10; sy++) sections.add(new int[]{sx << 5, sy << 5, sz << 5});
            }
        }
        step(world, b, sections, new int[2], new HashMap<>(), new ArrayList<>(), done);
    }

    /** state: {next section, chunks not loaded} */
    private static void step(World world, int[] b, List<int[]> sections, int[] state, Map<Integer, Boolean> kinds, List<Found> out,
                             BiConsumer<List<Found>, Boolean> done) {
        world.execute(() -> {
            try {
                ChunkStore cs = world.getChunkStore();
                long end = System.nanoTime() + SLICE_NANOS;
                while (state[0] < sections.size() && out.size() < MAX_FOUND && System.nanoTime() < end) {
                    int[] s = sections.get(state[0]++);
                    Ref<ChunkStore> ref = cs.getChunkSectionReferenceAtBlock(s[0], s[1], s[2]);
                    BlockSection sec = ref == null || !ref.isValid() ? null : cs.getStore().getComponent(ref, BlockSection.getComponentType());
                    if (sec == null) {
                        if (s[1] == 96) state[1]++;   // one layer is enough to know this part isn't loaded
                        continue;
                    }
                    for (int y = s[1]; y < s[1] + 32; y++) {
                        for (int z = Math.max(s[2], b[1]); z <= Math.min(s[2] + 31, b[3]); z++) {
                            for (int x = Math.max(s[0], b[0]); x <= Math.min(s[0] + 31, b[2]); x++) {
                                int id = sec.get(x, y, z);
                                if (id == 0 || !kinds.computeIfAbsent(id, ChestFinder::keepsItems)) continue;
                                // a big chest covers several blocks; only the one that holds the items counts
                                if (ChestAccess.container(world, x, y, z) != null) out.add(new Found(name(id), x, y, z));
                            }
                        }
                    }
                }
                if (state[0] < sections.size() && out.size() < MAX_FOUND) {
                    CompletableFuture.delayedExecutor(PAUSE_MS, TimeUnit.MILLISECONDS).execute(() -> step(world, b, sections, state, kinds, out, done));
                } else {
                    done.accept(out, state[1] > 0);
                }
            } catch (RuntimeException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Looking for the island's chests failed");
                done.accept(out, true);
            }
        });
    }

    private static boolean keepsItems(int id) {
        return ChestAccess.isContainer(BlockType.getAssetMap().getAsset(id));
    }

    private static String name(int id) {
        BlockType t = BlockType.getAssetMap().getAsset(id);
        return t == null || t.getId() == null ? "" : MarketService.pretty(t.getId());
    }
}
