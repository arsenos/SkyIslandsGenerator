# Pull #36, version 0.27.0

Seven rows from Sam's list, Dec 26, 2026: the lobby boards, the stalls and the Island Cards. Ranks and big islands are Pull #37.

## What changed
| # | Row | What was made |
|---|---|---|
| 1 | Boards as pictures | A night blue panel with stars, a gold frame, a purple title plate and our own letters, drawn when the server starts (`lobby/BoardArt`) and shown as a flat model (`lobby/BoardFace`). Commands and distances are teal, numbers sit in gears. Lines that change use the same letters. A text edited in the game shows at once and joins the panel at the next start |
| 2 | Old wooden boards | All 12 boards, Sky Waypoints too, change once by themselves to dark stone, three gears and crystals, the first time a player is near |
| 3 | Commands on the boards | `/i marché` on the French waypoint board, `/i ally` instead of `/i partner` on both commands boards |
| 4 | My stalls | A card per stall you rent, with goods, distance, My items and Go there. Every key works on the stall you picked |
| 5 | Motto | Your own words, up to 40 letters, on a wider plate, in the list and on Island info. The old list is only the border |
| 6 | Four lines | Things to do, Rumor, House rules, Who lives here, all optional, instead of Roles wanted. Old Roles wanted texts stay in the file |
| 7 | Cards per island | The page names the island. Not on your island with several: choose the island first |

## Picked by Claude
- **Stalls per rank:** 1, 2, 3 and 4 for the four ranks, 4 for staff. Set them with `maxStalls` in `config.json`.
- Under each crystal stands a whole gold block, not a half cap as in the drawing: a big crystal breaks without one.

## Only the game can show
- The panels and letters. The test server can't see them. If they look wrong: `"pictures": false` in `lobby-boards.json`, then `/iadmin board reload`, and the floating text is back.
