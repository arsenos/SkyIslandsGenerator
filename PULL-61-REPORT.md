# Pull #61, version 0.41.0 (January 2, 2027, branch pull-61)

It compiles, and all 51 automatic test files pass. **Nobody has seen any of it in the game yet.**

## What is in it
1. **Flying mounts, finished.**
   - Your first mount is a gift: the ghost, the bat or the kite, with "are you sure".
   - New wings for the Crystal Coffin Kite and the Ghost Pirate Boat.
   - All six fly up to height 318. A and D go sideways; with Alt they steer the slide.
   - The mouse wheel (or Page Up and Page Down) moves the camera in 10 steps, remembered per mount.
   - Standing still, you look all around without turning the mount.
   - 34 own sounds, wind in your ears when you go fast, a dust trail only in forward flight, a goodbye move.
2. **The ten shops, finished:** French, help, signs, and a notice board (`/i news`). Boards are put up by hand with `/iadmin board spawn <name>`.
3. **Goblins of the World portal** have names and say things over their head in your language. The juggler does a cartwheel, the trumpets send you away.
4. **Wild ghosts** Tick, Tock and Dong: at night, on the lobby and the market. They look at who walks calmly and fade from who runs. All three met gives the title Ghost Friend. **Off** until `/iadmin ghosts on`.
5. **The lobby's clock turns:** `/iadmin clock on` at the foot of the tower. Game time, real time or fast; the same for everybody. `off` puts the 48 old hand blocks back. **Off** until you type it.
6. **Founders get 400 blocks more:** 1200 wide at the start, 1800 at the top rank. Later packs only need `Founders.moreWidth`.
7. **Donator looks** (`/iadmin donator`): a tag and a name color, 20 places, no power and no payment. The Founder's gold wins.
8. **A vote gives 10 coins** on a new server. A server that has its own `market-config.json` keeps its number.
9. **Wind corridors are off** (`"corridorsOn": false` in `wind.json`). The code stays.
10. **The goblin pilots are two thirds of their old size,** so you see the player behind them. The ghost has no pilot.
11. **Three more lobby pieces:** `/iadmin piece ranks` (the rank wall, in front of you, with its ten pictures already in it), `/iadmin piece dock` and `/iadmin piece hut` (they go to their own spot at the landing tower, and only when that tower is where it should be).
12. **`/iadmin piece undo` works after a restart too:** the last 50 pieces are kept in `lobby-pieces.json`. The pieces of before this version are not in it.

## Picks made without asking
The gift is one of the three small mounts. Zoom has 10 steps. Donator colors: brass, silver, violet. The goblins that laugh and eat stay silent. The ghosts are small sheet ghosts in teal, purple and gold; meeting all three gives a title, not a card picture. The clock shows game time first.

## Only the game can tell
- Do the wind socks, the crystal and the lamps of the dock and the hut look right? Are the rank pictures straight?
- Do the mount keys and the mouse wheel work while you sit?
- Do the clock's hands turn to the right? If not: `/iadmin clock flip`.
- Are the mount sounds too loud? They were made by a program and nobody has listened to them.

## Not in it
- Portal repairs (trigger spot, missing step, goblin size, survival way back), world map parts 2 and 3, the ranks, the hub, the lobby and market on the real server (Prefab Building does that).
- The arrival boat still stops above the landing. Mooring it at the new dock comes later.
- The fishing goblins can't pull their hat down: that needs a new animation.
- The notes for Claude (`CLAUDE.md`, the skill) are not in this pull: Samuel's folder has unsaved changes in them, and a pull would be blocked.
