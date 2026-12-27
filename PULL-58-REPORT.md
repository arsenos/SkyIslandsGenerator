# Pull #58, version 0.39.0: the island you stand on becomes the lobby or the market (Dec 27, 2026)

One row of Sam's list, with Sam's answers.

- **`/iadmin set lobby`** makes the island you stand on the new Lobby. Everybody arrives where you stand, new players too: `/iadmin set landing` can still move those alone afterwards.
- **`/iadmin set market`** does the same for the Market.
- **The owner loses the island.** It becomes the server's: only admins build on it, it is in nobody's own islands, and no player's bans or "closed" switch count there. Animals and monsters are removed, like on the first lobby.
- **A red window asks first** and names who loses the island.
- **Undo** goes back to the first lobby or market, and gives the island back with the players its owner trusted. Animals don't come back.

## What follows the new lobby
Return to lobby, coming back to life, the end of a build, being sent out of the survival world, the map, the balloons, the trailer, and where new islands go: as close to the lobby as they can.

## What follows the new market
`/i market`, the map, the trailer, the egg shop, and `/iadmin stall`: new stalls can be made on it. Rented stalls stay on the old market.

## Not in this pull
- The survival portal, the lobby boards and the shrines stay on the first lobby (Sam: later). The distances on the waypoint board still count from that board.
- Walking back through the survival gate still brings a player to the gate on the first lobby.
- When the lobby or market moves on from one player's island to another, the first one stays the server's: Undo gives back only the last one. The server log names the old owner of each.
- The owner gets no message.

## Checked
- It builds. New test `SpotsTest` (it existed, but `run-all.bat` never ran it): ownership, Undo, saving, both on one island, bans.
- The red window was drawn from the real file, in English and French.
- Two older tests fail exactly as they do in 0.38.0: `FilmTest` (the arrival camera) and `PicturesTest`.
- Not started on the test copy, not seen in the game.
