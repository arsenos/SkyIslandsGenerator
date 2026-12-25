package com.skyislands.market;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Pull #22: one purchase after the buyer has paid. It ends in exactly one way: the item is given, or everything is undone
 * (the item goes back if it was taken out of the chest, and the money goes back once), whatever goes wrong in between.
 * Plain Java, so it can be tested without a server.
 */
final class Sale {

    private final Runnable putBack, refund;
    private boolean taken, over;

    Sale(Runnable putBack, Runnable refund) {
        this.putBack = putBack;
        this.refund = refund;
    }

    /** The item is out of the chest. */
    void taken() {
        taken = true;
    }

    /** The buyer has the item: from now on nothing is undone. */
    void given() {
        over = true;
    }

    /** Puts the item back and gives the money back, once. False when the sale was already over. */
    boolean undo() {
        if (over) return false;
        over = true;
        try {
            if (taken) putBack.run();
        } finally {
            refund.run();
        }
        return true;
    }

    /** Starts a payment; an error on the way becomes a failed answer, never a thrown one. */
    static CompletableFuture<Boolean> start(Supplier<CompletableFuture<Boolean>> payment) {
        try {
            CompletableFuture<Boolean> f = payment.get();
            return f == null ? CompletableFuture.completedFuture(false) : f;
        } catch (RuntimeException | LinkageError e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    /** Runs {@code silent} once if the payment has no answer after this long. The payment itself isn't touched. */
    static void ifSilent(CompletableFuture<?> payment, long ms, Runnable silent) {
        CompletableFuture.delayedExecutor(ms, TimeUnit.MILLISECONDS).execute(() -> {
            if (!payment.isDone()) silent.run();
        });
    }
}
