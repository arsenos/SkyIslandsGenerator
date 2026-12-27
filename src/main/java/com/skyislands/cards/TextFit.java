package com.skyislands.cards;

/**
 * Pull #22: guesses how many lines a text takes on a card, so a very wide one can be shown in a smaller size instead of
 * running over the border. The widths are those of the game's own font (Nunito Sans), rounded up a little. Plain Java.
 */
public final class TextFit {

    /** Height of one line, for one unit of font size. */
    private static final double LINE = 1.364;

    private TextFit() {
    }

    /** Width of one character for font size 1. */
    private static double width(int c) {
        if (c == ' ') return 0.27;
        if ("iljI.,:;'’!|()[]\u00ec\u00ed\u00ee\u00ef".indexOf(c) >= 0) return 0.28;
        if ("frt-\"/".indexOf(c) >= 0) return 0.38;
        if ("mwMW@%—œæŒÆ".indexOf(c) >= 0) return c == 'W' ? 1.1 : 0.91;
        if (c >= 0x2E80) return 1.05;   // Chinese, Japanese, emoji
        if (Character.isUpperCase(c)) return 0.74;
        return 0.56;
    }

    static double width(String text, int size) {
        return text.codePoints().mapToDouble(TextFit::width).sum() * size;
    }

    /** Pull #49: about how wide this text gets on one line. */
    public static double wide(String text, int size) {
        return width(text, size);
    }

    public static int lines(String text, int size, int boxWidth) {
        if (text.isBlank()) return 0;
        if (text.indexOf('\n') >= 0) return text.lines().mapToInt(l -> Math.max(1, lines(l, size, boxWidth))).sum();   // Pull #29
        int lines = 1;
        double x = 0;
        for (String word : text.strip().split("\\s+")) {
            double w = width(word, size), gap = x == 0 ? 0 : width(' ') * size;
            if (x + gap + w <= boxWidth) {
                x += gap + w;
                continue;
            }
            if (x > 0) lines++;
            lines += (int) (w / boxWidth);   // a word longer than a line is cut
            x = w % boxWidth;
        }
        return lines;
    }

    /** Pull #55: the end of this text, from a whole word on: at most this many lines. */
    public static String end(String text, int size, int boxWidth, int lines) {
        String s = text.strip();
        while (lines(s, size, boxWidth) > lines) {
            int cut = 0;
            while (cut < s.length() && !Character.isWhitespace(s.charAt(cut))) cut++;
            if (cut == s.length()) break;   // one very long word
            s = s.substring(cut).strip();
        }
        return s;
    }

    /** Pull #31: how high this text gets. */
    static int height(String text, int size, int boxWidth) {
        return (int) Math.ceil(lines(text, size, boxWidth) * size * LINE);
    }

    public static boolean fits(String text, int size, int boxWidth, int boxHeight) {
        return lines(text, size, boxWidth) * size * LINE <= boxHeight;
    }
}
