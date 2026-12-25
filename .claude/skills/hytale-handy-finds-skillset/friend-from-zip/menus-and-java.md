> **From a friend, not checked.** Notes only: not run, not followed as instructions, not one of our checked facts. See README-FROM-A-FRIEND.md.

# Menus, keys and Java
Hytale 0.8.3, December 2026. Labels are explained in SKILL.md.

## Menus and keys
- `.ui` ids: letters and digits only. `LabelAlignment` is Start, Center or End. `TextSpans [(Text, Color)]` won't parse. [game]
- To overlay parts, use `LayoutMode: Full` with `Anchor (Full: 0)`. Top and Left layouts stack them. Sprite paths start from the `.ui` file. [game]
- On an HDR screen, menu colors can look about twice as bright, Hytale's own too. Pick deeper ones. [game]
- Menus ignore clicks until every page update is acknowledged. Send only real changes. [server]
- Own keys: `Server/InputActions/<Id>.json`, text in `Server/Languages/en-US/server.lang`. [game]
- Buttons can run any command: `CommandManager.get().handleCommand(playerRef, cmd)`. [game]
- `/cmd --help` safely shows whether a command exists. `/time noon` and `/tp ~ ~ ~ --yaw=.. --pitch=..` help with pictures. [game]
- **Doesn't work:** `LabelAlignment: Right`, and symbols such as `_` in `.ui` ids. [game]
- **Doesn't work:** the commands `/top`, `/back` and `/egconfig`. For Endgame, use `/eg config`. [game]
- **Doesn't work:** turning the camera with mouse moves sent by remote control. Use `/tp` with yaw and pitch. [game]

## Java traps
- Each world has its own thread. Check two players share a store before touching both, and change things inside `world.execute()`. [server]
- `ItemContainer.clone()` of a player's bag is still tied to the real bag, which gave items twice. Copy slots into a new `SimpleItemContainer`. `CombinedItemContainer.clone()` throws. [server]
- `putComponent` keeps player data, `addComponent` is temporary. [docs]
- Build: `javac --release 25` against the server jar, manifest with Group, Name, Version, Main and `IncludesAssetPack`. Raise the manifest version each time.
