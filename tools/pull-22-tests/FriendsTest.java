package com.skyislands.social;

import java.nio.file.Files;
import java.util.List;

/** Pull #33: asking, saying yes or no, and ending it, always on both sides. */
public class FriendsTest {
    static int bad;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) bad++;
    }

    public static void main(String[] args) throws Exception {
        var dir = Files.createTempDirectory("sky-friends");
        SocialStore.load(dir);
        long t = 1_000_000_000L;
        check(Friends.ask("a", "a", t) == Friends.Answer.NO, "nobody is their own friend");
        check(Friends.ask("a", "b", t) == Friends.Answer.ASKED && Friends.asking("b").equals(List.of("a")) && Friends.of("a").isEmpty(), "asking alone makes no friends");
        check(Friends.ask("a", "b", t + 1) == Friends.Answer.WAITING, "asking twice does nothing");
        check(!Friends.accept("a", "b") && !Friends.accept("c", "a"), "nobody can accept what wasn't asked of them");
        Friends.decline("b", "a");
        check(Friends.asking("b").isEmpty() && Friends.ask("a", "b", t + 2) == Friends.Answer.WAITING, "after a no, not again right away");
        check(Friends.ask("a", "b", t + Friends.ASK_AGAIN_MS + 1) == Friends.Answer.ASKED, "later it may be asked again");
        check(Friends.ask("b", "a", t) == Friends.Answer.FRIENDS && Friends.of("a").equals(List.of("b")) && Friends.of("b").equals(List.of("a")) && Friends.asking("b").isEmpty(), "asking back is a yes, for both");
        check(Friends.ask("a", "b", t) == Friends.Answer.ALREADY, "friends already");
        SocialStore.stop();
        SocialStore.load(dir);
        check(Friends.of("a").equals(List.of("b")), "kept after a restart");
        check(Friends.remove("a", "b") && Friends.of("a").isEmpty() && Friends.of("b").isEmpty(), "ending it ends it for both");
        for (int i = 0; i < Friends.MOST; i++) { SocialStore.player("full").friends.add("x" + i); }
        check(Friends.ask("full", "b", t) == Friends.Answer.FULL && Friends.ask("b", "full", t) == Friends.Answer.ASKED && !Friends.accept("full", "b"), "a full list stays at " + Friends.MOST);
        SocialStore.stop();
        System.exit(bad == 0 ? 0 : 1);
    }
}
