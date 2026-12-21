package com.skyislands.market;

import javax.annotation.Nonnull;
import java.util.UUID;

/**
 * The money stall sales are paid in. Chosen by "currency" in market-config.json: "none" (default, buying
 * is switched off) or "orbis" (Orbis Horizon's balance, see {@link OrbisHorizonCurrency}). All calls are
 * made on a world thread.
 */
public interface Currency {

    /** Short id as written in the config ("none", "orbis"). */
    @Nonnull
    String id();

    /** False: the shop shows offers and prices, but nothing can be bought ("Buying opens soon"). */
    boolean enabled();

    /** "25 coins" style text for an amount. */
    @Nonnull
    String format(long amount);

    /** The player's balance, or -1 when it can't be read. */
    long balance(@Nonnull UUID player);

    /** Takes the amount from the player. False (and nothing taken) if they can't pay or it failed. */
    boolean withdraw(@Nonnull UUID player, long amount);

    /**
     * Gives the amount to the player. False if it failed (e.g. the player is offline and the currency only
     * works for online players): the market then keeps it as pending earnings and retries later.
     */
    boolean deposit(@Nonnull UUID player, long amount);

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

        @Override
        public long balance(@Nonnull UUID player) {
            return -1;
        }

        @Override
        public boolean withdraw(@Nonnull UUID player, long amount) {
            return false;
        }

        @Override
        public boolean deposit(@Nonnull UUID player, long amount) {
            return false;
        }
    }
}
