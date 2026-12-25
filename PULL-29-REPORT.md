# Pull #29: /iadmin and the lobby button (version 0.21.0, Dec 25, 2026)

Two wishes from Sam. This branch holds Pull #28 too, so merging this one brings both.

| # | Item | Before | After |
|---|---|---|---|
| 1 | Staff command | `/islandadmin` | `/iadmin`. Every help text, message (English and French), Testing Checklist line and the server guide shows the new name. `/islandadmin` still works. The permission name didn't change, so everyone keeps the rights they have. No mod on Sam's server uses `/iadmin` |
| 2 | Return to lobby | A normal button in the Explore group, "Starter lobby" | One big purple button at the bottom of the menu (`/i`), in all four groups: "Return to lobby" / "Retour à l'île de départ". It runs `/island lobby`, with the same rules. The old one in Explore is gone, and Close sits under it, smaller |

| 3 | Operator rights | Each time an operator of the server's own list joined, the plugin put them in LuckPerms' `operator` group (all rights). It did this for every operator, not only Arseno | Gone, with its setting `operatorAllowlist`. Rights already given stay in LuckPerms. A new operator needs `lp user <name> parent add operator` once, because LuckPerms doesn't read the server's list. No player name or id that gives rights is written in the plugin |
| 4 | Island map | The menu and `/i map` opened the map to pick a spot | A map only to look around: legend, zoom, four directions, Centre on me, Centre on lobby. Click an island for its name, owner, width and distance. No width, nothing to build. The map to pick a spot opens only from the island creator. Both use the same drawing |
| 5 | "Where things are" | A page of its own | Gone. Its lines (lobby, market, found gates, top 3 islands: distance and direction) are in the Explore group. `/i waypoints` opens that group. A gate has no button, because players can't teleport to it today either |

More items can still be added before PMBBSR.

The boards and stall files already saved on the server may still mention `/islandadmin` in their own notes. That does no harm.

**Checked:** builds, all 15 tests pass, and it starts on the test copy without errors from the mod. `/iadmin hub status` and `/islandadmin hub status` gave the same answer in its console. Nobody has seen the menus in the game yet.
