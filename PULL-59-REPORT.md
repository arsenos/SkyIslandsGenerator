# Pull #59, version 0.40.0 (Dec 27, 2026)

Sam: "go for everything on the list", "with the new songs", "all 5", "old versions out", "music level is too low. allow much more max volume".

1. **Button colors.** Three new ones: orange (name, cards, achievements, titles), ice (island info, stats, settings), lime (music, nothing else). Blue is now visitors, friends and Discord. As on the second drawing. Explore was not in the drawing: it still has five purple buttons.
2. **Music in the menus.** Island music in the menu opens only your island's music. My settings has The Isles Music and Hytale Music side by side: Enabled or Disabled, and a lime Songs button. Songs opens a list of that side: Play now (once, only for you, also on an island) and Playlist On or Off. Without an island the menu has no Island music button, and `/i music` opens My settings.
3. **Lobby and market for admins.** On top of Your islands, in `/i list` and in `/i delete`: Visit and Island music, no Delete. Other players don't see them there.
4. **Five new songs** in place of the old ones, same names: Gears Turning, Golden Morning, Lantern Night, Midnight Gate, Open Sky. Gears Turning is also inside the mod; the other four are files in the server's `Songs` folder. They measure as loud as the old ones, Gears Turning about 2 dB less.
5. **Louder music.** Our songs were 15 dB below the trailer, because they hung under Hytale's in-game music, which is turned down 14 dB. Now 100% is about the trailer's loudness, about 5 times what it was, and the slider goes to 200%. Who had saved 100% gets the new 100%.

## Checked
- It compiles. The automatic tests pass, except FilmTest and PicturesTest, which failed the same way before this pull.
- The menus were drawn from the real files, in English and French.

## Not checked
- Nothing was started: no test copy, no live server (Sam's new rule, now in CLAUDE.md). Nobody has seen or heard this in the game. The volume above 100% is within what Hytale's files allow, but only the game can show how it sounds.

## To install
The new songs have to be in the server's `Songs` folder before it starts. The old ones are kept in `C:\HytaleBackups\manual\songs-before-0.40.0`.
