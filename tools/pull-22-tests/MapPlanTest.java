package com.skyislands.map;

import java.util.*;
import com.skyislands.map.MapPlan.*;

/** Run: java com.skyislands.map.MapPlanTest */
public final class MapPlanTest {
    static int ok, bad;

    static void is(boolean b, String w) {
        if (b) ok++;
        else {
            bad++;
            System.out.println("FAIL " + w);
        }
    }

    public static void main(String[] a) {
        List<Isle> w = new ArrayList<>();
        w.add(new Isle("lobby", "Lobby", Kind.LOBBY, 0, 0, 300, 300, 120, false, false, 0));
        w.add(new Isle("market", "Market", Kind.MARKET, -3000, -700, 300, 280, 110, false, false, 0));
        Random r = new Random(3);
        for (int i = 0; i < 60; i++) w.add(new Isle("i" + i, "Island " + i, Kind.ISLAND, r.nextInt(20000) - 10000, r.nextInt(20000) - 10000, 100 + r.nextInt(900), 100 + r.nextInt(900), 60 + r.nextInt(150), i < 3, i > 2 && i < 9, i % 15));
        List<Mark> m = List.of(new Mark("you", "You", 40, 90), new Mark("f", "A friend", 9000, 9000));
        View v = new View(0, 0, MapPlan.START);
        Spot lobby = MapPlan.spots(w, v, Filter.ALL, false, null).stream().filter(s -> s.isle().id().equals("lobby")).findFirst().orElseThrow();
        is(lobby.width() == 100 && lobby.left() + 50 == 540 && lobby.top() + 50 == 332, "the lobby is in the middle at its real size");
        is(MapPlan.spots(w, v, Filter.ALL, true, null).stream().filter(s -> s.isle().id().equals("lobby")).findFirst().orElseThrow().height() == 40, "side view: the same place, its real height");
        int[] north = MapPlan.point(0, -300, v, w), east = MapPlan.point(300, 0, v, w);
        is(north[1] == 232 && east[0] == 640, "north is up, east is right");
        is(MapPlan.point(99999, 0, v, w) == null, "outside is null");
        double last = 0;
        for (int s = 0; s < MapPlan.STEPS; s++) {
            double k = MapPlan.scale(s, w);
            is(k > last, "each step is further out, " + k);
            last = k;
            View z = MapPlan.keep(new View(0, 0, s), w);
            int[] line = MapPlan.line(z, w);
            is(line[1] >= 90 && line[1] <= 240 && Math.abs(line[1] * k - line[0]) <= k, "the scale line is right, " + line[0] + " " + line[1]);
            for (Filter f : Filter.values()) for (boolean side : new boolean[]{false, true}) {
                List<Spot> sp = MapPlan.spots(w, z, f, side, "i5");
                for (int i = 0; i < sp.size(); i++) {
                    Spot p = sp.get(i);
                    is(p.width() >= MapPlan.SMALLEST && p.height() > 0, "can be clicked");
                    is(i == 0 || sp.get(i - 1).isle().width() >= p.isle().width(), "small ones in front");
                    for (int j = 0; j < i; j++) {
                        Name x = p.name(), y = sp.get(j).name();
                        if (x != null && y != null) is(!(x.left() < y.left() + y.width() && y.left() < x.left() + x.width() && Math.abs(x.top() - y.top()) < MapPlan.LABEL_H), "no name over another at step " + s);
                    }
                }
            }
            List<Arrow> ar = MapPlan.arrows(w, m, z);
            is(ar.size() <= 8, "at most 8 arrows");
            for (Arrow x : ar) is(x.left() >= MapPlan.EDGE - 1 && x.left() <= MapPlan.WIDTH - MapPlan.EDGE + 1 && x.top() >= MapPlan.EDGE - 1 && x.top() <= MapPlan.HEIGHT - MapPlan.EDGE + 1, "arrows stay inside");
        }
        View whole = MapPlan.keep(new View(5, 5, MapPlan.STEPS - 1), w);
        is(MapPlan.spots(w, whole, Filter.ALL, false, null).size() == w.size(), "the last step shows the whole world");
        is(MapPlan.arrows(w, List.of(), whole).isEmpty(), "and needs no arrows");
        Arrow mk = MapPlan.arrows(w, m, v).stream().filter(x -> x.id().equals("market")).findFirst().orElseThrow();
        is(mk.way() == 6 && mk.left() == MapPlan.EDGE && mk.blocks() == 3081, "the market is to the west, " + mk);
        Arrow fr = MapPlan.arrows(w, m, v).stream().filter(x -> x.id().equals("f")).findFirst().orElse(null);
        is(fr == null || fr.way() == 3, "a friend to the south east, " + fr);
        is(MapPlan.spots(w, whole, Filter.MINE, false, null).size() == 5, "mine: 3, and the lobby and market");
        is(MapPlan.spots(w, whole, Filter.FRIENDS, false, null).size() == 8, "friends: 6 and the two");
        List<Spot> best = MapPlan.spots(w, whole, Filter.BEST, false, null);
        is(best.size() >= 12 && best.size() <= 16 && best.stream().allMatch(s -> s.isle().kind() != Kind.ISLAND || s.isle().votes() >= 11), "best voted, " + best.size());
        View p = v;
        for (int i = 0; i < 99; i++) p = MapPlan.pan(p, 1, -1, w);
        is(p.x() <= 11000 && p.z() >= -11000, "never lost in the empty sky");
        is(MapPlan.pan(v, 1, 0, w).x() == 1080 && MapPlan.pan(v, 0, 1, w).z() == 664, "a third of the map");
        is(new View(0, 0, 99).step() == 7 && new View(0, 0, -4).step() == 0, "zoom stops at the ends");
        List<Isle> few = List.of(new Isle("lobby", "Lobby", Kind.LOBBY, 0, 0, 300, 300, 120, false, false, 0), new Isle("b", "B", Kind.ISLAND, 1500, 900, 400, 400, 120, true, false, 0));
        for (int s = 1; s < MapPlan.STEPS; s++) is(MapPlan.scale(s, few) > MapPlan.scale(s - 1, few), "a small world: each step is further out");
        List<Spot> all2 = MapPlan.spots(few, MapPlan.keep(new View(0, 0, MapPlan.STEPS - 1), few), Filter.ALL, false, null);
        is(all2.size() == 2 && all2.stream().allMatch(s -> s.width() > 60 && s.left() >= 0 && s.top() >= 0 && s.left() + s.width() <= MapPlan.WIDTH && s.top() + s.height() <= MapPlan.HEIGHT), "a small world fills the map");
        is(MapPlan.spots(List.of(), v, Filter.ALL, false, null).isEmpty() && MapPlan.arrows(List.of(), List.of(), v).isEmpty(), "an empty world");
        System.out.println((bad == 0 ? "ok   " : "FAIL ") + ok + " checks of the world map pass, " + bad + " fail");
        if (bad > 0) System.exit(1);
    }
}
