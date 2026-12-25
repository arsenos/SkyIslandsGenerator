package com.skyislands.market;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * Pull #22 tests: a stand-in for EssentialsPlus's static EconomyProvider (same method names and types), so the
 * money adapter can be tried without the server. Tests set what each call returns.
 */
public final class FakeEconomyProvider {

    public static volatile boolean available = true;
    public static volatile Supplier<CompletableFuture<Double>> balance = () -> CompletableFuture.completedFuture(50.0);
    public static volatile Supplier<CompletableFuture<Boolean>> has = () -> CompletableFuture.completedFuture(true);
    public static volatile Supplier<CompletableFuture<Double>> increase = () -> CompletableFuture.completedFuture(10.0);
    public static volatile Supplier<CompletableFuture<Double>> decrease = () -> CompletableFuture.completedFuture(10.0);
    public static int decreaseCalls;

    private FakeEconomyProvider() {
    }

    public static void reset() {
        available = true;
        balance = () -> CompletableFuture.completedFuture(50.0);
        has = () -> CompletableFuture.completedFuture(true);
        increase = () -> CompletableFuture.completedFuture(10.0);
        decrease = () -> CompletableFuture.completedFuture(10.0);
        decreaseCalls = 0;
    }

    public static boolean isAvailable() {
        return available;
    }

    public static CompletableFuture<Double> getBalance(UUID id) {
        return balance.get();
    }

    public static CompletableFuture<Boolean> hasBalance(UUID id, double amount) {
        return has.get();
    }

    public static CompletableFuture<Double> increaseBalance(UUID id, double amount, String reason) {
        return increase.get();
    }

    public static CompletableFuture<Double> decreaseBalance(UUID id, double amount, String reason) {
        decreaseCalls++;
        return decrease.get();
    }
}
