# Pull #41, version 0.31.1

The final French voice of the trailer. One item, locked by Sam on Dec 26, 2026 ("Lock in deep_5", "Go for french final in the game").

## What changed
| # | What Sam asked | What was made |
|---|---|---|
| 1 | The French final in the game | The new French sound (voice and music) takes the place of the stand-in, under the same file name |
| 2 | Goes with it | New subtitle times, made for this voice. The words of the poem are the same, letter for letter |

Two lines that stood on two rows (13 and 15) now stand on one row. They fit.
The English voice, the pictures, the cuts and the islands are as they were. What's new has one line about the voice, in both languages.

## Checked
- The build, the 18 automatic tests, and `FilmTest` (740 checks).
- Sound: Ogg Vorbis, stereo, 44,100 Hz, 63.6 seconds, as long as the English one, so the cuts stay on time.
- On the test copy (with the other mods): it starts without errors, and `/iadmin ambienttest` planned the whole trailer.

Last gate passed before the live server: 6 (together with the other mods).

## Only the game can show
1. Set your language to French, then Top islands, Watch the film (or `/i topfilm`): the new voice speaks.
2. The lines at the bottom come and go with the voice.
3. The picture changes on the beat. Early or late? `soundStartsAfterMs` in `films.json` moves it, no restart needed.

## Still a stand-in
The logo on the last screen (`tools/clockwork/EndCard.java`).

## How to undo
Put back the two files from Pull #40 (`FR_Trailer_Narrator_Cinema_1.ogg` and `.srt`) and build again.
