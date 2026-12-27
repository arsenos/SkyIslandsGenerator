# Pull #53, version 0.37.2: Enter for our chat, with one change by the player (Dec 27, 2026)

Sam, Dec 27: tell the player to unbind Hytale's chat key instead, and let Enter open our chat once that's done.

- Our chat has a second key of its own, **Enter**, beside T (`SkyIslands_Chat_Enter`). While Toggle Chat still has Enter, Hytale's box opens as before.
- The page **Open the chat with Enter** asks for one change only: unbind Toggle Chat. Its third step is now "Back in the game, press Enter".
- Testing Checklist, What's new and the names in the game's Controls: English and French.

## Checked
- It compiles. No tests and no test copy (Sam: "no testing").
- Not known until somebody tries it: whether the game gives Enter to our chat once Toggle Chat is unbound.

## The chat fades to nothing (Sam, Dec 27)
- 10 seconds after the last message the chat fades for 5 seconds and is then completely gone. Before, it stayed at 75% see-through.
- A new message, or T, brings it back in full. Chat settings, Auto-hide Off, keeps it on the screen always.
- The fade goes by 5%, about four steps a second. 1% (Sam asked for it if possible) would redraw the whole chat 20 times a second for each player: the game can't fade a whole layer by itself.
