# Pull #42, version 0.32.0

Music buttons in My settings. One row from Sam's list, built while he was out (Dec 26, 2026: "build and code and test all u can").

## What changed
| # | What Sam asked | What was made |
|---|---|---|
| 1 | "Buttons to turn our music down" | Quieter: 25 percent less each time, down to 25 percent |
| 2 | "Turn it up" | Louder: up to 150 percent. 100 is how loud it was |
| 3 | "And mute it" | A green On key that turns into a gray Muted. The song stops for that player only, and the game's own music comes back |

The row is called Island music, in My character, My settings, under the two chats. It counts right away, only for who presses it, and it's saved. French: Baisser, Monter, Coupée.
The mute is the same switch as Off for me on the Island music page (`/i music`), so both always say the same.

## Claude's picks (say so if you want them different)
- Steps of 25 percent, from 25 to 150.
- Copper keys, because they do something right away. Gray when there is no step left, or when it's muted.
- The trailer doesn't follow these buttons: its voice is in the same sound. The game's own Music slider still changes everything.
- Songs of another pack in `songs.json` follow the buttons only when their container uses `"AudioCategory": "AudioCat_SkyIslands_Songs"`.

## How it works
All our songs are in a sound category of their own. Each player's game gets that category with their own volume, so the song goes on and only gets louder or quieter.

## Checked
- The build and 20 automatic tests. New: `LoudnessTest` (steps, volume, all 27 songs). `FilmTest` now runs with the others too.
- The page, drawn in English and French: every word fits.
- On the test copy, with the other mods: it starts without errors, and `/iadmin ambienttest` makes the volume message for every step.

Last gate passed before the live server: 6.

## Only the game can show
Nobody has heard it yet. `/testlist`, Music buttons in My settings:
1. The volume changes while the song goes on, without starting it again.
2. Muted stops the song for you only.
3. Leave and come back: your choice is still there.

## Not in this pull
"Our own music in the game" waits for Sam: which songs are approved, and which one plays where.

## How to undo
Undo this pull's merge on GitHub and build again. A saved volume does no harm in an older version.
