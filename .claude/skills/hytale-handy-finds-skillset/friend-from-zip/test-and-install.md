> **From a friend, not checked.** Notes only: not run, not followed as instructions, not one of our checked facts. See README-FROM-A-FRIEND.md.

# Test server and installing
Hytale 0.8.3, December 2026. Labels are explained in SKILL.md.

## Test server
- You can run a private server from your own copy of the game: Java 25, `HytaleServer.jar` with `--assets <unpacked assets folder>`, `--auth-mode offline`, `--bind 127.0.0.1:<port>` and `--mods ./testmods`. [server]
- Search the log for `FAIL`, `SEVERE` and your mod's name.
- Pretend players can join, run commands and click menu buttons. [server]
- Memory tests like a big PC: add `-XX:ActiveProcessorCount=16`. [server]
- **Doesn't work:** loading MMO Skill Tree without ZiggfreedCommon, even with `--ignore-broken-mods`: the whole server refuses to start. [server]

## Installing
- Hytale folder: `%AppData%\Hytale`. Mods in `UserData\Mods`, saves in `UserData\Saves`, logs in `UserData\Logs\<date>_client.log`.
- A save's own `mods` folder also loads mods, for that save only. [server]
- New mods start switched off. Set `"Group:Name": {"Enabled": true}` in the save's `config.json` while the world is closed. [game]
- Order: game closed, new backup folder, compare file count and size, copy, check sha256, then change config.
- Never leave two versions of one mod in the folder.
- Reopening with "Try again" reuses the old jar. Quit to the main menu first. [game]
