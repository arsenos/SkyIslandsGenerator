package com.skyislands.social;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pull #33: the mod's own friends list, because a server can't read the one of Hytale and Party Pro only knows parties. Two
 * players are friends when one asked and the other said yes. It's kept in players.json, with each player's name.
 * Plain Java but for the store, so FriendsTest can run it.
 */
public final class Friends {
    public static final int MOST = 100;
    /** After a request, the same player can't ask the same one again for this long. */
    static final long ASK_AGAIN_MS = 10 * 60_000L;

    private static final Map<String, Long> ASKED = new ConcurrentHashMap<>();

    private Friends() {
    }

    /** What came of a request. */
    public enum Answer {ASKED, FRIENDS, ALREADY, WAITING, FULL, NO}

    /** {@code me} asks {@code other}. When the other one had asked already, they are friends at once. */
    @Nonnull
    public static synchronized Answer ask(@Nonnull String me, @Nonnull String other, long now) {
        if (me.equals(other)) return Answer.NO;
        SocialStore.PlayerData mine = SocialStore.player(me), theirs = SocialStore.player(other);
        if (mine.friends.contains(other)) return Answer.ALREADY;
        if (mine.friendAsks.contains(other)) return accept(me, other) ? Answer.FRIENDS : Answer.FULL;
        if (mine.friends.size() >= MOST) return Answer.FULL;
        Long before = ASKED.get(me + other);
        if (theirs.friendAsks.contains(me) || before != null && now - before < ASK_AGAIN_MS) return Answer.WAITING;
        ASKED.put(me + other, now);
        theirs.friendAsks.add(me);
        SocialStore.savePlayers();
        return Answer.ASKED;
    }

    /** {@code me} says yes to {@code from}. False when there is no such request, or one of the lists is full. */
    public static synchronized boolean accept(@Nonnull String me, @Nonnull String from) {
        SocialStore.PlayerData mine = SocialStore.player(me), theirs = SocialStore.player(from);
        if (!mine.friendAsks.contains(from) || mine.friends.size() >= MOST || theirs.friends.size() >= MOST) return false;
        mine.friendAsks.remove(from);
        theirs.friendAsks.remove(me);
        mine.friends.add(from);
        theirs.friends.add(me);
        SocialStore.savePlayers();
        return true;
    }

    public static synchronized void decline(@Nonnull String me, @Nonnull String from) {
        if (SocialStore.player(me).friendAsks.remove(from)) SocialStore.savePlayers();
    }

    /** Ends it for both. */
    public static synchronized boolean remove(@Nonnull String me, @Nonnull String other) {
        boolean was = SocialStore.player(me).friends.remove(other);
        was |= SocialStore.player(other).friends.remove(me);
        if (was) SocialStore.savePlayers();
        return was;
    }

    @Nonnull
    public static synchronized List<String> of(@Nonnull String me) {
        return new ArrayList<>(SocialStore.player(me).friends);
    }

    @Nonnull
    public static synchronized List<String> asking(@Nonnull String me) {
        return new ArrayList<>(SocialStore.player(me).friendAsks);
    }

    static synchronized boolean asked(@Nonnull String me, @Nonnull String other) {
        return SocialStore.player(other).friendAsks.contains(me);
    }
}
