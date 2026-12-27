package com.skyislands.social;

/**
 * Pull #51 (Sam's drawing): the five widths and five heights of the chat, and where its two arrows go: exactly in the middle of the top line and of the right line.
 * Every width and height is odd and so are the arrows and the line, so the middle is always a whole pixel. Plain Java.
 */
public final class ChatSize {

    /** The gold frame. */
    static final int[] WIDE = {461, 561, 661, 781, 901}, HIGH = {201, 291, 381, 481, 601};
    /** What sticks out of the frame: the gear on the left and below, the arrows and the corners above and on the right. The same numbers as in ChatArt. */
    static final int LEFT = 24, BOTTOM = 14, TOP = 12, RIGHT = 12;
    /** How thick the gold line is, and the key of an arrow (the arrow itself is 11, in the middle of it). */
    static final int LINE = 3, KEY = 25;
    static final int NORMAL_WIDE = 2, NORMAL_HIGH = 1;
    /** What stands around the messages: lines, tabs, the line of help, the box to write in. */
    private static final int AROUND = 12 + 34 + 6 + 20 + 48, BESIDE = 11 + 9 + 21;

    private ChatSize() {
    }

    /** One of the five, whatever was saved. */
    static int step(Integer saved, int normal) {
        return saved == null ? normal : Math.clamp(saved, 0, 4);
    }

    /** One click: the next size, and after the biggest the smallest. */
    static int next(int step) {
        return (step + 1) % 5;
    }

    /** The whole layer, with what sticks out. */
    public static int width(int wide) {
        return WIDE[wide] + LEFT + RIGHT;
    }

    public static int height(int high) {
        return HIGH[high] + TOP + BOTTOM;
    }

    /** Left and Top of the up-down arrow, inside the layer. */
    public static int[] up(int wide) {
        return new int[]{LEFT + (WIDE[wide] - KEY) / 2, TOP + (LINE - KEY) / 2};
    }

    /** Left and Top of the left-right arrow, inside the layer. */
    public static int[] side(int wide, int high) {
        return new int[]{LEFT + WIDE[wide] - LINE - (KEY - LINE) / 2, TOP + (HIGH[high] - KEY) / 2};
    }

    /** The room for the messages. */
    public static int rowsWide(int wide) {
        return WIDE[wide] - BESIDE;
    }

    public static int rowsHigh(int high) {
        return HIGH[high] - AROUND;
    }
}
