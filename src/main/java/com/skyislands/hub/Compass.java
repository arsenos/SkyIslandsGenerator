package com.skyislands.hub;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pull #60: the one place a player marked on the world map. SkyMarkers shows it on Hytale's compass and map with the "Home" gear until they take it
 * away, arrive (30 blocks from the edge) or leave the game. Not saved.
 */
public final class Compass {

    public record Marked(String id, String name, double x, double z) {
    }

    private static final Map<UUID, Marked> MARKED = new ConcurrentHashMap<>();

    private Compass() {
    }

    public static void mark(@Nonnull UUID player, @Nullable String id, @Nonnull String name, double x, double z) {
        if (id == null) MARKED.remove(player);
        else MARKED.put(player, new Marked(id, name, x, z));
    }

    public static boolean marked(@Nonnull UUID player, @Nonnull String id) {
        Marked m = MARKED.get(player);
        return m != null && m.id.equals(id);
    }

    @Nullable
    public static Marked of(@Nonnull UUID player) {
        return MARKED.get(player);
    }
}
