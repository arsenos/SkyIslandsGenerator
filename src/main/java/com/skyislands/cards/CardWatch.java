package com.skyislands.cards;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.Function;

/**
 * Pull #22: decides when a player sees an Island Card. On arrival the whole card, 30 seconds on the first visit to that
 * island and 10 later on; then only the small one (picture and title) for as long as they stay. Since
 * Pull #29 also for the people who live there. A few steps over the edge and back doesn't count as a new visit.
 *
 * <p>Plain Java on purpose (no server classes): {@link Screen} does the drawing. Called from one thread.
 */
public final class CardWatch {

    public static final int FIRST_VISIT_SECONDS = 30, LATER_VISIT_SECONDS = 10;
    /** Coming back to the same island within this time is still the same visit. */
    static final long SAME_VISIT_MS = 60_000L;

    /** What a player's screen can show. */
    public interface Screen {
        /** The whole card, top left. It stays until {@link #small} or {@link #hide}. */
        void big(String playerUuid, String plotId, CardStore.Card card);

        /** The small one, same corner: picture and title. */
        void small(String playerUuid, String plotId, CardStore.Card card);

        void hide(String playerUuid);
    }

    private static final class State {
        String plot;
        /** Card id + revision on the screen, or null for nothing. */
        String shown;
        /** When the whole card makes way for the small one; 0 = it already did. */
        long bigUntil;
        String lastPlot;
        long leftAt;
    }

    private final Function<String, CardStore.Card> activeCard;   // plot id -> card in use, or null
    private final BiPredicate<String, String> firstVisit;        // player uuid, plot id; remembers it
    private final Screen screen;
    private final Map<String, State> states = new HashMap<>();

    public CardWatch(Function<String, CardStore.Card> activeCard, BiPredicate<String, String> firstVisit, Screen screen) {
        this.activeCard = activeCard;
        this.firstVisit = firstVisit;
        this.screen = screen;
    }

    /** Pull #29: the whole card once more, or the small one when the whole one is up. False when there is no card here. */
    public boolean again(long now, String player) {
        State s = states.get(player);
        CardStore.Card card = s == null || s.plot == null || s.shown == null ? null : activeCard.apply(s.plot);
        if (card == null) return false;
        if (s.bigUntil > 0) {
            s.bigUntil = 0;
            screen.small(player, s.plot, card);
        } else {
            s.bigUntil = now + 1000L * LATER_VISIT_SECONDS;
            screen.big(player, s.plot, card);
        }
        return true;
    }

    /** {@code where}: every online player's uuid with the island they're on (null = none). */
    public void tick(long now, Map<String, String> where) {
        for (Iterator<String> it = states.keySet().iterator(); it.hasNext(); ) {
            if (!where.containsKey(it.next())) it.remove();   // logged out: nothing to hide
        }
        where.forEach((player, plot) -> {
            State s = states.computeIfAbsent(player, k -> new State());
            boolean arrived = false, back = false;
            if (!java.util.Objects.equals(plot, s.plot)) {
                if (s.shown != null) screen.hide(player);
                if (s.plot != null) {
                    s.lastPlot = s.plot;
                    s.leftAt = now;
                }
                s.shown = null;
                s.bigUntil = 0;
                s.plot = plot;
                arrived = plot != null;
                back = arrived && plot.equals(s.lastPlot) && now - s.leftAt < SAME_VISIT_MS;
            }
            if (plot == null) return;
            CardStore.Card card = activeCard.apply(plot);
            if (card == null) {   // none in use, or the owner just took it away
                if (s.shown != null) screen.hide(player);
                s.shown = null;
                s.bigUntil = 0;
                return;
            }
            String key = card.id + ":" + card.revision;
            if (!key.equals(s.shown)) {
                // an arrival, or the owner picked or changed the card while this player is here
                s.shown = key;
                if (back) {
                    s.bigUntil = 0;
                    screen.small(player, plot, card);
                } else {
                    s.bigUntil = now + 1000L * (firstVisit.test(player, plot) ? FIRST_VISIT_SECONDS : LATER_VISIT_SECONDS);
                    screen.big(player, plot, card);
                }
            } else if (s.bigUntil > 0 && now >= s.bigUntil) {
                s.bigUntil = 0;
                screen.small(player, plot, card);
            }
        });
    }
}
