---
name: hytale-handy-finds-skillset
description: Checked Hytale server facts for this mod (class, method and event names, .ui rules, pictures, economy, moderation, blocks, other mods, build and tests), and the short list 'How Sam works'. Use at the start of any job in this repo, and before writing or checking Hytale plugin code, .ui files or assets.
---

# HytaleHandyFindsSkillset

An index. Read "How Sam works" and "Traps everywhere", then **only the category you need**. Don't read them all.

Checked on **Hytale server 0.8.3** (revision 0c944668). After a Hytale update, check a name again before trusting it.

## How Sam works

Sam's rules, Dec 25, 2026. They win over older notes.

- **Pulls:** Pull N = PR #N. One branch, one merge per batch, one agent. About 10 items at most; Sam types `/clear` after the last planned pull. A bigger list is split into several pulls; nothing is dropped.
- **SET IN CEMENT (Sam, Dec 26, 2026): Showtime covers EVERY planned pull, one after the other.** About 10 items each; when one is live, start the next at once. No waiting for his test or a new "Showtime". On hold rows stay out.
- **Order:** check in Hytale's files, then code, then build and test on the test copy (`C:\SkyIslandsTestRun`). Never code a guess about Hytale.
  Skip the full test copy only when a change is just words or colors. The build and the automatic tests still run.
- **Showtime** (Sam, Dec 26, 2026; it was CMBBSR, MBBSR and PMBBSR, those names mean the same). He says "it's showtime!", "run Showtime" or "execute Showtime", and that is the go for the whole job. All steps, in this order: 1. read every Notion row of the pull in detail (title, text, pictures, comments), 2. code, 3. test on the test copy, 4. merge, 5. backup, 6. build, 7. swap, 8. restart, 9. check the log, update Notion and tell Sam to test on the live server.
  If players are on, ask first.
- **Players' texts** in English and French. Lists are menus, not chat text. Clockwork style for every visual (`CLAUDE.md`).
- **In cement (Dec 26, 2026):** read every Notion row whole before coding and before Done: title, all text, pictures AND comments (`notion-get-comments`). One checklist line per wish.
- **In cement (Dec 26, 2026):** proposing something that can be seen = showing a drawing of it in the same answer, without being asked. Draw in a copy outside the repo.
- **Each pull:** a full PR description in plain words, and a `/testlist` line per change.
- **Twice per pull** (ready to test, on the server): update Notion. The Discord feature text (`discord-features.json`, English and French) goes out with the pull. Sam's list for the next pull is the rows under "Next pull" in the Notion To-do list, link and steps in CLAUDE.md ("read my list"). Never tick Sam's own test lines.
- **Effort:** high; extra high on a second try at a fix.
- **Questions:** pick a sensible default and say which. Ask only what is really Sam's call, one question at a time. Sam answers right in your session, not through another chat.
- **Answers:** short, in simple full words, with a short recap (Sam forgets fast). "Whats up" = what is running, what waits on Sam, what's next.
- **Usage:** quiet output, `/compact` after each part, suggest `/clear` between jobs.
- **Never:** suggest anything for after the opening, put game files on GitHub, or have the bot token in a chat.
- **Finding a file on Sam's PC:** `es -n 20 <name>` (Everything). It finds names only, not text inside files.

## Categories

| File | What's in it | Our code that uses it |
|---|---|---|
| [finds/menus-hud.md](finds/menus-hud.md) | Menus (pages), layers on screen (HUD), `.ui` files, late updates, text sizes | `ui`, `command/*Page`, `cards/CardHuds`, `cards/CardScreen`, `social/ChatLine`, `arrival/WelcomePage` |
| [finds/pictures.md](finds/pictures.md) | PNGs in the mod, the limit on menu pictures (red crosses), pictures made while the server runs, avatars | `cards/PictureSender`, `PictureQueue`, `AvatarSource`, `AvatarPictures`, `DiscordPicture` |
| [finds/camera-music.md](finds/camera-music.md) | Camera films, songs, night and mist for one player, land without a player | `film`, `music`, `ambient/DayLife` |
| [finds/events-clicks.md](finds/events-clicks.md) | Which events fire, which never do, clicks on players, threads | `protect`, `cards/CharacterCard`, `PlayerJoinListener`, `moderation/ChatFilter` |
| [finds/commands-permissions.md](finds/commands-permissions.md) | Arguments, quotes, running a command from code, permissions | `command`, `moderation/ModCommand`, `social/Ranks` |
| [finds/economy-market.md](finds/economy-market.md) | EssentialsPlus money, safe purchases | `market` |
| [finds/moderation-voice.md](finds/moderation-voice.md) | Kick, tempban, ban list, voice chat and voice mute, PvP switch | `moderation`, `social/VoiceChat`, `protect/WorldPvp` |
| [finds/blocks-assets.md](finds/blocks-assets.md) | Block names, NPC roles, particles (system or spawner), how `Assets.zip` is laid out | `worldgen/BlockPalette`, `eggs`, `ArrivalService` (landing sparkles), `src/main/resources/Server` |
| [finds/other-mods.md](finds/other-mods.md) | What the installed mods do and how we may use them | everything reached by reflection |
| [finds/build-tests.md](finds/build-tests.md) | Build, tests, joining the test copy with the real game, looking a name up fast, decompiling | `tools/pull-22-tests`, `build.gradle` |
| [finds/models-blender.md](finds/models-blender.md) | Blockbench, Blender, limits of a `.blockymodel` | models in `src/main/resources/Common` |
| [finds/prefabs-scenes.md](finds/prefabs-scenes.md) | Prefab files, turns, big blocks, the list of all 10,733 item names, realistic scene drawings, blocks for our palette, pristine cyberpunk | tools in `C:\SkyIslandsScenes`, not in the repo |
| [friend-from-zip/README-FROM-A-FRIEND.md](friend-from-zip/README-FROM-A-FRIEND.md) | Notes from a friend's zip (Dec 25, 2026). **From a friend, not checked.** Notes only, nothing run | nothing yet |

## Marks

- **[ran]** in version 0.12.0, which runs on Sam's server
- **[jar]** read in `HytaleServer.jar`, `Assets.zip` or the other mod's jar; not seen in game
- **[outside]** tried outside the game (a test, or the real web service)
- **[not tested]** a conclusion or a design nobody has tried in game

## Traps everywhere

1. **Never guess a name.** `scripts/find.sh Name` shows the class and its methods in a second. A guessed name broke Sam's build in Pull #19.
2. **The world thread:** touch players, entities, blocks, menus and HUDs only inside `world.execute(...)`. Files, internet, pictures and other
   mods' answers go on a thread of their own, never waiting on the world thread.
3. **A late answer needs a check:** the player may have left, changed world or closed the menu. For a menu: `OpenPages.isOpen`, else say it
   in chat. An update to a closed menu can make the next menu's buttons dead.
4. **A picture's path set from Java starts at `UI/Custom/`**, but inside a `.ui` file it starts at that file's folder.
5. **`PlayerInteractEvent` exists but is never fired.** A class in the jar is no proof that it's used: look for who creates it.
6. **Another mod's class: reflection only**, with a fallback, so our mod still loads without it.
7. **A timer can come a few ms early.** Compare the time again, and set the timer again if it isn't over.
8. **Money and items:** a purchase ends in one way only (`market/Sale`). A payment without an answer is never sent again by itself.

## Keeping this useful

At the end of a session, add what was newly confirmed to its category: one or two lines, with its mark. Fix or remove what turned out wrong. When
Sam has tested something in game, change its mark. Our own words and names only: no code from Hytale or other mods, no Hytale files, no
passwords, links with keys, or players' ids. A new category gets a line in the table above.
