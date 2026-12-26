# Pull #45, version 0.34.0

Action Prompts, asked by Sam on Dec 26, 2026: small, half see-through key hints at the bottom right, like Cyberpunk's. Sam picked the teal ones from the drawing.

## What changed
- **Key hints on the screen.** Up to five lines, each with words, a small purple icon and a teal key. They change with what the player is doing:

| Doing | Lines |
|---|---|
| Walking | Menu I, Inventory Tab, Map M, Chat Enter |
| No island yet | Make your island I, in the place of Menu |
| Falling with a glider in the hand | Open the glider (left mouse button), alone |
| On a balloon or a whale | Step off F, Menu, Map |
| Looking at a player who has a Character Card | See their card F, Menu, Inventory, Chat |
| Swimming | Swim up Space, Menu, Map |
| Admins, walking | Testing Checklist F10, above the others |

- **Hytale's own two lines (Inventory, Map) sat in the same corner.** Ours take their place. With a block in the hand, while gliding, or on an animal, Hytale's list has more to say: it comes back, and ours moves above it.
- **A switch:** My settings, Key hints, On or Off, for that player alone. It is saved. `actionPrompts` in `social.json` turns them off for everybody.
- Hidden during the film, the arrival, the builder's view, and while dead.
- A change must hold for about half a second, so a jump or a glance doesn't make them blink.
- English and French.

## Checked
- The build and the automatic tests. New: `PromptsTest` goes through all 256 situations, and compares the screen file, the pictures and our own two keys.
- The seven situations drawn from the real screen file, in English and French.
- On the test copy, with the other mods: it starts without an error of ours.

Last gate passed before the live server: 6.

## Not checked, only the game can show
Nobody was on the test copy, so no player has seen the hints on a real screen yet. `/testlist` has 4 tests: the hints, how they change, the switch, and the card of another player. The heights above Hytale's own list and above a weapon's icons were worked out from Hytale's files.

## Good to know
A server can't read which keys a player picked in Hytale's Controls. The hints show the keys Hytale starts with. Enter for the chat and Tab for the inventory come from players' guides on the web, not from Hytale's files.

## How to undo
`"actionPrompts": false` in `social.json` and a restart: Hytale's own list is back.
