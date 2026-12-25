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
    static int bad;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) bad++;
    }

    public static void main(String[] args) throws Exception {
        Pattern closes = Pattern.compile("(?<![\\w.])close\\(\\);"), opens = Pattern.compile("handleCommand\\(|Page\\.open\\w*\\(|openCustomPage\\(|\\bshow\\(store|OpenPages\\.run\\(");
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
String[][] clicks = {{"social.LanguagePage", "{\"Lang\":\"fr\"}", "lang", "fr"}, {"market.StallPage", "{\"Action\":\"price:Food_Bread\",\"Price\":\"25\"}", "price", "25"},
        {"moderation.ReportPage", "{\"Action\":\"send\",\"Who\":\"Tomo\",\"Reason\":\"Broke my farm\"}", "reason", "Broke my farm"},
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
