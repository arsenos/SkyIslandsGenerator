# Sky Islands: public server guide

This page is for the person running the server. The scripts and the port guide are in the `server-scripts` folder.

## Current state (Pull #32, version 0.23.1)

The current player list is `src/main/resources/discord-features.json` (English and French). The current commands are in `src/main/resources/commands.json`. Use those when the older sections below disagree with them.

- **Players** use `/i` for almost everything, and `/i help` lists the commands. The I key opens the same menu.
- **Staff** use `/iadmin`. Moderators also have `/mod`.
- **Market** commands are `/market`.
- **Islands:** one licence makes one island, up to 800 blocks wide for Starter, 1000, 1200 and 1400 for the next three ranks, 3000 for admins. The feature list says players wait 5 to 10 minutes between islands. The older notes below say 10.
- **Survival world:** the feature list says it resets on Sunday evening, Québec time. The older notes below say Monday 00:00 UTC.

The sections marked as batch or Pull #14 and older are history. They describe old commands such as `/island` and `/island create`. The sections "Ops lockdown", "Kick and ban", "Performance" and "Crash restarts, backups, ports" at the end are still the operator's checklist.

## History (older commands, kept for reference)

## What changed in batch 6

- **No more sheer walls by lakes.** Ground beside ponds, the lagoon, rivers, the half ocean and
  around the spawn plaza now slopes up from the water instead of standing as a cut wall. This only
  applies to islands created after the first start of this version (older islands keep their shape,
  so their unbuilt chunks don't get seams). Make a new island to see it.
- **Clouds higher.** The lowest clouds are 150 blocks higher (player + 235) and spread over the next
  200 blocks. The world is only 320 blocks tall, so when you stand on an island the clouds are
  squeezed into the top of the world (about y 250 to 310) instead of going above it.
- **Balloon basket.** The wicker walls are much lower (about 1 block above the floor, was about 3.4),
  so they no longer hide the view. The invisible safety rim is 1 block too.
- **Whales and balloons.** They slow down only while they pass above your head (so you can grapple
  up to them), and speed back up to normal once you stand on the deck or in the basket.
- **Island limit.** Base-rank players own 1 island (applied once to your existing config.json; you
  can raise it later). There's a 10-minute wait between creating islands, and after deleting one.
  Ops are not limited. Ranks for later: the `tiers` list in config.json and `/iadmin tier`.
- **New players start in the Starter Lobby** and design their island with `/island create`. They
  are no longer given a random island on first join (that would use up their 1 island). To bring
  the old behaviour back, set `"autoIslandOnFirstJoin": true`.
- **Welcome and starter kit.** First join: a title and a short welcome in chat explaining
  `/island create`, `/rules` and the other commands, plus a one-time kit (glider, grappling hook if
  the server has one, bread, apples, torches). Players who already had an island get no kit.
- **Grief protection.** Inside someone's island claim, other players can't break or place blocks,
  open chests or (new) open doors, unless the owner trusts them. Friends: `/island trust <name>`
  or `/island invite <name>`; remove with `/island untrust <name>`; list with `/island trusted`.
  Owners choose what visitors may do on their island with `/island permissions` (doors, chests and
  pvp). Since Pull #29 only doors and visits are on by default. Example: `/island permissions doors off`.
- **`/i` shortcut.** Every `/island` command also works as `/i`, e.g. `/i home`, `/i create`,
  `/i permissions`.
- **Server-wide caps** so many players don't overload the server: at most 24 whales, 12 balloons
  and 120 clouds in total, on top of the per-player limits.
- **Chat moderation.** Word filter (`chat-filter.txt`), anti-spam (more than 5 messages in 8 seconds,
  or the same message 3 times in 30 seconds, is blocked) and mutes. Admin commands:
  - `/iadmin mute <player> [minutes]` (no minutes = until unmuted)
  - `/iadmin unmute <player>`, `/iadmin mutes`
  - `/iadmin chatfilter` reloads `chat-filter.txt` after you edit it
- **Rules.** `/rules` shows `rules.txt`. Edit it any time; changes show the next time someone runs it.
- **Sky Bounties (something to do after building).** Every Monday three delivery bounties are
  posted (easy, medium, hard), mostly metal bars from the portal worlds' ores. Players type
  `/island bounties` to see them, `/island turnin` to hand in the items, and get a reward item plus
  Sky Renown points. `/island bountytop` shows the ranking. Edit `bounty-pool.json` to change items,
  amounts and rewards. `/iadmin bountyreset` posts new bounties right away.

All these files are in the plugin's data folder on the server (the same folder as `islands.json`
and `config.json`, inside `mods`).

## Pull #14 changes (0.8.0)

Fixes from the batch 13 test (Dec 21) and Sam's new asks. From now on each code drop is called "Pull #N", same
number as its pull request.

- **English and French chats**: a normal chat line goes to the chat of the speaker's language, tagged `[EN]` or
  `[FR]`. Everyone hears both until they type `/chat en off` or `/chat fr off` (`/chat` shows what they hear,
  `/i chat` does the same if another mod owns `/chat`). Saved in `chat-channels.json`. The mod sends each
  reader their own line (titles in their language) and cancels the server's line, so EssentialsPlus's chat
  format isn't used. `languageChats: false` in social.json goes back to one chat.
- **`/i help`** (and `/island help`) lists every island command, grouped, in the player's language.
- **Survival gate**: glows more and swirls (`SkyIslands_PortalSwirl` particle) so it looks lit, and the return
  gate in the survival world looks the same. If a gate can't be built, the console says why once a minute and
  `/iadmin portals status` shows it.
- **Survival spawn**: the protected circle is 63 blocks out (about 125 across; `survivalSpawnRadius` in
  social.json), with torches on posts around its edge every 8 blocks (`survivalSpawnTorchSpacing`, 0 = none).
- **No island world? One is made**: 45 s after start-up, if no island world is loaded, the mod loads the
  `SkyIslands` world folder or makes a new `SkyIslands` world (Sky Islands generator, Adventure). Wiping the
  world files is enough to start fresh.
- **Island delete**: everyone standing on an island being deleted goes to the Starter Lobby first.
- **New islands**: placed on a tight clockwise spiral from the lobby, checked every 100 blocks (was every 500,
  which left big gaps). The map's "Closest free spot" uses the same spiral.
- **`/i list`**: a third tab, All islands, ranks every island together with your own marked.
- **Island creator**: the PvP row has its hint on two lines and shows (ON) or (OFF).
- **Visitors**: items on someone's island can't be picked up whenever a visitor is within 8 blocks, even with the
  owner beside them (the owner can use the pickup key). Water a visitor places is removed with the water that
  already flowed out of it, and water a visitor scoops up with a bucket is put back.
- **Lobby boards** (new worlds, or after deleting lobby-boards-placed.json): 12 blocks apart, one side each:
  English north, French west, top islands east, waypoint board south. Each board's first line is in its own
  language only.
- **Border sparkles**: the mod looks for the particle every minute until it's loaded (it used to look once, too
  early, and give up). Smaller, dimmer and fewer.
- **Basic permissions**: given to the server's default permission group (`starterGroup` in social.json,
  "Default") once, instead of each player, when the server allows it; otherwise each player as before.
- **Arrival boat**: back to normal size (arrival.json `boatScale` 6).
- **Market stalls**: one line high above the sign, a step toward the walkway ("Stall #3: Poluxa" or "Stall #3:
  free, click the sign to rent it"); keepers of hand-made stalls have no second name plate.
- **Chest offset**: `/iadmin chestoffset reset`, or one step of 0.25 with `up`, `down`, `left`, `right`,
  `forward`, `back`. The default hangs the chest lower, under the bird.
- **Creation cooldown**: unchanged. Staff with the unlimited-islands permission (operators) skip it on purpose.

## Batch 13 changes (0.7.0)

Fixes from the Dec 21 test (the full list is batch13.md in the project notes).

- **Island world found by itself**: new players, rollback, the market, the survival gate and the landing
  circle now use the island world even when its config.json has no `"Realm": "v2"` (e.g. IslandTest1). A
  first join in another world sends the player to the island world.
- **Survival gate**: checked every 30 s on the Starter Lobby; if the world was remade and the gate is
  missing, it's built again.
- **Commands**: `/i market` (no more `/i trade`), `/i partner deny <player>` (no more `/i deny`),
  `/i partner help`, `/i rules`, `/i lang`, `/i unstuck`, `/i welcome` (all in `/i help`). EssentialsPlus
  still answers plain `/rules`, `/unstuck` and another mod answers `/lang`: add those to EssentialsPlus's
  disabled-commands list (and the other mod's config) if you want ours on the short names.
- **Free text with spaces**: `/i name My Sky Garden`, `/ic hello all`, `/report Bob griefed my farm`,
  `/iadmin board title|set|add|insert` all take spaces, no `--name=` needed.
- **French**: the French for every player message is built in the mod. To say one in another way, write that line in
  `fr-messages.txt` (in the plugin folder; your lines win). French copies of the lobby boards stand on the south side of the landing circle (empty
  French boards in lobby-boards.json = the English text translated). Chat titles show in each reader's
  language, and the language picker is written in both languages.
- **Operators decide Creative**: a player an operator puts in Creative while online keeps it (saved in
  `creative-kept.txt`; remove a line to lock them again). Players switching themselves are still stopped.
- **Market stalls**: `/iadmin stall select` catches Creative's instant break; rent signs answer
  clicks before the island protection. New signs are Lumberjack signs (existing signs stay until you
  delete and create the stall again).
- **Visitors**: can't pick up items lying on someone else's island (also by walking over them), and new
  water or lava blocks a visitor places on someone else's island are removed within a second (backup until
  the game's own fluid event is found; not tested live yet).
- **Menus**: `/i permissions` and `/i trust` (with no name) open menus; `/i list` has tabs, sorting and
  page numbers; the island creator starts with a PvP choice (off by default).
- **Particles**: bigger border sparkles (`SkyIslands_Sparkle`), `/i border` shows the whole edge for 10 s,
  more snow on the lobby. `/iadmin particle <name>` plays any particle next to you, to see what shows.
- **Other**: What's new on every login, `/i log` oldest first (newest at the bottom), deleting an island
  no longer restarts the creation cooldown, `/iadmin chestoffset <down> <back> <right>` (saved in
  `chest-offset.txt`, chest under the bird by default), arrival boat 4x bigger (arrival.json `boatScale`
  24), AFK kick shows a reason, closest free spot measured by real distance from the lobby.
- **World events**: `world-events.json` runs `/worldevent cancel` for the island world every 60 s (goblin
  raids). If the console shows an error for it, change the `command` template there.
- **Basic permissions**: every player gets `basicPermissions` from social.json on join (default
  `essentialsplus.tpa`, `essentialsplus.tpaaccept`); add more names there.
- **Backups**: quick backup keeps 48 copies (12 hours; run `setup-frequent-backup.bat` again if you set it
  up before), and it tidies `C:\HytaleBackups\auto` (last 24 h + one a day for 7 days).

## Batch 12 changes (0.6.0)

**Landing circle.** A flat stone circle with a marble ring (radius 5) is built where players land at the
Starter Lobby spawn, once per sky world, when someone is near. Build on it by hand. `/iadmin landing`
builds it again. Saving your finished build so the mod places it comes later.

**Lobby boards.** Four boards go up 10 blocks north of the landing circle, facing it, left to right:
welcome, rules, tutorial (quick start), commands. A fifth, "top", stands next to the waypoint board on the
south side and lists this week's most voted islands (names and votes, refreshed every minute). Picture
frames for the top islands are yours to place by hand (Custom Picture Frames mod). Each board is a wooden
board with floating text; it grows taller when its text gets longer. Boards show one language for everyone.

- Text lives in `lobby-boards.json` (title + lines per board; `""` is a gap line; `wrapWidth`, `topCount`).
  Edit it by hand and run `/iadmin board reload`, or change it in game:
  - `/iadmin board show <board>`: the text with line numbers
  - `/iadmin board set <board> <line> <text>` (`-` makes an empty gap line), `add <board> <text>`,
    `insert <board> <line> <text>`, `remove <board> <line>`, `title <board> <text>`, `reset <board>`
- `/iadmin board spawn <board>`: a new copy 4 blocks in front of you, facing you (for testing).
- `/iadmin board delete <board>`: takes down the nearest copy of that board within 24 blocks
  (`any` = nearest board of any kind). Spawn it again where you want it.
- `/iadmin board defaults`: takes down the default boards in this world and puts them up again.
- `/iadmin board list`: every board and where it stands (also in `lobby-boards-placed.json`).
- Boards: welcome, rules, tutorial, commands, top. The board's block shape is in `lobby/BoardShape.java`,
  so a design you build by hand can replace it later.

**/rules.** Shows the full rules from the rules doc (server rules, feature rules, how punishments go),
from `rules.txt`, or `rules-fr.txt` for players who picked French (both written the first time; an unedited
old rules.txt is replaced). Lines starting with `##` are headings. There is nothing to accept anywhere.
The Welcome page shows only the 13 server rules and points to /rules.

**Market stalls set up by hand.** On the market island:
1. `/iadmin stall select`, then hit the two opposite corner blocks of the stall (they don't break).
   Or stand on a corner and use `/iadmin stall corner` twice.
2. `/iadmin stall create`: saves the stall and puts a rent sign on its edge facing the plaza, with
   floating text "Stall #N - free / Click this sign to rent it".
3. Players rent it by hitting or using the sign (one stall each, as before). `/market claim` still takes the
   nearest free stall.
- `/iadmin stall list`, `/iadmin stall delete <n>` (its renter loses it; numbers are never reused),
  `/iadmin stall cancel`.
- The first stall made this way turns the automatic stall grid off (any claimed grid stalls are released).
- Stalls are saved in `market-stalls.json`. Sizes from 3 to 40 blocks a side; they must be inside the market
  island and must not overlap. If the server has no sign block, the rent sign is a wooden post (the log says
  which block it used).

## Batch 11 changes (0.5.0)

This pull request also contains batch 10 (and 9c, 9d): merge only this one. Not tested in game yet.

**Visits and islands**
- Visiting needs no asking. The owner gets "X is visiting your island" when online, or a "while you
  were away: N visits and N votes" line at their next login. Visitors see the island's info card.
- `/island visitors` (last visits), `/island setvisit [clear]` (where visitors arrive, inside your
  square), `/island name <name|clear>` (shown in the island list, map, balloon rides, votes and
  messages), `/island info` (owner, size, created, style, votes, open or closed; never the copy code).
- Closing an island (`/island permissions visitsOpen off`) still lets trusted players in, as Sam asked.
  `/island kick` and `/island ban` stay.

**Ranks, titles, stats**
- Ranks: Starter (everyone, islands up to 800 wide: config.json's first tier is renamed "starter"
  and set to 800 once), Moderator, Admin. `/iadmin rank <player> <starter|moderator|admin>`. Since 0.42.0 Admin also gives 3000-wide islands and every `/iadmin` command, not more islands and no shorter wait; only operators and the console can make or remove an admin.
  Chat shows [Mod] / [Admin] in front of staff lines (Starters get no tag).
- Achievements: First Flight, Sky Builder (1,000 blocks), Master Builder (10,000), Explorer (10
  islands), Good Neighbour (partners), Portal Raider (first to a survival boss), Island of the Week,
  Merchant (first sale), Regular (7-day login streak), Popular (25 visits). Each gives a title;
  `/achievements`, `/title <title>` (up to 2 shown in front of your chat lines), `/title clear`.
- `/stats [player]`: time played, islands visited, blocks placed, bosses, votes and visits received.
- `/checklist`: 5 first steps for new players (create, map, visit, vote, portal), ticked automatically.
  Players who had an island before batch 11 get it marked done.

**Chat and players**
- `/ic` switches island chat on or off (or `/ic <message>` for one line): heard by everyone standing
  in the same island's square. Party chat is left to the PartyPro mod.
- Languages: right after the arrival a page asks English or Français, then the Welcome page shows in
  that language. `/lang`, `/lang en`, `/lang fr`. French rules: put them in rules-fr.txt next to
  rules.txt (same format). Older messages are still English only.
- AFK: "[AFK] Name" over the head after 5 minutes still, a warning at 14, disconnected at 15 (staff
  are never disconnected). Moving or chatting clears it.
- Chat tips every 15 minutes (15 tips, English and French, editable in social.json).
- New players are welcomed in chat. After an update, players see a short "what's new" list once.
- Daily login reward (daily-rewards.json: one row per streak day; the last row repeats).

**Survival world**
- Nobody but admins can build or break within 24 blocks of the survival world spawn.
- Warnings 1 hour and 30 minutes before the weekly reset (plus the 10 and 1 minute ones), and a
  "resets in 2 days 5 hours" line when players join.

**Server**
- Daily restart at 5:00 AM (social.json: dailyRestartHour/Minute), warnings 15, 5 and 1 minute
  before. The plugin writes restart.flag and stops the server; start-server.bat starts it again.
  Only works when the server runs from start-server.bat.
- Discord links: see `DISCORD-LINKS.md` for the steps.
- Feature list on Discord (Pull #22): the first start makes `discord-features-link.json` in the plugin folder. Paste the
  webhook link of the English features channel between the quotes of `webhook_en`, and the French channel's between those of
  `webhook_fr`. They're secret: keep them out of GitHub and chat. From then on the mod posts the list once and edits its own
  posts when a new version changes them. It can't edit posts made by someone else, so delete the older list in a channel when
  you put its link in. No link = nothing is posted in that language.
- What's new on Discord: `discordNewsWebhook` (English channel) and `discordNewsWebhookFr` (French channel) in social.json.
  Each channel gets its own language only; no link = no post in that language.
- Online and offline posts: `discordStatusWebhook` (English channel) and `discordStatusWebhookFr` (French channel).
- `discordPictureChannel` in social.json (for the Island Cards, not in use yet): the number of the Discord channel where
  players post card pictures. When it's set, only pictures from that channel can be used.
- Holiday snow on the Starter Lobby Dec 1 to Jan 7 (falling snow particles; the log says which
  particle it found, or that none exists).
- Border sparkles: owners see a few twinkles along the edge of their own square when near it.
- Rollback now puts back the items of a broken chest. Block rotation is still not restored.
- Cave pools: new islands get small water pools on cave floors (lava in volcanic islands). No ores.
- Fire spreading can't be switched off from the plugin yet (Thursday list). Water and lava already
  only go where the owner or build-trusted players pour them.

**Settings files (plugin folder)**: social.json, player-data.json, island-social.json,
daily-rewards.json, grief-log/chests.json, rules-fr.txt (optional).

## Batch 10 changes (0.4.0)

This one pull request also contains batch 9c and 9d, so PRs #6 and #7 can be closed after it's merged.
Nothing here has been tested in game yet. "Test" lines say what to try.

**Building and protection**
- Players only build or break inside a claim they own or are trusted on. Open sky outside claims stays
  clear for everyone but admins. Claims are tighter: island width / 2 + 16 blocks from the centre, and
  `/island map` draws that square ("Protected area (owner builds only)"). `/island border` explains it.
  Test: build just outside your square (refused), inside (works), as op anywhere (works).
- Neighbour partners: `/island partner <player>` asks a neighbour; they answer with
  `/island partner accept [player]` or `/island deny [player]`. Requests expire after 2 minutes. Once
  accepted, the strip between the two squares is shared by both owners (and their build-trusted players).
  Only islands that face each other with nothing in between qualify (not diagonal, gap up to 400 blocks).
  `/island partner end <player>` ends it; builds in the strip stay but only admins can change them after.
  `/island partner list`. Bridges between islands that aren't partners can't be built.
- Creative and creator tools: staff only (op, `skyislands.admin`, or `skyislands.creative`). A regular
  player in Creative is put back in Adventure. `allowedCreatorTools` in protection.json is a placeholder
  list for later; it allows nothing yet.
- Visitors can't hurt creatures, pets or mounts on someone's island, and can't ride other people's
  mounts. Mod storage counts as a container, signs and buckets are members-only, projectiles from
  visitors don't break blocks, display entities are protected.
- New island switches in `/island permissions`: `visitorsCanUseFurniture` (on), `visitorsCanPickUp`
  (off), `visitsOpen` (on; off = only trusted players can `/island visit`).
- Flying machines and mounts can fly over other islands; protection only stops block changes.
  `/unstuck` (60 s cooldown, not during a fight) takes you off a server ride and sends you to your own
  island's spawn, or the Starter Lobby if you have none. Staff: `/iadmin unstuck <player>`. It uses
  island spawn points because they're known to be safe; your own vehicle stays where it was.
- protection.json (plugin folder) switches: buildOnlyInClaims, protectCreatures, protectMounts,
  creativeCheck, forceAdventureForVisitors, blockBuckets. Fire and lava spread can't be blocked yet.

**Trust, visits, requests**
- `/island trust <player> [build|visit|chest]`. build = everything; visit = can visit while your island
  is closed; chest = only chests you pick. After `/island trust <player> chest`, open each chest you want
  to share within 60 seconds (opening it toggles it), then `/island chest done`. `/island chest list`
  shows your shared chests and who can open each. (A list window to pick chests wasn't possible: the
  server can't list existing chests without scanning blocks, so opening them is the picker.)
- `/island kick <player>`, `/island ban|unban <player>`, `/island bans`. Staff can't be kicked or banned.
- Same request (visit, partner) to the same person 3 times in 1 minute: that sender's requests of that
  kind to that person are stopped for 1 minute; the sender sees "wait N seconds". No visiting within
  10 seconds of being hit by a player.
- Mutes: not added in this batch. Please check tonight whether the Essentials mod is on the server and
  has /mute; the plugin's older `/iadmin mute` is still there.

**Moderation**
- Grief log: `/island log [page]` shows who broke or placed what on your island (7 days, in
  grief-log/). Staff: `/iadmin rollback <player> <minutes>` undoes their block edits (rotation and
  chest contents are not restored).
- Moderators (Pull #22) have `/mod mute <player> [minutes]`, `/mod unmute <player>`, `/mod mutes` and
  `/mod rollback <player> <minutes>`. They can't use these on staff, and nothing else is new for them. Admins can use them too.
- `/report <player> <reason>` for everyone; staff use `/reports`, `/reports view|tp|close <id>`. Stored in
  reports.json. A Discord webhook can be added later in reports-config.json (`discordWebhookUrl`); keep
  that URL out of GitHub.
- Ranks: player (default), moderator (`skyislands.moderator`), admin (`skyislands.admin` or op).

**Market, portal, first join**
- Market stalls on the trading island: 12x12 blocks, up to 32. `/market claim|unclaim|where|list`,
  `/market chest|stock|price|unprice|shop|npc|earnings`; admin `/iadmin market`. Sales keep going
  while the owner is offline. Buying is off ("Buying opens soon") until the Orbis Horizon balance is
  confirmed on Thursday.
- One survival portal on the Starter Lobby (east side), world SkyPortal_A, resets Monday 00:00 UTC with
  bosses. The old portal islands are removed once on start. The log shows "Survival portal on the
  Starter Lobby ...".
- First join: a flying boat brings the player over the Starter Lobby; they jump and land in the plaza
  with no fall damage, then see the welcome and rules page, then the island prompt. `/skip` skips it,
  `/welcome` reopens the page. Staff: `/iadmin arrival test|page|status|reload` (arrival.json). The
  third-person camera is a hook only until the camera API is checked Thursday.

**Backups (all on this PC for now)**
- Every 15 minutes: double-click `server-scripts\setup-frequent-backup.bat`. It copies the world gently
  (lowest priority, one file at a time, only changed files) into C:\HytaleServerTest-QuickBackups,
  keeping the last 3 hours (12 copies). `-Check` / `-Remove` work like the offsite one. To restore, see
  the top of backup-frequent.ps1.
- Every 6 hours: `setup-offsite-backup.bat`, press Enter to use C:\SkyIslandsBackups (14 zips kept).
  A shared folder on another PC (`\\PCNAME\SkyIslandsBackups`) also works later; if it can't be
  reached the run is skipped and noted in offsite-backup-log.txt next to the script.
- The server's own hourly backup stays as it is.

**Thursday checks (Claude Code on your PC)**: third-person camera API, Orbis Horizon balance for the
market, asset ids for the flying boat, and whether the server has a built-in backup-frequency setting.

## Batch 9d changes

- **Version line:** the log now says `SkyIslandsGenerator 0.3.3 (batch 9d)`.
- **`/iadmin testdelivery` works wherever you stand:** before, it looked for ground only on the first island you own, so when you stood anywhere else the pterodactyl flew to that other island, out of sight. Now it flies to the ground just in front of you (or drops the chest in the air if there's none). You no longer need to own an island, and your chat tells you each step: coming in, done, or why it stopped.
- **`/iadmin pterohold` (ops):** while a test delivery is flying, it freezes the pterodactyl and the chest right where they are; run it again to let the flight carry on. With no test delivery out, a pterodactyl appears 5 blocks in front of you, side-on, holding the chest still; run it again to remove it. While it's frozen or held, `/iadmin chestoffset <down> <back>` moves the chest right away, so you can tune it by eye. It's removed by itself after 5 minutes.

## Batch 9c changes

- **Version line:** `SkyIslandsGenerator 0.3.2 (batch 9c)`.
- **Starter chest position, worked out from the pterodactyl's model:** in its flying poses the feet are about 1 block above the bird's centre and 0.85 behind it, so the chest now hangs there (`/iadmin chestoffset -0.55 0.85` is the new default). The offset turned out to stay in world directions instead of turning with the bird, which is why earlier batches put it in front or beside the bird depending on where it flew. It's now worked out from the bird's heading and updated as it turns.
- **Tuning and debug (ops):** `/iadmin chestframe world|local|none` switches how the offset is applied (world is the default; local is the old way; none drops the attachment and only moves the chest). `/iadmin chestdebug` toggles chat lines during deliveries with the bird's heading, its rotation and the chest offset. Use them with `/iadmin testdelivery`. Settings reset on restart.

## Batch 9b changes

- **Version line:** the log now says `SkyIslandsGenerator 0.3.1 (batch 9b)`.
- **Spot picker shows exactly why a pick is refused:** the spacing rule is unchanged (square spacing, 100 blocks). When a pick is too close, every map square that covers any part of the overlap is marked bright red with "!", even when the overlap is only a few blocks at a corner.
- **Starter chest:** batch 9 moved it the wrong way (further in front). It now hangs 1 block behind batch 7's spot. `/iadmin chestoffset` still tunes it live; a positive "back" number now really moves it back.
- **Watch it build:** you're held half as high above your island as before.

## Batch 9 changes

- **Which jar is running:** the server log now says `Loading SkyIslandsGenerator 0.3.0 (batch 9)...` and `SkyIslandsGenerator 0.3.0 (batch 9) is running.` If you don't see that, the old jar is still in the mods folder.
- **Spot picker:** the grey "not enough room" squares are gone. Open sky is teal, the no-build zone is red. If your pick's outline touches red, the outline turns red, "Too close to another island" shows under Your pick, and Build here is greyed out.
- **Closest free spot** now picks the spot on the map and asks "Would you like to watch it being built?" like Build here does.
- **Starter chest carry:** batch 8 hung the chest inside the pterodactyl's body, so it was hidden until dropped. It is back at batch 7's height (0.8 below the bird) and 1 block further back, between the feet.
- **Flying players get the delivery too:** being in flight mode up to 64 blocks above the plaza still counts as arrived, and the chest spot is found on the ground under you.
- **Smooth balloon and whale rides:** the invisible floor under a basket or whale deck can only move a whole block at a time, so players standing on it were moved in steps (jumpy). Now, after you stand in the basket or on the deck for under a second, you're seated in it and the game carries you smoothly. Press the dismount key or use `/island leave` to step off; you can then walk around the deck and won't be seated again until you've been off it for 3 seconds.
- **Caves like the survival world's:** new islands (made after the server first runs batch 9) get winding tunnels that narrow and widen, flatter chambers where they meet, and "Swiss cheese" is now a maze of passages instead of round holes. Older islands keep their cave shapes so nothing gets cut in half. All caves, old and new, now get decor in parts that haven't been generated yet: mushrooms, small crystals, stalagmites and loose rocks on the floor, stalactites on the ceiling, gravel and moss patches, and a few glowing pieces that light them a little. Ores stay out of sky islands on purpose (they're in the portal world). `config.json` gets a new `cavesV9SinceMillis` line on first start; leave it alone.
- **Tuning the chest position (ops):** `/iadmin chestoffset` shows where the chest is held. `/iadmin chestoffset <down> <back>` changes it live (blocks below and behind the bird; negative numbers mean above or in front). `/iadmin testdelivery` flies a test chest to where you stand without placing a chest, and `/iadmin pterohold` freezes it (or shows a still one in front of you). The setting resets on restart, so send the numbers that look right and they'll become the default.

## Batch 8 changes

- **Watch it build (optional).** After "Build here" on the spot picker, players are asked whether
  they want to watch. Yes: they're lifted high above their island and held still in the air
  (camera free, no falling, no damage) while it builds, then set down on it. No: same as before.
  They're released early if they use `/island lobby` or `/island home`, after 10 minutes, or if the
  build fails. To free someone, send them anywhere with a plugin teleport (for example make them
  use `/island lobby`). `build-watchers.txt` in the plugin folder lets players who disconnect while
  watching be set down safely on their next join; it's safe to delete.
- **Starter chest delivery.** The pterodactyl carries the chest up at its claws, arrives 1.5x
  faster and flies about 320 blocks away before it disappears.
- **Smoother sliders** in the island creator: every 10-block width (like 500) can be picked.

## Batch 7 changes

- **Islands can sit closer:** the open sky kept between islands is half what it was (applied once
  to config.json, `bufferBlocksPerSide`). Existing islands don't move.
- **Spot picker colours:** red is now the real no-build zone around islands, teal is where your
  island's centre can go, and slate grey is open sky that's too tight for the width you picked.
- **"?" help** next to every option in the island creator: click it to see what the option does.
- **In-game map (M):** after an island is built the plugin asks the map to redraw, if the server
  offers a way to. If new islands still show late on the map, run `/iadmin mapinfo` and send
  the lines it writes to the server log.

## Settings in config.json

New lines (the file fills itself in on the first start):

| Setting | What it does |
|---|---|
| `islandCreateCooldownSeconds` | Wait between island creations and after a delete (600 = 10 min) |
| `tiers` | Rank list; `default` is the base rank (maxIslands 1) |
| `autoIslandOnFirstJoin` | `false`: new players start in the lobby (recommended) |
| `terrainV7SinceMillis` | Set automatically. Don't change it |
| `configVersion` | Set automatically. Don't change it |

Restart the server after editing config.json.

## Ops lockdown (do this before opening)

Ops get every permission: no island limit, 3000-wide islands, and they bypass every protection.
Only you should be op.

1. Check who is op: they are listed in `permissions.json` in the server folder. Remove anyone else in the server console with `op remove <name>` (type `/help op` if that name differs on your version).
2. With LuckPerms installed, the server's own op list isn't enough. Give full rights once in the console:
   `lp user <name> parent add operator`. Take them away with `lp user <name> parent remove operator`.
   (Up to 0.20.0 the plugin did this by itself for everyone on the op list. It doesn't any more.)
3. Never give out `skyislands.unlimited` or `skyislands.admin` to normal players.

## Kick and ban

Use the server's own kick and ban commands or EssentialsPlus's (type `/help` in the console to see
which you have). Give your moderators only the EssentialsPlus moderation permissions they need
(mute, kick, tempban), not op. If EssentialsPlus has its own `/rules`, the plugin keeps theirs.

## Performance

- **View distance:** the official Hytale server manual recommends a maximum of 12 chunks (384
  blocks) for public servers. Set the view distance in the server's own config.json to 12.
- **Memory:** `start-server.bat` gives Java 6 GB (`-Xmx6G`). Change it in `start-server.ps1` if
  your PC has less than 16 GB of RAM.
- **Lag test before opening:** ask 3 to 5 friends to join at once. Have everyone run
  `/island create` within a minute, fly near whales and balloons, and walk around new islands.
  Watch the server console for "can't keep up" or tick warnings, and Task Manager for CPU and RAM.
  If it lags, lower the view distance first, then the island width in the `tiers` list.

## Crash restarts, backups, ports

See `server-scripts/README.md`:
- `start-server.bat` starts the server and restarts it automatically after a crash.
- `backup-offsite.ps1` zips the world and plugin data to a USB drive, a second disk or a
  OneDrive / Google Drive folder, keeping the last 14 copies. Schedule it every 6 hours.
- `PORT-FORWARDING.md` explains how to open UDP port 5520 on your router and Windows Firewall.
