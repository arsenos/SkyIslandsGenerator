package com.skyislands.lobby;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.common.CommonAsset;
import com.hypixel.hytale.server.core.asset.common.CommonAssetModule;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAttachment;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.command.FrenchCommands;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Pull #36: the front of one lobby board: the panel's picture, the three gears on top, and the lines that change (distances, votes)
 * as rows of small letters. Each is a flat model of our own on a plain entity that is never saved. World thread only.
 *
 * <p>All models and pictures are made by {@link #prepare} when the server has started and before anyone joined: they come with
 * the login, like every other picture of the mod, so nobody's game has to load anything again while playing. A text an admin changes
 * later is shown letter by letter on a plain panel, and is a real picture after the next start.
 */
public final class BoardFace {

    private static final HytaleLogger LOG = LobbyBoards.LOG;
    private static final String DIR = "NPC/SkyIslands/Board/";
    /** 64 units of a model are one block, 40 dots of a panel are one block. */
    private static final float SCALE = 64f / BoardArt.BLOCK;
    private static final int[] COLORS = {BoardArt.BODY, BoardArt.COMMAND, BoardArt.HEAD};
    private static final Set<String> SUBS = Set.of("home", "list", "trust", "name", "ally", "partner", "visitors", "vote", "top", "rules", "market", "create", "map", "info", "chat",
            "invite", "ban", "kick", "border", "card", "copy", "delete", "help", "lobby", "log", "permissions", "visit", "waypoints", "welcome", "untrust");
    private static final String NONE = DIR + "None.blockymodel", PLAIN = DIR + "Plain.png";

    /** What a board says. {@code rows}: how many rows with a gear it has room for, {@code two} lines high each. */
    public record Content(String title, List<String> lines, String foot, int rows, boolean two) {
    }

    /** One entity: its picture, the pieces on it, and how high (blocks) above the bottom of the panel. */
    record Piece(String model, String texture, List<List<String>> extra, double up, double high) {
    }

    /** The pictures made at the start: what the panel says and where its picture is. */
    private static final Map<Content, String> READY = new ConcurrentHashMap<>();
    private static final Map<Content, BoardArt.Panel> PANELS = new ConcurrentHashMap<>();
    private static volatile boolean prepared;

    private final List<Ref<EntityStore>> refs = new ArrayList<>();
    private List<Piece> shown = List.of();
    private String shownAt = "";
    private long failedAt;
    /** How many blocks the panel hangs in front of the board's middle: 1 under a roof. */
    private int front;

    /** A word that belongs to /i, in English or French: it gets the color of a command. */
    public static boolean sub(@Nonnull String word) {
        return SUBS.contains(FrenchCommands.word(word).toLowerCase(Locale.ROOT)) || SUBS.stream().anyMatch(s -> FrenchCommands.named(word, s));
    }

    static boolean prepared() {
        return prepared;
    }

    private static BoardArt.Panel panel(Content c) {
        if (PANELS.size() > 200) PANELS.clear();   // many edits without a restart
        return PANELS.computeIfAbsent(c, k -> BoardArt.panel(k.title, k.lines, k.rows, k.two, k.foot, prepared && !READY.containsKey(k), BoardFace::sub));
    }

    /** How many blocks high the panel with this text is. */
    public static int blocks(@Nonnull Content c) {
        return panel(c).blocks();
    }

    // ------------------------------------------------------------------ models and pictures

    /** Once, when the server is up and nobody has joined. Without it the boards keep their floating text. */
    static void prepare(@Nonnull List<Content> fixed, @Nonnull java.util.function.BiConsumer<String, byte[]> add) {
        try {
            add.accept(NONE, model(""));
            add.accept(PLAIN, png(plain(), 32, 32));
            for (int x = 0; x < BoardArt.WIDE; x++) add.accept(letterAt(x), model(quad(x - 1 + 8 - BoardArt.WIDE / 2.0, -4, 1.6, 16, 16, 0, 0, 1, 1)));
            for (char c : BoardArt.letters()) for (int k = 0; k < COLORS.length; k++) add.accept(letter(c, k), png(BoardArt.letter(c, COLORS[k]), 32, 32));
            for (boolean two : new boolean[]{true, false}) {
                int high = two ? BoardArt.ROW_TWO : BoardArt.ROW_ONE;
                // two models: the name stands higher in a bar that also has a small line
                add.accept(strip(two, true), model(quad(0, 5 - high / 2.0, 0.8, BoardArt.textWide(), high, 0, 0, 1, 1)));
                add.accept(strip(two, false), model(quad(0, high / 2 - 3 - high / 2.0, 0.8, BoardArt.textWide(), high, 0, 0, 1, 1)));
                for (String b : "M P 1 2 3 4 5 6 7 8 9".split(" ")) add.accept(bar(b, two), png(BoardArt.strip(b, two), 192, 32));
            }
            for (int rows = 1; rows <= BoardArt.MAX_ROWS; rows++) {
                double top = (rows + 1) * BoardArt.BLOCK;
                // Pull #38: on the roof, one block in front of the panel
                double roof = BoardArt.BLOCK * 1.01;
                add.accept(roofGears(rows), model(gear(0, top + 1.35 * BoardArt.BLOCK, roof + 1.2, 104, 0) + "," + gear(-68, top + 0.95 * BoardArt.BLOCK, roof, 68, 48)
                        + "," + gear(68, top + 0.95 * BoardArt.BLOCK, roof, 68, 48)));
                add.accept(gears(rows), model(gear(0, top + 10, 2, 90, 0) + "," + gear(-52, top + 4, 1, 60, 48) + "," + gear(52, top + 4, 1, 60, 48)));
                int w = BoardArt.WIDE, h = rows * BoardArt.BLOCK;
                add.accept(panelModel(rows), model(quad(0, h / 2.0, 0, w, h, 0, 0, 1, 1)));
                add.accept(plainModel(rows), model(quad(0, h / 2.0, 0, 16, 16, 0, 0, w / 16.0, h / 16.0) + "," + bar(0, h - 3, w, 6) + "," + bar(0, 3, w, 6)
                        + "," + bar(-w / 2.0 + 3, h / 2.0, 6, h) + "," + bar(w / 2.0 - 3, h / 2.0, 6, h)));
            }
            for (Content c : fixed) {
                if (READY.containsKey(c)) continue;
                BoardArt.Panel p = BoardArt.panel(c.title, c.lines, c.rows, c.two, c.foot, false, BoardFace::sub);
                int w = 224, h = (p.high() + 31) / 32 * 32;   // sides of 32, 64, 96...
                int[] a = new int[w * h];
                for (int y = 0; y < p.high(); y++) System.arraycopy(p.argb(), y * BoardArt.WIDE, a, y * w, BoardArt.WIDE);
                String name = DIR + "Panel_" + READY.size() + ".png";
                add.accept(name, png(a, w, h));
                READY.put(c, name);
                PANELS.put(c, p);
            }
            prepared = true;
            LOG.at(Level.INFO).log("[SkyIslands] Lobby boards: " + READY.size() + " panels drawn.");
        } catch (Exception | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not make the pictures of the lobby boards; they show floating text.");
        }
    }

    private static String letterAt(int x) {
        return DIR + "At_" + x + ".blockymodel";
    }

    private static String letter(char c, int color) {
        return DIR + "Letter_" + (int) c + "_" + color + ".png";
    }

    private static String strip(boolean two, boolean small) {
        return DIR + "Bar_" + (two ? 2 : 1) + (small ? "s" : "") + ".blockymodel";
    }

    private static String bar(String badge, boolean two) {
        return DIR + "Bar_" + badge + (two ? "_2" : "_1") + ".png";
    }

    private static String gears(int rows) {
        return DIR + "Gears_" + rows + ".blockymodel";
    }

    private static String roofGears(int rows) {
        return DIR + "RoofGears_" + rows + ".blockymodel";
    }

    private static String panelModel(int rows) {
        return DIR + "Panel_" + rows + ".blockymodel";
    }

    private static String plainModel(int rows) {
        return DIR + "Plain_" + rows + ".blockymodel";
    }

    private static int[] plain() {
        int[] a = new int[32 * 32];
        for (int i = 0; i < a.length; i++) a[i] = 0xFF000000 | (i % 32 < 16 ? 0x12133C : 0xD9A441);
        return a;
    }

    private static String bar(double x, double y, double w, double h) {
        return quad(x, y, 0.4, 16, 16, 16, 0, w / 16.0, h / 16.0);
    }

    private static String gear(double x, double y, double z, double size, int from) {
        return quad(x, y, z, 44, 44, from, 0, size / 44.0, size / 44.0).replace("\"doubleSided\":false", "\"doubleSided\":true");
    }

    /** A flat picture that looks to the front, its middle at (x, y, z); (u, v) is where it starts in the texture. It glows a little: it's as bright at night. */
    private static String quad(double x, double y, double z, int w, int h, int u, int v, double sx, double sy) {
        return String.format(Locale.ROOT, "{\"id\":\"#\",\"name\":\"Face#\",\"position\":{\"x\":%.3f,\"y\":%.3f,\"z\":%.3f},\"orientation\":{\"x\":0,\"y\":0,\"z\":0,\"w\":1},"
                + "\"shape\":{\"type\":\"quad\",\"offset\":{\"x\":0,\"y\":0,\"z\":0},\"stretch\":{\"x\":%.5f,\"y\":%.5f,\"z\":1},\"settings\":{\"size\":{\"x\":%d,\"y\":%d},\"normal\":\"+Z\"},"
                + "\"textureLayout\":{\"front\":{\"offset\":{\"x\":%d,\"y\":%d},\"mirror\":{\"x\":false,\"y\":false},\"angle\":0}},\"unwrapMode\":\"custom\",\"visible\":true,"
                + "\"doubleSided\":false,\"shadingMode\":\"fullbright\"},\"children\":[]}", x, y, z, sx, sy, w, h, u, v);
    }

    /** All our models have one bone, "Board", at their middle: the letters and gears hang on it, so they stand where they say. */
    private static byte[] model(String faces) {
        StringBuilder out = new StringBuilder("{\"lod\":\"off\",\"nodes\":[{\"id\":\"1\",\"name\":\"Board\",\"position\":{\"x\":0,\"y\":0,\"z\":0},\"orientation\":{\"x\":0,\"y\":0,\"z\":0,\"w\":1},"
                + "\"shape\":{\"type\":\"none\",\"offset\":{\"x\":0,\"y\":0,\"z\":0},\"stretch\":{\"x\":1,\"y\":1,\"z\":1},\"settings\":{\"isPiece\":true},\"textureLayout\":{},"
                + "\"unwrapMode\":\"custom\",\"visible\":true,\"doubleSided\":false,\"shadingMode\":\"flat\"},\"children\":[");
        int id = 2;
        for (String f : faces.isEmpty() ? new String[0] : faces.split("(?<=\\]\\}),(?=\\{\"id\")")) {
            out.append(id > 2 ? "," : "").append(f.replace("\"#\"", "\"" + id + "\"").replace("Face#", "Face" + id));
            id++;
        }
        return out.append("]}]}").toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static byte[] png(int[] argb, int w, int h) throws java.io.IOException {
        java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        b.setRGB(0, 0, w, h, argb, 0, w);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(b, "png", out);
        return out.toByteArray();
    }

    /** Gives a file of ours to everyone who joins from now on. */
    public static void add(String pack, String name, byte[] bytes) {
        CommonAssetModule.get().addCommonAsset(pack, new CommonAsset(name, CommonAsset.hash(bytes), bytes) {
            @Override
            protected CompletableFuture<byte[]> getBlob0() {
                return CompletableFuture.completedFuture(bytes);
            }

            @Override
            protected MemorySegment readBlobPrefix(int n) {
                return MemorySegment.ofArray(bytes).asSlice(0, Math.min(n, bytes.length));
            }
        }, false);
    }

    // ------------------------------------------------------------------ in the world

    /** Shows this board. (x, floorY, z) is the board's middle column and the floor it stands on; it looks to (fx, fz). {@code roof}: a board with a roof (Pull #38). */
    public void update(@Nonnull Store<EntityStore> store, int x, int floorY, int z, int fx, int fz, @Nonnull Content c, @Nonnull List<BoardArt.Row> rows, boolean teal, boolean roof) {
        update(store, x, floorY, z, fx, fz, c, rows, teal, roof, List.of());
    }

    /** Same, with the pictures of these islands under the rows (Pull #39). */
    public void update(@Nonnull Store<EntityStore> store, int x, int floorY, int z, int fx, int fz, @Nonnull Content c, @Nonnull List<BoardArt.Row> rows, boolean teal, boolean roof,
                       @Nonnull List<String> islands) {
        List<Piece> want = pieces(c, rows, teal, roof, islands);
        front = roof ? 1 : 0;
        String at = x + "," + floorY + "," + z + "," + fx + "," + fz + "," + front;
        boolean good = at.equals(shownAt) && refs.size() == want.size();
        for (Ref<EntityStore> r : refs) good &= r != null && r.isValid();
        if (good && want.equals(shown)) return;
        // a player can be close while the land here is still loading: next time then
        if (!good && !com.skyislands.portals.PortalFrames.ensureLoaded(store.getExternalData().getWorld().getChunkStore(), x, floorY + 1, z, x, floorY + 1, z)) return;
        if (!good && failedAt > 0 && System.currentTimeMillis() - failedAt < 30_000L) return;
        try {
            if (good) {   // only what changed
                for (int i = 0; i < want.size(); i++) {
                    if (want.get(i).equals(shown.get(i))) continue;
                    if (want.get(i).up == shown.get(i).up) {
                        store.putComponent(refs.get(i), ModelComponent.getComponentType(), new ModelComponent(look(want.get(i), fx)));
                    } else {
                        store.removeEntity(refs.get(i), RemoveReason.REMOVE);
                        refs.set(i, spawn(store, want.get(i), x, floorY, z, fx, fz));
                    }
                }
            } else {
                despawn(store);
                for (Piece p : want) refs.add(spawn(store, p, x, floorY, z, fx, fz));
            }
            shown = want;
            shownAt = at;
            failedAt = 0;
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not show a lobby board; trying again in 30 seconds.");
            despawn(store);
            failedAt = System.currentTimeMillis();
        }
    }

    // ------------------------------------------------------------------ the pictures of the best voted islands (Pull #39)

    static final int PHOTO_W = 56, PHOTO_H = 42, PHOTO_SHARP = 4, PHOTOS = 3;
    /** Island -> its picture among the mod's files. */
    private static final Map<String, String> PHOTO = new ConcurrentHashMap<>();

    private static String photoModel(int place) {
        return DIR + "Photo_" + place + ".blockymodel";
    }

    /** Once, at the start. An island that gets its first picture later is on the board after the next start. */
    static void preparePictures(@Nonnull Map<String, java.nio.file.Path> files, @Nonnull java.util.function.BiConsumer<String, byte[]> add) {
        if (files.isEmpty()) return;
        for (int i = 0; i < PHOTOS; i++) {
            double x = (i - 1) * (PHOTO_W + 4);
            add.accept(photoModel(i), model(quad(x, -PHOTO_H / 2.0, 0.8, PHOTO_W * PHOTO_SHARP, PHOTO_H * PHOTO_SHARP, 0, 0, 1.0 / PHOTO_SHARP, 1.0 / PHOTO_SHARP)));
        }
        for (Map.Entry<String, java.nio.file.Path> e : files.entrySet()) {
            try {
                String name = DIR + "Photo_" + PHOTO.size() + ".png";
                add.accept(name, png(photo(javax.imageio.ImageIO.read(e.getValue().toFile())), PHOTO_W * PHOTO_SHARP, 192));
                PHOTO.put(e.getKey(), name);
            } catch (java.io.IOException | RuntimeException x) {
                LOG.at(Level.FINE).withCause(x).log("[SkyIslands] No board picture for " + e.getKey());
            }
        }
    }

    /** The picture in a thin gold frame, cut to our shape, on a sheet whose sides are 32, 64, 96... */
    static int[] photo(java.awt.image.BufferedImage from) throws java.io.IOException {
        if (from == null) throw new java.io.IOException("not a picture");
        int w = PHOTO_W * PHOTO_SHARP, h = PHOTO_H * PHOTO_SHARP, edge = PHOTO_SHARP;
        java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(w, 192, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = b.createGraphics();
        g.setColor(new java.awt.Color(0xD9A441));
        g.fillRect(0, 0, w, h);
        double scale = Math.max((w - 2.0 * edge) / from.getWidth(), (h - 2.0 * edge) / from.getHeight());
        int cw = (int) ((w - 2 * edge) / scale), ch = (int) ((h - 2 * edge) / scale), cx = (from.getWidth() - cw) / 2, cy = (from.getHeight() - ch) / 2;
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(from, edge, edge, w - edge, h - edge, cx, cy, cx + cw, cy + ch, null);
        g.dispose();
        return b.getRGB(0, 0, w, 192, null, 0, w);
    }

    static List<Piece> pieces(Content c, List<BoardArt.Row> rows, boolean teal, boolean roof) {
        return pieces(c, rows, teal, roof, List.of());
    }

    static List<Piece> pieces(Content c, List<BoardArt.Row> rows, boolean teal, boolean roof, List<String> islands) {
        List<List<String>> photos = new ArrayList<>();
        for (int i = 0; i < Math.min(PHOTOS, islands.size()); i++) {
            String picture = PHOTO.get(islands.get(i));
            if (picture != null) photos.add(List.of(photoModel(i), picture));
        }
        // the pictures take the room of the last two rows, so the board keeps its size
        int most = photos.isEmpty() || c.rows < 5 ? c.rows : c.rows - 2;
        BoardArt.Panel p = panel(c);
        List<Piece> out = new ArrayList<>();
        String ready = READY.get(c);
        List<List<String>> gears = List.of(List.of(roof ? roofGears(p.blocks()) : gears(p.blocks()), DIR + (teal ? "Gears_Teal.png" : "Gears_Purple.png")));
        out.add(new Piece(ready == null ? plainModel(p.blocks()) : panelModel(p.blocks()), ready == null ? PLAIN : ready, gears, 0, p.blocks() + (roof ? 5 : 2.5)));
        if (ready == null) {
            Map<Integer, List<BoardArt.Word>> lines = new TreeMap<>();
            for (BoardArt.Word w : p.words()) lines.computeIfAbsent(w.y(), k -> new ArrayList<>()).add(w);
            lines.forEach((y, l) -> out.add(line(NONE, PLAIN, l, p.high() - y)));
        }
        int y = p.rowsTop(), n = 0;
        for (BoardArt.Row r : rows) {
            if (n++ >= most) break;
            List<List<BoardArt.Word>> w = BoardArt.rowWords(r, c.two, y, BoardFace::sub);
            boolean small = !w.get(1).isEmpty();
            out.add(line(strip(c.two, small), bar(r.badge(), c.two), w.get(0), p.high() - w.get(0).getFirst().y()));
            if (small) out.add(line(NONE, PLAIN, w.get(1), p.high() - w.get(1).getFirst().y()));
            y += (c.two ? BoardArt.ROW_TWO : BoardArt.ROW_ONE) + BoardArt.ROW_GAP;
        }
        if (most < c.rows) {
            int under = p.rowsTop() + most * ((c.two ? BoardArt.ROW_TWO : BoardArt.ROW_ONE) + BoardArt.ROW_GAP) + 2;
            out.add(new Piece(NONE, PLAIN, List.copyOf(photos), (p.high() - under) / (double) BoardArt.BLOCK, 1.2));
        }
        return List.copyOf(out);
    }

    private static Piece line(String model, String texture, List<BoardArt.Word> words, int up) {
        List<List<String>> letters = new ArrayList<>();
        for (BoardArt.Word w : words) {
            int x = w.x(), color = w.color() == BoardArt.COMMAND ? 1 : w.color() == BoardArt.HEAD ? 2 : 0;
            for (char c : w.text().toCharArray()) {
                if (c != ' ' && c != '\u00A0' && x >= 0 && x < BoardArt.WIDE) letters.add(List.of(letterAt(x), letter(c, color)));
                x += BoardArt.step(c);
            }
        }
        return new Piece(model, texture, List.copyOf(letters), up / (double) BoardArt.BLOCK, 0.4);
    }

    private static Box box(Piece p, int fx) {
        double low = p.up == 0 ? 0 : -p.high;   // a line hangs down from its spot
        double x = fx != 0 ? 0.1 : 2.5, z = fx != 0 ? 2.5 : 0.1;
        return new Box(-x, low, -z, x, low + p.high, z);
    }

    private static Model look(Piece p, int fx) {
        ModelAttachment[] extra = new ModelAttachment[p.extra.size()];
        for (int i = 0; i < extra.length; i++) extra[i] = new ModelAttachment(p.extra.get(i).get(0), p.extra.get(i).get(1), null, null, 1.0);
        return new Model("SkyIslands_Board", SCALE, null, extra, box(p, fx), p.model, p.texture, null, null, 0.1f, 0f, 0f, 0f, Map.of(), null, null, null, null, null, null,
                Map.of(), com.hypixel.hytale.protocol.Phobia.None, null);
    }

    private Ref<EntityStore> spawn(Store<EntityStore> store, Piece p, int x, int floorY, int z, int fx, int fz) {
        Holder<EntityStore> h = EntityStore.REGISTRY.newHolder();
        // just in front of the blocks (a line stands a bit further out than the panel: its model says how far)
        double out = front + (p.up == 0 ? 0.53 : 0.55);
        Rotation3f rot = Rotation3f.lookAt(fx, 0.0, fz);
        h.addComponent(TransformComponent.getComponentType(), new TransformComponent(new Vector3d(x + 0.5 + fx * out, floorY + 1 + p.up, z + 0.5 + fz * out), rot));
        h.addComponent(HeadRotation.getComponentType(), new HeadRotation(rot));
        h.addComponent(UUIDComponent.getComponentType(), UUIDComponent.randomUUID());
        h.addComponent(ModelComponent.getComponentType(), new ModelComponent(look(p, fx)));
        h.addComponent(BoundingBox.getComponentType(), new BoundingBox(box(p, fx)));
        h.addComponent(NetworkId.getComponentType(), new NetworkId(store.getExternalData().takeNextNetworkId()));
        h.ensureComponent(Invulnerable.getComponentType());
        h.ensureComponent(Intangible.getComponentType());
        h.ensureComponent(EntityStore.REGISTRY.getNonSerializedComponentType());
        Ref<EntityStore> ref = store.addEntity(h, AddReason.SPAWN);
        if (ref == null || !ref.isValid()) throw new IllegalStateException("the entity wasn't added");
        return ref;
    }

    public void despawn(@Nonnull Store<EntityStore> store) {
        for (Ref<EntityStore> r : refs) {
            try {
                if (r != null && r.isValid()) store.removeEntity(r, RemoveReason.REMOVE);
            } catch (RuntimeException ignored) {
                // already gone
            }
        }
        refs.clear();
        shown = List.of();
        shownAt = "";
    }
}
