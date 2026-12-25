# Pull #30: a border you can't miss, one chat always on, the I key (version 0.22.0, Dec 25, 2026)

Sam's list of Dec 25. It holds Pull #29 too (version 0.21.0, see `PULL-29-REPORT.md`): merging this one brings both.

| # | Item | Before | After |
|---|---|---|---|
| 1 | Show my border | Sparks only, and Sam saw nothing | **Walls of light on all four sides, for 10 seconds:** a golden lattice with purple glass, a teal crystal on every bar, a copper post with a purple crystal on each corner. The lattice is close (every 4 to 8 blocks) near the player and wider far away, so it looks the same around a small and a very big island. Only the player who asked sees it. The gold sparks and the turning gears are still there, on the walls |
| 2 | Coming close to the edge | Soft gold glows, never seen | The glows, plus small gold and teal cubes of light that fade out. They need no particles |
| 3 | The border button far from home | In the lobby it gave numbers and showed nothing; in the open sky it drew the border of island 1, however far away | Your closest island when its edge is within 300 blocks, else a line that says to go there first with `/i home`. The chat line no longer lists x and z, only the size |
| 4 | Both chats off | Possible, and then nobody could talk with you | One of the two always stays on. Switch the last one off and the other comes back by itself, with a line that says so, in the menu and with `/chat`. A player who already had both off gets the chat of their own language back at the next start |
| 5 | The chat you talk in is off | Your lines still went there, and you didn't see the answers | Your lines go to the chat that's on, and a line says which one |
| 6 | The I key | Did nothing | Opens the island menu, the same as `/i`. Each player can pick another key in the game's Controls settings. When another page is open, the key does nothing |

**Why the border wasn't seen (three versions long):** Sam stood on their own island each time and the server did send the sparks, 17 blocks away. But they started fully see-through, and Hytale
multiplies the rest by that. None of Hytale's own 2445 effects starts that way. Pull #29 fixed the sparks. This pull no longer counts on sparks: the walls are Hytale's own see-through shapes, sent
the way its server sends them to one player for its wilderness areas.

**Two switches in `social.json`** (both on; restart after a change): `borderWalls` (false = sparks only) and `menuKey` (false = the I key does nothing).

**Every text is in English and French.** News, the feature list for Discord, the help line and the Testing Checklist are up to date.

**Checked:** builds, all 16 tests pass (one is new: `BorderTest`, for the walls, the chats, the key, and that no effect of ours starts see-through again). It starts on the test copy, which loaded the key, and
a made-up player with both chats off got one back. The walls were drawn outside the game from the player's eyes, by day and at night (`tools/clockwork/BorderPreview.java`).

**Nobody has seen it in the game yet.** Not certain until then:
- how bright the walls are in the game's own light;
- whether Hytale sends the I key while a player types in the chat. It shouldn't, the letters go to the chat box; if a menu jumps in while typing, set `menuKey` to false.

**Test first:** press I, then Show my border from the middle of your island, then Help: switch both chats off.
