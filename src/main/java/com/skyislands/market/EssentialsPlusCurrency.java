package com.skyislands.market;

import com.hypixel.hytale.logger.HytaleLogger;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Pull #22, item 3: EssentialsPlus's balance as the market's money ("essentialsplus" in market-config.json). Reached by
 * reflection on its static {@code EconomyProvider}, so the plugin loads without EssentialsPlus: without it, buying stays off.
 *
 * <p>A payment counts only when EssentialsPlus says it finished. A timeout or an error is a failed payment (the market then
 * doesn't hand out the items, or keeps the earnings as pending). Left at "none" by default: Sam decides when buying opens.
 */
final class EssentialsPlusCurrency implements Currency {

    static final String PROVIDER = "de.fof1092.essentialsplus.economy.EconomyProvider";
    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final long WAIT_SECONDS = 10L;
    private static final String REASON = "Sky Islands market";

    private boolean ready;
    @Nullable
    private Method balance, has, increase, decrease;

    EssentialsPlusCurrency() {
        try {
            Class<?> cls = Class.forName(PROVIDER);
            Method available = cls.getMethod("isAvailable");
            balance = cls.getMethod("getBalance", UUID.class);
            has = cls.getMethod("hasBalance", UUID.class, double.class);
            increase = cls.getMethod("increaseBalance", UUID.class, double.class, String.class);
            decrease = cls.getMethod("decreaseBalance", UUID.class, double.class, String.class);
            ready = Boolean.TRUE.equals(available.invoke(null));
            if (!ready) LOG.at(Level.WARNING).log("[SkyIslands] Market: EssentialsPlus economy isn't available; buying stays off.");
            else LOG.at(Level.INFO).log("[SkyIslands] Market: using EssentialsPlus balances.");
        } catch (Throwable t) {
            ready = false;
            LOG.at(Level.WARNING).log("[SkyIslands] Market: EssentialsPlus currency not found (" + t + "). Buying stays off.");
        }
    }

    @Nonnull
    @Override
    public String id() {
        return "essentialsplus";
    }

    @Override
    public boolean enabled() {
        return ready;
    }

    @Nonnull
    @Override
    public String format(long amount) {
        return amount + (amount == 1 ? " coin" : " coins");
    }

    /** The result of an EssentialsPlus call, waited for a little; null when it failed or didn't finish in time. */
    @Nullable
    private static Object await(Object future) {
        if (!(future instanceof CompletableFuture<?> f)) return null;
        try {
            return f.get(WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    public long balance(@Nonnull UUID player) {
        if (!ready || balance == null) return -1;
        try {
            Object v = await(balance.invoke(null, player));
            return v instanceof Number n ? (long) Math.floor(n.doubleValue()) : -1;
        } catch (Throwable t) {
            LOG.at(Level.FINE).withCause(t).log("[SkyIslands] Market: EssentialsPlus balance read failed");
            return -1;
        }
    }

    @Override
    public boolean withdraw(@Nonnull UUID player, long amount) {
        if (!ready || has == null || decrease == null || amount <= 0) return false;
        try {
            if (!Boolean.TRUE.equals(await(has.invoke(null, player, (double) amount)))) return false;
            return await(decrease.invoke(null, player, (double) amount, REASON)) instanceof Number;
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Market: EssentialsPlus withdraw failed; nothing taken");
            return false;
        }
    }

    @Override
    public boolean deposit(@Nonnull UUID player, long amount) {
        if (!ready || increase == null || amount <= 0) return false;
        try {
            return await(increase.invoke(null, player, (double) amount, REASON)) instanceof Number;
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Market: EssentialsPlus deposit failed");
            return false;
        }
    }
}
