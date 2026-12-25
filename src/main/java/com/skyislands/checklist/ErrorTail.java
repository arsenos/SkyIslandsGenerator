package com.skyislands.checklist;

import com.hypixel.hytale.logger.backend.HytaleLoggerBackend;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.logging.LogRecord;

/**
 * Keeps the last few warnings and errors that the mod logs ("[SkyIslands]" lines at WARNING or above), so an X report
 * can show them. Other mods' and the game's lines are left out, and so is any chat.
 *
 * <p>Pull #24: Hytale's logger writes straight to its own file and console and never passes a line on to java.util.logging,
 * so the old handler saw nothing. Hytale has its own way to listen: {@code HytaleLoggerBackend.subscribe} takes a list and
 * adds every line of the whole server to it. {@link Filter} is such a list that keeps nothing itself, so it can't grow.
 */
public final class ErrorTail {

    static final int KEEP = 20;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final Deque<String> LINES = new ArrayDeque<>();
    private static final Filter FILTER = new Filter();
    private static boolean installed;

    private ErrorTail() {
    }

    /** Starts listening to the server's log once. Safe to call twice. */
    public static synchronized void install() {
        if (installed) return;
        HytaleLoggerBackend.subscribe(FILTER);
        installed = true;
    }

    /** Stops listening (plugin shutdown), so a reloaded mod doesn't leave an old listener behind. */
    public static synchronized void stop() {
        if (!installed) return;
        HytaleLoggerBackend.unsubscribe(FILTER);
        installed = false;
    }

    /** The "list" given to Hytale: it looks at each line and stays empty. */
    private static final class Filter extends CopyOnWriteArrayList<LogRecord> {
        @Override
        public boolean add(LogRecord record) {
            accept(record);
            return true;
        }

        // Hytale looks its listeners up with equals: two empty lists are equal, and another mod's must not be mixed up with ours
        @Override
        public boolean equals(Object o) {
            return o == this;
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(this);
        }
    }

    /** One line of the server's log. A problem in here must never stop a line from being logged. */
    static void accept(LogRecord record) {
        try {
            if (record == null || record.getLevel().intValue() < Level.WARNING.intValue()) return;
            String msg = record.getMessage();
            if (msg == null || !msg.contains("[SkyIslands]")) return;
            Throwable t = record.getThrown();
            add(LocalTime.now().format(TIME) + " " + record.getLevel().getName() + " " + msg + (t == null ? "" : "  <- " + t));
        } catch (RuntimeException ignored) {
            // left out of the list, still in the server's log
        }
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
