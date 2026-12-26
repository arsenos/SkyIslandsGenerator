# Pull #37, version 0.28.0

Two rows from Sam's list, Dec 26, 2026: wider islands for higher ranks, and big islands that don't slow the server. The last planned pull.

## What changed
| # | Row | What was made |
|---|---|---|
| 1 | Widest island per rank | 800, 1000, 1200 and 1400 blocks for the four ranks, 3000 for admins (was 1500). The live `config.json` changes by itself, once; numbers an admin sets after that stay |
| 2 | Room for busy moments | The builder looks every tick at how much time the world has left (`build/BuildPace`): 12 ms at most, less when the world is busy, nothing when it is behind, and never more than 2 seconds of waiting in a row |
| 3 | An island's shape | Calculated once, on a thread of its own, right after the start and when an island is ordered (`worldgen/ShaperCache`), so the world doesn't stop for it. For 3000 wide that is up to 2 seconds |
| 4 | Show my border | On a wide island the walls are taller (up to 160 blocks) and their lines thicker, so you see them from the middle, over the hills |

Existing islands keep their size and their land. Neighbors keep the same open sky between them, whatever the width.

## Measured on the test copy
With a copy of the real world and nobody online. A tick may take 33 ms.

| Width | Making it | Work per tick while making | Deleting it | Work per tick while deleting |
|---|---|---|---|---|
| 800 | 2 min | 7 ms, worst 64 | 3 min | 8 ms, worst 93 |
| 1400 | 5 to 8 min | 8 to 10 ms, worst 43 | 12 min | 10 ms, worst 26 |
| 3000 | 4 min | 4 ms, worst 26 | 33 min | 7 ms, worst 38 |

Ticks over 33 ms: 15 of 3764 (making 800), 30 of 5164 (deleting 800), at most 2 of about 10,000 for 1400, 1 of 59,403 for deleting 3000. The time depends on how much of the land was already there: land nobody has seen is made later, when somebody walks there.

- **Land made by walking:** 1 to 4 ms per tick on average and 23 at worst, 25 chunks wide, four rows a second. The game itself already limits how much land each player loads. So nothing was slowed there.

## Only the game can show
- How it feels with several players on. The new lines in `/testlist` (group Island) say what to look at.
