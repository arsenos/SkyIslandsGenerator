package com.skyislands.portals;

import java.util.List;
import java.util.Map;

/** Pull #60: how the World portal opens and closes. */
public class PortalGateTest {

    static int failures;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static double far(double[] a, double[] b) {
        return Math.sqrt(Math.pow(a[0] - b[0], 2) + Math.pow(a[1] - b[1], 2) + Math.pow(a[2] - b[2], 2));
    }

    /** Where a stair goes up to, by its rotation: x and z. */
    private static final int[][] UP = {{0, -1}, {-1, 0}, {0, 1}, {1, 0}};

    /** The walkway (Pull #60: 8 blocks longer): a floor without a hole, then two times eight steps with a landing between them. */
    static void walkway() throws Exception {
        Map<List<Integer>, String> way = blocks("Walkway");
        way.putAll(blocks("Bridge"));
        List<List<Integer>> holes = new java.util.ArrayList<>();
        for (int z = -1; z <= 29; z++) for (int x = -3; x <= 3; x++) {
            String floor = way.get(List.of(x, 0, z));
            if (floor == null || floor.contains("Stairs") || floor.contains("Lantern")) holes.add(List.of(x, 0, z));
        }
        check("the walkway's floor goes from under the swirl to the stairs, holes: " + holes.size() + first(holes), holes.isEmpty());
        java.util.TreeMap<Integer, java.util.Set<List<Integer>>> steps = new java.util.TreeMap<>();
        for (var e : way.entrySet()) if (e.getValue().contains("Stairs")) steps.computeIfAbsent(e.getKey().get(2), z -> new java.util.HashSet<>()).add(e.getKey());
        check("sixteen steps, the first at 30, the last at 48: " + steps.keySet(), steps.size() == 16 && steps.firstKey() == 30 && steps.lastKey() == 48);
        int y = 0;
        for (var e : steps.entrySet()) {
            java.util.Set<List<Integer>> whole = new java.util.HashSet<>();
            for (int x = -3; x <= 3; x++) whole.add(List.of(x, y, e.getKey()));
            if (!e.getValue().equals(whole)) check("the step at " + e.getKey() + " is seven wide and one lower than the one before", false);
            y--;
        }
        List<List<Integer>> missing = missing(way, turned("Walkway"));
        check("no step of the walkway is missing: " + missing.size() + first(missing), missing.isEmpty());
    }

    /** The stands of the goblins with trumpets are a block lower than the floor behind them. */
    private static boolean stand(List<WorldPortalModels.Piece> plan, List<Integer> c) {
        for (WorldPortalModels.Piece p : plan) if (p.model.contains("Goblin_Trumpet") && Math.abs(p.x - c.get(0)) <= 2 && Math.abs(p.z - c.get(2) - 0.5) <= 2 && Math.abs(p.y - c.get(1) - 1) <= 0.5) return true;
        return false;
    }

    private static String first(List<List<Integer>> places) {
        return places.isEmpty() ? "" : ", the first at " + places.get(0);
    }

    /** Stairs whose upper side leads to no next stair and no floor as high as their top: there you would have to jump. */
    private static List<List<Integer>> missing(Map<List<Integer>, String> all, Map<List<Integer>, Integer> turned) {
        List<List<Integer>> missing = new java.util.ArrayList<>();
        for (var e : turned.entrySet()) {
            List<Integer> c = e.getKey();
            if (!all.getOrDefault(c, "").contains("Stairs")) continue;
            int[] d = UP[e.getValue()];
            String next = all.getOrDefault(List.of(c.get(0) + d[0], c.get(1) + 1, c.get(2) + d[1]), ""), floor = all.getOrDefault(List.of(c.get(0) + d[0], c.get(1), c.get(2) + d[1]), "");
            if (!next.contains("Stairs") && (floor.isEmpty() || floor.contains("Rail") || floor.contains("Stairs"))) missing.add(c);
        }
        missing.sort(java.util.Comparator.comparing(Object::toString));
        return missing;
    }

    /** Who fishes sits on the edge of a deck, with the legs over it, not in the wood and not in the air. The island's own floor is a model: there only the wood before them counts. */
    static void fishing(List<WorldPortalModels.Piece> plan) throws Exception {
        Map<List<Integer>, String> path = blocks("Paths");
        int wood = 0, island = 0;
        for (WorldPortalModels.Piece p : plan) {
            if (!p.model.contains("Goblin_Fish")) continue;
            String who = p.model + " at " + p.x + ", " + p.y + ", " + p.z;
            if (p.look == null) {
                check(who + " looks over the edge", false);
                continue;
            }
            if (under(path, p, 0.16) || under(path, p, 0.3)) check(who + " sits at the edge, at most 0.15 behind it", false);
            if (under(path, p, -0.1)) wood++;
            else if (under(path, p, -0.6) || under(path, p, -1)) check(who + " sits on the wood, not in the air before it", false);
            else island++;
        }
        check("who fishes: " + wood + " on the wood, " + island + " on the island", wood > 0 && wood + island >= 10);
    }

    /** Whether there is wood right under this goblin's height, so many blocks before it (below 0: behind it). */
    private static boolean under(Map<List<Integer>, String> path, WorldPortalModels.Piece p, double before) {
        double far = Math.hypot(p.look[0], p.look[1]);
        int x = (int) Math.floor(p.x + before * p.look[0] / far + 0.5), z = (int) Math.floor(p.z + before * p.look[1] / far);
        for (var e : path.entrySet()) {
            List<Integer> c = e.getKey();
            if (c.get(0) == x && c.get(2) == z && !e.getValue().contains("Rail") && Math.abs(c.get(1) + 1 - p.y) <= 0.5) return true;
        }
        return false;
    }

    /** The paths to the goblins: every place can be walked to from the walkway, and nobody can fall off. */
    static void paths(List<WorldPortalModels.Piece> plan) throws Exception {
        Map<List<Integer>, String> path = blocks("Paths"), way = blocks("Walkway");
        way.putAll(blocks("Bridge"));
        java.util.Set<List<Integer>> floor = new java.util.HashSet<>(), seen = new java.util.HashSet<>();
        int rails = 0, slopes = 0, twice = 0;
        for (var e : path.entrySet()) {
            if (e.getValue().startsWith("SkyIslands_Portal_Rail")) {
                rails++;
                if (e.getValue().contains("_Slope_")) slopes++;
                if (!java.nio.file.Files.exists(java.nio.file.Path.of("src/main/resources/Server/Item/Items/SkyIslands/" + e.getValue() + ".json")) || !java.nio.file.Files.exists(java.nio.file.Path.of("src/main/resources/Common/Blocks/SkyIslands/" + e.getValue().substring(11) + ".blockymodel"))) check("a rail the mod has: " + e.getValue(), false);
                List<Integer> c = e.getKey();
                if (!path.getOrDefault(List.of(c.get(0), c.get(1) - 1, c.get(2)), "").startsWith("Wood_")) check("the rail at " + c + " stands on wood", false);
            } else floor.add(e.getKey());
            if (way.containsKey(e.getKey())) twice++;
        }
        check("the paths: " + floor.size() + " of wood, " + rails + " rails (" + slopes + " along stairs), none in the walkway: " + twice, floor.size() > 500 && rails > 300 && twice == 0);
        java.util.ArrayDeque<List<Integer>> go = new java.util.ArrayDeque<>();
        java.util.Set<Integer> sides = new java.util.TreeSet<>();
        for (List<Integer> c : floor) {
            if (Math.abs(c.get(0)) != 5 || c.get(1) != 0 || !way.containsKey(List.of(c.get(0) > 0 ? 4 : -4, 0, c.get(2)))) continue;
            go.add(c);
            sides.add(c.get(0));
        }
        seen.addAll(go);
        check("they start beside the walkway's floor, left and right: " + go, sides.size() == 2);
        while (!go.isEmpty()) {
            List<Integer> c = go.poll();
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) for (int up = -1; up <= 1; up++) {
                List<Integer> n = List.of(c.get(0) + d[0], c.get(1) + up, c.get(2) + d[1]);
                if (floor.contains(n) && seen.add(n)) go.add(n);
            }
        }
        check("every place of the paths can be reached: " + seen.size(), seen.size() == floor.size());
        List<List<Integer>> missing = missing(path, turned("Paths"));
        check("no stair of the paths is missing at the top of a flight: " + missing.size() + first(missing), missing.isEmpty());
        List<List<Integer>> jumps = new java.util.ArrayList<>();
        for (List<Integer> c : floor) for (int[] d : UP) {
            List<Integer> n = List.of(c.get(0) + d[0], c.get(1) + 1, c.get(2) + d[1]);
            if (floor.contains(n) && !path.get(c).contains("Stairs") && !path.get(n).contains("Stairs") && !stand(plan, c)) jumps.add(c);
        }
        check("nowhere a block up without a stair, but from the stands of the two with trumpets: " + jumps.size() + first(jumps), jumps.isEmpty());
    }

    /** The stairs of a prefab, and how each is turned. */
    private static Map<List<Integer>, Integer> turned(String name) throws Exception {
        Map<List<Integer>, Integer> all = new java.util.HashMap<>();
        for (var e : json(name)) {
            var b = e.getAsJsonObject();
            if (b.get("name").getAsString().contains("Stairs")) all.put(List.of(b.get("x").getAsInt(), b.get("y").getAsInt(), b.get("z").getAsInt()), b.has("rotation") ? b.get("rotation").getAsInt() : 0);
        }
        return all;
    }

    private static com.google.gson.JsonArray json(String name) throws Exception {
        return com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/Server/Prefabs/SkyIslands/SkyIslands_World_Portal_" + name + ".prefab.json"))).getAsJsonObject().getAsJsonArray("blocks");
    }

    private static Map<List<Integer>, String> blocks(String name) throws Exception {
        Map<List<Integer>, String> all = new java.util.HashMap<>();
        for (var e : json(name)) {
            var b = e.getAsJsonObject();
            all.put(List.of(b.get("x").getAsInt(), b.get("y").getAsInt(), b.get("z").getAsInt()), b.get("name").getAsString());
        }
        return all;
    }

    public static void main(String[] args) throws Exception {
        check("three circles, closed at 2, 3.33 and 4 seconds", PortalGate.turns(0) == 0 && Math.abs(PortalGate.turns(2) - 1) < 1e-9 && Math.abs(PortalGate.turns(10 / 3.0) - 2) < 1e-9 && PortalGate.turns(4) == 3 && PortalGate.turns(9) == 3);
        boolean on = true;
        for (double t = 0; t < 4; t += 0.02) on &= PortalGate.turns(t + 0.02) >= PortalGate.turns(t);
        check("it never turns back", on);
        double most = 0, back = 0, right = 0;
        for (int i = 0; i < 7; i++) {
            check("isle " + i + " starts where it guards the swirl, and ends at home", far(PortalGate.opening(i, 0), PortalGate.closed(i, -1)) < 1e-9 && far(PortalGate.opening(i, 12.5), PortalGate.open(i)) < 1e-9);
            check("isle " + i + " closes again from home to its guard", far(PortalGate.closing(i, 0), PortalGate.open(i)) < 1e-9 && far(PortalGate.closing(i, PortalGate.CLOSING), PortalGate.closed(i, -1)) < 1e-9);
            for (double t = 0; t < 12.5; t += 1 / 30.0) most = Math.max(most, far(PortalGate.opening(i, t), PortalGate.opening(i, t + 1 / 30.0)));
            for (double t = 0; t < PortalGate.CLOSING; t += 1 / 30.0) back = Math.max(back, far(PortalGate.closing(i, t), PortalGate.closing(i, t + 1 / 30.0)));
            check("isle " + i + " is down on its second, and not before", far(PortalGate.opening(i, 5 + i), PortalGate.open(i)) < 1e-9 && far(PortalGate.opening(i, 4.6 + i), PortalGate.open(i)) > 2);
        }
        check("no jumps: at most " + Math.round(most * 10) / 10.0 + " blocks in a step, " + Math.round(back * 10) / 10.0 + " when it closes", most < 5.5 && back < 2);
        double[] top = PortalGate.opening(6, 2), later = PortalGate.opening(6, 2.15);
        check("clockwise for who stands before it", later[0] > top[0] && later[1] < top[1]);
        check("moving outward", Math.hypot(PortalGate.opening(6, 3.999)[0] - 0.125, PortalGate.opening(6, 3.999)[1] - 3.5 - 9.1) > 11);
        check("the locks only shake the isles", far(PortalGate.closed(0, 1.51), PortalGate.closed(0, -1)) > 0.1 && far(PortalGate.closed(0, 1.51), PortalGate.closed(0, -1)) < 0.6 && far(PortalGate.closed(3, 2.6), PortalGate.closed(3, -1)) == 0);
        check("a building comes down and stays", PortalGate.height(0) == 7 && PortalGate.height(0.3) == 0 && PortalGate.height(5) == 0 && PortalGate.starts(6, 11, 12) + 0.3 < PortalGate.DONE);
        double mid = PortalGate.opening(6, 2)[0] * 0;   // on the middle line
        double[] before = {mid, 0, 6}, behind = {mid, 0, -5}, beside = {14, 0, 6}, past = {14, 0, -5};
        check("walking into the swirl counts", PortalGate.through(before, new double[]{mid, 0, 0}) && PortalGate.through(null, new double[]{mid, 0, -0.5}));
        check("so does flying through it fast, both ways", PortalGate.through(before, behind) && PortalGate.through(behind, before));
        check("walking past it doesn't", !PortalGate.through(beside, past) && !PortalGate.through(null, new double[]{14, 0, 0}));
        check("standing in front of it doesn't", !PortalGate.through(null, before) && !PortalGate.through(before, new double[]{mid, 0, 3}));
        check("a teleport past it doesn't", !PortalGate.through(new double[]{mid, 0, 40}, new double[]{mid, 0, -40}));
        check("who comes back isn't taken again", !PortalGate.through(behind.clone(), new double[]{mid, 0, 60}) && !PortalGate.through(null, new double[]{mid, 0, PortalGate.BACK_Z}));
        check("a goblin hops and lands", PortalGate.hop(0.2) > 0.4 && PortalGate.hop(0) == 0 && PortalGate.hop(0.95) == 0);
        List<WorldPortalModels.Piece> plan = WorldPortalModels.plan();
        int isles = 0;
        for (WorldPortalModels.Piece p : plan) {
            if (!p.kind.startsWith("isle_") && !p.kind.startsWith("house_")) continue;
            int i = PortalGate.ISLES.indexOf(p.kind.substring(p.kind.indexOf('_') + 1));
            double[] a = PortalGate.open(i), b = PortalGate.closed(i, -1);
            if (Math.abs(b[0] - a[0] - p.closed[0]) + Math.abs(b[1] - a[1] - p.closed[1]) + Math.abs(b[2] - a[2] - p.closed[2]) > 1e-3) check(p.model + " closes to another place than the plan says", false);
            isles++;
        }
        int trumpets = 0, gears = 0;
        for (WorldPortalModels.Piece p : plan) {
            if (p.model.contains("Goblin_Trumpet")) trumpets++;
            if (p.kind.equals("gear")) gears++;
        }
        check("two goblins with trumpets, and only the gear on top is left (Sam: the side gears hid the island): " + gears, trumpets == 2 && gears == 2);
        walkway();
        paths(plan);
        fishing(plan);
        check("the plan and the gate agree, for " + isles + " pieces", isles > 80);
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
