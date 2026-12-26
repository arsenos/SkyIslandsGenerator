package com.skyislands.hub;

import java.nio.file.Files;
import java.nio.file.Path;

/** Pull #31: the spots an admin picks are saved, come back after a restart, and a damaged file changes nothing. */
public class SpotsTest {
    static int failed;

    static void check(boolean good, String what) {
        System.out.println((good ? "ok " : "FAIL ") + what);
        if (!good) failed++;
    }

    public static void main(String[] a) throws Exception {
        Path f = Files.createTempDirectory("spots").resolve("spots.json");
        Spots.load(f);
        for (Spots.Kind k : Spots.Kind.values()) check(Spots.get(k) == null, k + ": nothing picked, so the usual spot");
        Spots.Spot s = new Spots.Spot("island-1", "sky", 100.25, 131, -40.75, -0.2f, 1.5f);
        check(Spots.set(Spots.Kind.LOBBY, s) && s.equals(Spots.picked(Spots.Kind.LOBBY)), "the lobby is picked");
        Spots.load(f);
        check(s.equals(Spots.picked(Spots.Kind.LOBBY)), "it is the same after a restart, to the exact place and look");
        var t = s.transform();
        check(t.getPosition().x == 100.25 && t.getPosition().z == -40.75 && t.getRotation().yaw() == 1.5f && t.getRotation().pitch() == -0.2f, "players stand and look like the admin did");
        check(Spots.heldBy("island-1") == Spots.Kind.LOBBY && Spots.heldBy("island-2") == null, "the island that holds it is known, so it can't be deleted");
        check(Spots.get(Spots.Kind.LOBBY) == null, "when its island isn't there, the usual spot is used");
        check(Spots.picked(Spots.Kind.MARKET) == null && Spots.picked(Spots.Kind.LANDING) == null, "the other two didn't change");
        check(Spots.set(Spots.Kind.LOBBY, null) && Spots.picked(Spots.Kind.LOBBY) == null, "undo");
        Spots.load(f);
        check(Spots.picked(Spots.Kind.LOBBY) == null, "undo is saved too");
        Files.writeString(f, "{\"lobby\": {\"island\": \"x\"}, \"market\": 5");
        Spots.load(f);
        check(Spots.picked(Spots.Kind.LOBBY) == null && Spots.picked(Spots.Kind.MARKET) == null, "a damaged file: the usual spots, no crash");
        Files.writeString(f, "{\"lobby\": {\"island\": \"x\", \"x\": 1}}");
        Spots.load(f);
        check(Spots.picked(Spots.Kind.LOBBY) == null, "a spot without its world is left out");
        if (failed > 0) System.exit(1);
    }
}
