package com.skyislands.moderation;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.skyislands.market.ChestAccess;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Batch 11, item 4: what was inside a container when someone broke it, kept for the grief log's
 * 7 days in grief-log/chests.json, so /islandadmin rollback can put the items back. Key:
 * "world|x|y|z|time of the break".
 */
final class ChestSnapshots {

    private static final long KEEP_MS = GriefLog.KEEP_DAYS * 86_400_000L;
    private static final Map<String, Map<String, Integer>> SNAP = new ConcurrentHashMap<>();
    private static Path file;

    private ChestSnapshots() {
    }

    static synchronized void load(@Nonnull Path f) {
        file = f;
        SNAP.clear();
        try {
            if (!Files.exists(f)) return;
            JsonObject o = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
            long cutoff = System.currentTimeMillis() - KEEP_MS;
            for (var e : o.entrySet()) {
                if (timeOf(e.getKey()) < cutoff) continue;
                Map<String, Integer> items = new LinkedHashMap<>();
                for (var i : e.getValue().getAsJsonObject().entrySet()) items.put(i.getKey(), i.getValue().getAsInt());
                SNAP.put(e.getKey(), items);
            }
        } catch (Exception e) {
            ModIO.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read grief-log/chests.json; starting it empty.");
        }
    }

    private static long timeOf(String key) {
        try {
            return Long.parseLong(key.substring(key.lastIndexOf('|') + 1));
        } catch (RuntimeException e) {
            return 0L;
        }
    }

    private static String key(String world, int x, int y, int z, long time) {
        return world + "|" + x + "|" + y + "|" + z + "|" + time;
    }

    static void put(String world, int x, int y, int z, long time, Map<String, Integer> items) {
        SNAP.put(key(world, x, y, z, time), new LinkedHashMap<>(items));
        save();
    }

    @Nullable
    static Map<String, Integer> take(String world, int x, int y, int z, long time) {
        Map<String, Integer> m = SNAP.remove(key(world, x, y, z, time));
        if (m != null) save();
        return m;
    }

    /** World thread: puts the items back into the restored container. */
    static void refill(World world, int x, int y, int z, Map<String, Integer> items) {
        var box = ChestAccess.container(world, x, y, z);
        if (box == null) {
            ModIO.LOG.at(Level.INFO).log("[SkyIslands] Rollback: no container at " + x + "," + y + "," + z + " to refill.");
            return;
        }
        int missed = 0;
        for (var e : items.entrySet()) {
            int left = e.getValue();
            while (left > 0) {
                int n = Math.min(left, 64);
                if (!ChestAccess.put(box, new ItemStack(e.getKey(), n))) {
                    missed += left;
                    break;
                }
                left -= n;
            }
        }
        ChestAccess.markDirty(world, x, y, z);
        if (missed > 0) {
            ModIO.LOG.at(Level.INFO).log("[SkyIslands] Rollback: " + missed + " item(s) didn't fit back into the container at "
                    + x + "," + y + "," + z + ".");
        }
    }

    private static void save() {
        Path f = file;
        if (f == null) return;
        long cutoff = System.currentTimeMillis() - KEEP_MS;
        SNAP.keySet().removeIf(k -> timeOf(k) < cutoff);
        ModIO.saveJsonAsync(f, () -> {
            JsonObject o = new JsonObject();
            for (var e : SNAP.entrySet()) {
                JsonObject items = new JsonObject();
                e.getValue().forEach(items::addProperty);
                o.add(e.getKey(), items);
            }
            return (JsonElement) o;
        });
    }
}
