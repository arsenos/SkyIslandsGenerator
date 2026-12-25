package com.skyislands.market;

import com.hypixel.hytale.logger.HytaleLogger;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

/**
 * Pull #22, item 3: EssentialsPlus's balance as the market's money ("essentialsplus" in market-config.json). Reached by
 * reflection on its static {@code EconomyProvider}, so the plugin loads without EssentialsPlus: without it, buying stays off.
 *
 * <p>Checked against EssentialsPlus 1.22.0 (read from its jar): {@code getBalance}, {@code hasBalance},
 * {@code increaseBalance} and {@code decreaseBalance} each return a {@code CompletableFuture}. A successful increase or
 * decrease finishes with the new balance (a Double). A refusal (not enough money, or the economy is off) finishes with
 * null or fails. Only a Double counts as a done payment here. The futures finish on EssentialsPlus's own threads, not
 * on a world thread, so nothing here waits: the market waits through the futures (see MarketService).
 *
 * <p>{@link #enabled()} asks EssentialsPlus on every call, so it turns on or off while the server runs. Left at "none" by
 * default: Sam decides when buying opens.
 */
final class EssentialsPlusCurrency implements Currency {

    static final String PROVIDER = "de.fof1092.essentialsplus.economy.EconomyProvider";
    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final String REASON = "Sky Islands market";

    @Nullable
    private Method available, balance, has, increase, decrease;

    EssentialsPlusCurrency() {
        this(PROVIDER);
    }

    /** The provider class is a parameter only so the plain Java tests can use a fake one. */
    EssentialsPlusCurrency(@Nonnull String providerClass) {
        try {
            Class<?> cls = Class.forName(providerClass);
            available = cls.getMethod("isAvailable");
            balance = cls.getMethod("getBalance", UUID.class);
            has = cls.getMethod("hasBalance", UUID.class, double.class);
            increase = cls.getMethod("increaseBalance", UUID.class, double.class, String.class);
            decrease = cls.getMethod("decreaseBalance", UUID.class, double.class, String.class);
            if (enabled()) LOG.at(Level.INFO).log("[SkyIslands] Market: using EssentialsPlus balances.");
            else LOG.at(Level.WARNING).log("[SkyIslands] Market: EssentialsPlus economy isn't available (yet); buying waits for it.");
        } catch (Throwable t) {
            available = null;
            balance = has = increase = decrease = null;
            LOG.at(Level.WARNING).log("[SkyIslands] Market: EssentialsPlus currency not found (" + t + "). Buying stays off.");
        }
    }

    @Nonnull
    @Override
    public String id() {
        return "essentialsplus";
    }

    /** Asked on every call: EssentialsPlus may start or stop its economy while the server runs. */
    @Override
    public boolean enabled() {
        if (available == null) return false;
        try {
            return Boolean.TRUE.equals(available.invoke(null));
        } catch (Throwable t) {
            return false;
        }
    }

    @Nonnull
    @Override
    public String format(long amount) {
        return amount + (amount == 1 ? " coin" : " coins");
    }

    /** Calls a static EconomyProvider method; a failure becomes a failed future (never a thrown error). */
    @Nonnull
    private static CompletableFuture<?> call(@Nonnull Method m, Object... args) {
        try {
            Object r = m.invoke(null, args);
            return r instanceof CompletableFuture<?> f ? f : CompletableFuture.completedFuture(null);
        } catch (Throwable t) {
            return CompletableFuture.failedFuture(t);
        }
    }

    /** True only when the call finished with a balance (a Double): the money really moved. */
    @Nonnull
    private static CompletableFuture<Boolean> moved(@Nonnull CompletableFuture<?> f) {
        return f.handle((v, err) -> err == null && v instanceof Number);
    }

    @Nonnull
    @Override
    public CompletableFuture<Long> balance(@Nonnull UUID player) {
        if (!enabled() || balance == null) return CompletableFuture.completedFuture(-1L);
        return call(balance, player).handle((v, err) ->
                err == null && v instanceof Number n ? (long) Math.floor(n.doubleValue()) : -1L);
    }

    @Nonnull
    @Override
    public CompletableFuture<Boolean> withdraw(@Nonnull UUID player, long amount) {
        if (!enabled() || has == null || decrease == null || amount <= 0) return CompletableFuture.completedFuture(false);
        CompletableFuture<Boolean> canPay = call(has, player, (double) amount)
                .handle((v, err) -> err == null && Boolean.TRUE.equals(v));
        return canPay.thenCompose(ok -> ok
                ? moved(call(decrease, player, (double) amount, REASON))
                : CompletableFuture.completedFuture(false));
    }

    @Nonnull
    @Override
    public CompletableFuture<Boolean> deposit(@Nonnull UUID player, long amount) {
        if (!enabled() || increase == null || amount <= 0) return CompletableFuture.completedFuture(false);
        return moved(call(increase, player, (double) amount, REASON));
    }
}
