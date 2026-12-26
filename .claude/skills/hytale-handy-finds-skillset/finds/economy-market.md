# Economy and market

## EssentialsPlus 1.22.0
- Static class `de.fof1092.essentialsplus.economy.EconomyProvider`, by reflection (`market/EssentialsPlusCurrency`). **[jar]**

  | Method | Answer |
  |---|---|
  | `isAvailable()` | true or false, at once |
  | `getBalance(UUID)` | future, a number |
  | `hasBalance(UUID, double)` | future, true or false |
  | `increaseBalance(UUID, double, String reason)` | future, the new balance |
  | `decreaseBalance(UUID, double, String reason)` | future, the new balance |

- **Only a number means that the money moved.** Null or a failed future is a refusal. **[jar]**
- It works for offline players, and answers on its own threads: go back to `world.execute` before touching items. **[jar]**
- Ask `isAvailable()` each time. It may start after us.
- Switched on with `"currency": "essentialsplus"` in `market-config.json`: the default since Pull #38 (Sam opened buying). `none` = off.
- Its log says "Economy system enabled" and then "Economy system disabled" at every start, also when it is on (a missing `else` in its code). Ask `isAvailable()`. **[server]**
- `startBalance` is 0 and nothing gives money: ours comes from the daily reward and the bounties (`MarketService.earn`). A player it never saw is refused (`PlayerNotFoundException`). **[server]**
- Sell something of our own: `MarketService.charge`, the same safe way as a stall (used by the egg shop).

## Orbis Horizon
- It has no coins that code can use. Rides are paid with life essences. **[jar]**

## How a purchase stays safe (`market/Sale`, `MarketService.finishBuy`)
1. Money first, item after. Between the two, check again: same owner, same price, still in stock, room in the bag.
2. Anything that goes wrong or throws: put the item back if it was taken, give the money back, **once**. The money goes back even if the item can't.
3. After "given", nothing can be undone.
4. **No answer isn't a failure.** After 10 s tell the buyer it's slow. After 2 minutes let them buy again and write player and amount in the log. If the
   payment comes later after all, give the money back.
5. Never repeat a refund or payout that hasn't answered: it could be paid twice. A **refused** one goes on the owed list.
6. Weak spot that's left: a server crash between taking from "waiting earnings" and the answer.

Tests: `MarketMoneyTest` (with `FakeEconomyProvider`).
