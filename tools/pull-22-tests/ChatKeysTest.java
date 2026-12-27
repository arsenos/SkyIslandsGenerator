package com.skyislands.social;

import java.nio.file.*;
import java.util.*;

/** Pull #46: the English and French chats: a press counts once, however often the game sends it. Pull #51: the keys of the chat and of Chat settings. */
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

        // Pull #51: the tabs of the chat and of Chat settings, and the two switches there
        for (String file : new String[]{"ChatWindow", "ChatSettingsPage"}) {
            String page = Files.readString(Path.of("src/main/java/com/skyislands/social/" + file + ".java"));
            String build = page.substring(page.indexOf("public void build("), page.indexOf("private void fill("));
            check(file + " binds its keys in build, and nowhere else", build.contains("bind(events, ") == file.equals("ChatSettingsPage") && !page.contains("sendUpdate(cmd, events") && page.indexOf("events, ", page.indexOf("private void fill(")) < 0);
            check(file + ": the tabs that are on turn off, the others turn on", build.contains("\"#Off\" + t.id(), \"on-\" + t.name()") && build.contains("\"#On\" + t.id(), \"off-\" + t.name()"));
        }
        String set = Files.readString(Path.of("src/main/java/com/skyislands/social/ChatSettingsPage.java"));
        check("the green keys turn off, the gray ones turn on", set.contains("\"#AutoHideOn\", \"hide-off\", \"#AutoHideOff\", \"hide-on\", \"#SoundOn\", \"sound-off\", \"#SoundOff\", \"sound-on\""));
        String keys = Files.readString(Path.of("src/main/java/com/skyislands/social/ChatKeys.java"));
        Path in = Path.of("src/main/resources/Server/InputActions");
        check("T and the key left of Enter open the chat, and Enter once it is free; right Alt is gone", Files.readString(in.resolve("SkyIslands_Chat_Enter.json")).contains("\"Return\"") && keys.contains("{WRITE, ENTER, MOUSE}") && keys.contains("\"SkyIslands_Chat_Write\"") && Files.readString(in.resolve("SkyIslands_Chat_Write.json")).contains("\"T\"") && Files.readString(in.resolve("SkyIslands_Chat_Mouse.json")).contains("\"Backslash\"") && !Files.exists(in.resolve("SkyIslands_Chat.json")));
        // Pull #52: a line from Hytale's box is stopped before anything else sends it, and the guide opens every time
        String filter = Files.readString(Path.of("src/main/java/com/skyislands/moderation/ChatFilter.java")), win = Files.readString(Path.of("src/main/java/com/skyislands/social/ChatWindow.java"));
        int at = filter.indexOf("ChatWindow.wrongBox(player, text)");
        check("a line from the old box is stopped, after the mute and before the spam check", at > filter.indexOf("// 1. muted") && at < filter.indexOf("// 2. spam"));
        check("the guide opens over our chat, with their words kept", win.contains("OpenPages.showOver(ref.getStore(), ref, new ChatKeyPage(player), w)") && win.contains("KEPT.put(player.getUuid(), line)"));
        check("commands from our window never count as the old box", win.contains("OpenPages.run(player, player, this, line.substring(1))"));
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
