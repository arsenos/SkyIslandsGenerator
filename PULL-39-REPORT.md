# Pull #39, version 0.30.0

The last planned pull. Nine items from Sam's list, Dec 26, 2026.

## What changed
| # | Item | What was made |
|---|---|---|
| 1 | Guest book | Every visitor can leave one note on an island (140 letters) and change it later. Island info, Guest book, or `/i guestbook`. The chat's rules count here too. The owner, the staff and the writer can delete a note; it asks first. The owner gets a message in the corner. Saved in `guestbook.json` |
| 2 | Film of an island | The first time somebody visits an island, the camera flies past 3 to 5 spots it picks by itself (the whole island, the highest point, what was built, the edge, the landing spot), about 10 seconds, a line of text at each. Then the Island Card shows. Later visits: only the card. Again with `/i tour`, or Watch the film in Island info |
| 3 | Film of the top islands | Watch the film on the Top islands page, or `/i topfilm`: third, second, first place, live, with the name and the votes of that moment. It changes by itself with the votes |
| 4 | First film | About 20 seconds, at night, for that player only: an island in the mist, over the best voted island, down to the lobby, and up again with the title. Lines of Sam's poem at the bottom, English or French |
| 5 | What a new player sees | The language menu first, on a dark screen; then the film in that language; then the boat; then the Welcome page. `/welcome` plays all of it again |
| 6 | Island music | `/i music`, also in the menu under Your island: 27 of the game's own songs, again and again, for everybody on that island. An admin picks the lobby's song the same way. Each player can switch island music off for themselves |
| 7 | Best voted on Discord | One post per language with the three best voted islands and their pictures, edited in place. Off until the links are there (below) |
| 8 | Pictures in the lobby | The Top islands board shows pictures of the first three islands. They take the place of rows 4 and 5, so the board keeps its size. Made at each start, for 24 islands at most |
| 9 | Leaves and butterflies | By day, near trees and flowers, close to each player. `leavesAndButterflies` in `social.json` |

A film can be skipped at any moment, with the key or Esc. Nobody can be hurt during one, and it doesn't start in a fight, on a ride or on the boat. Who leaves the game in the middle stands in their old place when they return. `films.json` switches each film off.

## The questions in the rows
- **A real video in the game:** no way found. The films are the game's own camera, live.
- **Music from a web address:** no. A song has to be a file in the game or in an asset pack. `songs.json` adds songs of our own to the list.
- **MIDI on instruments:** the mod Ymmersive Melodies does that. Not installed: Sam decides. Its page doesn't confirm our server version yet.
- **"You Make My Dreams Come True":** not in, it's somebody else's song and can't be shipped with a mod.
- **The theme song and the voice:** not in the game; they can be added to the first film once Sam says so.
- **Discord links that stop working:** Online Picture Frames downloads the picture and keeps its own copy on the server, and so do our Island Cards. A picture that is already in a frame stays.

## Switching the Discord post on (Sam, once)
1. Make two channels, one English and one French, for example `best-voted` and `mieux-votees`.
2. In each: Edit channel, Integrations, Webhooks, New Webhook, Copy Webhook URL. Never paste it in a chat.
3. Paste them in `mods\com.skyislands_SkyIslandsGenerator\discord-best-voted-link.json` at `webhook_en` and `webhook_fr`, and restart.

For the pictures of frames: any channel where players can post pictures works. Right click the picture, Copy Link, and paste it in the frame or the Island Card.

## Checked
- The build and all automatic tests. New: `FilmTest` (the camera's paths over made-up islands), `GuestBookTest`, and `BestVotedTest` against a pretend Discord.
- On a copy of the live server: it starts without errors, the songs load, and `/iadmin ambienttest` measured the real lobby. A film there is planned in 15 ms: 4 shots, the camera never inside anything. Leaves and butterflies for 40 players: 0.2 ms a round on average, a round every 4 seconds, and never much over their limit of 1.5 ms.
- The new pages, drawn in English and French.

## Only the game can show
How the films look, the fades, the mist and the night, the moment the controls come back, and the songs. No player could join the test server, so **nobody has seen a film yet**. New lines in `/testlist` (0.30.0).
