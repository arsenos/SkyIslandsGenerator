package com.skyislands.checklist;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * Keeps the last few warnings and errors that the mod logs ("[SkyIslands]" lines at WARNING or above), so an X report
 * can show them. Other mods' and the game's lines are left out, and so is any chat.
 *
 * <p>Unconfirmed: Hytale's own logger may not pass its messages to java.util.logging, in which case this list stays
 * empty. The report says so ("none seen"). Check in the game before trusting an empty list.
 */
public final class ErrorTail {

    static final int KEEP = 20;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final Deque<String> LINES = new ArrayDeque<>();
    private static boolean installed;

    private ErrorTail() {
    }

    /** Adds the handler to the root logger once. Safe to call twice. */
    public static synchronized void install() {
        if (installed) return;
        installed = true;
        Logger.getLogger("").addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (record == null || record.getLevel().intValue() < Level.WARNING.intValue()) return;
                String msg = record.getMessage();
                if (msg == null || !msg.contains("[SkyIslands]")) return;
                add(LocalTime.now().format(TIME) + " " + record.getLevel().getName() + " " + msg);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
    }

    /** Adds one line, keeping only the last {@link #KEEP}. Public so tests can use it. */
    public static synchronized void add(String line) {
        LINES.addLast(line.length() > 300 ? line.substring(0, 300) + "..." : line);
        while (LINES.size() > KEEP) LINES.removeFirst();
    }

    /** The lines kept so far, oldest first. */
    public static synchronized List<String> recent() {
        return new ArrayList<>(LINES);
    }

    /** Empties the list (tests only). */
    static synchronized void clear() {
        LINES.clear();
    }
}
