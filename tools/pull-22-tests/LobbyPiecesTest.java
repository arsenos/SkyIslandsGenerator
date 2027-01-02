package com.skyislands.lobby;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Pull #61: the files of the lobby's pieces, and the undo that survives a restart. */
public class LobbyPiecesTest {

    static int failures;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static Map<List<Integer>, String> blocks(LobbyPieces.Piece p) throws Exception {
        Map<List<Integer>, String> out = new HashMap<>();
        int twice = 0;
        for (JsonElement e : JsonParser.parseString(Files.readString(Path.of("src/main/resources/Server/Prefabs", p.file))).getAsJsonObject().getAsJsonArray("blocks")) {
            JsonObject b = e.getAsJsonObject();
            if (out.put(List.of(b.get("x").getAsInt(), b.get("y").getAsInt(), b.get("z").getAsInt()), b.get("name").getAsString()) != null) twice++;
        }
        check(p.words + ": " + out.size() + " blocks, none twice", !out.isEmpty() && twice == 0);
        return out;
    }

    public static void main(String[] args) throws Exception {
        for (LobbyPieces.Piece p : LobbyPieces.Piece.values()) blocks(p);

        Map<List<Integer>, String> wall = blocks(LobbyPieces.Piece.RANKS);
        boolean right = true;
        for (int i = 1; i <= 10; i++) {
            String name = "SkyIslands_Rank_%02d".formatted(i);
            right &= name.equals(wall.get(List.of(-7 + (i - 1) % 5 * 3, i <= 5 ? 5 : 2, 0)));
            JsonObject type = JsonParser.parseString(Files.readString(Path.of("src/main/resources/Server/Item/Items/SkyIslands", name + ".json"))).getAsJsonObject().getAsJsonObject("BlockType");
            String picture = type.getAsJsonArray("CustomModelTexture").get(0).getAsJsonObject().get("Texture").getAsString();
            right &= picture.equals("Blocks/SkyIslands/Rank_%02d.png".formatted(i)) && Files.exists(Path.of("src/main/resources/Common", picture)) && Files.exists(Path.of("src/main/resources/Common", type.get("CustomModel").getAsString()));
        }
        check("the ten rank pictures hang in order, 1 to 5 above 6 to 10", right);
        check("no frame of another mod is left in the wall", wall.values().stream().noneMatch(n -> n.startsWith("Boff")));

        // At their own spot the dock and the hut may not share a block.
        Map<List<Integer>, String> both = new HashMap<>();
        int shared = 0;
        for (LobbyPieces.Piece p : List.of(LobbyPieces.Piece.DOCK, LobbyPieces.Piece.HUT))
            for (List<Integer> c : blocks(p).keySet()) if (both.put(List.of(c.get(0) + p.spot[0], c.get(1) + p.spot[1], c.get(2) + p.spot[2]), p.words) != null) shared++;
        check("dock and hut do not touch each other's blocks: " + shared, shared == 0);

        Path dir = Files.createTempDirectory("pieces");
        LobbyPieces.install(dir);
        List<LobbyPieces.Cell> cells = new ArrayList<>(List.of(new LobbyPieces.Cell(1, 2, 3, null, 0, "Rock"), new LobbyPieces.Cell(1, 3, 3, "Plant", 2, null)));
        check("it is written down", LobbyPieces.remember(new LobbyPieces.Done("SkyIslands", "dock", cells)));
        LobbyPieces.install(dir);
        check("after a restart undo knows the same piece", LobbyPieces.placed().equals(List.of(new LobbyPieces.Done("SkyIslands", "dock", cells))));
        for (int i = 0; i < 60; i++) LobbyPieces.remember(new LobbyPieces.Done("SkyIslands", "pad " + i, cells));
        LobbyPieces.install(dir);
        check("only the last 50 are kept", LobbyPieces.placed().size() == 50 && LobbyPieces.placed().getLast().piece().equals("pad 59"));

        Path file = dir.resolve("lobby-pieces.json");
        Files.writeString(file, "{oops");
        LobbyPieces.install(dir);
        check("a broken file is never written over", !LobbyPieces.remember(new LobbyPieces.Done("SkyIslands", "hut", cells)) && Files.readString(file).equals("{oops"));

        if (failures > 0) System.exit(1);
    }
}
