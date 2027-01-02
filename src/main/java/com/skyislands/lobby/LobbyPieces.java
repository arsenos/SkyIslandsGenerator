package com.skyislands.lobby;

import com.google.gson.Gson;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.prefab.PrefabStore;
import com.hypixel.hytale.server.core.prefab.selection.buffer.PrefabBufferUtil;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.PrefabUtil;
import com.skyislands.IslandService;
import com.skyislands.cards.Cards;
import com.skyislands.command.FrenchCommands;
import com.skyislands.command.MultiWord;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistry;
import com.skyislands.grid.IslandRegistryHolder;
import com.skyislands.portals.PortalFrames;
import com.skyislands.protect.IslandProtection;
import com.skyislands.social.Fr;
import com.skyislands.ui.Sheet;
import com.skyislands.util.Builds;
import org.joml.Vector3d;
import org.joml.Vector3i;

import javax.annotation.Nonnull;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Random;
import java.util.logging.Level;

/**
 * Pull #60: the lobby's small buildings (Server/Prefabs/SkyIslands, drawn from Sam's picks): an admin puts one in front of them with
 * /iadmin piece. Pull #61: the rank wall, and the dock and the hut at their own spot; undo is kept in lobby-pieces.json. Only on free, flat ground; plants in the way go, and come back with undo. Buildings only: the pad carries nobody yet
 * and the shrine brings nobody back yet. World thread only.
 */
public final class LobbyPieces {

    /** What the admin types, and the file. */
    public enum Piece {
        KIOSK("kiosk", "SkyIslands/SkyIslands_Kiosk.prefab.json"), SHED("shed", "SkyIslands/SkyIslands_Storage_Shed.prefab.json"), PAD("pad", "SkyIslands/SkyIslands_Teleport_Pad.prefab.json"), SHRINE("shrine", "SkyIslands/SkyIslands_Respawn_Shrine.prefab.json"),
        SIGN_MARKET("sign market", "SkyIslands/SkyIslands_Place_Sign_Market.prefab.json"), SIGN_LIGHTHOUSE("sign lighthouse", "SkyIslands/SkyIslands_Place_Sign_Lighthouse.prefab.json"),
        SIGN_SHRINE("sign shrine", "SkyIslands/SkyIslands_Place_Sign_Shrine.prefab.json"), SIGN_LANDING("sign landing", "SkyIslands/SkyIslands_Place_Sign_Landing.prefab.json"),
        SIGN_CLOCK("sign clock", "SkyIslands/SkyIslands_Place_Sign_Clock_Tower.prefab.json"),
        /** Pull #62: in the lobby's garden, its front to the clock tower. Its height is the ground there. */
        RANKS("ranks", "SkyIslands/SkyIslands_Rank_Wall.prefab.json", -20, -2, 36, false),
        /** Pull #61: these two belong to the landing tower, so they have one spot, already turned the right way in their files. */
        DOCK("dock", "SkyIslands/SkyIslands_Sky_Dock.prefab.json", -81, 71, -65, true), HUT("hut", "SkyIslands/SkyIslands_Pilot_Hut.prefab.json", -65, 72, -54, false);

        final String words, file;
        /** Its one spot, counted from the middle of the lobby's clock tower; null = in front of the admin. */
        final int[] spot;
        /** Stands out over an edge: no ground needed under it. */
        final boolean hangs;

        Piece(String words, String file) {
            this.words = words;
            this.file = file;
            this.spot = null;
            this.hangs = false;
        }

        Piece(String words, String file, int x, int y, int z, boolean hangs) {
            this.words = words;
            this.file = file;
            this.spot = new int[]{x, y, z};
            this.hangs = hangs;
        }
    }

    /** Where the middle of our lobby (Wardens_Lobby_V11) was put in the sky world. {@link #ours} checks that it still stands there. */
    static final int[] LOBBY = {2179, 124, 3197};

    private record Mark(int x, int y, int z, String name) {
    }

    /** Blocks of the landing tower, counted like a spot. */
    private static final List<Mark> MARKS = List.of(new Mark(-64, 69, -74, "Rock_Marble_Brick_Decorative"), new Mark(-65, 71, -63, "Rock_Marble_Brick_Smooth"),
            new Mark(-66, 69, -57, "Rock_Marble_Brick_Decorative"), new Mark(-63, 70, -64, "N1F_Wallpaper_Block_White"), new Mark(-66, 71, -59, "N1F_Wallpaper_Block_White"),
            new Mark(-65, 71, -65, "Rock_Marble_Brick_Smooth"), new Mark(-70, 71, -73, "Rock_Marble_Brick_Ornate"), new Mark(-61, 71, -73, "N1F_Wood_Bluewood_Planks"),
            new Mark(-70, 70, -68, "Rock_Marble_Brick_Ornate"), new Mark(-60, 71, -56, "N1F_Wood_Bluewood_Planks"), new Mark(-60, 71, -57, "NoCube_Neon_Block_Purple"),
            new Mark(-63, 71, -66, "NoCube_Neon_Block_Purple"));

    /** One block that changed: what was there before (null = nothing), and what stands there now. By name: the numbers can change at a restart. */
    record Cell(int x, int y, int z, String before, int turn, String now) {
    }

    record Done(String world, String piece, List<Cell> cells) {
    }

    private static final HytaleLogger LOG = LobbyBoards.LOG;
    private static final Gson GSON = new Gson();
    private static final int KEPT = 50;
    private static final Deque<Done> DONE = new ArrayDeque<>();
    private static Path file;
    private static boolean broken;

    private LobbyPieces() {
    }

    /** Reads the pieces placed before (lobby-pieces.json), so undo still knows them after a restart. */
    public static void install(@Nonnull Path folder) {
        synchronized (DONE) {
            file = folder.resolve("lobby-pieces.json");
            broken = false;
            DONE.clear();
            if (!Files.exists(file)) return;
            try {
                Done[] read = GSON.fromJson(Files.readString(file), Done[].class);
                if (read == null) throw new IOException("it is empty");
                for (Done d : read) {
                    if (d == null || d.world == null || d.cells == null || d.cells.contains(null)) throw new IOException("a piece is not complete");
                    DONE.addLast(d);
                }
            } catch (IOException | RuntimeException e) {
                DONE.clear();
                broken = true;   // never written over
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] lobby-pieces.json can't be read: no lobby piece is placed until it is repaired or moved away");
            }
        }
    }

    /** False when it couldn't be written: undo then works until the next restart. Hold DONE. */
    private static boolean save() {
        if (file == null || broken) return false;
        try {
            Path part = file.resolveSibling(file.getFileName() + ".part");
            Files.writeString(part, GSON.toJson(DONE.toArray(new Done[0])));
            Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save lobby-pieces.json");
            return false;
        }
    }

    static List<Done> placed() {
        synchronized (DONE) {
            return List.copyOf(DONE);
        }
    }

    static boolean remember(Done d) {
        synchronized (DONE) {
            DONE.addLast(d);
            while (DONE.size() > KEPT) DONE.removeFirst();
            return save();
        }
    }

    private static String name(int id) {
        BlockType t = id <= 0 ? null : BlockType.getAssetMap().getAsset(id);
        return t == null ? null : t.getId();
    }

    /** Is our lobby still where we put it? At least 9 of the 12 marks: an admin may have changed a few. */
    private static boolean ours(ChunkStore cs) {
        if (!PortalFrames.ensureLoaded(cs, LOBBY[0] - 70, LOBBY[1] + 69, LOBBY[2] - 74, LOBBY[0] - 60, LOBBY[1] + 71, LOBBY[2] - 56)) return false;
        int good = 0;
        for (Mark m : MARKS) if (m.name.equals(name(PortalFrames.blockAt(cs, LOBBY[0] + m.x, LOBBY[1] + m.y, LOBBY[2] + m.z)))) good++;
        return good * 4 >= MARKS.size() * 3;
    }

    /** The first free height on the highest ground under the rank wall, near {@code y}; -1 when there is none. */
    private static int ground(ChunkStore cs, IPrefabBuffer b, int x, int y, int z) {
        int far = far(b), best = -1;
        if (!PortalFrames.ensureLoaded(cs, x - far, y - 6, z - far, x + far, y + 6, z + far)) return -1;
        for (int i = x - b.getMaxX(); i <= x - b.getMinX(); i++) for (int k = z - b.getMaxZ(); k <= z - b.getMinZ(); k++)
            for (int j = y + 5; j > y - 6; j--) if (!open(PortalFrames.blockAt(cs, i, j, k)) && open(PortalFrames.blockAt(cs, i, j + 1, k))) {
                best = Math.max(best, j + 1);
                break;
            }
        return best;
    }

    /** Pull #62: is this piece standing in this world? It was put down with the command and not taken away. */
    public static boolean stands(@Nonnull World world, @Nonnull Piece piece) {
        synchronized (DONE) {
            return DONE.stream().anyMatch(d -> d.piece.equals(piece.words) && d.world.equals(world.getName()));
        }
    }

    /** Where the middle of our lobby stands. */
    @Nonnull
    public static int[] lobby() {
        return LOBBY.clone();
    }

    /** Puts a piece with its middle at (x, y, z), its front to (fx, fz). Null when it stands, else why not. */
    private static String put(World world, Piece piece, IPrefabBuffer b, int x, int y, int z, int fx, int fz) {
        synchronized (DONE) {
            if (broken) return "lobby-pieces.json can't be read, so undo would not work. Nothing was placed.";
        }
        ChunkStore cs = world.getChunkStore();
        int far = far(b);
        int y0 = y + b.getMinY(), y1 = y + b.getMaxY();
        if (y0 < 1 || y1 > 319) return "That is too high or too low for the world.";
        if (!PortalFrames.ensureLoaded(cs, x - far, y0 - 2, z - far, x + far, y1, z + far)) return "That spot isn't loaded yet. Try again in a moment.";
        if (piece.spot != null && !ours(cs)) return "The landing tower isn't where I expect it, so nothing was placed.";
        int[] a = Builds.facing(b.getMinX(), b.getMinZ(), fx, fz), c = Builds.facing(b.getMaxX(), b.getMaxZ(), fx, fz);
        int x0 = x + Math.min(a[0], c[0]), x1 = x + Math.max(a[0], c[0]), z0 = z + Math.min(a[1], c[1]), z1 = z + Math.max(a[1], c[1]);
        int holes = 0;
        List<Cell> soft = new ArrayList<>();
        List<int[]> fill = new ArrayList<>();   // Pull #62: the rank wall's ground is one block lower here and there
        for (int i = x0; i <= x1; i++) for (int k = z0; k <= z1; k++) {
            if (open(PortalFrames.blockAt(cs, i, y0 - 1, k))) {
                int under = piece == Piece.RANKS ? PortalFrames.blockAt(cs, i, y0 - 2, k) : 0;
                if (open(under)) holes++;
                else fill.add(new int[]{i, k, under});
            }
            for (int j = y0; j <= y1; j++) {
                int id = PortalFrames.blockAt(cs, i, j, k);
                if (id == 0) continue;
                if (!open(id)) return "Something is in the way at " + i + ", " + j + ", " + k + ". Pick a free spot.";
                soft.add(new Cell(i, j, k, name(id), PortalFrames.rotationAt(cs, i, j, k), null));
            }
        }
        if (holes > 0 && !piece.hangs) return "The ground is not flat here: " + holes + " blocks are missing under it. Pick a flat spot.";
        for (int[] f : fill) soft.add(new Cell(f[0], y0 - 1, f[1], name(PortalFrames.blockAt(cs, f[0], y0 - 1, f[1])), PortalFrames.rotationAt(cs, f[0], y0 - 1, f[1]), null));
        for (Cell s : soft) PortalFrames.setAt(cs, s.x, s.y, s.z, 0);
        for (int[] f : fill) PortalFrames.setAt(cs, f[0], y0 - 1, f[1], f[2]);
        boolean whole = true;
        try {
            PrefabUtil.paste(b, world, new Vector3i(x, y, z), Rotation.VALUES[Builds.quarters(fx, fz)], new Random(1), world.getEntityStore().getStore());
        } catch (RuntimeException | LinkageError e) {
            whole = false;   // what did get placed is remembered below, so undo can clear it
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] lobby piece " + piece.words + " stopped halfway");
        }
        List<Cell> cells = new ArrayList<>();
        for (int i = x0; i <= x1; i++) for (int j = y0; j <= y1; j++) for (int k = z0; k <= z1; k++) {
            int id = PortalFrames.blockAt(cs, i, j, k);
            if (id > 0) cells.add(new Cell(i, j, k, null, 0, name(id)));
        }
        for (Cell s : soft) {
            cells.removeIf(n -> n.x == s.x && n.y == s.y && n.z == s.z);
            cells.add(new Cell(s.x, s.y, s.z, s.before, s.turn, name(PortalFrames.blockAt(cs, s.x, s.y, s.z))));
        }
        boolean kept = remember(new Done(world.getName(), piece.words, cells));
        changed(x, z);
        if (!whole) return "It stopped halfway. /iadmin piece undo clears what was placed.";
        return kept ? null : "It stands, but it could not be written down: undo only works until the server restarts.";
    }

    /** Takes the last piece away again and puts the plants back. A block somebody changed since stays. Null when it's done, else why not. */
    public static String undo(@Nonnull World world) {
        Done d;
        synchronized (DONE) {
            d = DONE.peekLast();
        }
        if (d == null) return "There is no piece to take away.";
        if (d.cells.isEmpty()) {
            forget(d);
            return null;
        }
        if (!d.world.equals(world.getName())) return "The last piece stands in another world. Go there first.";
        ChunkStore cs = world.getChunkStore();
        int x0 = Integer.MAX_VALUE, y0 = x0, z0 = x0, x1 = Integer.MIN_VALUE, y1 = x1, z1 = x1;
        for (Cell c : d.cells) {
            x0 = Math.min(x0, c.x);
            y0 = Math.min(y0, c.y);
            z0 = Math.min(z0, c.z);
            x1 = Math.max(x1, c.x);
            y1 = Math.max(y1, c.y);
            z1 = Math.max(z1, c.z);
        }
        if (!PortalFrames.ensureLoaded(cs, x0, y0, z0, x1, y1, z1)) return "That spot isn't loaded yet. Try again in a moment.";
        // Read all of it first: taking one cell of a wide block away can take its other cells along.
        List<Cell> mine = d.cells.stream().filter(c -> Objects.equals(name(PortalFrames.blockAt(cs, c.x, c.y, c.z)), c.now)).toList();
        for (Cell c : mine) PortalFrames.setAt(cs, c.x, c.y, c.z, 0);
        for (Cell c : mine) {
            int id = c.before == null ? -1 : PortalFrames.blockIdByName(new String[]{c.before});
            if (id > 0) PortalFrames.setAtIndex(cs, c.x, c.y, c.z, id, c.turn);
        }
        forget(d);
        changed((x0 + x1) / 2, (z0 + z1) / 2);
        return null;
    }

    private static void forget(Done d) {
        synchronized (DONE) {
            DONE.removeLastOccurrence(d);
            save();
        }
    }

    /** Air, or something you walk through (grass, flowers). */
    private static boolean open(int id) {
        if (id <= 0) return true;
        BlockType t = BlockType.getAssetMap().getAsset(id);
        return t != null && t.getMaterial() == BlockMaterial.Empty;
    }

    private static int far(IPrefabBuffer b) {
        return Math.max(Math.max(-b.getMinX(), b.getMaxX()), Math.max(-b.getMinZ(), b.getMaxZ()));
    }

    /** The island's pictures are drawn again later. */
    private static void changed(int x, int z) {
        IslandRegistry islands = IslandRegistryHolder.get();
        IslandPlot plot = islands == null ? null : new IslandProtection(islands).plotAt(x, z);
        if (plot != null) Cards.blockChanged(plot.id());
    }

    /** /iadmin piece, /iadmin piece kiosk, /iadmin piece sign market, /iadmin piece undo. */
    public static final class Command extends AbstractPlayerCommand {

        public Command() {
            super("piece", "Put a small lobby building in front of you");
            MultiWord.addTo(this, "Put this piece in front of you, or undo the last one", "piece", 2, (ctx, store, ref, player, world, text) -> {
                if (refused(player, world)) return;
                StringBuilder typed = new StringBuilder();
                for (String w : text.trim().split("\\s+")) typed.append(typed.isEmpty() ? "" : " ").append(FrenchCommands.word(w).toLowerCase(Locale.ROOT));
                String words = typed.toString();
                if (words.equals("undo")) {
                    world.execute(() -> {
                        String no = undo(world);
                        say(player, no == null ? "The last piece is gone. What was there before is back." : no);
                    });
                    return;
                }
                for (Piece p : Piece.values()) if (p.words.equals(words)) {
                    world.execute(() -> place(store, ref, player, world, p));
                    return;
                }
                list(ctx);
            });
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
                               @Nonnull PlayerRef player, @Nonnull World world) {
            if (!refused(player, world)) list(ctx);
        }

        private static boolean refused(PlayerRef player, World world) {
            if (!IslandProtection.isAdmin(player)) {
                say(player, "Only admins can do that.");
                return true;
            }
            if (IslandService.isSkyWorld(world)) return false;
            say(player, "Lobby pieces go in the sky world.");
            return true;
        }

        private static void place(Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef player, World world, Piece p) {
            try {
                Path file = PrefabStore.get().findAssetPrefabPath(p.file);
                if (file == null) {
                    say(player, "This piece is not in the mod's files.");
                    return;
                }
                IPrefabBuffer b = PrefabBufferUtil.getCached(file);
                if (p.spot != null) {
                    boolean wall = p == Piece.RANKS;
                    int x = LOBBY[0] + p.spot[0], z = LOBBY[2] + p.spot[2], y = wall ? ground(world.getChunkStore(), b, x, LOBBY[1] + p.spot[1], z) : LOBBY[1] + p.spot[1];
                    String no = y < 0 ? "I can't find the ground there. Go closer and try again." : put(world, p, b, x, y, z, 0, wall ? -1 : 1);
                    say(player, no != null ? no : "It stands at " + x + ", " + y + ", " + z + ", on its own spot. /iadmin piece undo takes it away.");
                    return;
                }
                Vector3d at = player.getTransform().getPosition();
                int[] d = BoardCommands.lookCardinal(store, ref);
                int away = b.getMaxZ() + 3;   // its front stays 3 blocks from the admin
                int x = (int) Math.floor(at.x) + d[0] * away, y = (int) Math.floor(at.y + 0.01), z = (int) Math.floor(at.z) + d[1] * away;
                String no = put(world, p, b, x, y, z, -d[0], -d[1]);
                say(player, no != null ? no : "It stands at " + x + ", " + y + ", " + z + ", facing you. /iadmin piece undo takes it away.");
            } catch (RuntimeException | LinkageError e) {
                LobbyBoards.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] lobby piece failed");
                say(player, "That didn't work. Try again.");
            }
        }

        private static void list(CommandContext ctx) {
            Sheet s = new Sheet("Lobby pieces").sign(Sheet.Sign.HOME).hint("Stand on flat, free ground and look where you want it. It faces you.");
            s.line(Sheet.Gem.TEAL, "Kiosk", "/iadmin piece kiosk");
            s.line(Sheet.Gem.TEAL, "Storage shed", "/iadmin piece shed");
            s.line(Sheet.Gem.TEAL, "Teleport pad (only the building for now)", "/iadmin piece pad");
            s.line(Sheet.Gem.TEAL, "Respawn shrine (only the building for now)", "/iadmin piece shrine");
            s.head("On their own spot");
            s.line(Sheet.Gem.TEAL, "Rank wall, with the ten ranks", "/iadmin piece ranks");
            s.line(Sheet.Gem.TEAL, "Sky dock (goes to its own spot)", "/iadmin piece dock");
            s.line(Sheet.Gem.TEAL, "Pilot hut (goes to its own spot)", "/iadmin piece hut");
            s.head("Place signs");
            s.line(Sheet.Gem.TEAL, "Sign: Market", "/iadmin piece sign market");
            s.line(Sheet.Gem.TEAL, "Sign: Lighthouse", "/iadmin piece sign lighthouse");
            s.line(Sheet.Gem.TEAL, "Sign: Shrine", "/iadmin piece sign shrine");
            s.line(Sheet.Gem.TEAL, "Sign: Landing", "/iadmin piece sign landing");
            s.line(Sheet.Gem.TEAL, "Sign: Clock Tower", "/iadmin piece sign clock");
            boolean any;
            synchronized (DONE) {
                any = !DONE.isEmpty();
            }
            if (any) s.act("Take the last one away", "iadmin piece undo");
            s.open(ctx);
        }

        private static void say(PlayerRef player, String text) {
            player.sendMessage(Fr.raw(player, "[Sky Islands] " + text));
        }
    }
}
