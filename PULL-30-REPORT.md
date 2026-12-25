# Pull #30: a border you can't miss, F to ride, every command explained, the I key (version 0.22.0, Dec 25, 2026)

Sam's list of Dec 25. It holds Pull #29 too (version 0.21.0, see `PULL-29-REPORT.md`): merging this one brings both.

| # | Item | Before | After |
|---|---|---|---|
| 1 | Show my border | Sparks only, and Sam saw nothing | **Walls of light on all four sides, for 10 seconds:** a golden lattice with purple glass, a teal crystal on every bar, a copper post with a purple crystal on each corner. The lattice is close (every 4 to 8 blocks) near the player and wider far away, so it looks the same around a small and a very big island. Only the player who asked sees it. The gold sparks and the turning gears are still there, on the walls |
| 2 | Coming close to the edge | Soft gold glows, never seen | The glows, plus small gold and teal cubes of light that fade out. They need no particles |
| 3 | The border button far from home | In the lobby it gave numbers and showed nothing; in the open sky it drew the border of island 1, however far away | Your closest island when its edge is within 300 blocks, else a line that says to go there first with `/i home`. The chat line no longer lists x and z, only the size |
| 4 | Both chats off | Possible, and then nobody could talk with you | One of the two always stays on. Switch the last one off and the other comes back by itself, with a line that says so, in the menu and with `/chat`. A player who already had both off gets the chat of their own language back at the next start. Your lines never go to a chat that's off: they go to the one that's on, and a line says which one |
| 5 | The I key | Did nothing | Opens the island menu, the same as `/i`. Each player can pick another key in the game's Controls settings. When another page is open, the key does nothing |
| 6 | All commands (menu, Help, or `/i help`) | Names with commas between them, no explanation | **A page with one line per command that says what it does**, 134 commands in 14 groups (a player sees 8, a moderator 9). Click a command: a window with what it does, each way to write it, what to type, an example and who can use it. **Run** does it at once. **Write** puts it in the chat box when something is missing, like a player's name: add it and press Enter. Commands that can't be undone ask "Are you sure?" first |
| 7 | Hot-air balloons | A turning gear on two sides | A turning gear in the middle of each of the four sides, all at the same height, on all six colors. No command needed |
| 8 | F on a platform (balloon basket, deck under a sky whale) | Land on it and stand still for a moment | **Look at it and press F: you sit on it**, from the side or from the ground far below, as far as your game shows it (`rideReach`, 240 blocks). A line in the middle of the screen says so: Ride the balloon, with a gold F, or This balloon is full. Up to 16 players per platform, each in their own place. F gets you off, and F while looking at the floor sits you down again. F on a player close by still opens their card, and a door or a chest in front of you keeps the key |
| 9 | Leaving the game on a platform | You came back in mid-air | You are set down on the closest island |
| 10 | The Testing Checklist (`/testlist`) | 193 tests, some about things that are gone or twice in the list | 182: 24 old or double ones out, 26 reworded to how the game is now, 13 new. The old numbers are written down in the file and never used again |

**Found on the way: corrected French never reached the server.** The server kept its own copy of our French from Dec 21, and that copy won from every later correction. At the next start it is put aside as
`fr-messages-old.txt` and the mod's own French counts. Nobody had changed a line in it. The new `fr-messages.txt` is only for lines you want to say in another way.

Also: the Quick start board in the lobby says F instead of the grappling hook, and the French line you get on a ride no longer has an English word in it.

**Why the border wasn't seen (three versions long):** Sam stood on their own island each time and the server did send the sparks, 17 blocks away. But they started fully see-through, and Hytale
multiplies the rest by that. None of Hytale's own 2445 effects starts that way. Pull #29 fixed the sparks. This pull no longer counts on sparks: the walls are Hytale's own see-through shapes, sent
the way its server sends them to one player for its wilderness areas.

**How F works:** the basket and the deck hang below the hit box of the balloon and the whale, so the game never tells the server that a player points at them. The server works it out from where the player
looks. The way up is the one of the arrival boat: a teleport onto the platform, then the game's own passenger seat a moment later. When the last place is taken in between, you are put back where you stood.

**Switches in `social.json`** (all on; restart after a change): `borderWalls` (false = sparks only), `menuKey` (false = the I key does nothing), `rideKey` (false = no F on platforms), `rideReach` (4 to 320 blocks).

**Every text is in English and French.** News, the feature list for Discord and the Testing Checklist are up to date.

**Checked:** builds, all 18 tests pass. Three are new: `BorderTest` (the walls, the chats, the key, and that no effect of ours starts see-through again), `GuideTest` (every command of the mod is explained in both
languages, and every Run and Write leads to a command that exists) and `HopTest` (20,000 looks from the ground at platforms up to 190 blocks high and 120 to the side: all found). It starts on the test copy without an error of ours. The walls,
the pages, the balloon and the F line were drawn outside the game.

**Nobody has seen it in the game yet.** Not certain until then:
- how bright the walls are in the game's own light;
- whether Hytale sends the I key while a player types in the chat. It shouldn't, the letters go to the chat box; if a menu jumps in while typing, set `menuKey` to false;
- how the hop from the ground to a deck far above feels.

**Test first:** press I, then Show my border from the middle of your island, then Help: switch both chats off, then All commands. For F: `/testlist`, group 7, the button there brings a balloon.
