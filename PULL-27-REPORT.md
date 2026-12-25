# Pull #27: builds, vehicles and new islands (version 0.19.0)

Branch `pull-27`, on top of `pull-26`. Not merged. This is the last pull of the Clockwork plan: [VISUAL-UPGRADES.md](VISUAL-UPGRADES.md).

## Every item, before and after

| # | Item | Before | After |
|---|---|---|---|
| 1 | Lobby boards | Oak posts, planks, lanterns | Copper posts, gold trim, dark board, a small gear and crystals on top |
| 2 | Landing circle | Stone disc | A flat copper gear in the ground with a purple middle |
| 3 | Waypoint board | Planks | Copper and gold with pipes |
| 4 | Market | Stone, wood and wool | A big gear as the floor, four stalls with gold roofs in their own color, crystal lamps. Rented stalls get gold and copper corner posts |
| 5 | Survival gate and return gate | Basalt and gold caps | A big copper gear with gold teeth, pipes and teal crystals |
| 6 | Reset sign, lights at the edge of the survival spawn | Wood, torches | A small copper board; a gold foot, a copper pipe and a crystal |
| 7 | Four shrines | Marble | Copper and gold pedestals, a different crystal on each. The fire bowl and its use key stay |
| 8 | Trophy of the island of the week | Marble with a cup | Copper and gold gear plinth with a purple crystal, the cup stays |
| 9 | Starter chest | On the grass | On a gold block with copper around it. The bird that brings a delivery stays: it's Hytale's animal |
| 10 | Balloons (6 colors), boat, gondola | Painted cloth and wood | Brass bands, rivets, crystal lanterns, a night-blue sail with a gold gear. The gear turns on the balloon and the boat |
| 11 | Two new structures in the island creator | 14 kinds | Plus Clockwork towers (a gear on every side, a stair inside) and Giant gears. Only on islands made after this version |
| 12 | Cliffs of new islands | Plain rock | Thin copper-colored veins with a few glowing crystals. It's red sandstone, not copper ore: islands still give no ore |
| 13 | Picture on the Character Card | Off, the card showed text only | On. A player's own look loads by itself when they join. Until it's there, the card and the card menu show a plain figure in a gold gear. If the picture service doesn't answer, the figure stays, the player sees no error, and it tries again after 10 minutes and at the next join |

About item 13: only the player's Hytale id goes to the picture service (crafthead.net). The same switch (`cardPictures` in `social.json`)
also turns on the island pictures on Island Cards. Nobody has seen a picture arrive in the real game yet: test "Picture does not cause a
hitch" in `/testlist` is the important one. To switch it all off: set `cardPictures` to `false` and restart.

## New tool: PMBBSR.bat

Pull, Merge, Backup, Build, Swap, Restart, in one double-click. You pick the pull and type MERGE. It then zips the world, the mods and the
settings, builds and swaps with your own Update-Hytale-Mod tool, and starts the server. If the server is already running, it asks first, types
"stop" in its window so the world is saved, and starts it again. If the new mod doesn't start, the old one is put back by itself.
Tried on the test copy: server off, server running, and with a mod broken on purpose. `Merge-Pull.bat` now also finds the GitHub program by
itself and always runs all the tests.

Clouds and the sky whale stay as they are: they're the calm part of the sky.
The rent sign, post and floor of the hand-made market stalls stay wood: you picked them in Pull #15 to match the stalls you built.

## To see it on a server that already has the old builds

Old builds don't change by themselves. As an admin, in the game:

| What | Command |
|---|---|
| Lobby boards | `/islandadmin board defaults` |
| Landing circle | `/islandadmin landing` |
| Survival gate | `/islandadmin portals place` |
| Shrines | `/islandadmin shrines rebuild` |
| Market and waypoint board | `/islandadmin hub rebuild`. **Careful:** this clears 5 blocks above the market floor, so things built by hand on the plaza go away |

By themselves: the reset sign at every start, the return gate and edge lights with the next weekly reset, balloons, boat and gondola at once. New trophies and starter chests get the new look; old ones stay.

## Fixed on the way

- **Old gates on top of each other.** Before Pull #22 a gate could be built on top of the last one, and the pieces stayed. The new gate removes them. Found on the test copy.
- A second win for the same island no longer puts a trophy on top of the first one.
- The picture of the boat's rails showed bits of flag and lantern.
- The test for older islands used a date so old that it never checked the islands players have. It now checks all of them, against what 0.18.0 built.

## Texts

English and French for every new text. New on the Discord feature list: six entries (towers and gears, veins, vehicles, market, gate, lobby), and two old ones put right (16 kinds of ruins, crystal lights). What's new: three lines. Testing Checklist: 15 new tests in "16. The Clockwork look".

## Tests

- Build: passes. All 13 plain-Java tests pass. 105 older islands (21 biomes, 5 versions) come out the same as in 0.18.0.
- On the test copy, a real server without players: boards, landing circle, waypoint board, shrines, market, gate, sign, trophy, chest plate and edge lights were all built, each of the first eight twice. Nothing stacked. "Clockwork previews\Pull 27"
  has two pictures of what that server built.
- The corner posts of rented stalls were changed after that and only compiled, not built on the test copy.
- **Not checked:** the real game. I can't tell how it looks up close: whether the gears of the balloon and boat turn smoothly and the right way, how pipes and half blocks are turned, how bright the crystals are at night, and
  whether the text on the dark boards is easy to read. The 15 new tests ask for exactly that.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
