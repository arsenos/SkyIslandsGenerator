package com.skyislands.social;

import java.nio.file.*;
import java.util.*;

/** Pull #46: the English and French chat keys of My settings: a press counts once, however often the game sends it. */
public class ChatKeysTest {

    static int failures;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static String state(UUID p) {
        return (ChatChannels.hears(p, "en") ? "EN " : "") + (ChatChannels.hears(p, "fr") ? "FR" : "");
    }

    static UUID start(boolean en, boolean fr) {
        UUID p = UUID.randomUUID();
        if (!en) ChatChannels.set(p, "en", false);
        if (!fr) ChatChannels.set(p, "fr", false);
        return p;
    }

    public static void main(String[] args) throws Exception {
        Path f = Files.createTempDirectory("chat").resolve("chat-channels.json");
        ChatChannels.load(f);

        UUID old = start(true, false);   // the way it was: "the other way", sent twice
        for (int i = 0; i < 2; i++) ChatChannels.set(old, "fr", !ChatChannels.hears(old, "fr"));
        check("the old way: French on, sent twice, is off again (Sam's bug)", !ChatChannels.hears(old, "fr"));

        boolean[][] starts = {{true, true}, {true, false}, {false, true}};
        for (boolean[] s : starts) for (String chat : new String[]{"en", "fr"}) for (String want : new String[]{"on", "off"}) {
            Set<String> ends = new TreeSet<>();
            for (int times = 1; times <= 4; times++) {
                UUID p = start(s[0], s[1]);
                for (int i = 0; i < times; i++) ChatChannels.press(p, "chat-" + chat + "-" + want);
                ends.add(state(p));
                if (ChatChannels.hears(p, chat) != want.equals("on")) ends.add("wrong");
            }
            check("from " + (s[0] ? "EN " : "") + (s[1] ? "FR" : "") + ": " + chat + " " + want + ", 1 to 4 times -> " + ends, ends.size() == 1 && !ends.contains(""));
        }

        UUID p = start(true, false);
        check("both on: one press from either side", "".equals(ChatChannels.press(p, "chat-fr-on")) && state(p).equals("EN FR"));
        check("the last one off brings the other back, and says so once", "".equals(ChatChannels.press(p, "chat-fr-off")) && ChatChannels.press(p, "chat-en-off").contains("French one is back on") && state(p).equals("FR") && "".equals(ChatChannels.press(p, "chat-en-off")));
        check("other keys are not for the chats", ChatChannels.press(p, "chat-en") == null && ChatChannels.press(p, "music-on") == null && ChatChannels.press(p, "chat-de-on") == null);

        Random r = new Random(46);
        boolean never = true, obeys = true;
        long from = System.nanoTime();
        for (int i = 0; i < 20_000; i++) {
            String chat = r.nextBoolean() ? "en" : "fr";
            boolean on = r.nextBoolean();
            for (int k = r.nextInt(3); k >= 0; k--) ChatChannels.press(p, "chat-" + chat + "-" + (on ? "on" : "off"));
            never &= !state(p).isBlank();
            obeys &= ChatChannels.hears(p, chat) == on;
        }
        System.out.println("     20,000 presses, saved each time: " + (System.nanoTime() - from) / 20_000 / 1000 + " microseconds each");
        check("20,000 random presses: the key pressed always wins", obeys);
        check("20,000 random presses: never both off", never);
        ChatChannels.press(p, "chat-en-on");
        ChatChannels.press(p, "chat-fr-off");
        ChatChannels.load(f);
        check("still so after a restart", state(p).equals("EN "));

        String page = Files.readString(Path.of("src/main/java/com/skyislands/social/MySettingsPage.java"));
        String build = page.substring(page.indexOf("public void build("), page.indexOf("/** Which keys show."));
        check("the page binds its keys in build, and nowhere else", build.contains("bind(events, keys[i]") && !page.replace(build, "").contains("bind(events,") && !page.contains("sendUpdate(cmd, events"));
        String ui = Files.readString(Path.of("src/main/resources/Common/UI/Custom/Pages/SkyIslands/MySettingsPage.ui"));
        boolean all = true;
        for (String id : new String[]{"#ChatEn", "#ChatEnOff", "#ChatFr", "#ChatFrOff"}) all &= ui.contains(id + " {") && build.contains("\"" + id + "\", \"chat-" + (id.contains("En") ? "en" : "fr") + (id.endsWith("Off") ? "-on\"" : "-off\""));
        check("the green keys turn off, the gray ones turn on", all);
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
