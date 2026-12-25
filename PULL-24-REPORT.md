# Pull #24: the Clockwork look, part 2: every other menu (version 0.16.0)

Branch `pull-24`, on top of `pull-23`. Not merged. The whole plan: [VISUAL-UPGRADES.md](VISUAL-UPGRADES.md).

After this pull, every menu of the mod has the Clockwork look, and the weak parts of the Testing Checklist are fixed.

## Every item, before and after

| # | Item | Before | After |
|---|---|---|---|
| 1 | Text fields, lists to pick from, sliders, scrollbars | Thin lines, a small gold dot, Hytale's own scrollbar | Sunk metal fields with a gold edge, a gear as slider handle, a gold scrollbar that turns teal while you drag it |
| 2 | Small square keys (+, -, ?, OK, X, page numbers) | Dark boxes | Small metal keys in the four colors |
| 3 | Island creator | The longest and plainest page | A gold plate with a turning gear per section, metal rows, the PvP button is red when it turns PvP on and teal when it turns it off |
| 4 | Island map | Flat squares, dark side panel | Thick gold and copper frame around the map, plates for the legend and your pick, crystals of color in the legend. The map's colors mean the same as before |
| 5 | Island settings (4 tabs) | The open tab had ">" | The open tab is gold. A gear per line: green = on, or the friend is online. Remove and Turn off are red, Allow is teal |
| 6 | Shared chests | Dark table with a small tick | A gear and a Yes or No key per chest; the friend's own gear says if they are online |
| 7 | Character and Island Cards menu (still off in the game) | Dark form | The card in use has a bright row and a green gear; the picked picture is gold |
| 8 | Language | Small dark box | Small frame, two gold keys |
| 9 | Market guide | Text on dark | One plate with a crystal per step, the open tab is gold |
| 10 | Market stall | Names only, made from file names, in English | A picture of each item, its real name in the language of the player's game, a gold Buy key (gray when sold out) |
| 11 | Welcome pages | The buttons were wider than the page | Three gears count the pages, and all buttons fit |
| 12 | Testing Checklist (`/testlist`, admins) | Its own dark look | Gold frame, a progress bar that ends in a gear, a crystal per test (teal = OK, red = X), the count per group, the picked reasons in gold |

## The fixes in the Testing Checklist

- **"Get it" gives the real items.** It worked for 1 test, now for 34 (and for 5 of the new ones): the seven animal eggs, stairs and a door for the griefing test, a
  bucket, chests and so on. Each item name was looked up in Hytale's files. The row shows the item's picture and name.
- **Bug fixed: the licence from "Get it" disappeared.** The mod takes back licences that don't belong to an account, so the one from the
  button was gone after a few seconds. The button now gives you your own licence, or says that you already have it.
- **The block's name.** The list says which block you look at, and the report of an X has its name (it only had the place).
- **The recent errors work now.** They never did: Hytale's log doesn't pass anything on in the way the old code listened. The new code uses
  Hytale's own way, and a test proves it with Hytale's real log.
- **A key opens the list: F10.** Hytale lets a mod add keys. It has a name in Hytale's Controls settings and can be changed there. Every
  player sees that line in their Controls, but the key only works for admins.

## Texts

English and French for every new text. The Testing Checklist stays in English (admins only). New on the Discord feature list: "Pictures at the stalls" (the mod posts it
itself at the next start). What's new: three lines. Testing Checklist: 16 new tests in "16. The Clockwork look".

## Tests

- Build: passes. All 13 plain-Java tests pass.
- The mod starts on the test copy (`C:\SkyIslandsTestRun`), and Hytale loads our key. The last small changes after that start (names in the player's language, two picture
  names) were only built and tested, not started again.
- Every menu was drawn with our preview program, in English and French: no text is too long. The pictures are in "Clockwork previews\Pull 24" on the desktop.
- **Not checked:** the real game. No player has opened these menus yet. Above all: dragging the slider gear, the long lists, the item pictures, if F10 is free in
  Hytale (I found no list of its default keys), and if the key reaches the server.

## Good to know

- 18 old pictures that no menu uses any more are gone (wings, old gold lines, old list boxes). They are still in Git.
- The slider has no teal fill: Hytale's documentation names one, but Hytale never uses it, so I left it out.
- Nothing about money, islands or worlds changed.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
