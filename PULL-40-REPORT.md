# Pull #40, version 0.31.0

The trailer, live in the game. One item, asked for by Sam on Dec 26, 2026, in the TRAILER thread.

## What changed
| # | What Sam asked | What was made |
|---|---|---|
| 1 | One film, with the sound | The trailer plays in the game with its voice and music, 63.6 seconds, English or French. The poem's lines stand at the bottom. A new player sees it after the language menu, before the boat |
| 2 | "Watch the film just restarts the trailer" | The key Watch the film on Top islands, and `/i topfilm`, play the same film again. It's there without votes too |
| 3 | The lobby and the market first, then the players | Night sky, lobby in the mist, market, six islands, two islands in the evening light, back to the lobby, up into the night, then logo, name and slogan |
| 4 | "Changes week from week", more than 3 | This week's six best voted open islands, sixth to first, as they are at that moment. Each has a sign: place, name, owner, votes |
| 5 | Takes of 3 to 8 seconds, about 1 minute | 13 takes of 3 to 7.5 seconds, each on a beat of the sound |

It replaces the 20-second first film and the film of the top three islands (Pull #39). The film of an island on a first visit stays.

## Claude's picks
- **Fewer than six voted islands:** the best ones come back from another side. Only their last time shows their place.
- **No votes at all:** the widest open islands, without a place.
- **Time of day:** it passes during the film: night, morning, day, evening, night. Only for who is watching.
- **"Islands in a row" (29.6 s):** the game only loads land around the player, so many islands can't stand in one picture. It shows two islands in the evening light, one after the other. For the same reason, the climb at the end shows the lobby and what's near it.

## How it stays on time
- The picture follows the clock of the sound. The server loads the next islands while the ones before are on the screen.
- When land still comes late, the screen stays black longer (1.3 seconds at most) and the camera starts in the middle of its path. The next cut is on time again.
- After each showing, the server's log says how long every cut stayed black.
- **Picture early or late?** Change `soundStartsAfterMs` in `films.json` (150 = 0.15 second). No restart needed.

## A new French voice
The French voice is a stand-in. The final one goes over these two files, same names, then build:
- `src/main/resources/Common/Music/SkyIslands/FR_Trailer_Narrator_Cinema_1.ogg`
- `src/main/resources/film/FR_Trailer_Narrator_Cinema_1.srt`

The logo on the last screen is a stand-in too. It's drawn by `tools/clockwork/EndCard.java`.

## Checked
- The build and all automatic tests. `FilmTest` now has 740 checks: the cuts, the islands per slot, the subtitles, and every camera over 16 made-up islands.
- On a copy of the live server: it starts without errors, it knows both sounds, and `/iadmin ambienttest` loaded and planned the whole trailer on the real islands: 13 cameras, 0.2 to 2.6 ms each, never inside anything. All the land was there in 8 seconds.
- The sign and the last screen, drawn in English and French.

## Only the game can show
No player could join the test server, so **nobody has seen or heard it yet**: whether sound and picture start together, how long the cuts stay black, how loud the voice is, and how it looks. Four new lines in `/testlist` (0.31.0). The voice follows the Music slider of the game.
