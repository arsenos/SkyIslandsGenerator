# Pull #62, version 0.42.0 (January 2, 2027, branch pull-62)

It holds Pull #61 too. It compiles, and all 51 automatic test files pass. **Nobody has seen any of it in the game yet.**

## What is in it
1. **The World portal can be placed and used.** `/iadmin worldportal place` puts it in front of you, the way you look (flat ground, 55 wide, 66 high, one on the server).
   - Walking into the open swirl takes you to the survival world. The gate there brings you back in front of the swirl. A mount goes home first.
   - It refuses a player's island, and a spot where something stands (`place anyway` skips that last one).
   - What stood there before is saved first. `delete yes` puts it back, also after a restart. `mend` puts missing blocks back. `open`, `close`, `auto`, `home`.
2. **The ten ranks work.** `/i rank` shows yours, what the next one asks, and the ten names. My stats shows it too.
   - Gear Hand, Storm Rider and Sky Legend open the next level: wider islands, more islands, more stalls. The other ranks are a name and honor.
   - A rank never goes down and can't be bought. A level an admin gave still counts when it is higher.
   - A new rank: a message, sparks and a sound for the player, one chat line for the others. Ranks earned before this version come without the chat line.
3. **Hytale's own map (M) zooms out twice as far:** `mapZoomOut` in `social.json` is 16 (32 is Hytale's own, 0 leaves it alone, never under 8).
4. **First steps:** the third step is now "Visit the market, the survival world or another player's island", and those places tick it.
5. **Daily reward:** one missed day is forgiven, once every seven days.
6. French, help, test list, What's new and the Discord feature list.

## Picks made without asking
- Ranks are on. `"ranks": false` in `social.json` switches them off.
- Fame for the last three ranks: 20, 30 and 45. Titles for the last four: 2, 3, 4 and 5. Nobody approved these numbers.
- The hours are all hours of play, standing still too long (AFK) not counted.
- The rank sound is the small one of a private message.
- The World portal is "soon" in the Discord list until it is placed.

## Only the game can tell
- Does the swirl take you along at the right spot, and do you come back in front of it?
- Does the map stay smooth when it is zoomed out all the way?

## Not in it
- Wind corridors stay off: locked. The code is kept.
- The hub sheet (its plan says Samuel must say yes first), a Season Isle and seasons (need a drawing), a contest that islands must enter.
- Discord: all webhook links and the bot token are empty in the server's files, so nothing is posted until they are filled in.
- Placing the market, the lobby pieces and the World portal on the real server.
- The arrival boat still doesn't moor at the new dock.
