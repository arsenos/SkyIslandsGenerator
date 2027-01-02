# Pull #60 (pushed unfinished on January 1, 2027, at Samuel's word)

Samuel merges and swaps himself (Meta's job 145). Nothing of this is on the server yet. The version number still says 0.40.0.

## State at the push
- It builds with 0 compile errors.
- 41 of 45 automatic test files pass. Four fail, all because of the new shops: FrenchCommandsTest, GuideTest, MenuFrenchTest, FrenchTest.
- **Not finished:** the ten shops (French texts, command help, signs, pictures), the notice board and bounty board, the coin test, the first free mount, the goblins' names and lines, the wild ghosts, and the mounts (higher flying for the boat and the whale, the boost trail, sounds).
- **Not in it:** the new wings of the Crystal Coffin Kite and the Ghost Pirate Boat. The models here are the older ones.
- **Not seen in the game by anybody:** the mounts, the shops, and everything under "From the drafts". The mounts' keys may or may not work while a player sits.

## From the drafts of January 1, 2027, merged here
- **Mounts:** `/mount`, six flying mounts with their own models, moves, trails and haze; staff give them with `/mount give`, numbers in `/mount settings`.
- **Boards:** designs from files, `/iadmin board looks`, `save` and `restyle`. Bounties keep the items when the bag has no room for the prize. At most 40 animals from eggs on one island.
- **Music menu** in one page with two columns.
- **Founder:** the first 50 players with 20 active hours get it free; `/i founder`, `/iadmin founder`. No payment. The wider island for Founders is switched off until Samuel says go (job 117).
- **Votes:** new rules and a thank-you. **The market is called Sky Market**, in French Marché du ciel.
- **Ten shops** (`/market shops`, `sky-shops.json`): buying and selling work in the code; a shop pays at most 42% of its price, and at most 100 coins a day for each player.

## Batch 1
1. **The to-do tool's pipe** (on the PC, not in the mod). What Sam adds or edits in the to-do tool shows up in REPORT-FOR-PLANNER.md; the Planner confirms with a small file in `todo-acks`. Code: `C:\AiPowerShellTools\bridge\todo-pipe.ps1`.
2. **Landing and lobby apart.** `/iadmin landing` saves where new players land, `/iadmin lobbyreturnpoint` where the lobby button takes them. Neither builds anything.
3. **Quiet between songs.** It starts again at 15 seconds on another island; music starts soon after arriving. The last four songs are not repeated.
4. **The gear follows the song** in an open music menu, without a click.
5. **Bug report key**, Ctrl and F8: a report with the place, the item and the block, in `/testlist` under Bug Report.
6. **The first lobby.** Boards, shrines, survival gate and waypoint board are still built around the first lobby at 0, 0. `/iadmin board defaults`, `portals place`, `shrines rebuild` and `hub rebuild` now say so when the lobby is on another island.
7. **Creator tools.** Checked, nothing changed: off for regular players in every world.

## Checked
- It compiles. All 39 automatic test files pass, FilmTest and PicturesTest too. Those two failed since Pulls #51 to #56 because the tests were out of date, not the mod: FilmTest still used the camera times from before Pull #56, PicturesTest counted a picture of one pixel and looked for a chat file that has another name now.
- Nobody has seen any of it in the game. The test copy ran once, for the island pictures (the game's answer for land that was never made could not be checked another way).

## For Sam to try
In `/testlist`: the four tests of Bug Report, and "The gear follows the song".

## Batch 2, first part
1. **Stall chests stay.** More stalls in the settings used to take the chest and the seller away from every rented stall. Now only a stall that really moved loses them.
2. **Rank message.** A player who gets another level reads what it gives (how wide, how many islands), in both languages, no longer "tier2". The staff rank is in French for French readers.

Waiting for a pick by Sam: the names and steps of the earned ranks, and the donator looks (Duet's spec, LAUNCH-SPECS-AND-TESTS-L5-TO-L17-2027-01-01, picks 5.1 to 5.5).

## Batch 3, item 1: wind corridors
The old lanes between islands are gone. Two layers of wind cover the whole island world: height 270 to 319 north and south, 220 to 269 east and west, each corridor 100 wide, the next one the other way. Only gliding players are pushed, up to 100 blocks a second (pick 6.1 A: start there and raise it in the game). A rising wind stands 24 blocks ahead of the arrival point at the lobby and at the market, and moves with them. Wind streaks show it; storms stay as they were.
- `/iadmin wind` shows height, direction and speed; `/iadmin wind 110` changes the speed at once and saves it.
- `wind.json`: new settings (`corridorSpeed`, `corridorGain`, `corridorLift`, `risingSpeed`, `risingRadius`, `risingAhead`, `streaks`); the old lanes' settings are dropped at the next start.
- Code: `wind/WindField` (plain Java, `WindTest` flies through it), `WindService`, `WindCommand`.
- Only the game can tell: does Hytale's glider keep 100 blocks a second, does the land load in time, how fast do you slow down outside, and is a roof or a tree in the way of the rising winds.

## Batch 3, item 2: world map, part 1: island pictures by themselves
**What was wrong.** The missing pictures: the mod only made them when somebody opened that island's cards or stood on it. The two nearly empty ones (`my7trvhg`, `mycnbgh8`): taken in the minute the island was made, before its blocks were there. And every picture left out what was built where nobody was at that moment.
- **By themselves:** an island without pictures gets them as soon as it is completely built, one island at a time, never while islands are being built. After the next start all islands get new ones once, the old and the broken ones too.
- **Kept fresh:** when somebody built there (broken or placed blocks, buckets, a rollback, a rebuild), new pictures come at most once a day.
- **The real island:** the land is read as it was saved, also where nobody is. Land that was never made stays unmade: that part is drawn from the island's own shape.
- **When something fails** the old picture stays, and it is tried again after an hour. An island that is only air gets none.
- Code: `cards/PictureClock` (which island is next; plain Java, `PictureClockTest`), `CardPictures`, `IslandViews` (piece by piece). Times: `card-pictures/times.properties`.
- Not counted as building: market stalls, and what staff place with commands like `/iadmin set`.

## Batch 3, item 3: world map, part 2: the map menu
Duet wrote the page from Sam's approved drawings; I put it in, kept my own picture maker from part 1, and tested it.
- **Open it** with `/i world` (French `/i monde`) or the World map key in `/i`. `/i map` still works. Hytale's own map (M) stays as it is.
- **Real islands:** every island is its own picture, at its real middle and real size. Top view and Side view (always from the south).
- **Move:** 8 zoom steps up to the whole world, a gear on a line to pull, four arrow keys, and arrows at the edge to the lobby, the market, your islands and your friends, with the distance.
- **Show:** All, Friends, My islands, Best voted. The lobby stands in a gold gear.
- **Click an island:** both pictures, owner, biome, width, votes, distance, and Visit, Island Card (the Island info page) and Mark on my compass.
- **For admins:** `/iadmin pictures` says which islands have no picture yet; with a code behind it, it makes that island's pictures now.
- **Different from the drawing:** the four arrow keys and the distances on the arrows are new, and a small island sign stands where the compass rose was.
- **Only the game can tell:** does an island that is half outside stop at the gold edge, and does the page stay free of black flashes while the pictures come in.
- Code: `map/MapPlan` (plain Java, `MapPlanTest`), `ui/WorldMapPage`, `cards/IslandPictures`, `cards/PicturesCommand`, `hub/Compass`. `tools/clockwork/WorldMapPreview.java` draws the page from a server's own pictures.
- Repaired in Duet's draft: in a small world the last zoom step was an almost empty sky; now it always fits all the islands. Checked with 40 test files and a start of the private test copy, which made the map pictures by itself.

## Batch 2, item 1: lobby pieces
Duet made the five files from Sam's picks (kiosk 2, storage shed 1, place sign 2, teleport pad 1, respawn shrine 1). I checked and repaired them and put them in the mod.
- **Place one:** `/iadmin piece kiosk`, `shed`, `pad`, `shrine`, or `sign` with market, lighthouse, shrine, landing or clock. It stands in front of you and faces you. `/iadmin piece` shows the list, in English and French.
- **Safe:** only on flat, free ground, else it says why and builds nothing. `/iadmin piece undo` takes the last one away and puts grass and flowers back (until the server restarts).
- **Repaired:** the shrine's roof had holes and floated, and a pillar stood on its stairs; the kiosk and the shed were nearly black at night; the pad had dark squares where the drawing has white; the sign was an empty wooden frame, now it shows Sam's sign pictures in English and French.
- **Approved by Sam as built (Jan 1, 2027).** Different from the drawings: small lamps were added at the kiosk and the shed, the shrine has two pillars beside the stairs in place of one in the middle, the kiosk's purple strips are wood because Hytale has no purple awning cloth.
- **Not in it yet:** the pad carries nobody and the shrine brings nobody back: only the buildings. No sign yet for the night market, music and other places.
- **Tested:** 40 test files pass. On the private test copy all nine were placed in all four directions: every block right, every undo clean, a flower came back, a blocked spot and a hole were refused.
- **Only the game can tell:** how the lamps and the sign pictures look in the real light.
- Code: `lobby/LobbyPieces`, `Server/Prefabs/SkyIslands`, sign blocks `SkyIslands_Sign_*` (pictures by `tools/clockwork/SignArt.java`).

## Batch 2, item 2: World portal, part 1: the models
Sam approved the look on Jan 1, 2027, and asked for it in HD with a 3D island behind the portal. This part is the files only: no command, no movement, no sounds yet.
- **What there is:** the island with snowy peaks, a lighthouse, houses and waterfalls; three balloons; seven isles, each with its own culture and a building apart; nine turning gears; the turning swirl; the walkway in real blocks (two prefabs).
- **How:** a piece is a quarter of a block. Every visible face lies in a thin two-sided painted slice, with light, shadow and glow painted in. 192 models, 238 parts at most in one, 42,193 parts, 4.2 million picture points together.
- **Different from the drawing:** the island is wider and has mountains, the white and purple isles stand further out, the light rays are not in the files yet.
- **Seen in the game by Sam (Jan 1, 2027):** they like the look. Repaired after their video, not seen again yet: stray lines and ragged edges (slices held open air, now at most 3 small pieces of it), too dark rock, yellow lava, loose pink slabs, a loose rock, pipes that began in the air, white lamp blocks (now lanterns).
- **Tested:** every face compared with the design: 0 missing, 0 wrong. On the private test copy all 211 stand in 12 ms, open and closed, without a warning. 40 test files pass.
- **After Sam's second video (Jan 1, 2027), not seen in the game yet:** the island has whole-block rock, a flat green top, a soil band and no stone teeth, like our own islands. A clock tower with four faces; the minute hand jumps once a second. Stairs: the walkway is 16 blocks above flat ground, two flights of 8 (prefab Walkway; the Bridge still comes at the burst). Slices hold no open air any more.
- **The gate, its sound and its music (on the test copy, not seen in the game yet):** closed, the seven isles hide 97 to 100% of the swirl. From the foot of the stairs a player hears the clock, one tick a second, and the isles that pulse with it, while the other music fades out with every step; it is gone before the top. Three steps below the top the portal's own song starts (76 seconds, again and again). Near the middle of the walkway the gate opens: three clockwise circles in 4 seconds, moving outward, the burst with seven beams of light, then an isle lands every second and its building comes down in pieces; all stands after 12 seconds. Its sounds exist for each of the song's nine chords, so the spin can start on any second. Nobody near for 4 seconds: it closes, with its own sound. Where: `music/PortalHearing`; how it moves: `portals/PortalGate` (both plain Java, `LoudnessTest` and `PortalGateTest`); when: `portals/WorldPortalClock`; the light: `portals/PortalLight`. `/portallook` on the test copy puts the closed portal in front of you.
- **Goblins see you:** within 15 blocks they turn to the player, hop twice and wave, then go on with what they did. Who fishes only hops: they sit on the edge.
- **Tested again:** 0 faces missing or wrong, 241 models stand in 12 ms, 0 warnings, 40 test files pass.
- **Only the game can tell:** whether the lines are gone, how smooth it runs on a weaker computer, and whether all pictures fit beside the game's own.
- **Repaired on the way:** `/iadmin piece` in the All commands page used two words without an explanation, which would have broken that page in French.
- Code: `portals/WorldPortalModels`, `world-portal.json`, `NPC/SkyIslands/Portal`, `Models/SkyIslands/Portal`. Made by `C:\SkyIslandsScenes\portal\hd`: `build.py`, `conv.py`, `check.py`, `export.py`, never by hand.

### World portal: underside, glass bridge, huts and our own goblins (not seen in the game yet)

- Under the island and on its sides: turning cogs, copper belts, vines, lanterns on chains, crystals, lit round windows.
- Glass panels (`Mcw_Windows_Clean_Glass_Block`, from the McwHyWindows mod) in the bridge floor; the gold edges and the glowing line stay.
- Five huts of wood and cobblestone dug into the underside, with 19 goblins. They are our own clockwork goblins, not the game's: seven models, each with its own move that repeats (`Portal_Goblin_*`).
- `look` in `world-portal.json` says where a goblin faces (`WorldPortalModels`).
- Checked outside the game: no wrong or missing faces, build without errors, 40 of 40 tests pass. Not checked: the goblins' moves, the glass and the smoothness in the game.

### World portal: paths to the goblins, trumpet goblins, closing sound and hum (not seen in the game yet)

- **Paths (prefab `SkyIslands_World_Portal_Paths`, 867 blocks):** from both sides of the top landing stairs go down to a full circle around the underside, along all five huts, with a short cut from hut 3 to hut 5. Plain wooden stairs on the left go up to a path above the swirl, along both trumpet goblins. Rails at every edge: our own four blocks `SkyIslands_Portal_Rail*`, gold and copper, some with a lantern.
- **Trumpet goblins:** two big ones on top, left and right. Who comes within 15 blocks is seen: they turn and raise their trumpet. No sound of their own.
- **Gone:** the eight big gears at the sides with their cogs and beams (Samuel: they hid the island). The gear in the little temple, the flat one below and the clocks stay.
- **Closing:** sound A, picked by Samuel, for everybody within 75 blocks, softer further away.
- **Hum:** B, from the foot of the stairs like the first tick, clear between the ticks, softer under the song. Samuel named no letter, B is Claude's pick.
- **Hum, changed on Jan 1, 2027 (Samuel: "Use Clear"):** the deep hum with warm higher notes, soft wind and glass chimes. 5 dB louder under the song than before, the same far away. The old one is in the locked v1 package.
- **The spin** is 2 blocks further out, so the isles hardly touch the top path. Under the bridge the lowest ones still pass through the stairs and the platform while it spins.
- **Tested:** 41 of 41 test files. On the test copy all 2,712 blocks stand right, each way round; 0 sounds missing; 278 models in 16 ms; the slowest step of the opening 4 ms.
- Made by `C:\SkyIslandsScenes\portal\hd3`: `walks6.py` (the plan of the paths), `export.py`. Use this one, not `hd\export.py`: that brings the gears back.

### World portal: locked as v1 (Jan 1, 2027)
Samuel: "What you did is great. Lock portal like this v1 for now". Snapshot: `C:\SkyIslandsScenes\portal\LOCKED-v1-2027-01-01`. Package for a friend, a mod of its own with all source, tools, sounds and a skill: `PORTAL-v1-FOR-FRIEND-2027-01-01.zip` (made by `C:\SkyIslandsScenes\portal\friend\all.sh` and `zip.py`). Not in v1: the trip to the survival world, the goblins' names and their moves at 5 and 3 blocks.

### World portal: after Samuel's second walk (on the test copy, not seen in the game yet)
- The walkway between the stairs and the swirl is 8 blocks longer (glass like the bridge, one more pair of lamps, two more pairs of columns), and has a doorstep at the swirl: Samuel fell through a gap there.
- The gate starts to spin, and the song starts with it, three blocks below the top of the stairs. The clock, the isles' pulses and the hum start on the grass before the stairs. The locks sound on the middle landing.
- The gate closes about 2 seconds after the last player has left the walkway, the paths and the island. Before, anybody within 44 blocks kept it open.
- The two missing steps: a plant stood there and Hytale's paste leaves what is in the way. `portals/WorldPortalBlocks` builds block by block, takes plants away first, and mends what is wrong when called again.
- Both side stairs to the goblins were one block too low (a jump at the top), and the balconies of the trumpet goblins were a jump down: now every spot can be walked.
- Rails: sloped along stairs, a post at every end, corners that meet (`railing.py`, 21 rail blocks).
- Goblins: the ten fishers sit on the edge of their deck with their line free; six others stood in a barrel or beside the planks and moved up to half a block. They see only who is within 9 blocks and about as high as they are, turn step by step, and the two with trumpets play when the gate opens and never turn their back to it.
- Checked: 41 of 41 tests; on the test copy 2,906 blocks right in all four directions, built over plants and wrong blocks; opening and closing rehearsed. Not checked: how it looks and sounds to a player.
