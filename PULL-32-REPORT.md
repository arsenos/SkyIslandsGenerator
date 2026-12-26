# Pull #32, version 0.23.1

Sam's report, Dec 25, 2026, right after 0.23.0 went on the server: most pictures in the menu were a red X on white. Sam said go for this fix, and for the new name CMBBSR.

## What was wrong
- A player's game puts the menu pictures of Hytale and of every mod on **one sheet with limited room**.
- Pull #31 drew each card frame in four heights at double size. Our menu pictures went from 13.4 to 70.2 million points.
- The sheet was full: the game refused 616 pictures (226 of ours, 150 of PartyPro, 240 of Hytale and other mods). With 0.22.0 it refused none.
- Only the player's game sees this. It is in its log (`%APPDATA%\Hytale\UserData\Logs`, `Texture atlas rejected image`), never in the server's log. That's why the tests and the test copy said 0 errors.

## What changed
| # | What |
|---|---|
| 1 | One frame per card look (13 moods, 6 character frames), at normal size. The gear, the corners and the pattern keep their shape; only a plain strip in the middle stretches for a taller card. The cards are as big as before. Our pictures: 10.7 million points |
| 2 | `AssetsTest` fails when our menu pictures go over 13.4 million points, the amount that is known to fit. `PicturesTest` checks that the strip that stretches is plain |
| 3 | MBBSR is now **CMBBSR**: Code, Merge, Backup, Build, Swap, Restart. Files: `CMBBSR.bat`, `server-scripts/cmbbsr.ps1`. The old names mean the same |
| 4 | CMBBSR is one word for the whole job, from the coding to the live server, where Sam tests. After his join, the log of his game must show 0 refused pictures |
| 5 | Two lines in `/testlist`: No red crosses, and Card frames, short and tall |

## Last gate passed: 5
The build passes, all 21 tests pass, the cards were looked at as drawings (short and tall, English and French), and the test copy starts 0.23.1 with 0 errors.
Sam joined the test copy with the real game (Dec 25, 10:54 PM) and said it looks good. The game's log: 0 refused pictures at that join, 616 at the join on 0.23.0.

## Not checked
- On a very large screen the frames can look a little softer than before: they are drawn at normal size now.
- How the frame looks in the game while a card grows (a quarter of a second).

## How to undo
The old mod is `SkyIslandsGenerator-0.23.0.jar` in `C:\HytaleServerTest\old-mods` after the swap. No saved data changes.
