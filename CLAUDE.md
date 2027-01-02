# Sky Islands: notes for Claude

## What this is
Sky Islands is a Hytale server mod (Java, built in IntelliJ with Gradle) for Sam's server
"The Floating Isles". The Hytale jars are not in the repo (`*.jar` is gitignored, and
`libs/HytaleServer.jar` is a compile-only dependency), so the mod builds only where that file is.
Builds and tests happen on Sam's PC.

## Where it stands
- Pull #59, version 0.40.0 (Dec 27, 2026, branch pull-59): button colors (orange, ice, lime = music only), our songs and Hytale's side by side in My settings with Play now, lobby and market in every admin's islands list, five new songs, louder music (100% = the trailer, up to 200%). See `PULL-59-REPORT.md`.
- Pull #58, version 0.39.0 (Dec 27, 2026, branch pull-58, merged, on Sam's server): `/iadmin set lobby` and `set market` give the island to the server (`hub/Spots.move`, `undo`; who had it is in `spots.json`). The lobby now: `Spots.lobby()`. See `PULL-58-REPORT.md`.
- Pull #57, version 0.38.0 (Dec 27, 2026, branch pull-57, merged, on Sam's server): two music menus (`music/MusicPage`: with an island = its first song and playlist, without = the player's own songs), an island's first song plays once per visit (`Turns.now`), then its playlist (`IslandData.playlist`). See `PULL-57-REPORT.md`.
- Pull #56, version 0.37.5 (Dec 27, 2026, branch pull-56, merged): the arrival boat moves in every tick and its camera keeps gliding, the player's own view comes back at the jump, the player's body waits out of the picture in the trailer (`FilmShots.unseen`), World is always on (`ChatRead`). See `PULL-56-REPORT.md`.
- Pull #55, version 0.37.4 (Dec 27, 2026, branch pull-55, merged, on Sam's server): the chat keeps its frame after joining (`ChatLine.again` after every batch of `PictureSender`), and the older message at the top shows in part. See `PULL-55-REPORT.md`.
- Pull #54, version 0.37.3 (Dec 27, 2026, branch pull-54, merged, on Sam's server): the messages stay in place when the chat opens. See `PULL-54-REPORT.md`.
- Pull #53, version 0.37.2 (Dec 27, 2026, branch pull-53, merged, on Sam's server): Enter is our chat's second key, for players who unbind Toggle Chat; the guide asks only that. Seen working by Sam. The chat fades to nothing, 2% a step (`ChatHudFade1.ui` to 49, written by `ChatArt`). See `PULL-53-REPORT.md`.
- Pull #52, version 0.37.1 (Dec 27, 2026, branch pull-52, merged, on Sam's server): 17 missing commands are back (/i, /iadmin, /market...). T opens our own chat, with clickable tabs; Enter still opens Hytale's box, and a server can't stop that or change its background, but it holds no messages now. A line sent there is stopped and moves to ours, and `social/ChatKeyPage` shows how to give Enter to ours. See `PULL-52-REPORT.md`.
- Pull #51, version 0.37.0 (Dec 27, 2026, branch pull-51): our own chat is the only chat (Enter writes, tabs on and off, five sizes, auto-hide, Chat settings, `/iadmin chat`). Not tried in the game yet. See `PULL-51-REPORT.md`.
- Pull #50, version 0.36.0 (Dec 27, 2026, branch pull-50, not merged): the new arrival boat (`Sky_Ship`), and the film fitted to it; `/iadmin arrival oldboat` brings the old one back. Built and tested without the game. See `PULL-50-REPORT.md`.
- Pull #49, version 0.35.0 (Dec 27, 2026, branch pull-49, merged): seven chat tabs, a chat window, private messages, the arrival film, only our own music, the I key for everybody. Built and tested without the game. See `PULL-49-REPORT.md`.
- Pull #48, version 0.34.3 (Dec 26, 2026, branch pull-48, merged, on Sam's server): three more lines of `/testlist` corrected; `ChecklistTest` fails on a command that does not exist. See `PULL-48-REPORT.md`. No planned pull left: the next one comes from Sam's list.
- Pull #47, version 0.34.2 (Dec 26, 2026, branch pull-47, merged, on Sam's server): the same repair for the visitor switches, the chest ticks and the Island music page. See `PULL-47-REPORT.md`.
- Pull #46, version 0.34.1 (Dec 26, 2026, branch pull-46, merged, on Sam's server): "bug" in place of "bogue" in every French text (Sam's word), saved board and rules lines too, and the two chat keys in My settings no longer jump back. See `PULL-46-REPORT.md`.
- Pull #45, version 0.34.0 (Dec 26, 2026, branch pull-45, merged, on Sam's server): key hints at the bottom right that change with what a player is doing, with a switch in My settings. See `PULL-45-REPORT.md`.
- Pull #44, version 0.33.1 (Dec 26, 2026, branch pull-44, merged, on Sam's server): two repairs: players thrown out by the plate on an island card, and a new island no longer waits behind a delete. See `PULL-44-REPORT.md`.
- Pull #43, version 0.33.0 (Dec 26, 2026, branch pull-43): our own songs take turns, the market can have its own, all off until Sam turns them on in `/iadmin music`; their files are in the `Songs` folder beside the server. See `PULL-43-REPORT.md`. No planned pull left: the next one comes from Sam's list.
- Pull #42, version 0.32.0 (Dec 26, 2026, branch pull-42, merged, on Sam's server): music buttons in My settings (quieter, louder, mute) for the songs of islands, for each player alone. See `PULL-42-REPORT.md`.
- Pull #41, version 0.31.1 (Dec 26, 2026, branch pull-41, merged, on Sam's server): the final French voice of the trailer, with its own subtitle times. See `PULL-41-REPORT.md`.
- Pull #40, version 0.31.0 (Dec 26, 2026, branch pull-40, merged, on Sam's server): the trailer live in the game, with its sound: new players see it after the language menu, Watch the film and `/i topfilm` play it again. Lobby, market, this week's six best voted islands. The logo is a stand-in. See `PULL-40-REPORT.md`. No planned pull left: the next one comes from Sam's list.
- Pull #39, version 0.30.0 (Dec 26, 2026, branch pull-39, merged, on Sam's server): the guest book, three films with the game's own camera, the new order for new players (language, film, boat), island music, the best voted islands on Discord (off until the links are in `discord-best-voted-link.json`) and in pictures on the lobby board, leaves and butterflies. See `PULL-39-REPORT.md`.
- Pull #38, version 0.29.0 (Dec 26, 2026, branch pull-38, merged, on Sam's server): the 12 lobby boards with a roof, buying on with coins (daily reward and bounties give them), animal egg shop, weekly contest theme, surprise visit, voice chat rule, blue chat line, `/bug`, private tickets on Discord (off until Sam's bot token is in `discord-tickets.json`). See `PULL-38-REPORT.md`.
- Pull #37, version 0.28.0 (Dec 26, 2026, branch pull-37, merged, on Sam's server): widest island per rank 800, 1000, 1200, 1400 (3000 for admins), and the island builder makes room for a busy server. See `PULL-37-REPORT.md`. No planned pull left: the next one comes from Sam's list.
- Pull #36, version 0.27.0 (Dec 26, 2026, branch pull-36, merged, on Sam's server): lobby boards as night panels drawn by the mod (`lobby/BoardArt`, `lobby/BoardFace`), old boards change by themselves, My stalls, stalls per rank, own motto and four lines on Island Cards, cards per island. See `PULL-36-REPORT.md`.
- Pull #35, version 0.26.0 (Dec 26, 2026, branch pull-35, merged, on Sam's server): repairs from Sam's videos: Menu beside Back everywhere, no black Island info, `/i` opens on the last gear, old lava in the sky gone, own words with an X, four dead text boxes. See `PULL-35-REPORT.md`. Next: #36 (boards, stalls, cards), #37 (ranks, big islands).
- Pull #34, version 0.25.0 (Dec 26, 2026, branch pull-34): 10 rows about the menus: Back that remembers every step, the gold frame all around a key, blue and pink keys, a sixth gear, /i opens on Explore, Permissions And Allies, the turning picture in Island info, CMBBSR became Showtime. See `PULL-34-REPORT.md`. Next: #35 (boards, stalls, cards), #36 (ranks, big islands).
- Pull #33, version 0.24.0 (Dec 26, 2026, branch pull-33, merged, on Sam's server): Sam's 11 rows about the menu: side gears, My character panel, one Visitors page, the red window before a build, Your islands, My settings, Daily reward, our own friends list. See `PULL-33-REPORT.md`.
- Pull #32, version 0.23.1 (Dec 25, 2026, branch pull-32): the red crosses of 0.23.0. One frame per card look, a test on the size of all menu pictures, MBBSR became CMBBSR. See `PULL-32-REPORT.md`.
- Pull #31, version 0.23.0 (Dec 25, 2026): Sam's 23 items after testing 0.22.0. Cards twice as big, avatars drawn by the mod, French commands, Allies, pages with pictures,
  `/iadmin set` for the lobby, market and landing. See `PULL-31-REPORT.md`. Merged, on Sam's server since Dec 25, with red crosses in the menus (Pull #32 repairs them).
- Last merged: Pulls #21 to #27 in one go (merge of #27), version 0.19.0 (Dec 25, 2026). It runs on Sam's server since Dec 25, 0 errors at the
  start; the look is not tested in the game yet. #22 still says "open" on GitHub because it pointed at pull-21, but all of it is in main.
- Pull #28, version 0.20.0 (Dec 25, 2026, merged, on Sam's server since Dec 25): the Language button, and buttons for typed commands (Visitors tab, My stall, My titles, Report a player, Skip), Back and X on every page, the /testlist crash, dead buttons, plus the
  `MBBSR.bat` (then called PMBBSR) and `Merge-Pull.bat` fix. See `PULL-28-REPORT.md`.
- Pull #29, version 0.21.0 (Dec 25, 2026, branch pull-29, holds #28 too): `/iadmin` is the staff command's name (`/islandadmin` still works, permissions keep the old name), and
  one big Return to lobby button in the menu, a map only to look around (`IslandMapPage` with `fromCreator` false), Explore with buttons only (no distances or directions there: Sam, Dec 25), the plugin makes nobody operator, border sparks that can be seen, new visitor defaults, the block log always a page. card menus with the card beside the list, a growing card, stories with several lines, the whole Island Card for owners too. Merged. See `PULL-29-REPORT.md`.
- Pull #30, version 0.22.0 (Dec 25, 2026, branch pull-30, holds #29 too): Show my border as walls of light (`social/BorderWalls`), one of the two chats always stays on (`ChatChannels.set`), the I key opens
  `/i` (`command/MenuKey`), All commands as a page that explains each one (`ui/CommandsPage`), F on a balloon's basket or a whale's deck sits you down (`ride/HopOn`), four fans per balloon, `/testlist` cleaned up,
  the server's old French copy no longer wins. Merged, on Sam's server, tested by Sam in the game. See `PULL-30-REPORT.md`.
- Before that: Pulls #17 to #20, version 0.12.0 (Dec 24, 2026).
- Pull #21, version 0.13.0 (Dec 24, 2026): creator defaults, "Use my last island", map fix, new places, bugs from the
  Pull #19 tests, lobby, market and chat items. Not compiled or tested in game before the PR was opened.
  Compiles with 0 errors on Sam's PC.
- Pull #22, version 0.14.0, in two rounds on branch pull-22 (round 2: see `PULL-22-ROUND-2.md`). Round 1 (Dec 24, 2026): a Randomize button per creator section, the menu of
  `/i` alone, `/mod` for moderators, the feature list on Discord, and the parts of the cards that need no Hytale names. Tested outside
  the game only. Round 2 waits for the check of Hytale's files on Sam's PC (cards on screen, clicking a player, avatar picture, chat line,
  market money, balloon stations, turkey egg, block names).
- Pull #23, version 0.15.0 (Dec 25, 2026, branch pull-23): the Clockwork look, part 1 (shared pieces, main menu, island list). See `PULL-23-REPORT.md`.
- Pull #24, version 0.16.0 (Dec 25, 2026, branch pull-24): part 2, every other menu and the Testing Checklist fixes. See `PULL-24-REPORT.md`. Both build and
  start on the test copy; nobody has seen them in the game yet.
- Pull #25, version 0.17.0 (Dec 25, 2026, branch pull-25): cards, corner messages, big titles, colored names, lists as pages. See `PULL-25-REPORT.md`.
- Pull #27, version 0.19.0 (Dec 25, 2026, branch pull-27): lobby, market, gate, shrines, vehicles, new structures, cliff veins. See `PULL-27-REPORT.md`:
  it says which admin commands put the new builds on a server that already has the old ones. Last pull of the Clockwork plan.
- Pull #26, version 0.18.0 (Dec 25, 2026, branch pull-26): eggs, licence, map markers, effects, night sky. See `PULL-26-REPORT.md`. The
  rest of the plan: `VISUAL-UPGRADES.md`.
- What the pulls before it did: #17 island licence, creator menu and map fixes, new shapes. #18 land and decor (mountains, ravines,
  boulders, cave entrances, plants, spawn areas). #19 water, biomes, structures. #20 build fix. #16 only added this file.

## Rules for any Claude working here (Sam's rules)
- **SET IN CEMENT (Sam, Jan 1, 2027): PICTURES, VIDEOS AND SOUND PREVIEWS ONLY, NO TEST SERVER.** Sam: "stop doing virtual server to test just show me image or sound preview". For every AI and every chat: show a build or a look as a picture or video, and a sound as a sound file, straight in the chat. Never start the test copy (`C:\SkyIslandsTestRun`), never ask Sam to join it, and don't offer extra build or test rounds: that burns usage. This goes before every older line that says "test copy", here, in Showtime, in the gates or in a job. Code that Sam asked for is still compiled once and gets the automatic tests. Something that truly can't be checked this way: say so in one line.
- **SET IN CEMENT (Sam, Dec 27, 2026): SAM DOES THE BUILD AND SWAP, AND NO TEST SERVER WITHOUT NEED.** Sam is on pay per use. Claude codes, compiles once to check, runs the automatic tests, opens the PR, and then gives Sam the one command to run. Claude doesn't back up, build the jar, swap or restart the live server, unless Sam asks for it. The test copy (`C:\SkyIslandsTestRun`) is started only when a change can't be checked another way (a Hytale call never used before, something that could stop the server from starting), with the reason in one line. This goes before the steps 3 and 5 to 8 of Showtime.
- Execute no mod code changes until Sam says go. Showtime is that go, for the pull that was planned with him.
- **SET IN CEMENT (Sam, Dec 26, 2026): read ALL of an item on the list before coding it, and again before marking it Done.** All = the title, every line of the text, every picture, and the notes under it. The list: see "Sam's list" below.
  Write every separate wish as its own line in a checklist, and compare that checklist with what was built.
  A row is Done only when every wish in it is built; else it stays open and says what is left. Pull #33 missed 2 comments and 3 lines this way.
- **SET IN CEMENT (Sam, Dec 26, 2026): a proposal comes with a drawing.** Whenever Claude proposes or adds something that can be seen in the game (a button, color, menu, board, build), it shows a picture of it in the same answer, without being asked.
  Draw it with `tools/clockwork` in a copy outside the repo, never in the mod itself, and send the picture to Sam. **SET IN CEMENT (Sam, Dec 26, 2026): Sam approves the drawing before anything is built or changed.**
- **"Lock in cement" (Sam, Dec 26, 2026):** when Sam says this, or "cement", the rule he just gave is written here (made new, or the old one corrected) at once, marked SET IN CEMENT, and holds from then on in every chat.
- **SET IN CEMENT (Sam, Dec 26, 2026): OUR NAMES.** These words mean the same in every chat, in capitals or not, also with a typing mistake. An old name counts too.
  - **Showtime** (once CMBBSR, MBBSR, PMBBSR): the go for the whole job, 9 steps, for every planned pull. See "Showtime" and "THE WHOLE LOOP" in this file.
  - **ChecklistShowtime:** 1. look for everything not built or not repaired yet: the items of the list and their notes, X reports, the admins' own tests, "not done" in the pull reports and plans, features that are `soon` or `off`, unfinished spots in the code; 2. compare every line of `/testlist` with what the mod does now (look in the code for each command, button name, number and color, not from memory): correct, add, take out (ids into `_removed`); 3. then the whole Showtime, with what was found and the list in it. New things that can be seen still need Sam's yes on a drawing first. It ends with a short list: what is left for Sam, what is left to code.
  - **Lock in cement / cement:** write that rule here at once, for good.
  - **Read my list:** open `NEXT-PULL-LIST.md` on the Drive, read every open item with its notes, and show drawings. No code.
  - **Server Portrait:** the rundown of The Floating Isles, in the chat. It changes nothing.
  - **Pull #N:** one round of changes, the same number as its PR on GitHub.
  - **The X:** a test that failed in `/testlist`. **On hold:** skip that row.
  - **MEDIA:** the thread and folder that keep every picture, sound and video. **FINAL:** the version Sam locked.
  - **Test copy:** `C:\SkyIslandsTestRun`. **Live server:** `C:\HytaleServerTest`, the real one, despite its name.
  - **Clockwork:** our look. A new name from Sam goes in this list at once.
- **SET IN CEMENT (Sam, Dec 26, 2026): MEDIA.** every drawing, screenshot, picture, video or audio file (song, sound, voice), made by Claude or uploaded by Sam, in any chat, also goes to the thread called MEDIA: send that thread one message, at the end of the work, with the full path and what each one shows or plays. It keeps copies in `G:\Sky Islands MEDIA`.
- **SET IN CEMENT (Sam, Dec 26, 2026): FINAL VERSIONS GO TO MEDIA BY THEMSELVES.** The moment Sam approves or locks something that can be seen or heard ("lock it", "locked in", "that's the one"), the thread that made it sends the final file to MEDIA in that same turn, without being asked: full path, what it is, the word FINAL, and which older version it replaces. The older ones stay in the gallery. Then it tells Sam in one line that it's done.
- **File names (Sam, Dec 26, 2026):** our files are named like `EN_Trailer_Narrator_Cinema_1.wav`: language (EN or FR, only when it has words), what it is, who or what is in it, style, number; capitals and underscores, no spaces. For pictures, sounds and videos we make, not for the mod's own source and asset files.
- **SET IN CEMENT (Sam, Dec 26, 2026): remember the palettes.** Every drawing, build and prefab uses the colors of "The look: Clockwork" below, in a pristine cyberpunk way (clean, neon in purple and teal only, gold and copper frames). Which exact block is which color: `finds/prefabs-scenes.md` in the skill.
- **SET IN CEMENT (Sam, Dec 26, 2026): threads may work in parallel, never two agents on the same task.** Different threads with different tasks can run at the same time, no need to ask Sam. One task = one thread, one agent, no helpers. Look first who is working (`list_sessions`): when another thread is on the same task, or changing the same files, don't start a second one on it. Pictures and sounds for MEDIA are kept and sent in one message at the end of the work, as the last thing.
- **SET IN CEMENT (Sam, Dec 26, 2026): Showtime covers EVERY planned pull, one after the other.** About 10 items per pull, and when one is live, start the next at once, until no planned row is left. Don't wait for his test or for a new "Showtime" in between. Rows On hold stay out.
- **SET IN CEMENT (Sam, Dec 26, 2026): THE WHOLE LOOP, EVERY TIME.** Before coding, check with the other threads that you're up to date (`list_sessions` and how they ended, GitHub, unsaved changes in this folder, the list). Then code it, do the whole Showtime without being asked again, and go again at once when another pull is left. A drawing Sam still has to approve comes first (above).
- **"Server Portrait" (Sam, Dec 26, 2026):** when Sam says this, in any thread, give the rundown of The Floating Isles in the chat, in English, from what we have at that moment. Order: name, slogan, short description, story and theme, vibe and tone, palette, what players can do,
  what makes it different, who it's for, rules in short, languages and versions, tags, what's ready (logo, banner, trailer, pictures, Discord) and what's missing, and what only Sam can give (address, Discord invite, opening date). Read it fresh, never from memory: `Rules-and-decisions.md` (slogan and poems, word for word),
  "The look: Clockwork" below, `discord-features.json`, `whatsnew.json`, the live `rules.txt`, `Road-to-opening.md` and `Art-list-for-The-Floating-Isles.md` (all three in `D:\My Drive\SkyIslandsBridge\from-notion-2027-01-01`). Only what is on the live server counts as there; mark what Sam hasn't approved, leave a gap where we don't know. It only tells: it posts and changes nothing.
- **Work with Sam in English (Sam, Dec 26, 2026)**, also when Sam writes in French. Texts for players stay in both languages.
- **Setup files (Sam, Dec 26, 2026):** collect all the fixes first; make the setup file only once Sam says the list is complete.
- **How a pull goes (Sam, Dec 25, 2026):**
  1. Ideas: Sam tells the Planner (Meta) or Claude. An idea told to Claude goes in the list, one item per idea (below).
  2. Design: on "read my list", show a picture of each thing that can be seen in the game, one line of text for the rest. No code yet.
  3. Pick: Sam clicks a button per item: Keep, Change, Drop or You pick. Nothing counts as decided before that.
  4. Build: on Showtime, read the items and their notes again, build only what he kept, test it, and put it on the live server.
  5. Test: Sam plays, presses X in `/testlist` or adds to his list. Log the pull in `PULL-N-REPORT.md` and in "Where it stands" above.
  Order inside a pull: repair what's broken, then his X's and notes, then new things.
- Naming: say "Pull #N". Pull N must equal PR #N. One PR per pull. About 10 items at most (Sam, Dec 25, 2026); Sam types `/clear` after the last planned pull.
  A bigger list is split into several pulls, nothing dropped; a small pull can have fewer.
- Sam tests in the game when he can; a planned pull does not wait for it (Showtime, above).
- Sam answers questions right in your session, not through another chat.
- The list is updated twice per pull: when it is ready to test, and when it is on the server. The Discord text is in the pull, so it goes out with it.
- **Sam's list** is `D:\My Drive\SkyIslandsBridge\NEXT-PULL-LIST.md`, one item per idea. Notes Sam gives the Planner are in the Planner's "Notes For Next Pull", and the order until opening is the Drive doc `LAUNCH-ALL-QUEUE-2026-12-31-v3`. On "read my list": read every open item with its pictures and notes, then do steps 2 and 3 above. On hold = an idea he isn't sure about: skip it. Claude keeps the Status and Pull of each item up to date (To do, Coding, To test, Done once it's on the server). Never delete or reword his items.
- **No Notion (Sam, Jan 1, 2027: "remove notion from the chain, i dont use it").** No AI reads it, writes to it or asks Sam to look there, and no job or report names it as a place. Older files that still mention Notion are history. Its open items are in the list; exact copies of the pages we still need (slogan and poems, road to opening, Server Portrait, art list, Discord plan) are in `D:\My Drive\SkyIslandsBridge\from-notion-2027-01-01`.
- The full test copy may be skipped only when a change is just words or colors. The build and the automatic tests always run.
- Every PR gets a full plain-words description listing every item and what changed.
- Every player-facing text in English and French. In French, say "bug", never "bogue" (Sam, Dec 26, 2026).
- A pull that adds or changes something for players also changes `src/main/resources/discord-features.json` (English and French, one
  entry per feature with its own `icon` emoji; `state` ok, soon or off; `since` = the version). It is the only feature list. No staff tools in that file. The
  mod edits its Discord posts from it at the next start (`social/FeaturePosts.java`), so never post that list by hand.
- Every Discord channel exists twice, one English and one French (Dec 24, Sam; screenshots too since Dec 26). Anything the mod posts there takes
  one webhook link per language, and never mixes both languages in a channel.
- Every in-game list should get a UI menu, not chat text, where possible.
- Save usage: one thread per job, one agent, no helpers. Read this file, not old chats.
- A new subject or task gets a fresh thread (Sam, Dec 25, 2026): when he brings one up in a thread about something else, say so and offer the new thread, with a button where possible.
- Sam has a short memory: keep decisions written down, and give short recaps when picking a
  topic back up.

## The look: Clockwork (locked by Sam, Dec 25, 2026)
Every new menu, button, card, icon and build follows this. Pixel art, blocky, night sky with small stars. Never flat or plain.
- Main menu: round, inside one big gold gear with a purple crystal on top. Lists and cards: rectangles with a thick gold frame, small rivets,
  a gear on top.
- Gears: gold and copper, light edge, open spokes, a crystal in the center (purple, teal or gold). They turn in menus (`Sprite`). Small gear beside
  a friend: green center = online, dark = away. Progress bars: teal fill that ends in a gear.
- Buttons are raised metal keys: a gold frame all the way around, the lower edge too (Sam, Dec 26, Pull #34: no dark side below, "B is a real fix"), bright face, light strip on top, words and rivets in the middle, a rivet left and right, white text
  without an outline (Sam, Dec 25: `OutlineColor` shows as dark boxes behind the words). Pointed at: rises, brighter, gold glow. Pressed: sinks, darker.
- Button colors say what a button does (Sam, Dec 25, Pull #31): teal = opens a page, Back too; purple = takes you somewhere; copper = does something right away; gold = makes or saves; red = deletes;
  gray = locked or off; green = a chat that is on; blue = visitors, friends, Discord; pink = the block log; since Pull #59: ice = island info, stats, settings; orange = name, cards, achievements, titles; lime = music, nothing else. At most 3 buttons of one color in a menu, Back and Close not counted (Explore still has 5 purple). Buttons of one color stand together. The picked tab is gold.
- Gold frame #D9A441, light edge #F6E3A8, dark gold #7A5520. Copper #C4703A, dark copper #6E3A1E, brass #B8862F. Crystals: purple #7A4FE0, teal #4FD1D9.
- Panel navy #12133C, row #1B1B52, selected row #33258A, shadow #04051A.
- Keys (face, light, side): purple #5A2FC8 #A98BFF #2C1675; teal #0A626D #5FD6D8 #06363E; copper #9A4B1E #F0A878 #4F230C; gold #E8A92F #FFE39A #8A5312; red #A82239 #FF9BA9 #5A0F22;
  green #1B6B33 #8FE6A0 #0C3819; gray #474475 #8E8ACB #232048; blue #1F55C4 #8FC0FF #0E2A66; orange #FF7A33 #FFC79E #8A3208, ice #A9C6F2 #F2F8FF #4A6496 and lime #9BD62E #E2FF9E #47700F (dark words, like gold); pink #B83A8C #FFA6DC #5A1744 (blue and pink only as small keys).
- Text: titles #FFE39A, names #FFF3D0, small text #D6D1F7, on buttons #FFFFFF, on gold buttons #12133C.
- How: `tools/clockwork/ClockworkArt.java` (menus) and `WorldArt.java` (items, map, effects, sky) draw every picture from these codes (change it there, never by hand). `UiPreview.java` draws a `.ui` file
  as a picture and names texts that don't fit; `Previews.java` makes Sam's pictures. Shared pieces: `SkyStyle.ui`. What's done and what isn't: `VISUAL-UPGRADES.md`.

## Saving usage
- Keep build and command output short: build with `gradlew -q build`, and pipe long output
  through `tail` so only the end and the errors show.
- Name the exact files to change instead of searching the whole project.
- Before any search for a file, skill, note or link, search `PROJECT_INDEX.md` (repo root) first: it lists them with their headings. Open only the match.
- Before a mod change goes to Sam's game, name the last gate it passed (the 8 gates, and the habits, are in `WORKFLOW-GATES.md`). After two failed fixes for one problem, stop and change approach.
- Before Hytale work, read the skill `hytale-handy-finds-skillset` (`.claude/skills/`): its index, then only the category you need. Add new
  confirmed finds to it at the end of each session.

## Repo layout (from a look on Dec 24, 2026)
- `build.gradle`, `settings.gradle`, `gradlew`: Gradle build, Java 25 toolchain.
  Build command (on Sam's PC): `gradlew build` (unsure if he builds from IntelliJ instead).
- `src/main/java/com/skyislands/`: the live source. `SkyIslandsPlugin.java` is the main class.
  One folder per feature, for example `worldgen`, `grid`, `command`, `ui`, `whales`,
  `licence`, `balloons`, `clouds`, `protect`, `economy`, `lobby`.
- `src/main/resources/`: `manifest.json` (plugin info), `whatsnew.json`, `Server/` and
  `Common/` assets (models, NPCs, UI, particles, weather), `lang/` (French text).
- French text: `lang/fr-messages.txt` and `lang/fr-ui.txt`, loaded by `social/Fr.java`,
  which looks up the English line and swaps in the French one. The most exact line wins. The `fr-messages.txt` in the mod's data folder is only for a server's own lines (they win), never a copy of ours. `FrenchTest` fails on a text without French, on one shown
  without asking `Fr`, and on a French one with English left inside a `{}`: write the whole sentence as its own line, never one for its start.
- Version is set in four places, keep them in step:
  `build.gradle` (`version`), `SkyIslandsPlugin.java` (`VERSION`, which also names the pull),
  `manifest.json` (`Version`) and `whatsnew.json` (`version`).
- **Showtime** (Sam, Dec 26, 2026; it was CMBBSR, MBBSR and PMBBSR, those names mean the same). He says "it's showtime!", "run Showtime" or "execute Showtime", and that is the go for the whole job. All steps, in this order: 1. read every item of the pull in the list in detail (title, text, pictures, notes), 2. code, 3. test on the test copy, 4. merge, 5. backup, 6. build, 7. swap, 8. restart, 9. check the log, update the list and tell Sam to test on the live server. No stop for Sam in between, except when other players are on: ask first. `Showtime.bat` (code in `server-scripts/showtime.ps1`) does steps 4 to 8: merges a pull with `Merge-Pull.bat`, zips
  the server to `C:\HytaleBackups\manual`, installs with `C:\HytaleServerTest\Notes And Stuff\Update-Hytale-Mod.bat` and (re)starts the server. Puts the old mod
  back when the new one doesn't start. Only when Sam asks. Each branch holds the ones before it, so only the last pull has to be merged.
- `server-scripts/`: Windows scripts for running and backing up the server.
  `SERVER-GUIDE.md`: notes for running the public server. `tools/`: island preview tools.
- No tests folder yet (`src/test` doesn't exist).
- Testing Checklist (Pull #22, `/testlist` or F10, admins only). `give` takes several items: `Id*4, Id2`. Tests: `src/main/resources/testing-checklist.json`; add lines at the end of a group, never reuse an id (`_removed` lists the old ones). When a pull changes or removes something, change its test too. Ticks: `testing-checklist.json` in the mod's data folder (`plugin.getDataDirectory()`, next to `config.json` and `islands.json`). **Reports of an X** (what bug to fix): `<data folder>\test-reports\<test-id>.txt`, one file per test, rewritten by each X. Read these first when Sam reports a checklist failure. Code: `src/main/java/com/skyislands/checklist/`. Tests the admins add in the game ('Add a test'): `<data folder>\custom-tests.json`, kept apart from the built-in list so an update never erases them. Read it for bug reports on those tests; the built-in tests stay in the jar.
- Probably not live source, leave alone unless Sam asks (unsure what each is for):
  the root `SkyIslandsPlugin.java`, `backup-src-*`, `src-myedits-*`, `src-old-*`, `_deploy/`,
  `ap*.txt`, `m2part*.txt` (these look like packed archives), `next-batch.md` (older notes).
- Island terrain has versions, by the island's creation time: `terrainV17SinceMillis`, `terrainV18SinceMillis`,
  `terrainV19SinceMillis`, `terrainV21SinceMillis` and `terrainV27SinceMillis` (`SkyGrid`, `config.json`). Older islands must keep generating exactly as before, because their terrain is made as
  players walk into it. The Pull #18 land options live in `worldgen/LandV18.java`; `CreatorTerrain` calls it only for new islands.
  Pull #19 is in `worldgen/WaterV19.java` (rivers, lakes, ponds, sea), `MixV19.java` (biome mix) and `StructuresV19.java`.
  Pull #21's changes to those files are behind the `v21` flag of `CreatorTerrain`.
- A new biome: `CuratedBiome`, then every `switch` in `BlockPalette` (blocks, decor, plants, looks, meadows, tint), `noFlowers` in
  `IslandCreatorPage` and `snowOk` in `CreatorTerrain`, and its French name.
- Cards (`cards/`): Character Cards and Island Cards are off while `Cards.screen` is null: no commands, no buttons, no files, no name in
  chat. `CardStore`, `CardWatch`, `DiscordPicture`, `IslandViews`, `AvatarSource`, `AvatarPictures`, `PictureQueue` and `TextFit` are plain
  Java, so test them outside the game (`tools/pull-22-tests`). Pictures are on since Pull #27 (`cardPictures` in `social.json` switches them off); until a player's own picture is there, the
  card shows `AvatarNobody.png`. A saved avatar is
  never deleted (Sam's wish). A picture made while the server runs goes through `PictureSender` only.
- **A list for a player:** fill a `ui/Sheet` and `open(ctx)`: a page for players, text for the console. `person`, `fact`, `empty` and `key` give it faces, icons, a friendly empty page and buttons; `go` is the teal key that opens a page, `act` the gold one that does something. Never a long list in the chat. **A short message:** `social/Notice`
  (corner of the screen, with a picture). **A chat color:** `social/Tone`, never a color code. **A name or floating text:** `util/Names`. **A big title:** `social/BigTitle`.
  **Sparks at a place or on a player:** `util/Bursts`. **A marker on the map:** `hub/SkyMarkers`.
- **Something we build in the world:** its plan is a list of `util/Clockwork` parts (plain Java, `BuildPreview.java` draws it), `util/Builds` places it. Building it twice must never stack it:
  find the ground with `Builds.groundUnder`, which skips our own metal.
- Name a mod picture inside the `.ui` file and switch it on from Java with `Visible`: a path set from Java starts at `UI/Custom/`. A
  late answer (payment, picture) may only redraw a page after `ui/OpenPages.isOpen`. `PlayerInteractEvent` is never fired.
- **Text on something in the world** (Pull #36): `lobby/BoardFace` shows flat models with a picture `lobby/BoardArt` drew at the start; lines that change are letters hung on a model. `"pictures": false` in `lobby-boards.json` brings the floating text back. A new board look: raise `LobbyBoards.LOOK` and the 36 in `HubService`, and the old ones change once by themselves.
- **An island's shape** (Pull #37): on the world thread use `ShaperCache.ready` when the code can do without, never make a wide one there (up to 2 seconds). `build/BuildPace` says how much of a tick the builder may take.
- **A card is drawn in one place:** `cards/CardArt`, on the screen and in the card menus. Four heights, picked by the length of the story.
- **Never `setHorizontalBorder` from Java** (Pull #44): Hytale writes it wrong and the player is thrown out. Put the picture with its borders in the `.ui` file and switch `Visible`. **Who is built first:** `build/BuildOrder` (new islands before deletes, unless side by side).
- **Menu pictures have a limit:** a player's game puts those of all mods on one sheet. Ours stay under 13.4 million points together (`AssetsTest`). A frame in several sizes = one picture with a plain middle and `VerticalBorder`, never one per size.
- **After Showtime, once Sam has joined the live server:** count `Texture atlas rejected` in the newest `%APPDATA%\Hytale\UserData\Logs\*_client.log` (lines since that join): it must be 0. The server never sees a refused picture. `AssetsTest` guards the size before. Only when Sam wants to look first: `run-sam.sh` in `C:\SkyIslandsTestRun`.
- **A player's picture** is drawn by `cards/AvatarPainter` (plain Java) from what `cards/AvatarLook` reads: the player's look and Hytale's own files. crafthead.net is only the backup.
- **Where the lobby, market and landing are:** always ask `hub/Spots`, never `registry().starter()`: an admin can move them (`/iadmin set`). `starter()` is only the first lobby, where the boards, shrines and gate still stand. `plot.isStarter()` = any island of the server (Pull #58).
- **A new command** also gets its entry in `src/main/resources/commands.json` (English and French, forms, example): `GuideTest` fails without it. The All commands page reads it.
  And a French name in `lang/fr-commands.txt` (`FrenchCommandsTest`). Register it with `command/OwnCommands`, else another mod can take its name.
- **A platform players ride:** `RideService.registerPlatform`; where they look is `ride/Hop` (plain Java, `HopTest`), the F key and the line on screen `ride/HopOn`.
- **The key hints** (Pull #45): `prompts/PromptPlan` says which lines show when (plain Java, `PromptsTest`), `prompts/ActionPrompts` shows them and hides Hytale's own list (`HudComponent.InputBindings`). A new key of ours = a `Hint`, its row in `ActionPromptsHud.ui`, its icon in `ClockworkArt.PROMPTS`.
- **A key of our own:** a file in `Server/InputActions` + `PlayerInputActionEvent` (`checklist/ChecklistKey`, F10; `command/MenuKey`, I).
- **Something in the world that one player must see:** shapes of light (`social/BorderWalls`), not particles alone: Sam saw no border for three versions. Draw it first with `BorderPreview.java`.
- **A key that switches something** (Pull #46) says what it wants (`ui/Wanted`, `flag:PVP:on`), never "the other way", and is bound once, in `build`: a press can count twice, and the server drops clicks until the game has confirmed the change before.
- **A question over a page** (are you sure, a warning): `ui/Ask`, with `Group #AskHolder` at the end of the page's frame. While it is up the page ignores its other clicks.
- **A film** (Pull #39): `film/FilmShots` plans the camera (plain Java, `FilmTest`), `film/Films` plays it, `film/FilmMaker` holds the films. The trailer (Pull #40) goes by the clock of its sound: `film/TrailerPlan` (cuts, slots, subtitles; plain Java), `film/Trailer` (land ahead of the cut). Its sound and subtitles are files (`FilmMaker.WORDS_EN`); the poem's lines in them are Sam's: never change a word. Ask `Films.busy` before showing something by itself. `/iadmin ambienttest` plans one on the real lobby and rehearses the whole trailer.
- **Music for a player:** `music/IslandMusic`; how loud is one sound category sent to that player alone (`AudioCat_SkyIslands_Songs`, Pull #42: a new song of ours goes in it); a song is a container in `Server/Audio/MusicContainers/SkyIslands`. No web address possible. Songs of our own: `music/OurSongs` reads the `Songs` folder at the start, `Turns` picks whose turn it is (Pull #43). On an island its owner's playlist counts, elsewhere the player's own choice (Pull #57).
- **A picture on something in the world** must be made at the start (`BoardFace.preparePictures`).
- **Friends:** `social/Friends` (our own list; Hytale's can't be read by a server, Party Pro has none).
- **From one menu to the next:** never `close()` and then open a page: the new page's buttons can be dead. Open it over the old one, or `ui/OpenPages.run(player, sender, page, command)`
  for a button that stands for a command (Pull #28; `NextMenuTest` checks it).
- **A new page:** open it with `ui/OpenPages.show`, call `OpenPages.keys` in its build and `OpenPages.nav` first in its click handler, and put `#Back` and `#Menu` (Pull #35) in the footer and
  `$S.@CloseKey #X {}` before `$S.@TopGears {}`. Back reopens the same page object, so its `build` must reset flags like `done`.
- **A page with places inside it (tabs, page 2, a filter):** implement `OpenPages.Steps` (`step`, `goTo`) and call `OpenPages.stepped(this, before)` after a change of place, so Back walks through every one (Pull #34). Never for something a key does (vote, build, delete): Back repeats nothing.
- **Menu texts are plain Strings**, never a `Message`: a joined one disconnects the player (it did in /testlist).
- **A new picture for a player** goes through `PictureSender` while no page is open (Pull #35: else the open page flashes or goes black). `show(..., now = true, ...)` only for a page about that very picture; what a player may look at soon goes in `Cards.ahead`.
- **Text typed in a box:** the event's key starts with `@` (`"@Name"`), else the box sends its own name. **`Fr.ui` writes for French readers only:** the English of a fixed line stands in the `.ui` file. `NextMenuTest` checks both.
- New island options: add a boxed field at the end of the `IslandSettings` record (null = saved before it existed), a default in
  `normalized()`, a `Field`, a row, help and values in `IslandCreatorPage`, and the French in `lang/fr-ui.txt`.
- The Hytale jar can't be downloaded in Claude's cloud, so a guessed API name breaks Sam's build (it did in #19). Use only calls
  that are already in the repo, or look a new one up by reflection with a fallback (`arrival/ArrivalCamera`, `protect/WorldPvp`,
  `PortalFrames.rotationAt`) and say in the PR that it isn't confirmed.
