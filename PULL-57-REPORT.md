# Pull #57, version 0.38.0: two music menus, and an island's first song (Dec 27, 2026)

Two rows of Sam's list, built like the drawings Sam approved.

- **An island's song plays once.** It used to loop. Now each visitor hears the island's first song once, when they arrive. Then its other songs follow in random order, never one of the last 4, with a pause in between (15 seconds, 15 more after each song, 5 minutes at most). Whoever leaves and comes back hears it again, except within a minute: that's the same visit.
- **My island's music** (`/i music` on your own island): "Play first" picks the first song and turns gold; press the gold one to have no first song. On and Off pick the playlist. It counts for everybody on the island. A new island starts with all our songs on. This replaces Play and Stop.
- **Songs I hear** (`/i music` anywhere else): the songs for your own ears, volume and mute. The menu says that on an island you hear what its owner picked.
- Each menu has a button to the other one. Not on your island? The menu says which island it is about.
- **Lobby and market:** an admin who stands there gets the same menu ("This island's music") for that place.

## Changes to know about
- On somebody's island your own On and Off no longer count, only volume and mute.
- An admin can no longer change the music of another player's island from this menu.
- The switch for Hytale's music in My settings says the new rule.

## Why Play did nothing for Sam in the lobby and on the market
Those keys are for admins, and the server didn't count Sam as one for our mod. LuckPerms replaces Hytale's own permissions: with it, `op add` keeps the operator group in memory only and doesn't give `skyislands.admin`. This was read in the files of both, not tried. It's no fault of the menu, so this pull doesn't change who is an admin. The fix is one line in the server console, and it stays after a restart:

    lp user Arseno permission set skyislands.admin true

## Checked
- It compiles, and so does the changed test (`TurnsTest`). Both menus were drawn from the real files, in English and French. No tests were run, no test copy (Sam). Nobody has seen it in the game yet.

## To look at in the game
- `/i music` on your island, Play first: the song starts within about 8 seconds, once, then others follow after a pause.
- The button to Songs I hear, and back.
- After the console line: `/i music` in the lobby and on the market.
