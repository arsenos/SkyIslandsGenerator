package com.skyislands.cards;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.skyislands.grid.IslandPlot;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** Pull #60: what the world map needs to know about an island's pictures. {@link CardPictures} makes them, by themselves. */
public final class IslandPictures {

    /** An island's middle and its real size in blocks. */
    public record Box(double x, double z, double width, double depth, double tall) {
    }

    private static final Map<String, Box> BOXES = new ConcurrentHashMap<>();
    /** A picture on the map is at most this wide. */
    private static final int WIDE = 128;

    private IslandPictures() {
    }

    static void changed(@Nonnull String id) {
        BOXES.remove(id);
    }

    /** Null: no picture yet, so the map draws a plain shape of the right size. */
    @Nullable
    public static Box box(@Nonnull String id) {
        Box b = BOXES.get(id);
        if (b != null) return b;
        Path f = CardPictures.mapFile(id, "map.txt");
        if (f == null) return null;
        try {
            String[] n = Files.readString(f, StandardCharsets.UTF_8).trim().split(" ");
            b = new Box(Double.parseDouble(n[0]), Double.parseDouble(n[1]), Double.parseDouble(n[2]), Double.parseDouble(n[3]), Double.parseDouble(n[4]));
            BOXES.put(id, b);
            return b;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Gets one map picture to the player's game. {@code ready} comes from a background thread with the name the page can use. */
    public static void show(@Nonnull PlayerRef player, @Nonnull String id, boolean side, @Nonnull Consumer<String> ready) {
        if (Cards.pictures()) PictureSender.show(player, CardPictures.mapFile(id, side ? "map-side.png" : "map-top.png"), WIDE, true, ready);
    }

    /** For an admin: draws one island now. {@code done} runs when the new pictures are there; false when another one is being drawn. */
    static boolean draw(@Nonnull World sky, @Nonnull IslandPlot plot, @Nonnull Runnable done) {
        return Cards.pictures() && CardPictures.now(sky, plot, done);
    }
}
