# Pull #35, version 0.26.0

Repairs only: ten rows from Sam's two videos and his tests, Dec 26, 2026. The boards, stalls and cards are Pull #36, the ranks and big islands Pull #37.

## What changed
| # | Row | What was made |
|---|---|---|
| 1 | Menu flash, black Island info | A new picture makes the player's game put all its pictures together again, and an open page flashes or goes black meanwhile. New pictures now go out only while no page is open (`cards/PictureSender`), the likely ones ahead of time, all five sides of an island in one go |
| 2 | Menu beside Back | A Menu button on every page with a Back, straight to `/i`. Only the language page of a new player has none |
| 3 | My stall | No "rent" button when no stall is free |
| 4 | Texts that didn't fit | Paragraphs of the Welcome page and the market guide grow with their text; the question on the map is much shorter; long names on cards have room |
| 5 | `/i` opens on the last gear | Explore the first time after joining, then the gear you were on |
| 6 | Small texts | `/i` instead of `/island` in every text, tips and boards too. The rules page has its title once. Two lines that were blank in English are back (My settings, Change name) |
| 7 | "Red leaves" by the lobby | Not leaves: lava and water left in the air by islands deleted before the evening of Dec 21, when deleting took only the blocks. `build/OldWater` clears the open sky once, gently, and never touches land of an island, the lobby or the market |
| 8 | List pages | Teal = opens a page, gold = does something. My titles is as tall as its list |
| 9 | Eight old tests | Same tests, new texts |
| 10 | Own words with an X | A box and Save under the six reasons. The words show under the test and are in its report |

## Found on the way
- **Four text boxes sent their own name instead of what was typed:** name your island, the price on My stall, Report a player, Add a test. The game fills in a value only for a key that starts with `@`. `NextMenuTest` checks every box now.

