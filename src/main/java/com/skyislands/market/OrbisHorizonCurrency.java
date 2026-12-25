package com.skyislands.market;

import com.hypixel.hytale.logger.HytaleLogger;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

/**
 * Orbis Horizon's existing balance, reached by reflection so the plugin loads without that mod.
 *
 * <p>TODO (Thursday Dec 24 check on Sam's PC, with the Orbis Horizon jar): find the class that holds player
 * balances and its methods, then fill in market-config.json (no code change needed if the shapes below fit):
 * <ul>
 *   <li>"orbisClass": the fully qualified class name (TODO: unknown, e.g. something like ...EconomyManager);</li>
 *   <li>"orbisInstance": a static no-arg method or static field that returns the instance (e.g. "get",
 *       "getInstance", "INSTANCE"); leave empty if the balance methods are static;</li>
 *   <li>"orbisBalance": method taking (UUID or String uuid) and returning a number;</li>
 *   <li>"orbisWithdraw" / "orbisDeposit": methods taking (UUID or String uuid, number). A boolean result is
 *       read as success; any other result (or void) counts as success unless it throws.</li>
 * </ul>
 * TODO: confirm whether a deposit works for an offline player (if not, earnings simply wait as pending and
 * are paid when the owner is online). TODO: confirm the currency's name for {@link #format} ("orbisName").
 * Until every method resolves, this currency reports disabled and logs one line saying what is missing.
 */
final class OrbisHorizonCurrency implements Currency {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();

    private final String name;
    @Nullable
    private Object instance;
    @Nullable
    private Method balance, withdraw, deposit;
    private boolean ready;

    OrbisHorizonCurrency(@Nonnull MarketConfig cfg) {
        this.name = cfg.orbisName == null || cfg.orbisName.isBlank() ? "coins" : cfg.orbisName.trim();
        try {
            if (cfg.orbisClass == null || cfg.orbisClass.isBlank()) {
                LOG.at(Level.WARNING).log("[SkyIslands] Market: currency \"orbis\" chosen but \"orbisClass\" is empty in market-config.json; buying stays off.");
                return;
            }
            Class<?> cls = Class.forName(cfg.orbisClass.trim());
            instance = resolveInstance(cls, cfg.orbisInstance);
            balance = find(cls, cfg.orbisBalance, 1);
            withdraw = find(cls, cfg.orbisWithdraw, 2);
            deposit = find(cls, cfg.orbisDeposit, 2);
            StringBuilder missing = new StringBuilder();
            if (balance == null) missing.append(" orbisBalance");
            if (withdraw == null) missing.append(" orbisWithdraw");
            if (deposit == null) missing.append(" orbisDeposit");
            boolean needsInstance = (balance != null && !Modifier.isStatic(balance.getModifiers()))
                    || (withdraw != null && !Modifier.isStatic(withdraw.getModifiers()));
            if (needsInstance && instance == null) missing.append(" orbisInstance");
            if (!missing.isEmpty()) {
                LOG.at(Level.WARNING).log("[SkyIslands] Market: Orbis Horizon currency not usable, could not find:" + missing + ". Buying stays off.");
                return;
            }
            ready = true;
            LOG.at(Level.INFO).log("[SkyIslands] Market: using Orbis Horizon balance (" + cls.getName() + ").");
        } catch (Throwable t) {
            LOG.at(Level.WARNING).log("[SkyIslands] Market: Orbis Horizon currency not available (" + t + "). Buying stays off.");
        }
    }

    @Nullable
    private static Object resolveInstance(Class<?> cls, @Nullable String how) throws ReflectiveOperationException {
        if (how == null || how.isBlank()) return null;
        String h = how.trim();
        try {
            Method m = cls.getMethod(h);
            if (Modifier.isStatic(m.getModifiers())) return m.invoke(null);
        } catch (NoSuchMethodException ignored) {
            // maybe a field
        }
        try {
            var f = cls.getField(h);
            if (Modifier.isStatic(f.getModifiers())) return f.get(null);
        } catch (NoSuchFieldException ignored) {
            // nothing
        }
        return null;
    }

    /** A public method with this name and parameter count whose first parameter is a UUID or a String. */
    @Nullable
    private static Method find(Class<?> cls, @Nullable String name, int params) {
        if (name == null || name.isBlank()) return null;
        for (Method m : cls.getMethods()) {
            if (!m.getName().equals(name.trim()) || m.getParameterCount() != params) continue;
            Class<?> p0 = m.getParameterTypes()[0];
            if (p0 != UUID.class && p0 != String.class) continue;
            if (params == 2 && !isNumber(m.getParameterTypes()[1])) continue;
            m.trySetAccessible();
            return m;
        }
        return null;
    }

    private static boolean isNumber(Class<?> c) {
        return c == long.class || c == int.class || c == double.class || c == float.class
                || Number.class.isAssignableFrom(c);
    }

    private static Object idArg(Method m, UUID id) {
        return m.getParameterTypes()[0] == UUID.class ? id : id.toString();
    }

    private static Object amountArg(Method m, long amount) {
        Class<?> c = m.getParameterTypes()[1];
        if (c == int.class || c == Integer.class) return (int) Math.min(Integer.MAX_VALUE, amount);
        if (c == double.class || c == Double.class) return (double) amount;
        if (c == float.class || c == Float.class) return (float) amount;
        if (c == java.math.BigDecimal.class) return java.math.BigDecimal.valueOf(amount);
        return amount;
    }

    @Nullable
    private Object target(Method m) {
        return Modifier.isStatic(m.getModifiers()) ? null : instance;
    }

    @Nonnull
    @Override
    public String id() {
        return "orbis";
    }

    @Override
    public boolean enabled() {
        return ready;
    }

    @Nonnull
    @Override
    public String format(long amount) {
        return amount + " " + name;
    }

    /** Orbis is called on the calling thread, as before; the future is already finished. */
    @Override
    @Nonnull
    public CompletableFuture<Long> balance(@Nonnull UUID player) {
        return CompletableFuture.completedFuture(balanceNow(player));
    }

    private long balanceNow(@Nonnull UUID player) {
        if (!ready || balance == null) return -1;
        try {
            Object v = balance.invoke(target(balance), idArg(balance, player));
            return v instanceof Number n ? (long) Math.floor(n.doubleValue()) : -1;
        } catch (Throwable t) {
            LOG.at(Level.FINE).withCause(t).log("[SkyIslands] Market: Orbis balance read failed");
            return -1;
        }
    }

    @Override
    @Nonnull
    public CompletableFuture<Boolean> withdraw(@Nonnull UUID player, long amount) {
        if (!ready || withdraw == null) return CompletableFuture.completedFuture(false);
        long have = balanceNow(player);
        if (have >= 0 && have < amount) return CompletableFuture.completedFuture(false);
        return CompletableFuture.completedFuture(call(withdraw, player, amount));
    }

    @Override
    @Nonnull
    public CompletableFuture<Boolean> deposit(@Nonnull UUID player, long amount) {
        if (!ready || deposit == null) return CompletableFuture.completedFuture(false);
        return CompletableFuture.completedFuture(call(deposit, player, amount));
    }

    private boolean call(Method m, UUID player, long amount) {
        try {
            Object v = m.invoke(target(m), idArg(m, player), amountArg(m, amount));
            return !(v instanceof Boolean b) || b;
        } catch (Throwable t) {
            LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Market: Orbis " + m.getName() + " failed");
            return false;
        }
    }
}
