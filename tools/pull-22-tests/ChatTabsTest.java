package com.skyislands.social;

import com.hypixel.hytale.protocol.FormattedMessage;
import com.hypixel.hytale.protocol.packets.interface_.HudComponent;
import com.hypixel.hytale.protocol.packets.interface_.UpdateVisibleHudComponents;

import java.util.*;

/** Pull #49 and #51: the chat: which messages the tabs show, how many fit, the 25 sizes and their two arrows, when it goes see-through, Hytale's own chat box, who a name means. */
public class ChatTabsTest {

    static final String UI = "src/main/resources/Common/UI/Custom/Pages/SkyIslands/";
    static int failures;

    static String read(String f) throws java.io.IOException {
        return java.nio.file.Files.readString(java.nio.file.Path.of(f));
    }

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static List<String> texts(UUID p) {
        return ChatRead.of(p).stream().map(ChatLog.Line::text).toList();
    }

    public static void main(String[] args) throws Exception {
        UUID p = UUID.randomUUID();
        ChatLog.add(p, new ChatLog.Line(ChatTab.FR, "Léa", "salut"));
        ChatLog.add(p, new ChatLog.Line(ChatTab.EN, "Tomo", "hi"));
        ChatLog.add(p, new ChatLog.Line(ChatTab.PSST, "Kael", "secret"));
        ChatLog.add(p, new ChatLog.Line(ChatTab.WORLD, "Arseno", "event"));
        ChatLog.add(p, new ChatLog.Line(null, "", "Speed Multiplier: 0.7"));
        List<String> everything = List.of("salut", "hi", "secret", "event", "Speed Multiplier: 0.7");
        check("all tabs on: every message, in order", texts(p).equals(everything));
        ChatRead.turn(p, ChatTab.PSST, false);
        ChatRead.turn(p, ChatTab.WORLD, false);
        ChatRead.turn(p, ChatTab.WORLD, false);   // the game may send one press twice
        check("PSST! off: gone. WORLD can't be turned off, the others and the server's own message stay", texts(p).equals(List.of("salut", "hi", "event", "Speed Multiplier: 0.7")) && ChatRead.reads(p, ChatTab.WORLD) && ChatRead.reads(p, ChatTab.PARTY));
        ChatChannels.set(p, Lang.FR, false);
        check("FR off too", texts(p).equals(List.of("hi", "event", "Speed Multiplier: 0.7")));
        for (ChatTab t : ChatTab.values()) if (t != ChatTab.FR && t != ChatTab.EN) ChatRead.turn(p, t, true);
        ChatChannels.set(p, Lang.FR, true);
        check("on again: nothing was lost", texts(p).equals(everything));
        check("nobody else sees them", texts(UUID.randomUUID()).isEmpty());
        for (int i = 0; i < 500; i++) ChatLog.add(p, new ChatLog.Line(ChatTab.EN, "Tomo", "line " + i));
        check("only the last " + ChatLog.KEEP + " are kept", texts(p).size() == ChatLog.KEEP && texts(p).getLast().equals("line 499"));
        check("PSST! counts what wasn't seen", ChatLog.label(p, ChatTab.PSST).equals("PSST!"));
        for (int i = 0; i < 3; i++) ChatLog.unread(p);
        check("... 3", ChatLog.label(p, ChatTab.PSST).equals("PSST! 3") && ChatLog.label(p, ChatTab.FR).equals("FR"));
        for (int i = 0; i < 30; i++) ChatLog.unread(p);
        check("... 9+, and 0 again after a look", ChatLog.label(p, ChatTab.PSST).equals("PSST! 9+"));
        ChatLog.seen(p);
        check("seen", ChatLog.label(p, ChatTab.PSST).equals("PSST!"));
        ChatLog.keep(Set.of());
        check("who left is forgotten", texts(p).isEmpty());

        List<String> names = List.of("Miri", "Miriam", "Tomo", "SableQuinn", "Éloïse");
        check("a whole name wins from a longer one", ChatTabs.pickName("miri", names) == 0 && ChatTabs.pickName("@Tomo", names) == 2);
        check("the start of a name, when only one fits", ChatTabs.pickName("sab", names) == 3 && ChatTabs.pickName("mir", names) == -1 && ChatTabs.pickName("é", names) == 4);
        check("nobody", ChatTabs.pickName("Bob", names) == -1 && ChatTabs.pickName("@", names) == -1 && ChatTabs.pickName("", names) == -1);

        for (ChatTab t : ChatTab.values()) check("the tab is known by its name: " + t.label, ChatTab.named(t.label) == t && ChatTab.named(t.name()) == t);
        check("in French too, and nonsense isn't one", ChatTab.named("monde") == ChatTab.WORLD && ChatTab.named("île") == ChatTab.ISLAND && ChatTab.named("moon") == null && ChatTab.named(null) == null);

        check("auto-hide: full for 6 seconds after a message, a fade of 6, then gone", ChatLine.fade(false, 0) == 0 && ChatLine.fade(false, 5_999) == 0 && ChatLine.fade(false, 6_000) == 1 && ChatLine.fade(false, 11_999) == 49 && ChatLine.fade(false, 12_000) == ChatLine.GONE && ChatLine.fade(false, 9_999_999) == ChatLine.GONE);
        boolean smooth = true;
        for (long ms = 0, step = 0; ms <= 12_000; ms++) {   // a look at each next step misses none
            int at = ChatLine.fade(false, ms);
            smooth &= at == step || at == step + 1;
            step = at;
            if (at < ChatLine.GONE) smooth &= ChatLine.fade(false, ms + ChatLine.nextStep(false, ms)) == at + 1;
        }
        check("the fade goes by 2% and misses no step", smooth && ChatLine.nextStep(false, 12_000) == -1 && ChatLine.nextStep(true, 9_000) == -1);
        check("auto-hide off: always full; on for a player who never touched it, also from before", ChatLine.fade(true, 9_999_999) == 0 && !new SocialStore.PlayerData().chatFull && !SocialStore.GSON.fromJson("{\"chatFades\":false,\"chatSize\":40}", SocialStore.PlayerData.class).chatFull);
        UUID q = UUID.randomUUID();
        check("just joined: full", ChatTabs.quiet(q) < 1000);

        // Sam, Dec 27: "Make sure the other chat isnt still behind! only one chat, this one"
        HudComponent[] parts = HudComponent.values();
        UpdateVisibleHudComponents u = new UpdateVisibleHudComponents(parts.clone());
        ChatLine.withoutChat(u, ChatMode.OURS);
        check("Hytale's chat box is taken out of what the game is told to show, and nothing else", u.visibleComponents.length == parts.length - 1 && !Arrays.asList(u.visibleComponents).contains(HudComponent.Chat));
        ChatLine.withoutChat(u, ChatMode.OURS);
        UpdateVisibleHudComponents none = new UpdateVisibleHudComponents();
        ChatLine.withoutChat(none, ChatMode.OURS);
        check("twice, or with nothing to show: fine", u.visibleComponents.length == parts.length - 1 && none.visibleComponents == null);
        for (ChatMode m : new ChatMode[]{ChatMode.HYTALE, ChatMode.NORMAL}) {
            UpdateVisibleHudComponents v = new UpdateVisibleHudComponents(parts.clone());
            ChatLine.withoutChat(v, m);
            check("only " + m + " shows it", Arrays.asList(v.visibleComponents).contains(HudComponent.Chat));
        }
        check("everybody starts with ours; a wrong word in the file is ours too", ChatMode.now() == ChatMode.OURS && ChatMode.named("nonsense") == null && ChatMode.named("Hytale") == ChatMode.HYTALE && ChatMode.named("nôtre") == ChatMode.OURS);
        // every way the server can put it back goes through that one message: joining, another world, another game mode, death, a film. Look in Hytale's own HudManager.
        String line = read("src/main/java/com/skyislands/social/ChatLine.java");
        check("the filter stands on every message that goes out, for everybody, from the start of the server", line.contains("PacketAdapters.registerOutbound(screen)") && line.contains("withoutChat(packet, ChatMode.now())"));

        // the two arrows, at all 25 sizes, to the half pixel
        boolean top = true, right = true, inside = true;
        Set<String> sizes = new HashSet<>();
        for (int w = 0; w < 5; w++) for (int h = 0; h < 5; h++) {
            int fw = ChatSize.WIDE[w], fh = ChatSize.HIGH[h];
            int[] up = ChatSize.up(w), side = ChatSize.side(w, h);
            // middle of the key = middle of the arrow; middle of the line it stands on
            top &= up[0] + ChatSize.KEY / 2.0 == ChatSize.LEFT + fw / 2.0 && up[1] + ChatSize.KEY / 2.0 == ChatSize.TOP + ChatSize.LINE / 2.0;
            right &= side[0] + ChatSize.KEY / 2.0 == ChatSize.LEFT + fw - ChatSize.LINE / 2.0 && side[1] + ChatSize.KEY / 2.0 == ChatSize.TOP + fh / 2.0;
            inside &= up[0] >= 0 && up[1] >= 0 && side[0] + ChatSize.KEY <= ChatSize.width(w) && side[1] + ChatSize.KEY <= ChatSize.height(h) && ChatSize.rowsHigh(h) >= 58 && ChatSize.rowsWide(w) > 350;
            sizes.add(fw + "x" + fh);
        }
        check("25 sizes: the up-down arrow is exactly in the middle of the top line", top && sizes.size() == 25);
        check("25 sizes: the left-right arrow is exactly in the middle of the right line", right);
        check("25 sizes: both arrows and at least two messages fit", inside);
        int at = 0;
        StringBuilder walk = new StringBuilder();
        for (int i = 0; i < 6; i++) walk.append(at = ChatSize.next(at));
        check("one click is one step, after 5 back to 1", walk.toString().equals("123401") && ChatSize.step(null, 2) == 2 && ChatSize.step(9, 2) == 4 && ChatSize.step(-3, 2) == 0);

        Random r = new Random(49);
        boolean fits = true, newest = true, order = true;
        for (int k = 0; k < 3000; k++) {
            List<ChatLog.Line> l = new ArrayList<>();
            for (int i = r.nextInt(30); i >= 0; i--) l.add(new ChatLog.Line(r.nextInt(5) == 0 ? null : ChatTab.values()[r.nextInt(7)], r.nextBoolean() ? "" : "Name".repeat(1 + r.nextInt(6)), "word ".repeat(1 + r.nextInt(60))));
            int high = ChatSize.rowsHigh(r.nextInt(5)), wide = ChatSize.rowsWide(r.nextInt(5));
            List<ChatRows.Row> rows = ChatRows.fitting(l, wide, high, ChatRows.FONTS[r.nextInt(3)]);
            fits &= rows.stream().mapToInt(x -> x.height() + 3).sum() <= high;
            newest &= !rows.isEmpty() && rows.getLast().line() == l.getLast();
            for (int i = 0; i < rows.size(); i++) order &= rows.get(i).line() == l.get(l.size() - rows.size() + i);
        }
        check("3000 chats of every size: the messages always fit, the newest at the bottom, none left out in between", fits && newest && order);
        List<ChatLog.Line> many = Collections.nCopies(60, new ChatLog.Line(ChatTab.EN, "Tomo", "hi"));
        int[] shown = new int[5];
        for (int h = 0; h < 5; h++) shown[h] = ChatRows.fitting(many, ChatSize.rowsWide(2), ChatSize.rowsHigh(h), 15).size();
        System.out.println("     messages of one line on the screen, height 1 to 5: " + Arrays.toString(shown));
        check("each height shows more than the one before", shown[0] >= 2 && shown[1] > shown[0] && shown[2] > shown[1] && shown[3] > shown[2] && shown[4] > shown[3]);

        FormattedMessage a = new FormattedMessage(), b = new FormattedMessage();
        b.color = "#ff8800";
        a.children = new FormattedMessage[]{new FormattedMessage(), b};
        check("a message of the server keeps its color, a strange one is left out", "#ff8800".equals(ChatTabs.color(a, 0)) && ChatTabs.color(new FormattedMessage(), 0) == null && ChatTabs.color(null, 0) == null);
        b.color = "red";
        check("... only colors the menus know", ChatTabs.color(a, 0) == null);

        // every part that Java switches is in the .ui files, for all seven tabs, and nothing on the screen is a picture
        String hud = read(UI + "ChatHud.ui"), faint = read(UI + "ChatHudFade49.ui"), win = read(UI + "ChatWindow.ui"), page = read(UI + "ChatSettingsPage.ui");
        List<String> missing = new ArrayList<>();
        for (ChatTab t : ChatTab.values()) {
            for (String id : new String[]{"On%sTab", "Off%sTab", "OnGem%s", "OffGem%s", "OnText%s", "OffText%s", "Tab%s"}) for (String f : new String[]{hud, faint, win, page}) if (!f.contains("#" + id.formatted(t.id()) + " {")) missing.add(id.formatted(t.id()));
            for (String f : new String[]{hud, faint, win}) if (!f.contains("#Gem" + t.id() + " {")) missing.add("Gem" + t.id());
            for (String id : new String[]{"On", "Off", "Say", "SayNow", "SayBox"}) if (!win.contains("#" + id + t.id() + " {")) missing.add(id + t.id());
            for (int font : ChatRows.FONTS) for (String f : new String[]{"", "Fade1", "Fade25", "Fade49"}) if (!read(UI + "ChatRow" + font + f + ".ui").contains("#Tag" + t.id() + " {")) missing.add("Tag" + t.id() + font + f);
        }
        for (String id : new String[]{"Chat", "High", "Wide", "Rows", "TalkText", "Dark1", "Dark10"}) for (String f : new String[]{hud, faint, win}) if (!f.contains("#" + id + " {")) missing.add(id);
        check("all the parts are in the .ui files " + missing, missing.isEmpty());
        check("no picture and no key in the chat on the screen", !hud.contains(".png") && !faint.contains(".png") && !hud.contains("Button"));
        boolean tenth = faint.lines().count() == hud.lines().count();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("#[0-9A-F]{6}(\\(([0-9.]+)\\))?").matcher(faint);
        while (m.find()) tenth &= m.group(2) != null && Double.parseDouble(m.group(2)) <= 0.021;
        check("the fade means all of it: every color at a fiftieth or less at the end, the same parts", tenth && !faint.contains("$S.@Gold") && !faint.contains("$S.@Name"));
        // Pull #54: closed and open, the last message stands on the same spot
        List<ChatLog.Line> forty = new ArrayList<>();
        for (int i = 0; i < 40; i++) forty.add(new ChatLog.Line(ChatTab.EN, "Sam", "Message " + i));
        boolean bottom = true;
        for (int high = 0; high < 5; high++) for (int font : ChatRows.FONTS) {
            int used = 0;
            for (ChatRows.Row one : ChatRows.fitting(forty, ChatSize.rowsWide(2), ChatSize.rowsHigh(high), font)) used += one.top() + one.height() + 3;
            bottom &= used == ChatSize.rowsHigh(high);
        }
        check("the last message is at the very bottom, in every size", bottom);
        // Pull #55: the older one that only fits in part shows too
        List<ChatRows.Row> part = ChatRows.fitting(forty, ChatSize.rowsWide(2), ChatSize.rowsHigh(1), 15);
        check("the sixth message shows its words above the five whole ones", part.size() == 6 && part.getFirst().said().equals("Message 34") && part.getFirst().start() && part.getFirst().shift() == -6);
        check("a few messages start at the top", ChatRows.fitting(forty.subList(0, 2), ChatSize.rowsWide(2), ChatSize.rowsHigh(1), 15).getFirst().top() == 0);
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
