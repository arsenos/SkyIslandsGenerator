# Visual upgrades: the full rework in the Clockwork style

Started Dec 25, 2026. Sam's words: "make sure we rework every visual. every menu. every button."
The style is locked. It's written in `CLAUDE.md` (section "The look: Clockwork"). Round 1 (landing sparkles) is at the end of this file.

**Where it stands:** Sam said "Yes, build it" on Dec 25, 2026. Done: Pull #23 (items 1 to 5, 8 and 9) Pull #24 (6, 7, 10 to 19), Pull #25 (21 to 30), Pull #26 (31 to 41) and Pull #27 (42 to 53). **All 53 items are done or have a written reason.** Nobody has seen them in the game yet.

Preview pictures: folder `Clockwork previews` on Sam's desktop. Make them again with `java tools/clockwork/Previews.java <folder>`.

## Two questions, answered in Hytale's own files

| Question | Answer | Where it was checked |
|---|---|---|
| Can gears turn in a menu? | **Yes.** `Sprite` plays a strip of pictures. Hytale's own loading spinner works this way | `Common/UI/Custom/Common.ui` line 611 (the file server menus are built from) and the official documentation |
| Can a button have its own pointed-at and pressed pictures? | **Yes**, and a locked one too: `Default`, `Hovered`, `Pressed`, `Disabled`, each with its own picture and text style | The same file, line 131, and the documentation |

Also checked: the text outline (`OutlineColor`, documentation only; Hytale has no text shadow), the progress bar with a picture at its end,
borders that stretch without bending the corners, and the size of the pictures. **Not checked: how it looks in the game.** The previews are
drawn by our own program from the real `.ui` files, so the letters and the layout can be a little different.

## Faults found in today's menus

- Main menu: "Visitors arrive at the island spawn" is wider than its button and runs out of the menu.
- Welcome page: the row of buttons at the bottom is wider than the page.
- No button in any menu has a picture, and the picked tab of a list is only marked with ">".

## The pulls (8 to 12 items each; the numbers are the parts below)

| Pull | Version | Items |
|---|---|---|
| #23 | 0.15.0 | **Done.** Landing sparkles, 1 to 5, 8, 9: shared pieces, main menu and island list |
| #24 | 0.16.0 | **Done.** 6, 7, 10 to 19: every other menu, and the checklist fixes |
| #25 | 0.17.0 | **Done.** 21 to 30: cards, HUD, titles, floating names, chat, answers as menus |
| #26 | 0.18.0 | **Done.** 31 to 41: icons, items, effects, sky |
| #27 | 0.19.0 | 42 to 53: builds, vehicles, island looks |

---

## A. Shared pieces (every menu uses them)

| # | What | Before | After | Pull |
|---|---|---|---|---|
| 1 | Colors and letters (`SkyStyle.ui`) | Dull gold and gray letters on near-black | The locked colors, dark outline around letters on metal | 23 |
| 2 | Big buttons | Flat gold or dark red boxes; only the color changes | Thick raised keys: 4 colors, locked, pointed at, pressed | 23 |
| 3 | Small buttons | Dark boxes, hard to see as buttons | The same keys, smaller | 23 |
| 4 | Frame of every page | A one-pixel gold line around a dark box, two thin wings | Thick gold frame, copper inner line, rivets, corner plates, three turning gears on top, stars | 23 |
| 5 | Rows of a list | Plain dark strip | Navy metal plate with rivets; your own row is brighter with a gold edge | 23 |
| 6 | Dropdowns, text fields, sliders, scrollbars, +, -, ? | Thin line boxes, small gold handle, Hytale's own scrollbar | Sunk metal fields, a gear as slider handle, small keys. No teal fill: Hytale never uses the one in its documentation | 24 |
| 7 | Progress bar | There is none | Teal, ends in a gear. First use: the Testing Checklist (#24). Bounties and daily streak in #25 | 24 |

## B. Menus

| # | What and its buttons | Before | After | Pull |
|---|---|---|---|---|
| 8 | **Main menu** (`/i`): 36 buttons | Four columns of dark boxes; one text runs out of the menu | Big gold gear with the purple crystal; four small gears pick the group; the picked one is gold and turns | 23 |
| 9 | **Island list**: 3 tabs, Sort, Visit, Vote, Delete, the delete question, 7 page buttons, Close | Dark table; the picked tab is only marked with ">" | Rows with a gear for owner online or away, picked tab and page in gold, Visit purple, Vote teal, Delete red | 23 |
| 10 | **Island creator**: Use my last island, Copy, PvP, Randomize (whole island, each section, each line), Cancel, Next, and per line help, -, +, field or dropdown | The longest and plainest page | Frame, section plates with a gear, sliders with a gear handle, gold "Next" | 24 |
| 11 | **Choose your spot** (map): zoom, 4 directions, center on me or lobby, Back, Closest free spot, Build here, Watch it (yes, no), legend | Flat colored squares, dark side panel | Brass map frame, compass keys, gem colors in the legend, gold "Build here". The map colors keep their meaning | 24 |
| 12 | **Island settings**: 4 tabs, 3 buttons per row, name field, Save, Remove, 2 arrival buttons | Dark table | Rows, teal for allow, red for remove, gold tab | 24 |
| 13 | **Shared chests**: tick per friend, other friend, Previous, Next | Dark table, small tick text | Rows with the friend's gear (online or away) | 24 |
| 14 | **Cards page** (Character and Island Cards): Use, Edit, Delete, New, no card, 4 fields, look, picture picks, Load, Save | Dark form | Frame, the card's own look beside the form | 24 |
| 15 | **Language**: English, Français | Small dark box | Small frame with a gear, two gold keys | 24 |
| 16 | **Market guide**: 3 tabs, Shop, Next | Text on dark | Frame, gold tab, one gem per step | 24 |
| 17 | **Market stall**: Buy per row, How it works, Previous, Next | Dark table, text only | Rows with the item's own picture, gold Buy key with the price | 24 |
| 18 | **Welcome pages**: Back, Discord, Later, Next, Create my island | The button row is too wide for the page | Frame, a gear per page as page counter, buttons that fit in both languages | 24 |
| 19 | **Testing Checklist** (`/testlist`, admins): 20 buttons | Own colors, no shared style | The shared frame, OK teal, X red, progress bar with a gear | 24 |
| 20 | **Text fields that Hytale draws itself** (cursor, selected text) | Hytale's look | Only the box around it changes. **Skipped:** the cursor isn't ours | - |

## C. Cards, HUD and texts on the screen

| # | What | Before | After | Pull |
|---|---|---|---|---|
| 21 | Island Card, big: 13 moods | A painted border per mood | The clockwork frame; each mood keeps its color and a pattern (2 of 13 drawn as a test) | 25 |
| 22 | Island Card, small: 13 moods. And the 13 ornaments in the cards page (the mood picker) | Small painted borders and ornaments | Small gold plate with a gear in the mood's color | 25 |
| 23 | Character Card: 6 frames | Thin painted frames | Six metals (gold, wood and brass, stone, leaf copper, crystal, cloud silver). The card is 16 taller, so the name is under the gear | 25 |
| 24 | Chat line on the screen (which chat you're in) | Blue text | Small metal plate with a teal or gold gem | 25 |
| 25 | Big titles (Welcome, The Starter Lobby, Get ready to jump) | Hytale's plain title | Our own gold plate with three turning gears: Hytale's title has no place for an icon | 25 |
| 26 | Messages in the corner (vote counted, saved, bounty done, achievement) | They're lines in the chat and get lost | Hytale's own notification with one of our icons (`NotificationUtil`) | 25 |
| 27 | Names above heads: [AFK], stall keepers, the boss | Plain | Same place, clearer wording and signs. Hytale draws these letters: no picture possible | 25 |
| 28 | Floating text: lobby boards, waypoint board, rent signs, reset sign | Plain white lines | Colors: titles gold, lines cream, what you can do teal. No signs like ◆: the game's letters don't have them | 25 |

## D. Chat

| # | What | Before | After | Pull |
|---|---|---|---|---|
| 29 | Colors of our messages | About 30 different colors, chosen one by one | One set from the style: gold = news, teal = friendly, red = refused, lilac = help. Rank and title tags get their own color | 25 |
| 30 | 13 menu buttons that answer in the chat: Island info, Who visited, Block log, Where things are, Top islands, Sky Bounties, Hand in items, Bounty ranking, Achievements, My stats, First steps, Server rules, All commands | Long lists in the chat | One new clockwork list page for all of them (Sam's rule: every list gets a menu). The typed commands still work | 25 |

## E. Icons and items

| # | What | Before | After | Pull |
|---|---|---|---|---|
| 31 | Animal eggs: 7 kinds, icon and model | Recolored egg | Gold band with a gem in the animal's color around each egg | 26 |
| 32 | Island Licence: icon and model | A paper | Paper with a gold frame and a gear seal | 26 |
| 33 | Icons for menus, titles and notifications | None | A set drawn from the style: home, map, market, vote, bounty, friend, card, help, warning, star | 26 |
| 34 | Map markers (lobby, market, gate, home) | None from our mod | Gear markers with a gem per place (`MapMarker` takes our picture) | 26 |

## F. Effects

| # | What | Before | After | Pull |
|---|---|---|---|---|
| 35 | Landing: ring, sparkles, sound | Wind ring, thunder, gold sparkles (round 1) | Turning gears in the ring. Hytale has a gear picture for particles: `Particles/Textures/Shapes/Gear.png` | 26 |
| 36 | Island border (`/i border`) | Gold glow | The gold glow, with small gears at the corners. Since Pull #30: a golden lattice of light with purple glass, teal crystals and copper corner posts | 26, 30 |
| 37 | Survival gate swirl, light sheet and specks | Light blue glow | Purple and teal glow with turning gears; a burst when someone goes through (`Teleport`) | 26 |
| 38 | Fireflies, snow, wind lanes | Work well | Fireflies: a few gold and teal ones. **Snow and wind stay**: they're weather, and gears there would look odd | 26 |
| 39 | New bursts: island finished, vote, purchase, achievement, card saved | None | Small gold sparks, fireworks for a finished island (`Firework_GS`). Purchases last, on their own, because of the money code | 26 |
| 40 | Storm, lightning, meteors, meteor islands | Hytale's lightning and plain rock | Crystals in the meteor rock, purple sparks where it lands. Lightning stays | 26 |
| 41 | Sky: sunny, storm, abyss | Our own weather colors | Night a little more purple with brighter stars, to match the menus | 26 |

## G. Builds (blocks)

Hytale has copper, gold, bronze pipe, marble and crystal blocks, but **no gear block**. Gears are built flat from copper and gold blocks.
Builds that already stand on the real server stay as they are until Sam runs the rebuild command.

| # | What | Before | After | Pull |
|---|---|---|---|---|
| 42 | Lobby boards: welcome, rules, tutorial, commands, top islands | Oak posts, planks, lanterns | Copper posts, gold trim, a crystal on top of each post | 27 |
| 43 | Landing circle | Stone disc, marble ring | A big flat gear with a crystal center | 27 |
| 44 | Waypoint board | Planks | Copper and gold board with pipes | 27 |
| 45 | Market: plaza, stalls, cloth roofs, counters, rent signs | Stone, wood and wool | Gear in the plaza floor, copper roofs and gold trim; each stall keeps its color. The posts on the corners of a rented stall are gold and copper. **The rent sign, post and floor of the hand-made stalls stay wood**: Sam picked them in Pull #15 to match the stalls built by hand | 27 |
| 46 | Survival gate, return gate, reset sign, torches at the edge | Basalt, purple crystal, gold caps | Half a gear around the gate, pipes, crystal lamps on the posts | 27 |
| 47 | Four lore shrines | Marble, gold cap, brazier | A small clockwork pedestal, a different crystal per shrine | 27 |
| 48 | Weekly winner's trophy | Marble plinth with a harvest cup | Gold gear plinth with a purple crystal | 27 |
| 49 | Starter chest, delivery bird | A chest; a pterodactyl brings it | The chest stands on a small copper plate. **The bird stays**: it's Hytale's animal | 27 |

## H. Vehicles, clouds and islands

| # | What | Before | After | Pull |
|---|---|---|---|---|
| 50 | Balloons (6 colors), flying boat, whale gondola | Painted cloth, wood | New textures: brass bands, rivets, a gear on the front. Since Pull #30 the balloons have a turning gear on each of their four sides. New shapes need the artist | 27, 30 |
| 51 | Clouds and the sky whale | Soft white cloud, Hytale's whale | **Stay.** They're the calm part of the sky; metal would spoil them | - |
| 52 | New old structures for the creator: Clockwork tower, Giant gears | 14 kinds of ruins | Two more kinds, only for islands made after that version | 27 |
| 53 | The 4 island shapes, 21 biomes, land and water | Reworked in Pulls #18, #19 and #21; Sam is still testing them | Copper and crystal veins in the cliffs of new islands. **The rest stays** until Sam's tests of those pulls are back. Older islands never change | 27 |

**Not touched, with the reason:** Discord (another session does it), Hytale's own hotbar, inventory and chat window (not ours), sounds (not a
visual).

## For Sam's friend, the artist

Everything above is drawn by our own program, so nothing waits for this list. A person would do these better:

1. A real gear block (3D model and texture) to place in builds, in gold and copper, best with a turning one.
2. New balloon, boat and gondola shapes with brass parts.
3. A model for the crystal on top of the lobby boards and the gate.
4. The Island Licence as a small metal plate instead of paper.
5. Two merchant outfits: goggles, apron, brass buttons.
6. A server logo in this style.

---

# Round 1: Pull #23, version 0.15.0 (done, kept as it was written)

Branch `pull-23`, on top of `pull-22`. Not merged. No PR opened (you asked for a PR only when you say so).

**PR number caveat:** Pull #23 is the number pencilled in before. I could not look up GitHub's next free number here
(`gh` is not installed and the repo is private). Check the number on GitHub before opening the PR. If it is not 23,
rename the branch and the pull to match (Merge-Pull.bat needs PR number = pull number).

## What players see (round 1, one item)

1. **Landing sparkles.** When you land on an island, a gold sparkle burst now shows a little above the landing ring
   (the ring and the landing sound stay as they were). Code: `arrival/ArrivalService.java`, the `impact` method.
   Particle: `Magic_Sparks_GS`, checked in Hytale's own `Assets.zip` as a particle system (not a spawner).

Player text: English and French, in `discord-features.json` (line "Landing sparkles", state ok, since 0.15.0),
`whatsnew.json`. Version 0.15.0 is set in build.gradle, SkyIslandsPlugin.java (`"0.15.0 (Pull #23)"`),
manifest.json and whatsnew.json.

## What was checked, and what was left for later

| Idea | Decision | Why |
|---|---|---|
| Landing sparkle burst | **Done (round 1)** | Existing landing code, one call, name checked in Assets.zip |
| Gate burst when you go through a survival gate (`Teleport`) | Later | Real, name checked; needs the gate-enter hook in `PortalService`, not read yet |
| Burst when a card is saved (`Dust_Sparkles_Light`) | Later | Name checked; needs a hook in the card save path |
| Sparkle on a market sale | Later, not started | Sale flow is spread over `Sale`, `MarketService` and chests; a mistake could touch money, so it gets its own careful round |
| Leaves or butterflies on islands (`Leaves_Oak_Wind`, `Butterflies_GS`) | Later | Names checked; every island would send more packets, so it needs a limit and a server-speed test first |
| Brighter border sparkles | Done in Pull #29 and #30 | Sam saw none: they started fully see-through. Now the edge is drawn with shapes of light too, which need no particles |
| New menu art or `.ui` look changes | Later | Can't see the menus here; needs an in-game check per screen |
| Intro film (was Pull #23) | Moved | Not in this round |

Names that are only **particle spawners** in `Assets.zip` (for example `Health_SmallSparksGlow`, `MagicPortal_Spawn`,
`Magic_Sparks`) are not used: `SpawnParticleSystem` and `ParticleUtil` take the particle **system** name. The mod's own
`SkyIslands_*` systems follow the same rule. Recorded in the skill.

## Tests

- `gradlew build --offline -x test` (JAVA_HOME set to the JDK 25 on this PC): **exit 0**. The deprecation warning at
  `ArrivalService.java:869` was there before (an old call), not from this change.
- `tools\pull-22-tests\run-all.bat` on the fresh build: **12 of 12 PASS**, including `AssetsTest` (checks every
  particle name in the code exists in the assets).
- Not tested: the sparkle itself (only Sam's game can show it). Not run on the test server.

## Server speed

One extra particle burst (9 small pieces per landing, sent to players within 64 blocks, the same way as the ring). Only on
landing, so the cost is small. No timer, no new loop.

## Art needed

- Round 1: **none.** The effect uses Hytale's own particle.
- Later rounds: none decided yet. If Sam wants a custom look (a sky-island trail or a card frame), that art needs Sam's
  friend or hand-building; nothing is invented here.

## Checkbox test list for Sam (in game, on the 0.15.0 build)

- [ ] The console says `SkyIslandsGenerator 0.15.0 (Pull #23) is running`.
- [ ] Land on an island (a new arrival, or walk through the arrival): a **gold sparkle burst** shows above the landing ring.
- [ ] The ring and the landing sound still play as before.
- [ ] The burst shows for other players nearby too (ask a friend to stand close).
- [ ] If the burst does **not** show: tell me. It only skips quietly (FINE log), so I'll need the console line set to show it.
- [ ] The Discord feature list (EN and FR channels) has the **Landing sparkles** line after the first start (no hand-posting).
- [ ] The What's new page shows the 0.15.0 line, in English and in French.
- [ ] Nothing else changed: the menu, cards and island creator look the same.
