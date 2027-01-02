package com.skyislands.portals;

/** Job 103: the goblins' names and words: one at a time, never too often, in both languages. */
public class GoblinTalkTest {
    static int bad;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) bad++;
    }

    public static void main(String[] a) throws Exception {
        boolean found = true, words = true;
        for (GoblinTalk.Who w : GoblinTalk.Who.values()) {
            found &= WorldPortalModels.plan().stream().anyMatch(p -> GoblinTalk.who(p.model) == w);
            words &= w.lines.length == 3 && w.linesFrench.length == 3;
            for (int i = 0; i < 3; i++) words &= w.says(i, false).startsWith(w.english + ": ") && w.says(i, true).startsWith(w.french + " : ") && w.says(i, true).length() < 48;
        }
        check("all seven stand at the portal", found);
        check("three lines each, in both languages, short enough to read", words);
        check("the second trumpet isn't the first", GoblinTalk.who("SkyIslands_Portal_Goblin_Trumpet2") == GoblinTalk.Who.PARP && GoblinTalk.who("SkyIslands_Portal_Goblin_Trumpet") == GoblinTalk.Who.TOOTLE);
        check("who laughs or eats says nothing", GoblinTalk.who("SkyIslands_Portal_Goblin_Eat") == null);
        GoblinTalk t = GoblinTalk.start();
        check("too far away", t.speak(GoblinTalk.Who.HIYA, 8.5, false, 0) == null);
        check("the first words", "Hiya: Hello up there!".equals(t.speak(GoblinTalk.Who.HIYA, 6, false, 1)));
        check("then quiet for 30 seconds, the others too", t.speak(GoblinTalk.Who.CLANK, 2, false, 20) == null && t.speak(GoblinTalk.Who.CLANK, 2, true, 31.5) != null);
        t.shouted(70);
        check("also after go away", t.speak(GoblinTalk.Who.CLANK, 2, false, 90) == null);
        double far = 0;
        for (double s = 0; s < 2.5; s += 0.01) far = Math.max(far, Math.abs(GoblinTalk.cartwheel(s)[0]));
        check("the cartwheel stays within a block and ends where it began", far <= 0.91 && GoblinTalk.cartwheel(2)[0] == 0 && Math.abs(GoblinTalk.cartwheel(1.999)[0]) < 0.01);
        System.out.println(bad == 0 ? "ALL GOOD" : bad + " FAILED");
        if (bad > 0) System.exit(1);
    }
}
