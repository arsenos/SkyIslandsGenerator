# Pull #28: the language button, and buttons for typed commands (version 0.20.0)

Branch `pull-28`. Not merged. It also holds the small fix of `PMBBSR.bat` and `Merge-Pull.bat` (paths with spaces, updating main).

## Job 1: the French button

**What was found**
- The Language button opened its page, but Sam's pick was never saved: `player-data.json` stayed on "en" after two tries. The other player's "fr" was saved.
- Likely cause: the menu closed itself and opened the next page in the same moment. The game answers a closed page with "dismissed". Hytale's server
  applies that answer to whatever page is open by then, so the new page stays on the screen with dead buttons. The server's half was read in Hytale's code.
  That the game answers this way is a conclusion from what we saw, **not proven in the game**.
- The menus do use the saved language. In the menu files, no player text was without French. A few words in the island settings were set without French.

**What changed**
| # | Item | Before | After |
|---|---|---|---|
| 1 | Every button of the gear menu, the lists (Menu, Next, Previous, gold key) and "Back to the shop" | Closed the menu, then opened the next one | The next page takes the old one's place (`ui/OpenPages.run`) |
| 2 | Language button | Closed after the pick | The menu comes back at once, in the picked language |
| 3 | A pick the server can't read | Silently saved English | Nothing is saved, and the log says so. Each pick is one line in the log |
| 4 | Island settings: names of the switches, "build / chests / visit", the title | English for everyone | French for French players |

## Job 2: buttons instead of typing

| # | Item | Where |
|---|---|---|
| 5 | Kick, ban, unban and the list of bans | Island settings, new tab "Visitors". Kick and ban ask "are you sure?" first |
| 6 | Rent, give up (press twice), where, all stalls, chest, stock, set price, stop selling, keeper, collect money | "My stall", from the Market guide. The guide's texts now name the buttons |
| 7 | Chat titles | "My titles" on the Achievements page. `/title` alone opens it too |
| 8 | Report a player | Menu, Help |
| 9 | Skip the arrival ride | A button at the bottom of the screen during the ride. Esc hides it. `skipButton: false` in `arrival.json` turns it off |

`/ic`, `/en`, `/fr` and `/all` stay typed. All the typed commands still work.

## Not sure until somebody tries it in the game
- That the Language button now works (see the cause above).
- Skip button: a layer on the screen takes no clicks in Hytale, so it is a small page. While it shows, the mouse is free for the button, so looking around
  with the mouse may not work until Esc.

## Tests
- Build passes. All 15 plain-Java tests pass, two of them new: `MenuFrenchTest` (texts in the menu files) and `NextMenuTest` (no menu closes itself and
  opens another in one go; it names the four places in the old code; the language is still there after saving and reading again).
- The test copy starts completely and stops cleanly. No player joined it, so no page was opened there.
- Testing Checklist: 8 new tests. Pictures: "Clockwork previews\Pull 28" on the desktop.
