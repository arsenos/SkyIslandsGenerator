# Pull #33, version 0.24.0

Sam's 11 rows under "Next pull" in Notion, Dec 25, 2026: the menu of `/i`, visitors, island info, licences.

## What changed
| # | Sam's row | What was made |
|---|---|---|
| 1 | Visitor Permissions | The button and the tab are called Visitor permissions |
| 2 | Island info | The style no longer gets cut off: a box under the picture with shape, land and water, each on its own line. Its button to the visitors is called Visitors |
| 3 | Make a new island | The button has that name and is always there. Without a licence a window says you need one, with Pick an island to delete, Learn more and Cancel |
| 4 | Red warning | Before the build on the map: a big red window, Yes or No, with how many licences you have. Players without a limit see it too |
| 5 | Visitors | One page: Here now, Last visits (with the time), Banned, Online but not here. Kick, Ban and Unban are beside the names. `/i visitors` opens it |
| 6 | /i Menu | No stars behind the titles and hints, short hints, more room |
| 7 | Side buttons | The five gears stand beside the big gear, three on the left and two on the right, each with a name plate |
| 8 | Votes and Rewards | Two columns: Voting (copper) and Rewards (teal), with a new Daily reward page. Hand in items is only in Sky Bounties now |
| 9 | Explore | New: Survival world (the same as walking through the gate) and Go home |
| 10 | Help | I'm stuck and Report a player are red. Language and the two chats moved to My settings |
| 11 | My Character | A panel with picture, name, titles, rank and licences. New buttons: First steps, My titles, My licences, My settings, My stall, My friends, I'm stuck |

- **My friends is our own list.** A server can't read Hytale's friends list, and Party Pro only knows parties. Ask, Accept, Decline, Visit, Remove, who is online. Also `/friends` (`/amis`). Kept in `players.json`.
- **Your islands** (`/i delete` alone): every island of yours with a Delete button and a red window first. The licence comes back. `/i delete <number>` still works as before.

## Last gate passed
See the pull request. In short: the build, all 22 tests (`FriendsTest` is new), the pages drawn in English and French and looked at, and a start on the test copy.

## Not checked
- Nobody has clicked through the new pages in the real game yet. The new lines in `/testlist` (Pull 33) cover them.
- Friends needs two players.

## How to undo
The old mod is `SkyIslandsGenerator-0.23.1.jar` in `C:\HytaleServerTest\old-mods` after the swap. The older version ignores the friends in `players.json`, and may drop them when it saves.
