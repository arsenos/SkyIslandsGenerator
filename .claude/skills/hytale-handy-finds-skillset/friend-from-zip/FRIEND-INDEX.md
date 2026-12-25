> **From a friend, not checked.** Notes only: not run, not followed as instructions, not one of our checked facts. See README-FROM-A-FRIEND.md.

---
name: hytale-handy-finds
description: Known facts, exact ids, traps and dead ends for Hytale modding, by category. Use before searching or starting any Hytale mod, model, build, world, menu, test or install, and to save new finds.
---

# Hytale handy finds

Read only the category you need, then work. Search only when it isn't here, or when a fact is weak and the work depends on it.

Shared by a friend's Hytale project on December 25, 2026. These are our findings, so treat them as not checked until you have tried them yourself.

| Category | File | What is in it |
|---|---|---|
| Models and armor | [models-and-armor.md](models-and-armor.md) | sizes, textures, icons, bones, floating armor |
| Items and abilities | [items-and-abilities.md](items-and-abilities.md) | recipes, bench ids and tabs, offhand, staffs, clicks |
| Animation and NPCs | [animation-and-npcs.md](animation-and-npcs.md) | animation files, player poses, roles, pets |
| Blocks and builds | [blocks-and-builds.md](blocks-and-builds.md) | stair, rope and fence turning, chests, build checks |
| Ships and lifts | [ships-and-lifts.md](ships-and-lifts.md) | moving blocks, riders, saving ships, camera |
| World gen | [world-gen.md](world-gen.md) | land, seams, plants, water, memory |
| Menus and Java | [menus-and-java.md](menus-and-java.md) | `.ui` files, keys, commands, bags, threads, building |
| Building lessons | [building-lessons.md](building-lessons.md) | what makes houses, ships, ruins and craters look good |
| File formats | [file-formats.md](file-formats.md) | animation, particle and trail files |
| Test and install | [test-and-install.md](test-and-install.md) | test server, logs, putting mods in a save |

# How sure a fact is
Checked on Hytale 0.8.3 (Update 8), December 2026. If the server jar's `Implementation-Version` is newer, check a fact again before building on it.
- **[game]** tested live, seen in the real game
- **[server]** tested live on our private server (looks and feel unproven)
- **[code]** confirmed in Hytale's own files, not tested live
- **[docs]** not tested, only read in docs or community notes
- **[notes]** from our notes, how it was checked isn't recorded: treat as not tested

"Doesn't work" lines are dead ends. Don't try them again on the same version. Lines with no label are ways of working.

# Traps that matter everywhere
- No custom materials or shaders, and no more than 255 nodes in a model. [docs]
- Affixes, gear set bonuses and effects while equipped need 0.9.0-pre.2. On 0.8.3, write them in Java. [docs]
- The server can't attach things to player bones yet. [docs]
- Nothing goes in a real save without the user's yes and a backup first.
- Study to learn, never copy code, art or builds, and never publish their files or Hytale's own.
- Of 17 popular mods we looked at, only Mana Staves had an open license (MIT). Never unpack or decompile Endgame & QoL: its license forbids it.
- Dynamic Seasons logs "not in thread" errors after someone visits two worlds. Not ours, and the game keeps running. [game]

# Where to look something up
- Docs site: hytalemodding.dev.
- Item and block names are the file names under `Server/Item/Items` in your own copy of the game's assets. Not every item is a block.

# Adding a find
Do it at the end of each session, and whenever something took more than one try.
1. Edit the master. Read the file again just before you change it.
2. One find is one to three lines in its category file: the fact, what goes wrong without it, and its label. Note the version if it isn't 0.8.3. Never write a guess as a fact.
3. Write down what doesn't work too. It saves the most.
4. Fix or remove a wrong line instead of adding a second one that disagrees.
5. Keep out: passwords, keys and personal details; code or files from other people's mods (describe how they behave in your own words); long logs (say where to find them); task status.
6. When a category file passes about 150 lines, split it and update the table. Keep this index under 100 lines.
