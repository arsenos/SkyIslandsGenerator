# Pull #43, version 0.33.0

Our own songs in the game, and a folder for them (Sam, Dec 26, 2026).

## What changed
| # | What Sam asked | What was made |
|---|---|---|
| 1 | "A few of our own songs take turns. Never the same song on a loop" | Everywhere in the sky world, for each player apart: a song, about 4 minutes of the game's own music, then another one of ours |
| 2 | "Some places get their own songs, the market island for example" | A song plays everywhere, in the lobby or at the market. Carousel starts at the market. A place without a song of its own gets the ones that play everywhere |
| 3 | "Only use songs Sam has approved" | Every song starts switched off. `/iadmin music`: Listen (only you hear it), Turn on, Other place. Players hear a song once it's on |
| 4 | "Add a folder where I can see the song files and add more" | `C:\HytaleServerTest\Songs`. Every .ogg in it is a song in the list after a restart. Take a file out and it's gone. The page names the folder, and the files that can't be played |

## The folder
- When there is no Songs folder yet, the mod makes it with four songs: Floating Isles Theme, Clockwork Waltz, Gears Turning and Carousel.
- The game plays only .ogg. For a .wav, .mp3 or .flac: put it in the folder and double-click `Add-Songs.bat` there. It makes the .ogg, as loud as the others, and moves the original to `originals`.
- The file's name is the song's name: `Song_Clockwork_Waltz_1.ogg` is Clockwork Waltz.
- Every player downloads all songs in the folder when they join, about 2 MB each, also the ones that are off. Most: 40 songs of 12 MB.

## Good to know
- The song of an island (`/i music`) goes before ours. So do the trailer and Listen.
- They follow the music buttons of My settings, and Muted stops them.
- The two pauses are in `our-songs.json` in the mod's data folder: `pauseEverywhere` (240 seconds) and `pauseInAPlace` (45).
- Admins also get to the page from the Island music page.
- Hytale's own music measures about 14 dB quieter than our files, so ours play 14 dB down.

## Checked
- The build and 21 automatic tests. New: `TurnsTest`.
- The page, drawn in English and French.
- On the test copy, with the other mods: a start without the folder makes it with four songs, a start with ten songs loads all ten, and the .mp3 is named as one that can't be played.

Last gate passed before the live server: 6.

## Only the game can show
Nobody has heard a song in the game yet. `/testlist`, Our own songs.

## How to undo
Turn every song off in `/iadmin music`, or undo this pull's merge on GitHub and build again.
