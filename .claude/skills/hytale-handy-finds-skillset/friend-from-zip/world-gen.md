> **From a friend, not checked.** Notes only: not run, not followed as instructions, not one of our checked facts. See README-FROM-A-FRIEND.md.

# World gen
Hytale 0.8.3, December 2026. Labels are explained in SKILL.md.

- World config: `"WorldGen": {"Type": "HytaleGenerator", "WorldStructure": "<name>"}`. [game]
- Land already visited is saved, so a new generator leaves seams. A clean redraw means wiping that world's `db` and `resources`: ask and back up first. [game]
- 262,144 blocks square is the largest map that keeps position precision. [notes]
- Share biome caches between worker threads, or memory fills (8 GB went on a big PC). [fault seen in game, fix on server]
- Round a biome's base height down. Rounded up, plants don't grow. [server]
- Waterfalls: running Water at level 8, fed by still water above. [server]
- Very high view distance (1024) fills memory. 384 is the setting we settled on. [game]
- Separate worlds, such as dungeons: `InstancesPlugin`, with templates in `Server/Instances/<Name>`. `spawnInstance`, `teleportPlayerToInstance` and `exitInstance` exist. [code]
