# Pull #29: /iadmin and the lobby button (version 0.21.0, Dec 25, 2026)

Two wishes from Sam. This branch holds Pull #28 too, so merging this one brings both.

| # | Item | Before | After |
|---|---|---|---|
| 1 | Staff command | `/islandadmin` | `/iadmin`. Every help text, message (English and French), Testing Checklist line and the server guide shows the new name. `/islandadmin` still works. The permission name didn't change, so everyone keeps the rights they have. No mod on Sam's server uses `/iadmin` |
| 2 | Return to lobby | A normal button in the Explore group, "Starter lobby" | One big purple button at the bottom of the menu (`/i`), in all four groups: "Return to lobby" / "Retour à l'île de départ". It runs `/island lobby`, with the same rules. The old one in Explore is gone, and Close sits under it, smaller |

| 3 | Operator rights | Each time an operator of the server's own list joined, the plugin put them in LuckPerms' `operator` group (all rights). It did this for every operator, not only Arseno | Gone, with its setting `operatorAllowlist`. Rights already given stay in LuckPerms. A new operator needs `lp user <name> parent add operator` once, because LuckPerms doesn't read the server's list. No player name or id that gives rights is written in the plugin |
| 4 | Island map | The menu and `/i map` opened the map to pick a spot | A map only to look around: legend, zoom, four directions, Centre on me, Centre on lobby. Click an island for its name, owner, width and distance. No width, nothing to build. The map to pick a spot opens only from the island creator. Both use the same drawing |
| 5 | "Where things are" | A page of its own | Gone. Its lines (lobby, market, found gates, top 3 islands: distance and direction) are in the Explore group. `/i waypoints` opens that group. A gate has no button, because players can't teleport to it today either |
| 6 | Border sparks | "Still no sparkles". Hytale multiplies the animation's opacity by the starting opacity, and ours started at 0: every spark was fully see-through. The 0.20.0 change (distance and size) couldn't help | They start at 1. The same mistake hid 7 more effects, now fixed too: the border's corner gears, both landing gears, the gears in bursts, and the glow, swirl and gears of the survival gates. A test now refuses such a file |
| 7 | What visitors may do | Doors off, furniture on | Only doors and Open to visits are on by default. Chests, fighting, furniture and picking up items are off. The file saves only switches an owner has touched: those stay. A switch nobody touched follows the new default, on older islands too |
| 8 | Block log | A page, but with nothing to show it answered in the chat | Always a page, with a choice of player at the top. `/i log <player>` works too. Same people, same island as before, no rollback button |
| 9 | "The picture service didn't answer" | The menu said this for every problem. Crafthead does answer, and our code gets the picture of its example players. For a player it doesn't know it sends a stand-in, which we refuse | The menu now says which of the two it is, and the server log says why (without a name or id). There never was a second service in the mod. **Not solved yet:** why Sam's own picture isn't there |

More items can still be added before PMBBSR.

The boards and stall files already saved on the server may still mention `/islandadmin` in their own notes. That does no harm.

**Checked:** builds, all 15 tests pass, and it starts on the test copy without errors from the mod. `/iadmin hub status` and `/islandadmin hub status` gave the same answer in its console. Nobody has seen the menus in the game yet.
