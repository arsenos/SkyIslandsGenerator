package com.skyislands.util;

import java.util.ArrayList;
import java.util.List;

/**
 * Pull #27: the plans of everything the mod builds in the Clockwork look, as plain lists of blocks around a middle point
 * (x east, y up, z south). Plain Java: the game places these lists ({@link Builds}), and {@code tools/clockwork/BuildPreview}
 * draws the same lists as pictures, so a picture can't show something else than the build.
 */
public final class Clockwork {

    /** A material: the first block of the list this server knows. All names were read in Hytale's own files. */
    public enum Part {
        COPPER("Metal_Copper_Smooth", "Metal_Copper", "Rock_Stone_Brick_Smooth"),
        PLATE("Metal_Copper", "Metal_Copper_Smooth", "Rock_Stone_Brick"),
        /** Dark copper with rivets. */
        RIVETS("Metal_Orbis_Copper_Smooth", "Metal_Copper_Smooth", "Rock_Stone_Brick"),
        VENT("Metal_Copper_Ornate", "Metal_Copper", "Rock_Stone_Brick"),
        /** Copper with a pipe down each side and a round machine top. */
        MACHINE("Metal_Copper_Decorative", "Metal_Copper", "Rock_Stone_Brick"),
        COPPER_HALF("Metal_Copper_Smooth_Half", "Metal_Copper_Half", "Rock_Stone_Brick_Half"),
        PIPE("Metal_Copper_Pipe_Large", "Metal_Copper", "Wood_Oak_Trunk"),
        GOLD("Rock_Gold_Brick_Smooth", "Rock_Gold_Brick", "Rock_Marble_Brick"),
        GOLD_BRICK("Rock_Gold_Brick", "Rock_Marble_Brick"),
        EMBLEM("Rock_Gold_Brick_Decorative", "Rock_Gold_Brick", "Rock_Marble_Brick"),
        /** Gold lattice over night blue. */
        LATTICE("Rock_Gold_Brick_Ornate", "Rock_Gold_Brick", "Rock_Marble_Brick"),
        GOLD_HALF("Rock_Gold_Brick_Smooth_Half", "Rock_Gold_Brick_Half", "Rock_Stone_Brick_Half"),
        /** The dark face behind texts, and the gaps in a gear. */
        NIGHT("Rock_Slate_Brick_Smooth", "Rock_Volcanic_Brick_Smooth", "Rock_Stone_Brick_Smooth"),
        /** The posts of a lobby board (Pull #36). */
        SLATE("Rock_Slate_Brick", "Rock_Slate_Brick_Smooth", "Rock_Stone_Brick"),
        STONE("Rock_Stone_Brick_Smooth", "Rock_Stone_Brick"),
        COBBLE("Rock_Stone_Cobble", "Rock_Stone_Brick"),
        /** The lobby boards of Pull #38. Navy wood, purple roof and light strings come from other packs: the last names are Hytale's own. */
        NAVY("N1F_Wood_Bluewood_Planks", "Rock_Slate_Brick_Smooth"),
        NAVY_PANEL("N1F_Wood_Bluewood_Decorative", "Rock_Slate_Brick_Decorative", "Rock_Slate_Brick"),
        NAVY_MOSAIC("N1F_Wood_Bluewood_Ornate", "Rock_Slate_Brick_Ornate", "Rock_Slate_Brick"),
        NAVY_FLOOR("Rock_Runic_Teal_Brick", "Rock_Slate_Brick_Smooth"),
        MARBLE("Rock_Marble_Brick_Smooth", "Rock_Marble_Brick"),
        MARBLE_FOOT("Rock_Marble_Brick_Pillar_Base", "Rock_Marble_Brick_Smooth"),
        MARBLE_SHAFT("Rock_Marble_Brick_Pillar_Middle", "Rock_Marble_Brick_Smooth"),
        MARBLE_STAIRS("Rock_Marble_Brick_Stairs", "Rock_Stone_Brick_Stairs"),
        ROOF("Wood_Redwood_Roof_Purple", "Rock_Slate_Brick_Roof", "Wood_Redwood_Roof"),
        GOLD_ROOF("Rock_Gold_Brick_Roof", "Wood_Redwood_Roof"),
        PURPLE_LIGHTS("Purple_Crystal_Lights"),
        TEAL_LIGHTS("Cyan_Crystal_Lights"),
        PURPLE_GEM("Rock_Crystal_Purple_Medium", "Rock_Crystal_Purple_Large"),
        TEAL_GEM("Rock_Crystal_Cyan_Medium", "Rock_Crystal_Cyan_Large"),
        LAMP("Furniture_Temple_Light_Lantern", "Deco_Lantern"),
        /** The survival gate's own crystal: it stays, the gate is found again by it. */
        GATE_GLOW("Rock_Crystal_Void_Block", "Rock_Crystal_Purple_Block", "Rock_Crystal_Blue_Block"),
        PURPLE("Rock_Crystal_Purple_Block", "Rock_Crystal_Void_Block"),
        TEAL("Rock_Crystal_Cyan_Block", "Rock_Crystal_Blue_Block"),
        PURPLE_TIP("Rock_Crystal_Purple_Large", "Rock_Crystal_Purple_Block", "Deco_Lantern"),
        TEAL_TIP("Rock_Crystal_Cyan_Large", "Rock_Crystal_Blue_Large", "Deco_Lantern"),
        GOLD_TIP("Rock_Crystal_Yellow_Large", "Rock_Crystal_Yellow_Block", "Deco_Lantern"),
        GREEN_TIP("Rock_Crystal_Green_Large", "Rock_Crystal_Green_Block", "Deco_Lantern"),
        RED_TIP("Rock_Crystal_Red_Large", "Rock_Crystal_Red_Block", "Deco_Lantern"),
        BLUE_TIP("Rock_Crystal_Blue_Large", "Rock_Crystal_Blue_Block", "Deco_Lantern"),
        WOOD_FLOOR("Wood_Hardwood_Planks", "Wood_Lightwood_Planks"),
        RED("Cloth_Block_Wool_Red", "Cloth_Block_Wool_Orange", "Wood_Hardwood_Planks"),
        BLUE("Cloth_Block_Wool_Blue", "Cloth_Block_Wool_Cyan", "Wood_Hardwood_Planks"),
        GREEN("Cloth_Block_Wool_Green", "Cloth_Block_Wool_Green_Light", "Wood_Hardwood_Planks"),
        YELLOW("Cloth_Block_Wool_Yellow", "Cloth_Block_Wool_Orange", "Wood_Hardwood_Planks"),
        WHITE("Cloth_Block_Wool_White", "Wood_Lightwood_Planks"),
        CRATE("Furniture_Village_Crate", "Furniture_Ancient_Crate"),
        BARREL("Furniture_Tavern_Barrel", "Furniture_Ancient_Barrel"),
        HANGING("Deco_Lantern_Ceiling", "Furniture_Temple_Light_Lantern_Ceiling"),
        /** The shrine's fire bowl: a block that can be used, so its text still opens with the use key. */
        BOWL("Furniture_Temple_Light_Brazier", "Furniture_Temple_Light_Lantern", "Deco_Lantern", "Rock_Gold_Brick"),
        PRIZE("Deco_Trophy_Harvest", "Furniture_Temple_Light_Statue");

        public final String[] names;

        Part(String... names) {
            this.names = names;
        }
    }

    /** {@code turn}: how the block is turned, as the server counts it: quarter turns + 4 x tipped over + 16 x rolled. */
    public record Cell(int x, int y, int z, Part part, int turn) {
        public Cell(int x, int y, int z, Part part) {
            this(x, y, z, part, 0);
        }
    }

    private Clockwork() {
    }

    // ------------------------------------------------------------------ gears

    /**
     * One spot of a flat gear with 8 teeth: the crystal in the middle, a gold ring around it, spokes, the copper rim and gold
     * teeth. NIGHT = a gap you can see through, null = outside. {@code a}, {@code b}: distance from the middle.
     */
    public static Part gear(int a, int b, double radius, Part crystal) {
        double d = Math.hypot(a, b);
        if (d > radius) return null;
        double hub = radius >= 7 ? 1.5 : 0.5;
        if (d <= hub) return crystal;
        if (d <= hub + 1.05) return Part.GOLD;
        double rim = radius - 2.3, teeth = radius - 1.05;
        if (d < rim) {
            boolean spoke = a == 0 || b == 0 || Math.abs(a) == Math.abs(b);
            return spoke ? Part.COPPER : Part.NIGHT;
        }
        if (d <= teeth) return Part.COPPER;
        // eight teeth: three blocks wide on the axes, a corner of blocks on the diagonals
        int small = Math.min(Math.abs(a), Math.abs(b)), big = Math.max(Math.abs(a), Math.abs(b));
        return small <= 1 || big - small <= 1 ? Part.GOLD : null;
    }

    // ------------------------------------------------------------------ boards and signs

    /**
     * A board seen from the front ({@code x} along it): copper posts with a crystal on top, a dark face for the text, gold on
     * top and a small gear in the middle. {@code height} rows of text; it is height + 3 blocks high.
     */
    public static List<Cell> board(int half, int height, boolean pipes, Part tip) {
        List<Cell> out = new ArrayList<>();
        for (int k = -half; k <= half; k++) {
            boolean post = Math.abs(k) == half;
            for (int y = 1; y <= height; y++) {
                Part p = !post ? y == 1 ? Part.RIVETS : Part.NIGHT : y == 1 ? Part.GOLD : pipes ? Part.PIPE : Part.MACHINE;
                out.add(new Cell(k, y, 0, p));
            }
            out.add(new Cell(k, height + 1, 0, post ? Part.EMBLEM : Part.GOLD));
            if (post) out.add(new Cell(k, height + 2, 0, tip));
        }
        out.add(new Cell(-1, height + 2, 0, Part.COPPER));
        out.add(new Cell(0, height + 2, 0, tip == Part.TEAL_TIP ? Part.TEAL : Part.PURPLE));
        out.add(new Cell(1, height + 2, 0, Part.COPPER));
        out.add(new Cell(0, height + 3, 0, Part.GOLD));
        return out;
    }

    /**
     * Pull #36: a lobby board of night stone (Sam's pick "3"): slate posts with gold corners and a crystal, a dark back for the
     * panel's picture, which is {@code rows} blocks high. The three gears on top are pictures (lobby/BoardFace), so no blocks there.
     */
    public static List<Cell> nightBoard(int half, int rows, Part tip) {
        List<Cell> out = new ArrayList<>();
        for (int k = -half; k <= half; k++) {
            boolean post = Math.abs(k) == half;
            for (int y = 1; y <= rows + 1; y++) {
                boolean corner = post && (y == 1 || y == rows + 1);
                out.add(new Cell(k, y, 0, corner ? Part.LATTICE : post ? Part.SLATE : Part.NIGHT));
            }
            if (post) out.add(new Cell(k, rows + 2, 0, tip));   // a big crystal needs a whole block under it
        }
        return out;
    }

    /** Half as wide and half as deep as a board of Pull #38 is, and how far above its text its crystals stand. */
    public static final int SHRINE_BOARD_HALF = 4, SHRINE_BOARD_DEEP = 2, SHRINE_BOARD_ROOF = 5;

    /**
     * Pull #38: the lobby board Sam picked ("Grand roof"), its front to the south (+z): a marble step (y 0, in the ground), marble
     * columns with gold heads, a purple roof with gold ends, light strings and a crystal on each side. The panel's picture, {@code rows}
     * blocks high, hangs in front of z 1; the three gears are pictures on the roof (lobby/BoardFace).
     */
    public static List<Cell> shrineBoard(int rows, boolean teal) {
        java.util.Map<List<Integer>, Cell> all = new java.util.LinkedHashMap<>();
        java.util.function.Consumer<Cell> put = c -> all.put(List.of(c.x(), c.y(), c.z()), c);   // a later one takes the spot
        int top = rows + 1;
        for (int x = -4; x <= 4; x++) {
            boolean end = Math.abs(x) == 4;
            for (int z = -2; z <= 2; z++) {
                boolean edge = Math.abs(z) == 2;
                put.accept(new Cell(x, 0, z, end && edge ? Part.EMBLEM : end || edge ? Part.MARBLE : Part.NAVY_FLOOR));
            }
            Part roof = end ? Part.GOLD_ROOF : Part.ROOF, beam = end ? Part.GOLD : Part.NAVY;
            put.accept(new Cell(x, top + 1, 2, roof));
            put.accept(new Cell(x, top + 2, 1, roof));
            put.accept(new Cell(x, top + 1, -2, roof, 2));
            put.accept(new Cell(x, top + 2, -1, roof, 2));
            for (int z = -1; z <= 1; z++) put.accept(new Cell(x, top + 1, z, end && z == 0 ? Part.NAVY_MOSAIC : beam));
            put.accept(new Cell(x, top + 2, 0, beam));
            put.accept(new Cell(x, top + 3, 0, end ? Part.EMBLEM : Part.GOLD_HALF));
            if (end) {
                put.accept(new Cell(x, top + 4, 0, teal ? Part.TEAL_GEM : Part.PURPLE_GEM));
                put.accept(new Cell(x, 1, 1, Part.LAMP));
            }
        }
        for (int x = -2; x <= 2; x++) {
            boolean even = x % 2 == 0;
            for (int y = 1; y < top; y++) for (int z = 0; z <= 1; z++) put.accept(new Cell(x, y, z, Part.NAVY));
            for (int z = 0; z <= 1; z++) put.accept(new Cell(x, top, z, even ? Part.NAVY_MOSAIC : Part.NAVY_PANEL));
            put.accept(new Cell(x, top, 2, even ? Part.TEAL_LIGHTS : Part.PURPLE_LIGHTS));
        }
        for (int x = -3; x <= 3; x += 6) {
            for (int y = 1; y < top; y++) {
                put.accept(new Cell(x, y, 0, y % 4 == 0 ? Part.NAVY_MOSAIC : Part.NAVY));
                put.accept(new Cell(x, y, 1, y == 1 ? Part.MARBLE_FOOT : y == top - 1 ? Part.EMBLEM : Part.MARBLE_SHAFT));
            }
            put.accept(new Cell(x, top, 0, Part.NAVY_PANEL));
            put.accept(new Cell(x, top, 1, Part.EMBLEM));
            put.accept(new Cell(x, top, -1, Part.MARBLE_STAIRS, 8));    // upside down: they carry the roof
            put.accept(new Cell(x, top, 2, Part.MARBLE_STAIRS, 10));
        }
        return new ArrayList<>(all.values());
    }

    /** How far above the floor a board can reach (its highest block). */
    public static int boardTop(int height) {
        return height + 3;
    }

    // ------------------------------------------------------------------ landing circle

    /** The landing circle at y 0: a gear in a round stone floor. Nothing stands on it, players land here. */
    public static List<Cell> landing(double radius) {
        List<Cell> out = new ArrayList<>();
        int r = (int) Math.ceil(radius);
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                if (Math.hypot(x, z) > radius) continue;
                Part p = gear(x, z, radius, Part.PURPLE);
                out.add(new Cell(x, 0, z, p == null ? Part.STONE : p));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ survival gate

    /** Half a gear over the gate, row by row from the top (y 10) down to the lintel (y 5); x from -4 to 4. */
    private static final String[] ARCH = {
            "....G....",
            "...CCC...",
            ".GCCGCCG.",
            ".CC.G.CC.",
            "GC.GPG.CG",
            ".CC###CC."};
    public static final int GATE_HALF = 4, GATE_TOP = 10;

    /**
     * The survival gate; y 0 = its floor. The opening (3 wide, 4 high) and the crystals around it are where they always were:
     * players are caught by that spot, and the mod finds a standing gate by them.
     */
    public static List<Cell> gate() {
        List<Cell> out = new ArrayList<>();
        for (int x = -2; x <= 2; x++) {
            for (int z = -1; z <= 1; z++) {
                out.add(new Cell(x, 0, z, z == 0 && Math.abs(x) <= 1 ? Part.GATE_GLOW : Math.abs(x) == 2 ? Part.RIVETS : Part.COPPER));
            }
        }
        for (int side = -1; side <= 1; side += 2) {
            for (int y = 1; y <= 4; y++) out.add(new Cell(2 * side, y, 0, y == 2 || y == 3 ? Part.GATE_GLOW : Part.COPPER));
            out.add(new Cell(3 * side, 0, 0, Part.RIVETS));
            for (int y = 1; y <= 4; y++) out.add(new Cell(3 * side, y, 0, y == 1 ? Part.GOLD : Part.PIPE));
            for (int z = -1; z <= 1; z += 2) {   // a lamp on each corner of the floor
                out.add(new Cell(2 * side, 1, z, Part.MACHINE));
                out.add(new Cell(2 * side, 2, z, Part.TEAL_TIP));
            }
        }
        for (int row = 0; row < ARCH.length; row++) {
            for (int c = 0; c < ARCH[row].length(); c++) {
                Part p = switch (ARCH[row].charAt(c)) {
                    case 'G' -> Part.GOLD;
                    case 'C' -> Part.COPPER;
                    case 'P' -> Part.PURPLE;
                    case '#' -> Part.GATE_GLOW;
                    default -> null;
                };
                if (p != null) out.add(new Cell(c - 4, GATE_TOP - row, 0, p));
            }
        }
        return out;
    }

    /** A light at the edge of the safe zone; y 1 = its foot. */
    public static List<Cell> edgeLight() {
        return List.of(new Cell(0, 1, 0, Part.GOLD), new Cell(0, 2, 0, Part.PIPE), new Cell(0, 3, 0, Part.TEAL_TIP));
    }

    // ------------------------------------------------------------------ shrines and trophy

    /** The crystal of each lore shrine, in the order of their texts. */
    public static final List<Part> SHRINE_TIPS = List.of(Part.TEAL_TIP, Part.PURPLE_TIP, Part.GOLD_TIP, Part.GREEN_TIP);

    /** A lore shrine; y 0 = its base, y 3 = the fire bowl that is used to read. */
    public static List<Cell> shrine(int number) {
        Part tip = SHRINE_TIPS.get(Math.floorMod(number, SHRINE_TIPS.size()));
        List<Cell> out = new ArrayList<>();
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                out.add(new Cell(x, 0, z, x == 0 && z == 0 ? Part.MACHINE : x == 0 || z == 0 ? Part.GOLD : Part.RIVETS));
            }
        }
        for (int side = -1; side <= 1; side += 2) {
            out.add(new Cell(side, 1, side, Part.PIPE));
            out.add(new Cell(side, 2, side, Part.PIPE));
            out.add(new Cell(side, 3, side, Part.EMBLEM));
            out.add(new Cell(side, 4, side, tip));
        }
        out.add(new Cell(0, 1, 0, Part.MACHINE));
        out.add(new Cell(0, 2, 0, Part.LATTICE));
        out.add(new Cell(0, 3, 0, Part.BOWL));
        return out;
    }

    /** The weekly winner's trophy; y 1 = its base, y 4 = the prize. */
    public static List<Cell> trophy() {
        List<Cell> out = new ArrayList<>();
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                boolean corner = x != 0 && z != 0;
                out.add(new Cell(x, 1, z, corner ? Part.COPPER_HALF : x == 0 && z == 0 ? Part.MACHINE : Part.GOLD));
            }
        }
        out.add(new Cell(0, 2, 0, Part.PURPLE));
        out.add(new Cell(0, 3, 0, Part.EMBLEM));
        out.add(new Cell(0, 4, 0, Part.PRIZE));
        return out;
    }

    // ------------------------------------------------------------------ on islands

    /** How high the walls of a Clockwork tower are, from its floor. */
    public static List<Cell> tower(int h) {
        List<Cell> out = new ArrayList<>();
        int face = h - 3;   // the middle of the four clock faces
        // the faces first: they stand one block out from the wall and win where both want a spot
        for (int side = 0; side < 4; side++) {
            for (int a = -3; a <= 3; a++) {
                for (int b = -3; b <= 3; b++) {
                    Part p = gear(a, b, 3.7, Part.TEAL);
                    if (p == null || p == Part.NIGHT) continue;
                    int x = side == 0 ? a : side == 1 ? 4 : side == 2 ? a : -4, z = side == 0 ? -4 : side == 1 ? a : side == 2 ? 4 : a;
                    out.add(new Cell(x, face + b, z, p));
                }
            }
        }
        int[][] ring = {{0, -1}, {1, -1}, {1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}};
        for (int x = -4; x <= 4; x++) {
            for (int z = -4; z <= 4; z++) {
                double d = Math.hypot(x, z);
                if (d <= 3.7 && d > 2.4) {
                    for (int y = 1; y <= h; y++) {
                        boolean door = x == 0 && z < 0 && y <= 2, corner = Math.abs(x) == Math.abs(z);
                        boolean lamp = (x == 0 || z == 0) && y == 5;
                        if (door) continue;
                        out.add(new Cell(x, y, z, lamp ? Part.PURPLE : y == 1 || y == 7 ? Part.GOLD : corner ? Part.MACHINE : (x + z + y) % 3 == 0 ? Part.PLATE : Part.RIVETS));
                    }
                }
                if (d <= 4.3) out.add(new Cell(x, h + 1, z, d > 3.4 ? Part.GOLD : Part.COPPER));
                if (d <= 3.3) out.add(new Cell(x, h + 2, z, Part.COPPER));
                if (d <= 2.3) out.add(new Cell(x, h + 3, z, Part.COPPER));
                if (d <= 1) out.add(new Cell(x, h + 4, z, d == 0 ? Part.MACHINE : Part.GOLD));
            }
        }
        out.add(new Cell(0, h + 5, 0, Part.EMBLEM));
        out.add(new Cell(0, h + 6, 0, Part.PURPLE_TIP));
        // steps up the inside, around a pipe
        for (int y = 1; y <= h - 1; y++) {
            int[] q = ring[(y + 1) % 8];
            out.add(new Cell(q[0], y, q[1], Part.RIVETS));
            out.add(new Cell(0, y, 0, Part.MACHINE));
        }
        return out;
    }

    /** A gear standing on its edge, two blocks thick; (0, 0) = its middle. */
    public static List<Cell> wheel(double radius, Part crystal) {
        List<Cell> out = new ArrayList<>();
        int r = (int) Math.ceil(radius);
        for (int x = -r; x <= r; x++) {
            for (int y = -r; y <= r; y++) {
                Part p = gear(x, y, radius, crystal);
                if (p == null || p == Part.NIGHT) continue;
                for (int z = 0; z <= 1; z++) out.add(new Cell(x, y, z, p));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ market

    /** Unit vectors toward the outside, N/E/S/W stalls (north is -Z). */
    static final int[][] OUTWARD = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};
    private static final Part[] CLOTH = {Part.RED, Part.BLUE, Part.GREEN, Part.YELLOW};
    private static final Part[] CLOTH_TIP = {Part.RED_TIP, Part.BLUE_TIP, Part.GREEN_TIP, Part.GOLD_TIP};

    /** The market's floor at y 0: a big gear in a 17 x 17 square, paths out to the stalls and the stalls' own floors. */
    public static List<Cell> marketFloor(int stallRadius) {
        List<Cell> out = new ArrayList<>();
        for (int x = -8; x <= 8; x++) {
            for (int z = -8; z <= 8; z++) {
                Part p = gear(x, z, 8.4, Part.PURPLE);
                boolean edge = Math.max(Math.abs(x), Math.abs(z)) == 8;
                out.add(new Cell(x, 0, z, p != null ? p : edge ? Part.RIVETS : Part.STONE));
            }
        }
        for (int[] o : OUTWARD) {
            for (int r = 9; r <= stallRadius - 2; r++) {
                for (int s = -1; s <= 1; s++) {
                    out.add(new Cell(o[0] * r + (o[1] != 0 ? s : 0), 0, o[1] * r + (o[0] != 0 ? s : 0), s == 0 ? Part.COPPER : Part.COBBLE));
                }
            }
            for (int s = -3; s <= 3; s++) {
                for (int b = -1; b <= 2; b++) {
                    boolean inside = Math.abs(s) <= 2 && b >= 0;
                    out.add(stall(o, stallRadius, s, 0, b, inside ? Part.WOOD_FLOOR : Part.COBBLE));
                }
            }
        }
        return out;
    }

    /** Everything that stands on the market's floor: the arrival square, four lamps and four stalls. */
    public static List<Cell> market(int stallRadius) {
        List<Cell> out = new ArrayList<>();
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                // gaps toward the four stalls; the middle stays open, players land there
                if (Math.max(Math.abs(x), Math.abs(z)) == 3 && x != 0 && z != 0) out.add(new Cell(x, 1, z, Part.GOLD_HALF));
            }
        }
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sz = -1; sz <= 1; sz += 2) {
                out.add(new Cell(6 * sx, 1, 6 * sz, Part.GOLD));
                out.add(new Cell(6 * sx, 2, 6 * sz, Part.PIPE));
                out.add(new Cell(6 * sx, 3, 6 * sz, Part.PURPLE_TIP));
            }
        }
        for (int k = 0; k < OUTWARD.length; k++) {
            int[] o = OUTWARD[k];
            for (int s = -3; s <= 3; s++) {
                // the front of the roof keeps the stall's own color in stripes, the rest is copper with a gold edge
                for (int b = -1; b <= 2; b++) {
                    Part p = b == -1 ? (s & 1) == 0 ? CLOTH[k] : Part.WHITE : Math.abs(s) == 3 || b == 2 ? Part.GOLD : Part.COPPER;
                    out.add(stall(o, stallRadius, s, 4, b, p));
                }
            }
            for (int s = -2; s <= 2; s += 4) {
                for (int b = 0; b <= 2; b += 2) {
                    for (int y = 1; y <= 3; y++) out.add(stall(o, stallRadius, s, y, b, y == 1 ? Part.GOLD : Part.PIPE));
                }
            }
            for (int s = -1; s <= 1; s++) {
                out.add(stall(o, stallRadius, s, 1, 0, Part.VENT));     // counter
                out.add(stall(o, stallRadius, s, 1, 2, Part.RIVETS));   // back wall
                out.add(stall(o, stallRadius, s, 2, 2, Part.NIGHT));
            }
            out.add(stall(o, stallRadius, 1, 1, 1, Part.CRATE));
            out.add(stall(o, stallRadius, -1, 1, 1, Part.BARREL));
            out.add(stall(o, stallRadius, 0, 3, 1, Part.HANGING));
            // a small gear lying on the roof, with a crystal in the stall's color
            out.add(stall(o, stallRadius, 0, 5, 0, CLOTH_TIP[k]));
            out.add(stall(o, stallRadius, -1, 5, 0, Part.GOLD_HALF));
            out.add(stall(o, stallRadius, 1, 5, 0, Part.GOLD_HALF));
            out.add(stall(o, stallRadius, 0, 5, 1, Part.GOLD_HALF));
        }
        return out;
    }

    /** A spot of a stall: {@code s} along its counter, {@code b} from the counter outward. */
    private static Cell stall(int[] o, int radius, int s, int y, int b, Part p) {
        return new Cell(o[0] * (radius + b) - o[1] * s, y, o[1] * (radius + b) + o[0] * s, p);
    }
}
