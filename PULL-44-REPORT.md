# Pull #44, version 0.33.1

Two repairs, both from Sam playing on Dec 26, 2026: "Island creation lagged out. and i got kicked", then "Failed to connect to server". His go: "Fix both".

## What changed
| # | What went wrong | Why | Now |
|---|---|---|---|
| 1 | Sam was thrown out, and again each time he tried to come back | An island card with a mood shows a small plate behind its line. The mod changed that plate's picture while playing, and Hytale's own code writes one word of that message wrong ("HorizonzalBorder"). The player's game refuses it and leaves the server. His home island has such a card, and he rejoins there | The 13 plates are ready in the screen file, and the mod only shows the right one. The broken message is never sent. Same on the Island info page |
| 2 | A new island took more than 5 minutes to start | He had just deleted an island 1000 wide. Islands were built and removed one at a time, in the order asked, and that delete took 329 seconds | A new island goes first. The delete pauses, and goes on after |

A new island still waits when the island being deleted is right beside it (closer than 96 blocks), so the two never work on the same land.

## Checked
- The build and the automatic tests. New: 6 checks on the order (`PaceTest`), and `NextMenuTest` fails when that broken message comes back or a mood has no plate.
- The Island info page, drawn in English and French with its plate.
- On the test copy, with the other mods, the same thing again: the same 1000 wide island deleted, a 280 wide one asked 12 seconds later. The new island was ready in 18 seconds, with the delete still waiting.

Last gate passed before the live server: 6.

## Only the game can show
`/testlist`: the card with a mood when walking onto the island (nobody is thrown out), and a new island right after a delete.

## How to undo
Undo this pull's merge on GitHub and build again. The kick comes back then.
