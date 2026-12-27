package com.skyislands.hub;

import com.skyislands.grid.CuratedBiome;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistry;
import com.skyislands.grid.Realms;
import com.skyislands.moderation.IslandBans;
import com.skyislands.protect.IslandProtection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

/** Pull #31: the spots an admin picks are saved, come back after a restart, and a damaged file changes nothing. */
public class SpotsTest {
    static int failed;

    static void check(boolean good, String what) {
        System.out.println((good ? "ok " : "FAIL ") + what);
        if (!good) failed++;
    }

    /** Pull #58: the island that gets the lobby or the market becomes the server's, and Undo gives it back. */
    static void taking(Path f) throws Exception {
        Files.deleteIfExists(f);
        Spots.load(f);
        IslandRegistry r = new IslandRegistry(50);
        IslandPlot mine = r.createAndRegisterPlot("isle-a", "uuid-miri", "Miri", 300, CuratedBiome.EMERALD_FOREST, 5).withBuilt(true).withTrusted(Set.of("uuid-tomo"));
        r.replace(mine);
        IslandPlot other = r.createAndRegisterPlot("isle-b", "uuid-sable", "Sable", 300, CuratedBiome.EMERALD_FOREST, 6).withBuilt(true);
        r.replace(other);
        Spots.Spot a = new Spots.Spot("isle-a", "sky", 1, 130, 2, 0, 1), b = new Spots.Spot("isle-b", "sky", 3, 130, 4, 0, 1);

        check(Spots.move(r, Spots.Kind.LANDING, a) && r.findById("isle-a").orElseThrow().equals(mine), "the landing alone takes nobody's island");
        check(Spots.move(r, Spots.Kind.LOBBY, a), "the lobby moves");
        IslandPlot now = r.findById("isle-a").orElseThrow();
        check(now.isStarter() && now.trustedPlayers().isEmpty() && r.findAllByOwner("uuid-miri").isEmpty(), "the owner and the players they trusted lose the island");
        check(!IslandProtection.isMember(now, "uuid-miri") && !IslandProtection.isMember(now, "uuid-tomo"), "they can't build on it");
        check(now.equals(mine.withOwner(IslandPlot.SYSTEM_OWNER, Spots.SERVER_NAME, Set.of())), "nothing else of the island changed: same land, same place");
        check(!Realms.shared(now) && Realms.shared(r.starter()), "it isn't generated in other worlds, the first lobby is");
        check("isle-a".equals(Spots.picked(Spots.Kind.LANDING).island()), "new players land there too");
        IslandBans.ban("isle-a", "uuid-tomo", "Tomo");
        check(!IslandBans.isBanned(now, "uuid-tomo") && IslandBans.isBanned(mine, "uuid-tomo"), "the old owner's bans don't count on the lobby");
        int[] near = r.closestFreeSpot(300);
        r.centreOn(IslandRegistry.STARTER_ID);
        int[] first = r.closestFreeSpot(300);
        check(Math.hypot(near[0] - now.centerWorldX(), near[1] - now.centerWorldZ()) <= Math.hypot(first[0] - now.centerWorldX(), first[1] - now.centerWorldZ()), "new islands go close to the new lobby");

        Spots.load(f);
        check(Spots.returnsTo(Spots.Kind.LOBBY).name().equals("Miri") && Spots.returnsTo(Spots.Kind.LOBBY).trusted().equals(java.util.List.of("uuid-tomo")), "who had it is saved");
        check(Spots.move(r, Spots.Kind.LOBBY, new Spots.Spot("isle-a", "sky", 9, 130, 9, 0, 1)) && Spots.returnsTo(Spots.Kind.LOBBY).name().equals("Miri"), "another place on the same island: still known");
        check(Spots.move(r, Spots.Kind.MARKET, a) && Spots.returnsTo(Spots.Kind.LOBBY) == null, "the market on it too: undoing one of them gives nothing back yet");
        check(Spots.undo(r, Spots.Kind.LOBBY) && r.findById("isle-a").orElseThrow().isStarter() && Spots.picked(Spots.Kind.LANDING) == null, "undo the lobby: the landing goes back too, the market keeps the island");
        check(Spots.undo(r, Spots.Kind.MARKET) && r.findById("isle-a").orElseThrow().equals(mine), "undo the market: Miri has the island back, with the players they trusted");

        check(Spots.move(r, Spots.Kind.MARKET, a) && Spots.move(r, Spots.Kind.MARKET, b), "the market moves twice");
        check(r.findById("isle-a").orElseThrow().isStarter() && r.findById("isle-b").orElseThrow().isStarter(), "the first of the two stays the server's");
        check(Spots.undo(r, Spots.Kind.MARKET) && r.findById("isle-b").orElseThrow().equals(other), "undo gives the last one back");
        check(Spots.move(r, Spots.Kind.LOBBY, new Spots.Spot(IslandRegistry.STARTER_ID, "sky", 0, 130, 0, 0, 0)) && Spots.returnsTo(Spots.Kind.LOBBY) == null
                && Spots.undo(r, Spots.Kind.LOBBY) && r.starter().isStarter(), "on the first lobby nobody loses anything");
        check(!Spots.move(r, Spots.Kind.LOBBY, new Spots.Spot("gone", "sky", 0, 1, 0, 0, 0)) && Spots.picked(Spots.Kind.LOBBY) == null, "an island that is gone: nothing changes");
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
        taking(f);
        if (failed > 0) System.exit(1);
    }
}
