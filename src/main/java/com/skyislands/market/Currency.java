package com.skyislands.market;

import javax.annotation.Nonnull;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * The money stall sales are paid in. Chosen by "currency" in market-config.json: "none" (default, buying
 * is switched off), "orbis" (Orbis Horizon's balance, see {@link OrbisHorizonCurrency}) or "essentialsplus"
 * (see {@link EssentialsPlusCurrency}).
 *
 * <p>Pull #22: money calls return futures. A future is never waited for on a world thread: it finishes when the
 * payment system answers, which may be later than a few seconds (a late answer is still the answer). It finishes
 * with TRUE only when the balance really changed, and with FALSE when it didn't (refused, failed or an error).
 */
public interface Currency {

    /** Short id as written in the config ("none", "orbis", "essentialsplus"). */
    @Nonnull
    String id();

    /** False: the shop shows offers and prices, but nothing can be bought ("Buying opens soon"). Asked each time. */
    boolean enabled();

    /** "25 coins" style text for an amount. */
    @Nonnull
    String format(long amount);

    /** The player's balance, or -1 when it can't be read. */
    @Nonnull
    CompletableFuture<Long> balance(@Nonnull UUID player);

    /** Takes the amount from the player. TRUE only if it was taken; FALSE if they can't pay or it failed. */
    @Nonnull
    CompletableFuture<Boolean> withdraw(@Nonnull UUID player, long amount);

    /** Gives the amount to the player. TRUE only if it was given; FALSE if it failed. */
    @Nonnull
    CompletableFuture<Boolean> deposit(@Nonnull UUID player, long amount);

    /** Buying switched off. Prices are still shown, in plain "coins". */
    final class None implements Currency {
        @Nonnull
        @Override
        public String id() {
            return "none";
        }

        @Override
        public boolean enabled() {
            return false;
        }

        @Nonnull
        @Override
        public String format(long amount) {
            return amount + (amount == 1 ? " coin" : " coins");
        }

        @Nonnull
        @Override
        public CompletableFuture<Long> balance(@Nonnull UUID player) {
            return CompletableFuture.completedFuture(-1L);
        }

        @Nonnull
        @Override
        public CompletableFuture<Boolean> withdraw(@Nonnull UUID player, long amount) {
            return CompletableFuture.completedFuture(false);
        }

        @Nonnull
        @Override
        public CompletableFuture<Boolean> deposit(@Nonnull UUID player, long amount) {
            return CompletableFuture.completedFuture(false);
        }
    }
}
