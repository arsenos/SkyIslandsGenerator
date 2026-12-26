# Pull #38, version 0.29.0

Ten items from Sam's list, Dec 26, 2026. The next pull is #39 (guest book, films, music, Discord pictures, leaves and butterflies).

## What changed
| # | Item | What was made |
|---|---|---|
| 1 | New lobby boards | All 12 boards (10 lobby boards, 2 waypoint boards) stand outside with a roof, pillars, lights and gears: the one Sam picked. Old boards change by themselves, once, and trees on the new spots go. When somebody built on a new spot, the boards stay flat and the log says where |
| 2 | Board texts that match | The market board says that buying is open and where coins come from. The top islands board starts with the theme of the week. A line an admin changed is never touched |
| 3 | Voice chat rule | In `rules.txt` and `rules-fr.txt`, after Rollbacks. The old "Partners" line became "Allies" |
| 4 | Buying is on | EssentialsPlus's coins. `market-config.json` changes from "none" once; put it back to "none" and it stays off. Coins come with the daily reward (`coinsPerDay`, 25) and with Sky Bounties (`coinsPerBountyPoint`, 5 for each point of Sky Renown), because nobody had any |
| 5 | Blue chat line | On for everyone: says which chat you talk in. `chatLineOnScreen` in `social.json` |
| 6 | Animal egg shop | `/market eggs`, also a key on Market stalls. Chicken and rabbit 40, pig, sheep and goat 80, cow 100, horse 200 coins (`eggPrices`). You look from anywhere and buy on the market island. A payment that fails or comes too late gives the coins back |
| 7 | Discord feature list | The cards, buying and the animal eggs aren't "Soon" any more, new lines for what this pull adds |
| 8 | Tickets | On Discord: two buttons per language, Report a bug and Report a player. Each opens a form and then a private thread for the sender, the moderators and the admins, with a key to close it. **Off until there is a bot token (below).** In the game: `/bug` and a second tab on Report a problem |
| 9 | Surprise visit | `/i surprise` and a key under Explore: an open island by chance, first the ones you never saw |
| 10 | Weekly contest theme | 20 themes in English and French (`contest-themes.json`), the next one every week. `/i contest`, a key under Votes and rewards, the lobby board, and a message to everyone when a new week starts |

## Switching the tickets on (Sam, once)
1. discord.com/developers/applications, New Application, any name. Under **Bot**: Reset Token, copy it. Never paste it in a chat.
2. Under **OAuth2**, URL Generator: tick `bot`, then View Channels, Send Messages, Embed Links, Read Message History, Mention Everyone, Create Private Threads, Send Messages in Threads, Manage Threads. Open the link it makes and pick the server.
3. Give the bot's role access to `player-reports` and `signalements` (they are for the staff only).
4. Paste the token at `botToken` in `mods\com.skyislands_SkyIslandsGenerator\discord-tickets.json` and restart.

The bot finds `bug-reports`, `bogues`, `player-reports` and `signalements` by their names. In-game bug reports can go to Discord too: paste a webhook link of each bug channel in `reports-config.json`.

## Checked
- The build and all 26 automatic tests, two of them new: `TicketsTest` runs the ticket bot against a pretend Discord, `ContestTest` the themes, the surprise pick, the coins and the rules files.
- On a copy of the live server: the boards in the real lobby, block by block, before and after. Only the old boards, plants and a few trees go. The French waypoint board first stood on top of its old self, 8 blocks up; repaired. A restart changes nothing any more.
- Coins on that copy: +25 and -10 go through, paying more than you have is refused.

## Only the game can show
- The look of the boards, the place of the blue chat line, buying an egg, and the new pages. New lines in `/testlist` (0.29.0).
- EssentialsPlus calls its money "Dollar" with a $ in its own `/money`; our texts say coins. Its names are in its `config.json`.
