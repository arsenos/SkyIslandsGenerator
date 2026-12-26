# Pull #47, version 0.34.2

The repair of the chat keys (Pull #46) for the other switches that worked the same old way. Sam's yes, Dec 26, 2026.

## What changed
A key now says "on" or "off", never "the other way", so a press that counts twice no longer undoes itself:
- **Visitor permissions** of an island: doors, chests, lamps, picking up items, PvP, open or closed.
- **Chest ticks:** which chests a trusted friend may open. This one mattered most: a tick that jumped back could leave a chest open to a friend. It wasn't in the question to Sam, it's the same repair.
- **Island music page:** Off for me and On for me.

Nothing looks different.

## The Testing Checklist, line by line (ChecklistShowtime)
All 283 tests compared with what the mod does now:
- **Corrected (6):** the skip button (the language and the trailer come first now), Explore (six buttons), Help (Report a problem), the red licence window, the Visitors page, the lobby boards.
- **Taken out (5):** three about boards that were replaced in Pull #38, one about a question that is now the red window, one that was in the list twice.
- `CLAUDE.md` holds the list of our names, and what ChecklistShowtime does.

## Looked for, not built yet
Nothing planned is left to code. `VISUAL-UPGRADES.md` still said "Later" for sparks at the gate, on a saved card and on a sale, and for leaves: all are in the mod since Pulls #26 and #39. Its lines are corrected.

## Checked
- The build and the automatic tests. New: `SwitchTest` sends every visitor switch and a chest tick 1 to 4 times.
- On the test copy, with the other mods: it starts without an error of ours.

Last gate passed before the live server: 6.

## Only the game can show
`/testlist`: "Switches stay put", and "Chest ticks stay put" with a second player.

## How to undo
Undo this pull's merge on GitHub and build again.
