# Pull #23: the Clockwork look, part 1 (version 0.15.0)

Branch `pull-23`, on top of `pull-22`. Not merged. The whole plan, 53 items over Pulls #23 to #27: [VISUAL-UPGRADES.md](VISUAL-UPGRADES.md).

The menus get Sam's new look: gears, gold, copper and crystals on a night sky, and buttons that pop. This pull has the shared pieces, the main
menu and the island list. The other menus keep their old layout for now, in the new colors, and follow in Pull #24.

## Every item, before and after

| # | Item | Before | After |
|---|---|---|---|
| 1 | Landing sparkles | Only the wind ring | A gold sparkle burst above the ring when you land on an island |
| 2 | Colors and letters of all menus | Dull gold and gray on near-black | The locked Clockwork colors; letters on metal have a dark outline |
| 3 | Big buttons | Flat gold and dark red boxes | Thick metal keys: gold = main action and buying, purple = travel, teal = friendly, red = danger, gray = locked. They rise and glow when you point at them, and sink when you click |
| 4 | Small buttons | Dark boxes that didn't look like buttons | The same keys, smaller |
| 5 | Page frame | A thin gold line and two wings | Thick gold frame with rivets and a copper inner line, three turning gears on top, stars |
| 6 | List rows | Plain dark strips | Metal plates with rivets; your own islands are brighter with a gold edge |
| 7 | Main menu (`/i`) | Four columns with 36 buttons at once; one text ran out of the menu | One big gold gear with a purple crystal on top. Four small gears pick the group of buttons; the picked one is gold and turns |
| 8 | Main menu without an island | "Make my island" was one button among many | One big gold button in the middle |
| 9 | Island list: tabs and pages | The picked one had ">" or "[1]" | The picked one is gold |
| 10 | Island list: who is home | Not shown | A gear beside each island: green center = the owner is online, dark = away |
| 11 | Island list: delete question | Dark red box, gold Delete button | Gold frame, teal Cancel, red Delete |

## Texts

English and French for every new text. New on the Discord feature list: "Clockwork menus" and "Who is home" (the mod posts them itself at the next
start). What's new: three lines. Testing Checklist: a new group, "16. The Clockwork look", with 11 tests.

## Tests

- Build: passes. All 13 plain-Java tests pass. They check that every button the code uses is in its menu file, that every picture and every option
  exists, and that every player text has French.
- The menus were drawn with our own preview program: no text is too long, in English or in French.
- **Not checked:** the real game. How the gears turn, how the buttons move, and how sharp the pictures are, only Sam can see. The tests are in `/testlist`.

## Good to know

- All pictures are drawn by `tools/clockwork/ClockworkArt.java` from the color codes in `CLAUDE.md`. Change a color there, run it, and every picture follows.
- Nothing about money, islands or worlds changed.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
