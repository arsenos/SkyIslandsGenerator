package com.skyislands.lobby;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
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
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.logging.Level;

/**
 * Pull #60: the lobby's small buildings (Server/Prefabs/SkyIslands, drawn from Sam's picks): an admin puts one in front of them with
 * /iadmin piece. Only on free, flat ground; plants in the way go, and come back with undo. Buildings only: the pad carries nobody yet
 * and the shrine brings nobody back yet. World thread only.
 */
public final class LobbyPieces {

    /** What the admin types, and the file. */
    public enum Piece {
        KIOSK("kiosk", "SkyIslands/SkyIslands_Kiosk.prefab.json"), SHED("shed", "SkyIslands/SkyIslands_Storage_Shed.prefab.json"), PAD("pad", "SkyIslands/SkyIslands_Teleport_Pad.prefab.json"), SHRINE("shrine", "SkyIslands/SkyIslands_Respawn_Shrine.prefab.json"),
        SIGN_MARKET("sign market", "SkyIslands/SkyIslands_Place_Sign_Market.prefab.json"), SIGN_LIGHTHOUSE("sign lighthouse", "SkyIslands/SkyIslands_Place_Sign_Lighthouse.prefab.json"),
        SIGN_SHRINE("sign shrine", "SkyIslands/SkyIslands_Place_Sign_Shrine.prefab.json"), SIGN_LANDING("sign landing", "SkyIslands/SkyIslands_Place_Sign_Landing.prefab.json"),
        SIGN_CLOCK("sign clock", "SkyIslands/SkyIslands_Place_Sign_Clock_Tower.prefab.json");

        final String words, file;

        Piece(String words, String file) {
            this.words = words;
            this.file = file;
        }
    }

    /** One block that changed: what was there before, and what stands there now. */
    private record Cell(int x, int y, int z, int before, int turn, int now) {
    }

    private record Done(World world, List<Cell> cells) {
    }

    // ponytail: only until the next restart. Save it in a file if Sam wants to undo older ones.
    private static final Deque<Done> DONE = new ArrayDeque<>();

    private LobbyPieces() {
    }

    /** Puts a piece with its middle at (x, y, z), its front to (fx, fz). Null when it stands, else why not. */
    public static String put(@Nonnull World world, @Nonnull Piece piece, int x, int y, int z, int fx, int fz) {
        Path file = PrefabStore.get().findAssetPrefabPath(piece.file);
        if (file == null) return "This piece is not in the mod's files.";
        return put(world, PrefabBufferUtil.getCached(file), x, y, z, fx, fz);
    }

    private static String put(World world, IPrefabBuffer b, int x, int y, int z, int fx, int fz) {
        ChunkStore cs = world.getChunkStore();
        int far = far(b);
        int y0 = y + b.getMinY(), y1 = y + b.getMaxY();
        if (y0 < 1 || y1 > 319) return "That is too high or too low for the world.";
        if (!PortalFrames.ensureLoaded(cs, x - far, y0 - 1, z - far, x + far, y1, z + far)) return "That spot isn't loaded yet. Try again in a moment.";
        int[] a = Builds.facing(b.getMinX(), b.getMinZ(), fx, fz), c = Builds.facing(b.getMaxX(), b.getMaxZ(), fx, fz);
        int x0 = x + Math.min(a[0], c[0]), x1 = x + Math.max(a[0], c[0]), z0 = z + Math.min(a[1], c[1]), z1 = z + Math.max(a[1], c[1]);
        int holes = 0;
        List<Cell> soft = new ArrayList<>();
        for (int i = x0; i <= x1; i++) for (int k = z0; k <= z1; k++) {
            if (open(PortalFrames.blockAt(cs, i, y0 - 1, k))) holes++;
            for (int j = y0; j <= y1; j++) {
                int id = PortalFrames.blockAt(cs, i, j, k);
                if (id == 0) continue;
                if (!open(id)) return "Something is in the way at " + i + ", " + j + ", " + k + ". Pick a free spot.";
                soft.add(new Cell(i, j, k, id, PortalFrames.rotationAt(cs, i, j, k), 0));
            }
        }
        if (holes > 0) return "The ground is not flat here: " + holes + " blocks are missing under it. Pick a flat spot.";
        for (Cell s : soft) PortalFrames.setAt(cs, s.x, s.y, s.z, 0);
        PrefabUtil.paste(b, world, new Vector3i(x, y, z), Rotation.VALUES[Builds.quarters(fx, fz)], new Random(1), world.getEntityStore().getStore());
        List<Cell> cells = new ArrayList<>();
        for (int i = x0; i <= x1; i++) for (int j = y0; j <= y1; j++) for (int k = z0; k <= z1; k++) {
            int id = PortalFrames.blockAt(cs, i, j, k);
            if (id > 0) cells.add(new Cell(i, j, k, 0, 0, id));
        }
        for (Cell s : soft) {
            cells.removeIf(n -> n.x == s.x && n.y == s.y && n.z == s.z);
            cells.add(new Cell(s.x, s.y, s.z, s.before, s.turn, Math.max(0, PortalFrames.blockAt(cs, s.x, s.y, s.z))));
        }
        synchronized (DONE) {
            DONE.addLast(new Done(world, cells));
            while (DONE.size() > 50) DONE.removeFirst();
        }
        changed(x, z);
        return null;
    }

    /** Takes the last piece away again and puts the plants back. A block somebody changed since stays. Null when it's done, else why not. */
    public static String undo(@Nonnull World world) {
        Done d;
        synchronized (DONE) {
            d = DONE.peekLast();
        }
        if (d == null) return "There is no piece to take away. Undo only remembers the pieces placed since the server started.";
        if (d.world != world) return "The last piece stands in another world. Go there first.";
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
        List<Cell> mine = d.cells.stream().filter(c -> PortalFrames.blockAt(cs, c.x, c.y, c.z) == c.now).toList();
        for (Cell c : mine) PortalFrames.setAt(cs, c.x, c.y, c.z, 0);
        for (Cell c : mine) if (c.before > 0) PortalFrames.setAtIndex(cs, c.x, c.y, c.z, c.before, c.turn);
        synchronized (DONE) {
            DONE.removeLastOccurrence(d);
        }
        changed((x0 + x1) / 2, (z0 + z1) / 2);
        return null;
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
                Vector3d at = player.getTransform().getPosition();
                int[] d = BoardCommands.lookCardinal(store, ref);
                int away = b.getMaxZ() + 3;   // its front stays 3 blocks from the admin
                int x = (int) Math.floor(at.x) + d[0] * away, y = (int) Math.floor(at.y + 0.01), z = (int) Math.floor(at.z) + d[1] * away;
                String no = put(world, b, x, y, z, -d[0], -d[1]);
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
