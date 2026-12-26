package com.skyislands.prompts;

import com.skyislands.prompts.PromptPlan.*;

import java.nio.file.*;
import java.util.*;

/** Pull #45: the key hints: which lines show when, and that the screen file, the pictures and our own keys agree with them. */
public class PromptsTest {

    static int failures;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static Doing d(String is) {
        return new Doing(is.contains("glider"), is.contains("riding"), is.contains("person"), is.contains("water"), is.contains("list"), is.contains("weapon"), is.contains("admin"), !is.contains("new"));
    }

    static void shows(String is, Hint... want) {
        List<Hint> got = PromptPlan.of(d(is));
        check((is.isEmpty() ? "walking around" : is) + ": " + got, got.equals(List.of(want)));
    }

    public static void main(String[] args) throws Exception {
        shows("", Hint.MENU, Hint.INVENTORY, Hint.MAP, Hint.CHAT);
        shows("new", Hint.MAKE, Hint.INVENTORY, Hint.MAP, Hint.CHAT);
        shows("glider admin person", Hint.GLIDER);
        shows("riding", Hint.STEP_OFF, Hint.MENU, Hint.MAP);
        shows("person", Hint.CARD, Hint.MENU, Hint.INVENTORY, Hint.CHAT);
        shows("water", Hint.SWIM, Hint.MENU, Hint.MAP);
        shows("admin", Hint.TESTS, Hint.MENU, Hint.INVENTORY, Hint.MAP, Hint.CHAT);
        shows("list", Hint.MENU, Hint.CHAT);
        shows("list person", Hint.CARD, Hint.MENU, Hint.CHAT);
        shows("list water", Hint.SWIM, Hint.MENU);
        boolean order = true, five = true, twice = true, menu = true;
        for (int i = 0; i < 256; i++) {
            Doing x = new Doing((i & 1) > 0, (i & 2) > 0, (i & 4) > 0, (i & 8) > 0, (i & 16) > 0, (i & 32) > 0, (i & 64) > 0, (i & 128) > 0);
            List<Hint> l = PromptPlan.of(x);
            for (int k = 1; k < l.size(); k++) order &= l.get(k - 1).ordinal() < l.get(k).ordinal();
            five &= !l.isEmpty() && l.size() <= 5 && l.size() * 36 <= 260;
            twice &= !x.gameList() || !l.contains(Hint.INVENTORY) && !l.contains(Hint.MAP);
            menu &= x.glider() || l.contains(Hint.MENU) != l.contains(Hint.MAKE);
        }
        check("every situation: in the order of the file", order);
        check("every situation: 1 to 5 lines, and they fit", five);
        check("the game's own lines are never there twice", twice);
        check("the menu key always shows, except in a fall", menu);
        check("the column moves out of the way", PromptPlan.bottom(d("")) == PromptPlan.LOW && PromptPlan.bottom(d("weapon")) == PromptPlan.ABOVE_WEAPON && PromptPlan.bottom(d("list weapon")) == PromptPlan.ABOVE_LIST);

        Steady<String> s = new Steady<>();
        check("a glance doesn't change it, staying does", s.see("a").equals("a") && s.see("b").equals("a") && s.see("a").equals("a") && s.see("b").equals("a") && s.see("b").equals("b"));

        Path pages = Path.of("src/main/resources/Common/UI/Custom/Pages/SkyIslands");
        String ui = Files.readString(pages.resolve("ActionPromptsHud.ui"));
        int at = -1;
        boolean rows = true;
        for (Hint h : Hint.values()) {
            int row = ui.indexOf("Group #Row" + h.row + " {");
            rows &= row > at && ui.contains("Label #Text" + h.row + " {") && ui.contains("Text: \"" + h.english + "\"");
            at = row;
        }
        check("every hint has its row, its words, in the same order", rows);
        check("every row starts hidden", ui.split("Visible: false;", -1).length - 1 == Hint.values().length);
        boolean pictures = true;
        for (String t : ui.split("Background: \"")) if (t.startsWith("Prompt")) pictures &= Files.exists(pages.resolve(t.substring(0, t.indexOf(".png")) + "@2x.png"));
        check("every picture is there", pictures);
        check("I and F10 are our own keys", ui.contains("Label #KeyMenu { Anchor: (Right: 0, Top: 0, Width: 28, Height: 27); Text: \"I\"") && Files.readString(Path.of("src/main/resources/Server/InputActions/SkyIslands_Island_Menu.json")).contains("\"Keycode\": \"I\"")
                && ui.contains("Text: \"F10\"") && Files.readString(Path.of("src/main/resources/Server/InputActions/SkyIslands_Testing_Checklist.json")).contains("\"Keycode\": \"F10\""));
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
