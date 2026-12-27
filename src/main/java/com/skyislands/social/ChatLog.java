package com.skyislands.social;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Pull #49: the last lines each player got, for the chat window, and how many private ones they haven't seen. Kept until the server stops, never in a file. Plain Java. */
public final class ChatLog {

    /** At most this many lines for each player. */
    static final int KEEP = 120;

    /** One line. {@code tab} null: a message of the server or of a command, with nobody's name. */
    public record Line(@Nullable ChatTab tab, @Nonnull String who, @Nonnull String text) {
    }

    private static final Map<UUID, Deque<Line>> LINES = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> UNREAD = new ConcurrentHashMap<>();

    private ChatLog() {
    }

    static void add(@Nonnull UUID reader, @Nonnull Line line) {
        Deque<Line> d = LINES.computeIfAbsent(reader, k -> new ArrayDeque<>());
        synchronized (d) {
            d.addLast(line);
            while (d.size() > KEEP) d.removeFirst();
        }
    }

    /** FR and EN show everything this player got, each line with its tag; the other tabs only their own lines. WORLD has the server's messages too. */
    @Nonnull
    public static List<Line> of(@Nonnull UUID reader, @Nonnull ChatTab tab) {
        Deque<Line> d = LINES.get(reader);
        if (d == null) return List.of();
        List<Line> out = new ArrayList<>();
        synchronized (d) {
            for (Line l : d) if (tab == ChatTab.FR || tab == ChatTab.EN || l.tab() == tab || tab == ChatTab.WORLD && l.tab() == null) out.add(l);
        }
        return out;
    }

    static void unread(@Nonnull UUID reader) {
        UNREAD.merge(reader, 1, Integer::sum);
    }

    static void seen(@Nonnull UUID reader) {
        UNREAD.remove(reader);
    }

    /** "PSST!", or "PSST! 3". */
    @Nonnull
    public static String label(@Nonnull UUID reader, @Nonnull ChatTab tab) {
        int n = tab == ChatTab.PSST ? UNREAD.getOrDefault(reader, 0) : 0;
        return n == 0 ? tab.label : tab.label + " " + (n > 9 ? "9+" : n);
    }

    /** Who left is forgotten. */
    static void keep(@Nonnull java.util.Set<UUID> here) {
        LINES.keySet().retainAll(here);
        UNREAD.keySet().retainAll(here);
    }
}
