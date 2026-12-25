package com.skyislands.market;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Pull #22, items 1 to 5: the EssentialsPlus money adapter. A slow answer is kept (not a failure), a refusal is a
 * failure, nothing blocks, and "enabled" is asked each time. Uses FakeEconomyProvider (no server).
 * The purchase and payout steps of MarketService need the server and are not covered here.
 */
public class MarketMoneyTest {

    private static int failures;

    static void check(String name, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + name);
        if (!ok) failures++;
    }

    /** Last session, B1 and B7: a sale ends in one way only, and a silent payment is noticed. */
    static void sales() {
        int[] back = {0}, money = {0};
        Sale s = new Sale(() -> back[0]++, () -> money[0]++);
        check("undone before the item was taken: only the money goes back", s.undo() && back[0] == 0 && money[0] == 1);
        check("a second undo does nothing", !s.undo() && money[0] == 1);
        s = new Sale(() -> back[0]++, () -> money[0]++);
        s.taken();
        check("undone after it was taken: item and money go back, once", s.undo() && !s.undo() && back[0] == 1 && money[0] == 2);
        s = new Sale(() -> back[0]++, () -> money[0]++);
        s.taken();
        s.given();
        check("nothing is undone once the item is given", !s.undo() && back[0] == 1 && money[0] == 2);
        s = new Sale(() -> {
            throw new IllegalStateException("chest gone");
        }, () -> money[0]++);
        s.taken();
        try {
            s.undo();
        } catch (IllegalStateException expected) {
            // the money is what counts
        }
        check("the money goes back even if the item can't", money[0] == 3);

        check("a payment that throws is a failed answer", Sale.start(() -> {
            throw new IllegalStateException();
        }).isCompletedExceptionally());
        CompletableFuture<Boolean> open = new CompletableFuture<>();
        CompletableFuture<Void> noticed = new CompletableFuture<>();
        int[] wrong = {0};
        Sale.ifSilent(CompletableFuture.completedFuture(true), 50, () -> wrong[0]++);
        Sale.ifSilent(open, 100, () -> noticed.complete(null));
        try {
            noticed.get(5, java.util.concurrent.TimeUnit.SECONDS);
            check("a payment without an answer is noticed, one with an answer isn't", wrong[0] == 0 && !open.isDone());
        } catch (Exception e) {
            check("a payment without an answer is noticed", false);
        }
    }

    /** The answer if it's there now, else null (never waits). */
    static Boolean now(CompletableFuture<Boolean> f) {
        return f.getNow(null);
    }

    public static void main(String[] args) {
        UUID who = UUID.randomUUID();
        EssentialsPlusCurrency c = new EssentialsPlusCurrency("com.skyislands.market.FakeEconomyProvider");
        FakeEconomyProvider.reset();

        check("enabled while EssentialsPlus is up", c.enabled());
        FakeEconomyProvider.available = false;
        check("off when EssentialsPlus's economy is down (asked again)", !c.enabled());
        FakeEconomyProvider.available = true;
        check("on again when it comes back", c.enabled());

        FakeEconomyProvider.reset();
        check("a paid withdraw is TRUE", Boolean.TRUE.equals(now(c.withdraw(who, 5))));

        FakeEconomyProvider.decrease = () -> CompletableFuture.completedFuture(null);
        check("a refused withdraw (null) is FALSE", Boolean.FALSE.equals(now(c.withdraw(who, 5))));

        FakeEconomyProvider.reset();
        FakeEconomyProvider.decrease = () -> CompletableFuture.failedFuture(new RuntimeException("no money"));
        check("a failed withdraw is FALSE", Boolean.FALSE.equals(now(c.withdraw(who, 5))));

        FakeEconomyProvider.reset();
        FakeEconomyProvider.has = () -> CompletableFuture.completedFuture(false);
        int before = FakeEconomyProvider.decreaseCalls;
        check("not enough money: FALSE and nothing taken", Boolean.FALSE.equals(now(c.withdraw(who, 5))));
        check("not enough money: decrease never called", FakeEconomyProvider.decreaseCalls == before);

        // a slow answer is kept: the withdraw is not decided by waiting, and a later "paid" counts
        FakeEconomyProvider.reset();
        CompletableFuture<Double> slow = new CompletableFuture<>();
        FakeEconomyProvider.decrease = () -> slow;
        CompletableFuture<Boolean> late = c.withdraw(who, 5);
        check("a slow withdraw is still open (not a failure)", !late.isDone());
        slow.complete(45.0);
        check("a withdraw that paid late is TRUE", Boolean.TRUE.equals(now(late)));

        // a slow deposit that is refused late is a real failure
        FakeEconomyProvider.reset();
        CompletableFuture<Double> slowIn = new CompletableFuture<>();
        FakeEconomyProvider.increase = () -> slowIn;
        CompletableFuture<Boolean> dep = c.deposit(who, 5);
        check("a slow deposit is still open", !dep.isDone());
        slowIn.complete(null);
        check("a deposit refused late is FALSE", Boolean.FALSE.equals(now(dep)));

        FakeEconomyProvider.reset();
        check("deposit paid is TRUE", Boolean.TRUE.equals(now(c.deposit(who, 5))));
        check("zero amount is FALSE", Boolean.FALSE.equals(now(c.deposit(who, 0))));

        FakeEconomyProvider.reset();
        FakeEconomyProvider.balance = () -> CompletableFuture.failedFuture(new RuntimeException("down"));
        check("a failed balance read is -1", c.balance(who).getNow(-2L) == -1L);
        FakeEconomyProvider.reset();
        check("a balance read gives the number", c.balance(who).getNow(-2L) == 50L);

        EssentialsPlusCurrency missing = new EssentialsPlusCurrency("no.such.Provider");
        check("no EssentialsPlus: not enabled", !missing.enabled());
        check("no EssentialsPlus: withdraw FALSE, no error", Boolean.FALSE.equals(now(missing.withdraw(who, 5))));
        check("no EssentialsPlus: deposit FALSE, no error", Boolean.FALSE.equals(now(missing.deposit(who, 5))));

        check("the default is off (None)", !new Currency.None().enabled() && Boolean.FALSE.equals(now(new Currency.None().withdraw(who, 1))));

        sales();

        System.out.println(failures == 0 ? "all ok" : failures + " failed");
        if (failures != 0) System.exit(1);
    }
}
