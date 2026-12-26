# Pull #34, version 0.25.0

Ten of Sam's 19 rows under "Next pull" in Notion, Dec 26, 2026: the menus. The boards, stalls and cards are Pull #35, the ranks and big islands Pull #36.

## What changed
| # | Sam's row | What was made |
|---|---|---|
| 1 | Island info | A copper button under the picture turns it: north, east, south, west, the top. The mood is on top of the picture. Style is three short lines, without "..." |
| 2 | Visitors row | The Visitors and Change name tabs are gone from the permissions menu, now called Permissions And Allies. Change name and Visitors are pages of their own, opened from `/i` |
| 3 | Island info and Block log | Island info is blue, Block log pink and beside it. Visitors is beside Visitor permissions |
| 4 | Sixth gear | Commands, under Help, opens All commands at once. The right gears are at the same heights as the left. The button in Help stays |
| 5 | Top islands | The "You" line is gone, the messages stay |
| 6 | Button frame | Gold on all four sides, words and rivets in the middle, on every key |
| 7 | My character colors | Gold cards; teal achievements, stats, first steps, titles; copper licences, stall; blue friends, settings; red I'm stuck; purple lobby |
| 8 | Back | Remembers every step: pages, gears, tabs, groups. Back is beside Close in `/i` when there is a step to go back to. It never repeats an action |
| 9 | Explore first | `/i` and the I key open on Explore, also for players without an island |
| 10 | Lobby, market and landing | Out of Explore. Three commands with Run, under Admin: lobby. They still ask first and can be undone |

- CMBBSR is now called **Showtime** (`Showtime.bat`, `server-scripts/showtime.ps1`), and starts with reading every Notion row and its comments.

## Last gate passed
The build, all 22 tests (`NextMenuTest` walks Back through every step and checks the gold frame), the pages drawn in English and French and looked at, and a start on the test copy.

## Not checked
- Nobody has clicked through this in the real game yet: Back, the turning picture and the new frame. The Pull 34 lines in `/testlist` cover them.

## How to undo
The old mod is `SkyIslandsGenerator-0.24.0.jar` in `C:\HytaleServerTest\old-mods` after the swap. No saved file changed its form.
