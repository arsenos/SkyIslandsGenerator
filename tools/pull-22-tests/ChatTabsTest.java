package com.skyislands.social;

import java.util.*;

/** Pull #49: the seven chat tabs: which lines each shows, how many fit in the window, who a name means, and when the line on screen goes away. */
public class ChatTabsTest {

    static int failures;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static List<String> texts(UUID p, ChatTab t) {
        return ChatLog.of(p, t).stream().map(ChatLog.Line::text).toList();
    }

    public static void main(String[] args) throws Exception {
        UUID p = UUID.randomUUID();
        ChatLog.add(p, new ChatLog.Line(ChatTab.FR, "Léa", "salut"));
        ChatLog.add(p, new ChatLog.Line(ChatTab.EN, "Tomo", "hi"));
        ChatLog.add(p, new ChatLog.Line(ChatTab.PSST, "Kael", "secret"));
        ChatLog.add(p, new ChatLog.Line(ChatTab.WORLD, "Arseno", "event"));
        ChatLog.add(p, new ChatLog.Line(null, "", "Speed Multiplier: 0.7"));
        check("FR and EN show everything, in order", texts(p, ChatTab.FR).equals(List.of("salut", "hi", "secret", "event", "Speed Multiplier: 0.7")) && texts(p, ChatTab.EN).equals(texts(p, ChatTab.FR)));
        check("PSST! only private ones, WORLD the server's too, PARTY empty", texts(p, ChatTab.PSST).equals(List.of("secret")) && texts(p, ChatTab.WORLD).equals(List.of("event", "Speed Multiplier: 0.7")) && texts(p, ChatTab.PARTY).isEmpty());
        check("nobody else sees them", texts(UUID.randomUUID(), ChatTab.FR).isEmpty());
        for (int i = 0; i < 500; i++) ChatLog.add(p, new ChatLog.Line(ChatTab.EN, "Tomo", "line " + i));
        check("only the last " + ChatLog.KEEP + " are kept", texts(p, ChatTab.EN).size() == ChatLog.KEEP && texts(p, ChatTab.EN).getLast().equals("line 499"));
        check("PSST! counts what wasn't seen", ChatLog.label(p, ChatTab.PSST).equals("PSST!"));
        for (int i = 0; i < 3; i++) ChatLog.unread(p);
        check("... 3", ChatLog.label(p, ChatTab.PSST).equals("PSST! 3") && ChatLog.label(p, ChatTab.FR).equals("FR"));
        for (int i = 0; i < 30; i++) ChatLog.unread(p);
        check("... 9+, and 0 again after a look", ChatLog.label(p, ChatTab.PSST).equals("PSST! 9+"));
        ChatLog.seen(p);
        check("seen", ChatLog.label(p, ChatTab.PSST).equals("PSST!"));
        ChatLog.keep(Set.of());
        check("who left is forgotten", texts(p, ChatTab.EN).isEmpty());

        List<String> names = List.of("Miri", "Miriam", "Tomo", "SableQuinn", "Éloïse");
        check("a whole name wins from a longer one", ChatTabs.pickName("miri", names) == 0 && ChatTabs.pickName("@Tomo", names) == 2);
        check("the start of a name, when only one fits", ChatTabs.pickName("sab", names) == 3 && ChatTabs.pickName("mir", names) == -1 && ChatTabs.pickName("é", names) == 4);
        check("nobody", ChatTabs.pickName("Bob", names) == -1 && ChatTabs.pickName("@", names) == -1 && ChatTabs.pickName("", names) == -1);

        for (ChatTab t : ChatTab.values()) check("the tab is known by its name: " + t.label, ChatTab.named(t.label) == t && ChatTab.named(t.name()) == t);
        check("in French too, and nonsense isn't one", ChatTab.named("monde") == ChatTab.WORLD && ChatTab.named("île") == ChatTab.ISLAND && ChatTab.named("moon") == null && ChatTab.named(null) == null);

        check("bright after a switch, faint after a message, gone when it's quiet", ChatLine.light(1000, 60_000) == 2 && ChatLine.light(6000, 1000) == 1 && ChatLine.light(6000, 11_000) == 0);

        Random r = new Random(49);
        boolean fits = true, newest = true, order = true;
        for (int k = 0; k < 3000; k++) {
            List<ChatLog.Line> l = new ArrayList<>();
            for (int i = r.nextInt(30); i >= 0; i--) l.add(new ChatLog.Line(r.nextInt(5) == 0 ? null : ChatTab.values()[r.nextInt(7)], r.nextBoolean() ? "" : "Name".repeat(1 + r.nextInt(6)), "word ".repeat(1 + r.nextInt(60))));
            float size = r.nextInt(101) / 100f;
            int high = ChatWindow.height(size) - 146;
            List<ChatWindow.Row> rows = ChatWindow.rows(l, ChatWindow.width(size) - 38, high);
            fits &= rows.stream().mapToInt(x -> x.height() + 3).sum() <= high;
            newest &= !rows.isEmpty() && rows.getLast().line() == l.getLast();
            for (int i = 0; i < rows.size(); i++) order &= rows.get(i).line() == l.get(l.size() - rows.size() + i);
        }
        check("3000 windows of every size: the messages always fit, the newest at the bottom, none left out in between", fits && newest && order);
        check("bigger shows more", ChatWindow.rows(Collections.nCopies(60, new ChatLog.Line(ChatTab.EN, "Tomo", "hi")), ChatWindow.width(1) - 38, ChatWindow.height(1) - 146).size() > 3 * ChatWindow.rows(Collections.nCopies(60, new ChatLog.Line(ChatTab.EN, "Tomo", "hi")), ChatWindow.width(0) - 38, ChatWindow.height(0) - 146).size());

        // every part of the screen that Java switches is in the .ui files, for all seven tabs
        String hud = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/Common/UI/Custom/Pages/SkyIslands/ChatLineHud.ui")), win = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/Common/UI/Custom/Pages/SkyIslands/ChatWindow.ui")), row = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/Common/UI/Custom/Pages/SkyIslands/ChatWindowRow.ui"));
        boolean all = true;
        for (ChatTab t : ChatTab.values()) {
            for (String id : new String[]{"#On", "#Off", "#Bright", "#Faint", "#Tab"}) all &= hud.contains(id + t.id() + " {");
            for (String id : new String[]{"#On", "#Off", "#Key", "#Tab"}) all &= win.contains(id + t.id() + " {");
            all &= row.contains("#Tag" + t.id() + " {");
        }
        check("all the parts are in the .ui files, and no picture in the line on screen", all && !hud.contains(".png"));
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
