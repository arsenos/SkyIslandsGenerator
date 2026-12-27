import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/**
 * Pull #51: writes everything of the chat that repeats: ChatHud.ui (always on the screen, no clicks) and its see-through copies ChatHudFade1.ui to 19 (95% to 5%), ChatWindow.ui (the same with keys, a box to write in and a
 * scroll bar), ChatRow13/15/18.ui (one message, in the three text sizes), the tabs inside ChatSettingsPage.ui, and the pictures of the gear and the two arrows.
 * Both files come from the same lines here, so the chat looks the same open and closed. Run it again after a change, never edit those .ui files by hand.
 *
 * java -cp [classes of tools/clockwork] ChatArt      (from the repo's folder)
 */
public class ChatArt {

    static final Path OUT = Path.of("src/main/resources/Common/UI/Custom/Pages/SkyIslands");
    /** Name, word on the tab, its color, a lighter one, a darker one. */
    static final String[][] TABS = {{"Fr", "FR", "#3F7BFF", "#8FC7FF", "#23489E"}, {"En", "EN", "#E8A92F", "#FFE39A", "#8A5312"}, {"Party", "PARTY", "#2FB6C4", "#9CF1F3", "#146B78"},
            {"Island", "ISLAND", "#3DAA5A", "#A8F59A", "#1C6A35"}, {"Psst", "PSST!", "#9B6BFF", "#D3B4FF", "#4B2A9E"}, {"World", "WORLD", "#E07B3A", "#FFC79A", "#8A3F12"},
            {"Admin", "ADMIN", "#C4703A", "#F0A878", "#6E3A1E"}};
    /** A crystal, 9 x 9: light, its color, dark. */
    static final String[] GEM = {"....a....", "...aab...", "..aabbb..", ".aabbbbb.", "aabbbbbbb", ".bbbbbcc.", "..bbbcc..", "...bcc...", "....c...."};

    static final String HEAD = "// Written by tools/clockwork/ChatArt.java (Pull #51): change it there, not here.\n";
    static final StringBuilder o = new StringBuilder();

    static void l(int in, String s) {
        o.append("  ".repeat(in)).append(s).append('\n');
    }

    static void file(String name) throws IOException {
        Files.writeString(OUT.resolve(name), o.toString());
        o.setLength(0);
    }

    /** Rectangles of plain color for a small picture: runs of the same color, joined downwards. */
    static List<String> rects(int w, int h, java.util.function.IntBinaryOperator color, java.util.function.IntFunction<String> name, int x0, int y0, int k) {
        List<String> out = new ArrayList<>();
        boolean[][] done = new boolean[h][w];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int c = color.applyAsInt(x, y);
            if (done[y][x] || c < 0) continue;
            int rw = 1, rh = 1;
            while (x + rw < w && !done[y][x + rw] && color.applyAsInt(x + rw, y) == c) rw++;
            grow:
            while (y + rh < h) {
                for (int i = 0; i < rw; i++) if (done[y + rh][x + i] || color.applyAsInt(x + i, y + rh) != c) break grow;
                rh++;
            }
            for (int j = 0; j < rh; j++) for (int i = 0; i < rw; i++) done[y + j][x + i] = true;
            out.add("Group { Anchor: (Left: " + (x0 + x * k) + ", Top: " + (y0 + y * k) + ", Width: " + rw * k + ", Height: " + rh * k + "); Background: " + name.apply(c) + "; }");
        }
        return out;
    }

    /** A 9 x 9 box with the crystal of a tab, or a gray one. */
    static String gem(String id, String anchor, String[] tab) {
        String[] c = tab == null ? new String[]{"#5D5A94", "#3F3A6E", "#26224C"} : new String[]{tab[3], tab[2], tab[4]};
        return "Group" + (id.isEmpty() ? "" : " #" + id) + " { Anchor: (" + anchor + ", Width: 9, Height: 9); "
                + String.join(" ", rects(9, 9, (x, y) -> GEM[y].charAt(x) == '.' ? -1 : GEM[y].charAt(x) - 'a', i -> c[i], 0, 0, 1)) + " }";
    }

    /** The four lines around a box, not a full box under it: in the faint copy one color would show through the other. */
    static String edge(String color, int t) {
        return "Group { Anchor: (Left: 0, Right: 0, Top: 0, Height: " + t + "); Background: " + color + "; } Group { Anchor: (Left: 0, Right: 0, Bottom: 0, Height: " + t + "); Background: " + color
                + "; } Group { Anchor: (Left: 0, Width: " + t + ", Top: " + t + ", Bottom: " + t + "); Background: " + color + "; } Group { Anchor: (Right: 0, Width: " + t + ", Top: " + t + ", Bottom: " + t + "); Background: " + color + "; }";
    }

    /** The small arrow that points down, 11 x 6. */
    static String down(String anchor, String color) {
        StringBuilder s = new StringBuilder("Group { Anchor: (" + anchor + ", Width: 11, Height: 6);");
        for (int i = 0; i < 6; i++) s.append(" Group { Anchor: (Left: ").append(i).append(", Top: ").append(i).append(", Width: ").append(11 - 2 * i).append(", Height: 1); Background: ").append(color).append("; }");
        return s.append(" }").toString();
    }

    /** One tab, 34 high: lit (cream border, its color along the bottom) and gray. {@code keys}: both can be clicked. */
    static void tab(int in, String[] t, boolean keys) {
        String id = t[0];
        l(in, "Group #Tab" + id + " {");
        l(in + 1, "FlexWeight: 1;");
        l(in + 1, "Group #Off" + id + "Tab {");
        l(in + 2, "Anchor: (Left: 0, Right: 5, Top: 0, Height: 34);");
        l(in + 2, edge("#3F3A6E", 2));
        l(in + 2, "Group { Anchor: (Full: 2); Background: #191642; }");
        l(in + 2, gem("OffGem" + id, "Left: 9, Top: 12", null));
        l(in + 2, "Label #OffText" + id + " { Anchor: (Left: 18, Right: 3, Top: 0, Height: 32); Text: \"" + t[1] + "\"; Style: (...@TabText, TextColor: #8782B8); }");
        if (keys) l(in + 2, "Button #Off" + id + " { Anchor: (Full: 0); Style: @OffKey; }");
        l(in + 1, "}");
        l(in + 1, "Group #On" + id + "Tab {");
        l(in + 2, "Anchor: (Left: 0, Right: 5, Top: 0, Height: 34);");
        l(in + 2, "Visible: false;");
        l(in + 2, edge("$S.@GoldLight", 2));
        l(in + 2, "Group { Anchor: (Left: 2, Right: 2, Top: 2, Bottom: 7); Background: #33258A; }");
        l(in + 2, "Group { Anchor: (Left: 2, Right: 2, Bottom: 2, Height: 5); Background: " + t[2] + "; }");
        l(in + 2, gem("OnGem" + id, "Left: 9, Top: 11", t));
        l(in + 2, "Label #OnText" + id + " { Anchor: (Left: 18, Right: 3, Top: 0, Height: 29); Text: \"" + t[1] + "\"; Style: (...@TabText, TextColor: #FFFFFF); }");
        if (keys) l(in + 2, "Button #On" + id + " { Anchor: (Full: 0); Style: @OnKey; }");
        l(in + 1, "}");
        l(in, "}");
    }

    static void styles(boolean keys) {
        l(0, "@TabText = LabelStyle(FontName: \"Secondary\", FontSize: 13, RenderBold: true, HorizontalAlignment: Center, VerticalAlignment: Center, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 7);");
        if (!keys) return;
        l(0, "@OffKey = ButtonStyle(Hovered: (Background: #8E8ACB(0.25)), Pressed: (Background: #04051A(0.35)), Sounds: $C.@ButtonSounds);");
        l(0, "@OnKey = ButtonStyle(Hovered: (Background: #F6E3A8(0.18)), Pressed: (Background: #04051A(0.35)), Sounds: $C.@ButtonSounds);");
        l(0, "@SayText = LabelStyle(FontName: \"Secondary\", FontSize: 13, RenderBold: true, HorizontalAlignment: Center, VerticalAlignment: Center, TextColor: #FFF3D0, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 7);");
        l(0, "@SayKey = TextButtonStyle(Default: (Background: #33258A, LabelStyle: @SayText), Hovered: (Background: #5A2FC8, LabelStyle: @SayText), Pressed: (Background: #04051A, LabelStyle: @SayText), Sounds: $C.@ButtonSounds);");
    }

    /** One key for each chat to talk in; the one of now is gold. */
    static void say(int in) {
        for (String[] t : TABS) {
            l(in, "Group #SayBox" + t[0] + " {");
            l(in + 1, "FlexWeight: 1;");
            l(in + 1, "TextButton #Say" + t[0] + " { Anchor: (Left: 2, Right: 2, Top: 0, Height: 26); Text: \"" + t[1] + "\"; Style: @SayKey; }");
            l(in + 1, "Group #SayNow" + t[0] + " { Anchor: (Left: 2, Right: 2, Top: 0, Height: 26); Background: #E8A92F; Visible: false; Label #SayNowText" + t[0] + " { Anchor: (Full: 0); Text: \"" + t[1] + "\"; Style: (...@SayText, TextColor: #12133C); } }");
            l(in, "}");
        }
    }

    // ---------------------------------------------------------------- the gear
    static final ClockworkArt.Gear SMALL = new ClockworkArt.Gear(25, 8, 12.2, 8.9, 5.5, 3, 0, 0), BIG = new ClockworkArt.Gear(33, 8, 16.0, 11.8, 7.3, 4, 0, 0);

    /** The gear with the settings symbol in the middle, on 36 x 36: lit = bigger, brighter, with a glow. */
    static ClockworkArt.Pix gear(boolean lit, double turn) {
        ClockworkArt.Pix p = new ClockworkArt.Pix(36, 36);
        ClockworkArt.Gear g = lit ? BIG : SMALL;
        int at = (36 - g.size()) / 2, c0 = at + g.size() / 2;
        int[] metal = lit ? new int[]{0xFFF3D0, 0xFFD064, 0xC98A2B} : ClockworkArt.M_GOLD;
        p.put(ClockworkArt.gear(g, turn, metal, null), at, at);
        double r = lit ? 7.6 : 5.8;
        for (int y = -9; y <= 9; y++) for (int x = -9; x <= 9; x++) {
            double d = Math.hypot(x, y);
            if (d <= r) p.set(c0 + x, c0 + y, d > r - 1.1 ? ClockworkArt.GOLD_DARK : lit ? 0x19A3AF : 0x0A4F5C);
        }
        int w = lit ? 4 : 3, step = lit ? 3 : 2;   // three lines, a knob on each
        int[] knob = lit ? new int[]{-2, 1, -1} : new int[]{-1, 1, -1};
        for (int i = -1; i <= 1; i++) {
            for (int x = -w; x <= w; x++) p.set(c0 + x, c0 + i * step, lit ? 0xFFFFFF : ClockworkArt.TEAL);
            for (int k = 0; k < 2; k++) p.set(c0 + knob[i + 1] + k, c0 + i * step, 0xFFE39A);
            if (lit) for (int k = 0; k < 2; k++) p.set(c0 + knob[i + 1] + k, c0 + i * step - 1, 0xFFE39A);
        }
        if (lit) {
            ClockworkArt.Pix glow = new ClockworkArt.Pix(36, 36);
            for (int y = 0; y < 36; y++) for (int x = 0; x < 36; x++) {
                double d = Math.hypot(x - c0, y - c0);
                if (!p.on(x, y) && d < 18) glow.soft(x, y, 0xFFE39A, (int) (150 * Math.min(1, (18 - d) / 5)));
            }
            glow.put(p, 0, 0);
            return glow;
        }
        return p;
    }

    /** The up-down or left-right arrows, 11 x 11 screen pixels in the middle of 25 x 25. state: 0, 1 pointed at, 2 pressed. */
    static final String[] ARROWS = {"ggggggggggg", "gtttttttttg", "gttttwttttg", "gtttwwwtttg", "gttwwwwwttg", "gttttwttttg", "gttwwwwwttg", "gtttwwwtttg", "gttttwttttg", "gtttttttttg", "ggggggggggg"};

    static int arrow(boolean across, int state, int x, int y) {
        char c = across ? ARROWS[x].charAt(y) : ARROWS[y].charAt(x);
        return c == 'g' ? state == 1 ? 0xFFF3D0 : 0xD9A441 : c == 'w' ? 0xFFFFFF : state == 1 ? 0x19A3AF : state == 2 ? 0x06363E : 0x0A4F5C;
    }

    static void pictures() throws IOException {
        ClockworkArt.out = OUT;
        ClockworkArt.save(gear(false, 0), "ChatGear@2x", 4);
        ClockworkArt.save(gear(true, Math.PI / 16), "ChatGearLit@2x", 4);
        ClockworkArt.Pix turn = new ClockworkArt.Pix(144, 72);
        for (int i = 0; i < 8; i++) turn.put(gear(true, Math.PI / 4 * i / 8), i % 4 * 36, i / 4 * 36);
        ClockworkArt.save(turn, "ChatGearTurn@2x", 4);
        String[] st = {"", "Hovered", "Pressed"};
        for (int s = 0; s < 3; s++) for (int a = 0; a < 2; a++) {
            ClockworkArt.Pix p = new ClockworkArt.Pix(25, 25);
            for (int y = 0; y < 11; y++) for (int x = 0; x < 11; x++) p.set(7 + x, 7 + y, arrow(a == 1, s, x, y));
            ClockworkArt.save(p, (a == 1 ? "ChatWide" : "ChatHigh") + st[s] + "@2x", 2);
        }
    }

    // ---------------------------------------------------------------- the chat
    static String hex(int c) {
        return String.format("#%06X", c);
    }

    static void chat(boolean page) throws IOException {
        o.append(HEAD);
        l(0, page ? "// The chat with the mouse free (social/ChatWindow): tabs that turn on and off, every message with a scroll bar, a box to write in, the gear, and the two arrows that change its size."
                : "// The chat as it stands on the screen (social/ChatLine). A layer takes no clicks: T opens ChatWindow.ui, which looks the same. Plain colors only: pictures here showed pieces of other pictures (Sam, Dec 26).");
        if (page) l(0, "$C = \"../../Common.ui\";");
        l(0, "$S = \"SkyStyle.ui\";");
        styles(page);
        l(0, "");
        l(0, "Group #Chat {");
        l(1, "Anchor: (Left: 16, Bottom: 76, Width: 697, Height: 317);");
        l(1, "Group #ChatFrame {");
        l(2, "Anchor: (Left: 24, Right: 12, Top: 12, Bottom: 14);");
        for (int i = 1; i <= 10; i++) l(2, "Group #Dark" + i + " { Anchor: (Full: 3); Background: #0A0B28(" + (i == 10 ? "1.0" : "0." + i) + ");" + (i == 7 ? "" : " Visible: false;") + " }");
        for (int k = 0; k < 3; k++) {   // three lines of one pixel, the middle one lighter; each side stops where the other begins
            String c = k == 1 ? "#FFD773" : "$S.@Gold";
            for (String side : new String[]{"Top", "Bottom"}) l(2, "Group { Anchor: (Left: " + k + ", Right: " + k + ", " + side + ": " + k + ", Height: 1); Background: " + c + "; }");
            for (String side : new String[]{"Left", "Right"}) l(2, "Group { Anchor: (Top: " + (k + 1) + ", Bottom: " + (k + 1) + ", " + side + ": " + k + ", Width: 1); Background: " + c + "; }");
        }
        l(2, "Group {");
        l(3, "LayoutMode: Top;");
        l(3, "Anchor: (Left: 11, Right: 9, Top: 12, Bottom: 48);");
        l(3, "Group #Tabs {");
        l(4, "LayoutMode: Left;");
        l(4, "Anchor: (Height: 34, Bottom: 6);");
        for (String[] t : TABS) tab(4, t, page);
        l(3, "}");
        l(3, page ? "Group #Rows { LayoutMode: TopScrolling; FlexWeight: 1; Anchor: (Right: 3); ScrollbarStyle: $S.@ClockScrollbar; AutoScrollDown: true; }" : "Group #Rows { LayoutMode: Top; FlexWeight: 1; Anchor: (Right: 21); }");
        l(3, "Label #Said { Anchor: (Height: 20); Style: (...$S.@HintLabel, FontSize: 13, TextColor: $S.@Title, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 8); }");
        l(2, "}");
        // the line at the bottom: where you talk, the box, Send
        l(2, "Group {");
        l(3, "LayoutMode: Left;");
        l(3, "Anchor: (Left: 46, Right: 13, Bottom: 4, Height: 46);");
        l(3, "Group #TalkKey {");
        l(4, "Anchor: (Width: 92, Height: 32, Top: 7);");
        l(4, edge("$S.@GoldLight", 2));
        l(4, "Group { Anchor: (Full: 2); Background: #E8A92F; }");
        for (String[] t : TABS) l(4, gem("Gem" + t[0], "Left: 8, Top: 12", t).replace("Height: 9); ", "Height: 9); Visible: false; "));
        l(4, "Label #TalkText { Anchor: (Left: 19, Right: 20, Top: 0, Height: 32); Style: (...@TabText, TextColor: #3A240A); }");
        l(4, down("Right: 7, Top: 14", "#3A240A"));
        if (page) l(4, "Button #Talk { Anchor: (Full: 0); Style: ButtonStyle(Hovered: (Background: #FFF3D0(0.35)), Pressed: (Background: #7A5520(0.35)), Sounds: $C.@ButtonSounds); }");
        l(3, "}");
        if (page) {
            l(3, "$S.@ClockTextField #Line { @Anchor = (Top: 4); FlexWeight: 1; MaxLength: 300; AutoFocus: true; }");
            l(3, "$S.@SmallTealKey #Send { @Text = \"Send\"; @Anchor = (Width: 124, Left: 8); }");
        } else {
            l(3, "Group { FlexWeight: 1; Anchor: (Top: 7, Height: 32); " + edge("$S.@GoldDark", 2) + " Group { Anchor: (Full: 2); Background: #0E0F33; } Label #Write { Anchor: (Left: 14, Right: 8, Top: 0, Height: 32); Style: LabelStyle(FontSize: 14, TextColor: #B5B1DC, VerticalAlignment: Center, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 8); } }");
            l(3, "Group { Anchor: (Width: 114, Height: 32, Left: 13, Right: 5, Top: 7); " + edge("$S.@Gold", 2) + " Group { Anchor: (Left: 2, Right: 2, Top: 4, Bottom: 2); Background: #0A626D; } Group { Anchor: (Left: 2, Right: 2, Top: 2, Height: 2); Background: #5FD6D8; } Label #Send { Anchor: (Left: 6, Right: 6, Top: 0, Height: 32); Text: \"Send\"; Style: (...@TabText, TextColor: #FFF8E4, RenderUppercase: true); } }");
        }
        l(2, "}");
        l(1, "}");
        for (String a : new String[]{"Left: 20, Top: 8", "Right: 8, Top: 8", "Right: 8, Bottom: 10"}) l(1, "Group { Anchor: (" + a + ", Width: 12, Height: 12); " + edge("#7A3514", 1) + " Group { Anchor: (Full: 1); Background: #C8642B; } }");
        if (page) {
            l(1, "Group #SayList {");
            l(2, "Anchor: (Left: 68, Right: 25, Bottom: 63, Height: 36);");
            l(2, "Background: $S.@Gold;");
            l(2, "Visible: false;");
            l(2, "Group { Anchor: (Full: 2); Background: #0E0F33; }");
            l(2, "Group {");
            l(3, "LayoutMode: Left;");
            l(3, "Anchor: (Left: 4, Right: 4, Top: 5, Height: 26);");
            say(3);
            l(2, "}");
            l(1, "}");
            l(1, "// the gear: the mouse on it shows the big one at once, and the turning one lies over it as soon as the server hears of it");
            l(1, "Button #Settings { Anchor: (Left: 1, Bottom: 1, Width: 72, Height: 72); TooltipText: \"Chat settings\"; TextTooltipStyle: $C.@DefaultTextTooltipStyle; Style: ButtonStyle(Default: (Background: \"ChatGear.png\"), Hovered: (Background: \"ChatGearLit.png\"), Pressed: (Background: \"ChatGearLit.png\"), Sounds: $C.@ButtonSounds); }");
            l(1, "Sprite #Turn { Anchor: (Left: 1, Bottom: 1, Width: 72, Height: 72); TexturePath: \"ChatGearTurn.png\"; Frame: (Width: 72, Height: 72, PerRow: 4, Count: 8); FramesPerSecond: 10; Visible: false; }");
            l(1, "Group #GearHint {");
            l(2, "Anchor: (Left: 58, Bottom: 66, Width: 176, Height: 36);");
            l(2, "Visible: false;");
            l(2, "Group { Anchor: (Left: 4, Top: 28, Width: 10, Height: 8); Background: $S.@Gold; }");
            l(2, "Group { Anchor: (Left: 0, Right: 0, Top: 0, Height: 30); Background: $S.@Gold; Group { Anchor: (Full: 2); Background: $S.@Panel; } }");
            l(2, "Label #GearHintText { Anchor: (Left: 8, Right: 8, Top: 0, Height: 30); Text: \"Your chat settings\"; Style: LabelStyle(FontSize: 14, RenderBold: true, TextColor: $S.@Name, HorizontalAlignment: Center, VerticalAlignment: Center, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 9); }");
            l(1, "}");
            l(1, "// social/ChatSize puts them exactly in the middle of the top line and of the right line, at all 25 sizes");
            for (String a : new String[]{"High", "Wide"}) l(1, "Button #" + a + " { Anchor: (Left: " + (a.equals("High") ? "342, Top: 1" : "671, Top: 145") + ", Width: 25, Height: 25); Style: ButtonStyle(Default: (Background: \"Chat" + a + ".png\"), Hovered: (Background: \"Chat" + a + "Hovered.png\"), Pressed: (Background: \"Chat" + a + "Pressed.png\"), Sounds: $C.@ButtonSounds); }");
        } else {
            ClockworkArt.Pix g = gear(false, 0);
            l(1, "Group {");
            l(2, "Anchor: (Left: 1, Bottom: 1, Width: 72, Height: 72);");
            for (String r : rects(36, 36, (x, y) -> g.on(x, y) ? g.a[y * 36 + x] & 0xFFFFFF : -1, ChatArt::hex, 0, 0, 2)) l(2, r);
            l(1, "}");
            for (int a = 0; a < 2; a++) {
                boolean across = a == 1;
                l(1, "Group #" + (across ? "Wide" : "High") + " {");
                l(2, "Anchor: (Left: " + (across ? "671, Top: 145" : "342, Top: 1") + ", Width: 25, Height: 25);");
                for (String r : rects(11, 11, (x, y) -> arrow(across, 0, x, y), ChatArt::hex, 7, 7, 1)) l(2, r);
                l(1, "}");
            }
        }
        l(0, "}");
        String s = o.toString();
        o.setLength(0);
        o.append(s);
        if (!page) for (int i = 1; i <= 19; i++) Files.writeString(OUT.resolve("ChatHudFade" + i + ".ui"), faint(s, 1 - i / 20.0));
        file(page ? "ChatWindow.ui" : "ChatHud.ui");
    }

    /** Pull #53 (Sam: a fade to completely invisible): the same file with every color at {@code left} of its strength. The game has no such switch for a whole layer. */
    static String faint(String ui, double left) {
        for (String[] c : new String[][]{{"GoldLight", "#F6E3A8"}, {"GoldDark", "#7A5520"}, {"Gold", "#D9A441"}, {"Title", "#FFE39A"}, {"Name", "#FFF3D0"}, {"Panel", "#12133C"}}) ui = ui.replaceAll("\\$S\\.@" + c[0] + "\\b", c[1]);
        StringBuilder out = new StringBuilder();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("#([0-9A-F]{6})\\b(\\(([0-9.]+)\\))?").matcher(ui);
        while (m.find()) m.appendReplacement(out, "#" + m.group(1) + "(" + String.format(Locale.ROOT, "%.3f", (m.group(3) == null ? 1 : Double.parseDouble(m.group(3))) * left) + ")");
        return m.appendTail(out).toString();
    }

    /** One message. Its height, the place of the words, the color of the tag and of the words come from social/ChatRows. */
    static void row(int font) throws IOException {
        o.append(HEAD);
        l(0, "$S = \"SkyStyle.ui\";");
        l(0, "Group {");
        l(1, "Anchor: (Height: " + (font * 7 / 5 + 6) + ", Bottom: 3);");
        for (int i = 1; i <= 3; i++) l(1, "Group #Back" + i + " { Anchor: (Full: 0); Background: #1E1E5C(" + new String[]{"0.25", "0.5", "0.8"}[i - 1] + "); Visible: false; }");
        for (String[] t : TABS) l(1, "Label #Tag" + t[0] + " { Anchor: (Left: 8, Width: " + font * 61 / 15 + ", Top: 3, Height: " + font * 7 / 5 + "); Text: \"[" + t[1] + "]\"; Visible: false; Style: LabelStyle(FontSize: " + font + ", RenderBold: true, VerticalAlignment: Center, TextColor: "
                + t[3] + ", ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 8); }");
        l(1, "Label #Who { Anchor: (Left: 70, Width: 100, Top: 3, Height: " + font * 7 / 5 + "); Style: LabelStyle(FontSize: " + font + ", TextColor: $S.@Title, RenderBold: true, VerticalAlignment: Center, ShrinkTextToFit: true, MinShrinkTextToFitFontSize: 8); }");
        l(1, "Label #Words { Anchor: (Left: 8, Right: 6, Top: 3, Bottom: 0); Style: LabelStyle(FontSize: " + font + ", TextColor: $S.@Name, Wrap: true); }");
        l(0, "}");
        for (int i = 1; i <= 19; i++) Files.writeString(OUT.resolve("ChatRow" + font + "Fade" + i + ".ui"), faint(o.toString(), 1 - i / 20.0));
        file("ChatRow" + font + ".ui");
    }

    /** The tabs of ChatSettingsPage.ui, between two marks. */
    static void settings() throws IOException {
        Path p = OUT.resolve("ChatSettingsPage.ui");
        String s = Files.readString(p);
        styles(true);
        s = between(s, "styles", o.toString());
        o.setLength(0);
        for (String[] t : TABS) tab(4, t, true);
        s = between(s, "tabs", o.toString());
        o.setLength(0);
        Files.writeString(p, s);
    }

    static String between(String s, String mark, String text) {
        int a = s.indexOf("// [" + mark), b = s.indexOf("// " + mark + "]");
        if (a < 0 || b < a) throw new IllegalStateException("no marks for " + mark);
        return s.substring(0, s.indexOf('\n', a) + 1) + text + s.substring(s.lastIndexOf('\n', b) + 1);
    }

    public static void main(String[] args) throws IOException {
        pictures();
        chat(true);
        chat(false);
        for (int f : new int[]{13, 15, 18}) row(f);
        settings();
    }
}
