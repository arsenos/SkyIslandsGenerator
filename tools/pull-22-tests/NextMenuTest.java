package com.skyislands.social;

import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/**
 * Pull #28: going from one menu to the next, and the picked language. Hytale answers a closed menu with "dismissed"; when
 * the next menu is already open by then, its buttons are dead. So no menu may close itself and open another in one go
 * (ui/OpenPages.run does it in the right order). Run from the repo's folder.
 */
public class NextMenuTest {
    static class A extends com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage {
        A() {
            super(null, com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime.CanDismiss);
        }

        @Override
        public void build(com.hypixel.hytale.component.Ref<com.hypixel.hytale.server.core.universe.world.storage.EntityStore> r, com.hypixel.hytale.server.core.ui.builder.UICommandBuilder c,
                          com.hypixel.hytale.server.core.ui.builder.UIEventBuilder e, com.hypixel.hytale.component.Store<com.hypixel.hytale.server.core.universe.world.storage.EntityStore> s) {
        }
    }

    static class B extends A {
    }

    static class C extends A {
    }

    /** A page with places inside it, like the gears of the menu. */
    static class D extends A implements com.skyislands.ui.OpenPages.Steps {
        String at = "1";

        @Override
        public String step() {
            return at;
        }

        @Override
        public void goTo(String step, com.hypixel.hytale.component.Ref<com.hypixel.hytale.server.core.universe.world.storage.EntityStore> r,
                         com.hypixel.hytale.component.Store<com.hypixel.hytale.server.core.universe.world.storage.EntityStore> s) {
            at = step;
        }

        void go(String to) {
            String was = at;
            at = to;
            com.skyislands.ui.OpenPages.stepped(this, was);
        }
    }

    static int bad;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) bad++;
    }

    public static void main(String[] args) throws Exception {
        Pattern closes = Pattern.compile("(?<![\\w.])close\\(\\);"), opens = Pattern.compile("handleCommand\\(|Page\\.open\\w*\\(|openCustomPage\\(|\\bshow\\(store|OpenPages\\.run\\(");
        // Pull #44: Hytale's server sends this name misspelled and the player's game disconnects. Put the border in the .ui file.
        List<String> kicks = new ArrayList<>();
        try (var s = Files.walk(Path.of("src/main/java"))) {
            for (Path p : s.filter(x -> x.toString().endsWith(".java")).toList())
                if (Files.readString(p).contains(".setHorizontalBorder(")) kicks.add(p.getFileName().toString());
        }
        check(kicks.isEmpty(), "no picture border sent from Java (it kicks the player) " + kicks);
        Path uis = Path.of("src/main/resources/Common/UI/Custom/Pages/SkyIslands");
        for (String f : new String[]{"CardHud.ui", "IslandInfoPage.ui"}) {
            String text = Files.readString(uis.resolve(f));
            boolean all = true;
            for (var m : com.skyislands.cards.CardLook.Mood.values()) all &= text.contains("Group #Plate" + m.name() + " {") && text.contains("CardBadge_" + m.name() + ".png");
            check(all, f + " has a plate for every mood");
        }
        List<String> wrong = new ArrayList<>();
        int seen = 0;
        try (var s = Files.walk(Path.of("src/main/java"))) {
            for (Path p : s.filter(x -> x.toString().endsWith(".java")).toList()) {
                String[] l = Files.readString(p).split("\\R");
                for (int i = 0; i < l.length; i++) {
                    if (!closes.matcher(l[i]).find()) continue;
                    seen++;
                    for (int k = i; k < Math.min(l.length, i + 6); k++) {
                        if (k > i && (l[k].strip().startsWith("return") || l[k].strip().startsWith("}"))) break;
                        if (opens.matcher(l[k]).find() && !l[k].strip().startsWith("else")) wrong.add(p.getFileName() + ":" + (k + 1));
                    }
                }
            }
        }
        check(seen > 5 && wrong.isEmpty(), seen + " places close a menu, none opens the next one in the same go " + wrong);

        // Sam, Dec 25: a text made of several parts (Message) in a menu disconnects the player. No class may send one.
        List<String> messages = new ArrayList<>();
        try (var s = Files.walk(Path.of("build/classes/java/main"))) {
            for (Path p : s.filter(x -> x.toString().endsWith(".class")).toList()) {
                if (new String(Files.readAllBytes(p), java.nio.charset.StandardCharsets.ISO_8859_1).contains(
                        "(Ljava/lang/String;Lcom/hypixel/hytale/server/core/Message;)Lcom/hypixel/hytale/server/core/ui/builder/UICommandBuilder;")) messages.add(p.getFileName().toString());
            }
        }
        check(messages.isEmpty(), "every menu text is plain text " + messages);
        
        // every key in every menu file has a click behind it, and every page can be left
        Path ui = Path.of("src/main/resources/Common/UI/Custom/Pages/SkyIslands");
        StringBuilder java = new StringBuilder();
        Map<String, String> pages = new TreeMap<>();
        try (var s = Files.walk(Path.of("src/main/java"))) {
            for (Path p : s.filter(x -> x.toString().endsWith(".java")).toList()) {
                String t = Files.readString(p);
                Matcher m = Pattern.compile("([A-Za-z]+)\\.ui\"").matcher(t);
                while (m.find()) pages.merge(m.group(1), t, String::concat);
            }
        }
        List<String> dead = new ArrayList<>(), noWayOut = new ArrayList<>(), boxes = new ArrayList<>();
        int keys = 0, files = 0;
        try (var s = Files.list(ui)) {
            for (Path p : s.filter(x -> x.toString().endsWith(".ui")).sorted().toList()) {
                String name = p.getFileName().toString().replace(".ui", ""), t = Files.readString(p), src = pages.getOrDefault(name, "");
                if (Pattern.compile("(?<!Focus)OutlineColor:").matcher(t).find()) boxes.add(name);
                Matcher m = Pattern.compile("(?:@\\w*Key|TextButton|Button) #(\\w+)").matcher(t);
                while (m.find()) {
                    String id = m.group(1);
                    if (id.equals("X") || id.equals("Back") || id.equals("Menu")) continue;   // checked below
                    keys++;
                    String base = id.replaceAll("(On|Red)$", ""), stem = base.replaceAll("\\d+$", "");
                    boolean named = src.contains("#" + id + "\"") || src.contains("#" + base + "\"") || !stem.equals(base) && src.contains("#" + stem + "\"")
                            || src.contains("\"" + Character.toLowerCase(id.charAt(0)) + id.substring(1) + "\"");
                    if (!named && name.matches("ChatWindow|ChatSettingsPage")) for (var tab : com.skyislands.social.ChatTab.values()) named |= id.endsWith(tab.id()) && src.contains("\"#" + id.substring(0, id.length() - tab.id().length()) + "\" + t.id()");   // Pull #49: one key for each tab
                    named |= src.contains(" #" + id + ".Text\"");   // a gray key that only shows its word
                    if (!named) dead.add(name + " #" + id);
                }
                if (!t.contains("$S.@Frame {}") || name.equals("AskWindow")) continue;   // Pull #33: a window over a page, with its own No
                files++;
                boolean keysBound = src.contains("OpenPages.keys(") || src.contains("OpenPages.closeKey(") || src.contains("\"#X\"");
                if (!t.contains("@CloseKey #X") || !t.contains("#Back ") || !t.contains("#Menu ") || !keysBound || !src.contains("OpenPages.nav(") && !src.contains("\"close\"")) noWayOut.add(name);
            }
        }
        check(keys > 80 && dead.isEmpty(), keys + " keys in the menu files, each named in its page's code " + dead);
        check(files > 12 && noWayOut.isEmpty(), files + " pages with a frame, each with Back, Menu and X " + noWayOut);
        check(boxes.isEmpty(), "no text has the outline that shows as dark boxes " + boxes);
        
        String menuUi = Files.readString(ui.resolve("IslandMenuPage.ui"));
        check(menuUi.indexOf("#Lobby") == menuUi.lastIndexOf("#Lobby") && menuUi.indexOf("#Lobby") > menuUi.indexOf("#Page4"), "one lobby button, outside the five groups, so it always shows");

        check(!menuUi.contains("#Place") && !menuUi.contains("blocks"), "Explore has only buttons, no distances (Sam, Dec 25)");
        check(menuUi.split("LayoutMode: Middle;", -1).length == 6, "the buttons of all five groups stand in the middle");

        // Pull #29: the map to look around (and its distance to a clicked island), and no rights given by the plugin at a join
        check(com.skyislands.hub.HubService.distance(0, 0, 0, -100, false).equals("100 blocks N") && com.skyislands.hub.HubService.distance(0, 0, -100, 0, true).equals("100 blocs O"), "distance and direction, English and French");
        var look = Class.forName("com.skyislands.ui.IslandMapPage").getDeclaredField("LOOK_ACTIONS");
        look.setAccessible(true);
        List<?> may = (List<?>) look.get(null);
        check(may.contains("me") && may.contains("lobby") && may.contains("zoom:in") && !may.contains("build") && !may.contains("width") && !may.contains("auto") && !may.contains("watchYes"), "the map to look around can't build or change a width");
        String join = Files.readString(Path.of("src/main/java/com/skyislands/PlayerJoinListener.java"));
        check(!join.contains("operator") && !join.contains("permissions.json"), "joining gives nobody operator rights");

        var on = List.of(com.skyislands.protect.IslandFlags.Flag.values()).stream().filter(f -> f.defaultValue).map(Enum::name).sorted().toList();
        check(on.equals(List.of("VISITORS_CAN_OPEN_DOORS", "VISITS_OPEN")), "visitors: only doors and visits are on by default, not " + on);

        // Pull #29: islands from before keep the old defaults, also after a restart; new ones get the new
        Path flags = Files.createTempDirectory("sky-flags").resolve("island-flags.json");
        Files.writeString(flags, "{\"islands\":{\"mine\":{\"visitorsCanOpenDoors\":true}}}");
        com.skyislands.protect.IslandFlags.load(flags).keepOldDefaults(List.of("mine", "old"));
        var kept = com.skyislands.protect.IslandFlags.load(flags);
        kept.keepOldDefaults(List.of("mine", "old", "new"));
        var doors = com.skyislands.protect.IslandFlags.Flag.VISITORS_CAN_OPEN_DOORS;
        var lamps = com.skyislands.protect.IslandFlags.Flag.VISITORS_CAN_USE_FURNITURE;
        check(kept.get("mine", doors) && kept.get("mine", lamps) && !kept.get("old", doors) && kept.get("old", lamps)
                && kept.get("new", doors) && !kept.get("new", lamps), "visitor defaults: new islands only");

        // Pull #34: Back goes through every step, one at a time, in the order the player did them (Sam)
        Class<?> pagesClass = Class.forName("com.skyislands.ui.OpenPages");
        Class<?> pageClass = com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage.class;
        var from = pagesClass.getDeclaredMethod("cameFrom", pageClass, pageClass);
        var stepBack = pagesClass.getDeclaredMethod("stepBack", pageClass);
        var takePlace = pagesClass.getDeclaredMethod("takePlace", pageClass, pageClass);
        var fromField = pagesClass.getDeclaredField("FROM");
        for (var a : List.of(from, stepBack, takePlace, fromField)) a.setAccessible(true);
        Map<?, ?> before = (Map<?, ?>) fromField.get(null);
        D menu = new D(), menu2 = new D();
        B list = new B(), again = new B();
        C card = new C(), other = new C();
        from.invoke(null, menu, null);
        check(!com.skyislands.ui.OpenPages.canGoBack(menu), "a menu just opened has no Back");
        menu.go("4");
        menu.go("3");
        from.invoke(null, list, menu);
        from.invoke(null, card, list);
        from.invoke(null, menu2, card);
        StringBuilder walk = new StringBuilder();
        A at = menu2;
        for (int i = 0; i < 20 && at != null; i++) {   // press Back until it stops
            String step = (String) stepBack.invoke(null, at);
            if (step != null) ((D) at).goTo(step, null, null);
            else at = (A) before.get(at);
            if (at != null) walk.append(at.getClass().getSimpleName()).append(at instanceof D d ? d.at : "").append(' ');
        }
        check(walk.toString().equals("C B D3 D4 D1 "), "Back walks through every page and gear: " + walk);
        check(!com.skyislands.ui.OpenPages.canGoBack(menu), "and then it's at the start");
        from.invoke(null, again, list);
        check(before.get(again) == menu, "the same page drawn again after one of its keys isn't a step");
        B creator = new B(), creator2 = new B();
        C map = new C();
        from.invoke(null, creator, menu);
        from.invoke(null, map, creator);
        takePlace.invoke(null, creator2, map);
        check(before.get(creator2) == menu, "Back on the map gives the creator its old way back, not a circle");
        for (String c : List.of("command.IslandMenuPage", "command.IslandSettingsPage", "command.IslandChestsPage", "ui.IslandListPage", "ui.CommandsPage", "market.MarketGuidePage",
                "market.MarketShopPage", "checklist.ChecklistPage"))
            check(com.skyislands.ui.OpenPages.Steps.class.isAssignableFrom(Class.forName("com.skyislands." + c)), c + " remembers its steps");

        // Pull #34: Sam's other wishes that can be read from the files
        String set = Files.readString(ui.resolve("IslandSettingsPage.ui")), menuJava = Files.readString(Path.of("src/main/java/com/skyislands/command/IslandMenuPage.java"));
        check(!set.contains("#TabVisitors") && !set.contains("#TabName"), "Visitors and Change name aren't tabs of the permissions menu");
        check(menuUi.contains("@SmallBlueKey #Info") && menuUi.contains("@SmallPinkKey #Log") && menuUi.contains("#TabGear5") && !menuUi.contains("#Spots"), "blue and pink keys, the sixth gear, no lobby spots in Explore");
        check(menuJava.contains("LAST.getOrDefault(player.getPacketHandler(), EXPLORE)"), "/i opens on Explore, then on the last gear");
        // Pull #35: the game only fills in what is typed for a key that starts with an @; without it four boxes sent their own name
        List<String> plain = new ArrayList<>();
        try (var s = Files.walk(Path.of("src/main/java"))) {
            for (Path p : s.filter(x -> x.toString().endsWith(".java")).toList()) {
                String t = Files.readString(p);
                Matcher m = Pattern.compile("append\\((?:\\w+\\.)?(KEY_\\w+), \"[^\"]*\\.Value\"\\)").matcher(t);
                while (m.find()) if (Pattern.compile(m.group(1) + " = \"[^@]").matcher(t).find()) plain.add(p.getFileName() + " " + m.group(1));
            }
        }
        // Pull #35: Fr.ui writes for French readers only, so a label it names needs its English in the .ui file
        List<String> empty = new ArrayList<>();
        for (var e : pages.entrySet()) {
            Path f = ui.resolve(e.getKey() + ".ui");
            if (!Files.exists(f)) continue;
            String t = Files.readString(f);
            Matcher call = Pattern.compile("Fr\\.ui\\(cmd, player,([^;]*);").matcher(e.getValue());
            while (call.find()) {
                Matcher sel = Pattern.compile("\"#(\\w+)\\.Text\"").matcher(call.group(1));
                while (sel.find()) {
                    Matcher label = Pattern.compile("Label #" + sel.group(1) + " \\{([^}]*)").matcher(t);
                    if (label.find() && !label.group(1).contains("Text:")) empty.add(e.getKey() + " #" + sel.group(1));
                }
            }
        }
        check(empty.isEmpty(), "every fixed line has its English in the menu file " + empty);
        check(plain.isEmpty(), "every text box sends what is typed in it " + plain);
        for (String key : List.of("KeyTeal", "KeySmallGold", "KeyStepTeal", "KeySmallBlue", "KeySmallPink", "KeyLocked")) {   // gold on all four sides
            var img = javax.imageio.ImageIO.read(ui.resolve(key + "@2x.png").toFile());
            int w = img.getWidth(), h = img.getHeight(), x = w / 2, low = -1;
            for (int y = 0; y < h; y++) if ((img.getRGB(x, y) >>> 24) == 255) low = y;
            int edge = img.getRGB(x, low - 6);   // the outline is 4 thick
            int r = edge >> 16 & 255, b = edge & 255;
            check(key.equals("KeyLocked") || r > b + 30 && r > 80, key + " has its gold edge at the bottom too: " + Integer.toHexString(edge));
        }

        
        var scale = SocialService.class.getDeclaredMethod("borderScale", double.class, double.class);
        scale.setAccessible(true);
        check((float) scale.invoke(null, 5.0, 1.0) == 1f && (float) scale.invoke(null, 200.0, 1.0) == 10f, "border sparks grow with the distance");
        String border = Files.readString(Path.of("src/main/resources/Server/Particles/SkyIslands/SkyIslands_Border.particlesystem"));
        check(border.contains("\"CullDistance\": 700"), "the border can be seen from the middle of the widest island (half of 800, and its corners)");
        
        Path dir = Files.createTempDirectory("skylang");
        SocialStore.load(dir);
        SocialStore.player("a-player").lang = Lang.FR;
        SocialStore.savePlayers();
        Path file = dir.resolve("player-data.json");
        for (int i = 0; i < 100 && !Files.exists(file); i++) Thread.sleep(50);
        Thread.sleep(200);
        SocialStore.load(dir);   // as after a restart
        check(Lang.FR.equals(SocialStore.player("a-player").lang), "French is still picked after the data was saved and read again");
        check(SocialStore.player("someone-new").lang.isEmpty(), "a new player hasn't picked a language");

        var price = Class.forName("com.skyislands.market.StallPage").getDeclaredMethod("price", String.class);
        price.setAccessible(true);
        Object[][] typed = {{"25", 25}, {" 1 000 ", 1000}, {"", -1}, {null, -1}, {"2.5", -1}, {"-3", -1}, {"99999999999", -1}, {"abc", -1}, {"0", 0}};
        boolean ok = true;
        for (Object[] t : typed) ok &= price.invoke(null, t[0]).equals(t[1]);
        check(ok, "the price box reads whole numbers only");
// what a click sends back, read by Hytale's own classes
String[][] clicks = {{"social.LanguagePage", "{\"Lang\":\"fr\"}", "lang", "fr"}, {"market.StallPage", "{\"Action\":\"price:Food_Bread\",\"@Price\":\"25\"}", "price", "25"},
        {"moderation.ReportPage", "{\"Action\":\"send\",\"@Who\":\"Tomo\",\"@Reason\":\"Broke my farm\"}", "reason", "Broke my farm"},
        {"social.TitlesPage", "{\"Action\":\"flip:explorer\"}", "action", "flip:explorer"}, {"arrival.RideSkipPage", "{\"Action\":\"skip\"}", "action", "skip"},
        {"command.IslandSettingsPage", "{\"Action\":\"sure\"}", "action", "sure"}};
for (String[] c : clicks) {
    Class<?> data = Class.forName("com.skyislands." + c[0] + "$Data");
    var codec = (com.hypixel.hytale.codec.builder.BuilderCodec<?>) data.getField("CODEC").get(null);
    Object got = codec.decode(org.bson.BsonDocument.parse(c[1]), new com.hypixel.hytale.codec.ExtraInfo());
    var field = data.getDeclaredField(c[2]);
    field.setAccessible(true);
    check(c[3].equals(field.get(got)), c[0] + " reads its click");
}
System.exit(bad == 0 ? 0 : 1);
    }
}
