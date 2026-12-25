# Pull #22, round 2: handoff for Claude Code on Sam's PC

Delete this file when round 2 is done. Rules for working in this repo are in CLAUDE.md. Work on branch `pull-22` (draft PR #22, base `pull-21`), one agent,
don't merge. The pull has 14 items: the 11 of the final list, and parts 8, 9 and 10 below, which Sam added on Dec 24 at 9:41 PM. Look every Hytale name up in the jar or Assets.zip before using it. Start with the check, then code, then build until 0 errors.
Every player text in English and French (`lang/fr-ui.txt`, `lang/fr-messages.txt`). Old islands and saves must keep working.

## Done in round 1 (tested outside the game only, never compiled against Hytale)
- Randomize per creator section: `ui/IslandCreatorPage`, `ui/SectionHeader.ui`, `IslandSettings.reroll`.
- Menu of `/i` alone: `command/IslandMenuPage` + `.ui`, opened by `IslandCommand.execute`.
- `/mod mute, unmute, mutes, rollback`: `moderation/ModCommand`.
- Discord, one channel per language: feature list (`social/FeaturePosts`, `discord-features.json`), What's new (`social/DiscordNews`), online/offline posts.
- Cards without the screen part: package `cards/`. Off while `Cards.screen` is null: no command, no button, no file, nothing in chat.
- Block names: 7 of the 12 wrong names (leaves, mushrooms, boomshroom) are already right in `BlockPalette`. Only old backup folders have the wrong ones.

## Look up first
1. **Can a menu button run a command as the player?** Every button of the `/i` menu needs it. `CommandManager.handleCommand(sender, "island home")` is only used from the
   console elsewhere in this mod, so with a player's `ctx.sender()` it is unproven (`IslandMenuPage.handleDataEvent`). If it doesn't work, call the code behind each command
   directly, with the same checks.
2. Does a player command that also has subcommands run its own `execute` when typed alone (`/i`), while `/i home` still works? If not, the menu needs another way in.
3. Can a player's name hold a space? If so, kick and partner (part 7 below) need the player's id instead of the name.
4. Setting a `TextField`'s `.Value` and a `DropdownBox`'s `.Value` from the server (`CardsPage`, and the island's name in part 7; the island creator already does dropdowns).
5. Drawing over the game while the player keeps moving. Known: `HudManager.addCustomHud`, with a `zOrder`. AFK-Experience, Orbis Horizon and PartyPro use some too.
6. Can that layer show a PNG from the mod as a frame, with text on top and see-through edges? Which sizes? Can it change while the game runs? Can it fade?
7. Can it show a PNG that the server made or downloaded while running (island views, Discord pictures)? If not: how does the Online Picture Frames mod do it?
8. A click on another player, without breaking what clicking does now.
9. A picture of the player's own avatar, head and torso. If impossible: the live 3D player on the card, or an uploaded picture.
10. **EssentialsPlus** (parts 8 and 9). It's already on the server. Its public page lists `/kick`, `/tempban`, `/untempban`, `/mute` and `/discord`, with the permissions
    `essentialsplus.kick.other`, `essentialsplus.tempban`, `essentialsplus.mute` and `essentialsplus.discord`, for operators only by default. Not checked on this server:
    - Does the installed version have these commands and permissions?
    - Can our mod give the first ones to the Moderator rank and `/discord` to everyone, the way it already gives every player the teleport requests
      (`SocialConfig.basicPermissions`, `social/Ranks`)?
    - Could a moderator then kick or ban other staff, use `/kick all`, or ban for longer than 7 days? How can each be stopped?
    - Where does it keep the invite text, and can that be in English and French?
    - Do our `/mod mute` and its `/mute` get in each other's way, or in the chat filter's?
11. **A link** (part 9): can a chat message or a menu show a link that the player can click, or a text they can copy?
12. **Voice chat** (part 10): the real setting that turns Hytale's nearby voice chat on or off, and its default. One guide names `/voice enabled`, `/voice maxdistance` and
    `/voice mute`: not checked. Does our mute (`ChatFilter.mute`) stop a player's voice too? If not, can the mod mute a voice?

## To code

### 1. Cards on screen (`cards/`)
- **Fill in `CardWatch.Screen`** (3 methods: `big`, `small`, `hide`) and set `Cards.screen` to it in `Cards.java`. That one line turns the cards on, with their
  commands, the buttons in the `/i` menu and the character's name in island chat ("Mira Windborne (Sam)"). The methods are called on the cards' own thread: go to the
  player's world thread. Each must do nothing for a player who has left.
- `CardWatch` already decides when: 30 s on the first visit, 10 s later, then small for as long as they stay; people of the island only see the small one.
- Picture file of a card: `CardPictures.fileFor(plotId, card)`, a 320 x 240 PNG, or null when there's none yet. The 5 views are drawn when the owner opens the card menu
  (`CardPictures.drawViews`, with a callback when done).
- **Island Card, top left**: picture, title (`lines[0]`), mood (`card.mood.label`), story (`lines[1]`), roles wanted (`lines[2]`). The small one: picture and title.
- **Character Card, top right**, when a player is clicked: `Cards.character(player)` (null = no card, show nothing): name, role, homeland, story, `card.frame`, avatar
  picture. How long it stays isn't decided: about 10 seconds is the proposal.
- **Avatar picture**: a button in `CardsPage` (characters only) that saves head and torso for that card.
- Both only show, no buttons, and never block the game. Sam wants them pretty: "all of it and more, be a nice creative artist".
- Then: `state` of both cards in `discord-features.json` from `soon` to `ok`, and a line each in `whatsnew.json`.

**Look.** `CardLook.java` has the 12 moods and 6 frames, with English label, ornament and main colour. No mood = navy and gold. Navy card, gold edge, gem with the
ornament on top, small pattern in the background:

| Mood | Edge | Ornament | Background |
|---|---|---|---|
| Cozy | #F2A541 | lantern | bricks |
| Spooky | #A97BFF | bat | spider webs |
| Wild | #5CCB7F | leaf | vines |
| Mysterious | #4FA3FF | eye | mist |
| Cheerful | #FFD23F | sun | confetti |
| Dreamy | #FF93C9 | moon | clouds |
| Grim | #C23B3B | skull | cracks |
| Peaceful | #4FD0C5 | lotus | small waves |
| Lonely | #9FB0C8 | drop | rain |
| Frosty | #A8E6FF | snowflake | icicles |
| Regal | #F3E2B0 | crown | diamonds |
| Rowdy | #E8743B | mug | wide stripes |

**Picture files, not made yet** (PNG, see-through background, never words in them; sizes are a proposal, the check decides):
- 13 big frames, 12 moods + plain: 840 x 440, shown at half size
- 13 small frames for the corner: 460 x 110, shown at half size
- 12 mood ornaments for the menu: 64 x 64
- 6 character frames (golden, wooden, stone, leafy, crystal, cloudy): 500 x 520, shown at half size

The other Claude has the drawings. Report which sizes and formats work, and it makes the files. **If frames don't work:** a plain navy box with a thin line in
the look's colour, and the mood's name in that colour.

### 2. Blue chat line on the screen (`social/ChatChannels.showWhere`)
The line that says which chat you write in now shows in the chat. Move it to the screen, as close to the chat box as it can go. Hytale's files don't say where the chat
box is, so the spot must be tried in game. If it can't sit near it, keep it in the chat.

### 3. Buying at the market (`market/Currency`)
Orbis Horizon has no coins that code can use. EssentialsPlus has: `getBalance`, `increaseBalance`, `decreaseBalance`, also for offline players. Write an
`EssentialsPlusCurrency implements Currency` by reflection, like `OrbisHorizonCurrency`, so the mod still loads without EssentialsPlus. Add its id to
`MarketConfig` (`currency`, `makeCurrency`). A failed payment must never lose or make money or items. **Leave the default at "none":** Sam decides when buying opens.

### 4. Balloon stations (Orbis Horizon, another mod)
Find its price setting (Sam wants the rides free for now), its commands and the permission each needs, and what the Starter rank has. Then add the commands to `/i help`
(`IslandCommand.Help`, English and French) and missing permissions to `SocialConfig.DEFAULT_BASIC_PERMISSIONS`. Changing the other mod's settings on the server is Sam's.

### 5. Turkey egg (`eggs/AnimalEggs`)
No farm turkey was found on the server. Find a real role name, else take the egg out everywhere: `AnimalEggs`, `EggCommand` (2 texts),
`SkyIslands_Egg_Turkey.json`, both `skyislands.lang` files.

### 6. Remaining block names (`worldgen/BlockPalette`)
Check every name against the game's list. No good match was found yet for some stalactites and stalagmites (`Rock_*_Stalactite_*`, `Rock_Stone_Stalagmite*`,
`Rock_Shale_Stalactites_*`). The server log says "No block found" for what's missing. Changing a name must not change the shape of old islands.

### 7. Every `/i` command in the menu
Sam, Dec 24: "make sure that every i command is found in a clickable hud menu when you type /i or /island". `/i` and `/island` are the same command registered twice, so they
share the 38 subcommands and the menu. 22 have a button and 7 are inside a screen a button opens (invite, untrust, trusted, chest, visit, delete, copy). **9 are missing:
kick, ban, unban, bans, partner, name, setvisit, welcome, chat.** No rank is needed for any; those marked owner need an own island (staff: the island they stand on).

Menu = `command/IslandMenuPage.java` + `.ui`. Settings = `command/IslandSettingsPage.java` + `.ui`. French goes in `lang/fr-ui.txt`; look first if the line exists
("Save" already does).

- **welcome** (everyone): in the Help column, `Entry("#Welcome", "Replay the arrival", "island welcome")` and its button.
  `Replay the arrival => Revoir l'arrivée`
- **chat** (everyone): in the Help column, two buttons `#ChatEn` and `#ChatFr` that say if that chat is on. A click calls `ChatChannels.set(uuid, "en" or "fr", !hears)` and
  refreshes the text with `sendUpdate`; the menu stays open. Hidden when `ChatChannels.enabled()` is false.
  `English chat: on => Chat anglais : activé`, `English chat: off => Chat anglais : désactivé`, `French chat: on => Chat français : activé`,
  `French chat: off => Chat français : désactivé`
- **kick, ban, unban, bans** (owner): a new tab "Kick and ban" in Settings, with the rows that exist.
  - Players on the island (`IslandBans.isInside`, without the owner and staff): Kick and Ban. Other online players: Ban. Banned players (`IslandBans.bans(plotId)`): Unban
    (`IslandBans.unban(plotId, uuid)`).
  - Kick and Ban run `island kick <name>` and `island ban <uuid>` as the player, so every check in `IslandModCommands` still counts. For that `IslandSettingsPage.open` needs
    `ctx.sender()` (callers: `IslandProtectCommands:271`, `IslandTrustCommands:138` and `:258`).
  - `/island bans` opens this tab instead of printing. In the menu: `Entry("#Players", "Kick and ban", "island bans")`, also in `OWNERS`.
  - The two texts in Settings that say "Use /island unban first" can then name the tab (English and French).
  `Kick and ban => Expulser et bannir`, `Kick => Expulser`, `Ban => Bannir`, `Unban => Débannir`
- **partner** (owner): a new tab "Partners" in Settings.
  - Partners (`Partners.partnersOf(plotId)`): End, asked twice, because what is built between the islands stays but then only admins can change it. Requests
    (`Partners.requestsTo(uuid)`): Accept and Decline. Online owners of a neighbour island (`Partners.strip(plot, theirs) != null`, not partners yet): Ask.
  - The buttons run `island partner <name>`, `accept <name>`, `deny <name>` or `end <name>`.
  - `IslandPartnerCommands.Partner` needs a name today. Give it the shape of `IslandTrustCommands.Trust`: alone it opens the tab, with a name it's a usage variant.
    `accept`, `deny`, `list` and `help` must keep working. In the menu: `Entry("#Partners", "Partners", "island partner")`, also in `OWNERS`.
  `Partners => Partenaires`, `Ask => Demander`, `Accept => Accepter`, `Decline => Refuser`, `End => Mettre fin`
- **name, setvisit** (owner): a new tab "Name and arrival" in Settings.
  - A `$C.@TextField #NameInput` with Save and Remove name, read like the creator reads `#CodeInput.Value`, then `Visits.nameAllowed` and `Visits.setName` (null removes it).
  - "Visitors arrive where I stand" (`island setvisit`) and "Visitors arrive at the island spawn" (`island setvisit clear`).
  - `/island name` alone opens this tab instead of printing the name. In the menu: `Entry("#Name", "Name and arrival", "island name")`, also in `OWNERS`.
  `Name and arrival => Nom et arrivée`, `Remove name => Enlever le nom`, `Visitors arrive where I stand => Les visiteurs arrivent où je suis`,
  `Visitors arrive at the island spawn => Les visiteurs arrivent au point de départ de l'île`
- **Sizes:** Settings has a true/false for its two tabs and needs a tab name now; five tabs fit at 186 wide. The menu's `#Frame` is 520 high and "Your island" fits 8 buttons.
  With the 3 new ones and the 2 card buttons it's 13, so about 670 high (Settings is 700). Settings shows 12 rows at most, without a next page.
- **Leave out:** the buttons that answer with a list in chat (info, visitors, log, waypoints, top, bounties, bountytop, rules, help) stay like that. Sam put that in a later pull.
- Then `discord-features.json`, feature "Island menu": "almost everything" becomes "every island command", English and French, and add it to the `/i` line of `whatsnew.json`.

### 8. Moderators can kick, and ban for a limited time
**Use what EssentialsPlus has first** (look up point 10): give the Moderator rank its kick and temporary ban, and code only what's missing.
- What must be true in the end: a moderator can kick a player and ban them for a limited time, with a reason, end such a ban, and never do it to other staff. No `/kick all`.
- Defaults, Sam didn't choose them: 7 days at most, and **a permanent ban stays with operators**. Say so in the report.
- For any limit EssentialsPlus can't set, put our own command in front: `/mod kick <player> [reason]`, `/mod tempban <player> <time> [reason]` in `moderation/ModCommand`, with the
  same rank check (`staff`) and `protectedStaff`, and don't give the rank the raw permission. A usage variant for the optional part, not an `OptionalArg` (that needs
  `--name=` on this server).
- **Only if its commands can't be given to a rank:** build on Hytale's own kick and ban if a ban there can end by itself, else keep our own list with end times in a file, checked
  when a player joins and safe through a restart. `social/Afk.disconnect` already disconnects a player with a reason.
- The player reads the reason and when they can come back, in English or French where we write it. Staff tools never go in `discord-features.json`.

### 9. `/discord`: the invite to the Discord server
**Use EssentialsPlus's `/discord` first** (look up point 10), and give it to everyone. Never register our own `/discord` beside it: two mods with the same command fight.
- Ours either way: `/i discord`, a button in the Help column of the `/i` menu, and a button or line on the Welcome page (`arrival/WelcomePage`).
- One place for the address. If our mod can read EssentialsPlus's, use that. Else `social.json`, a new `discordInvite`, empty at first, because the Discord server isn't made
  yet; accept only `https://discord.gg/...` or `https://discord.com/invite/...`. Without an address the buttons are hidden and the command says it's coming.
- Our own `/discord` only if EssentialsPlus doesn't have it or can't open it to everyone.
- One address for both languages, unless Sam wants two. The file that sets up the Discord server may be able to make the invite: that's another job, don't wait for it.
  Our Discord => Notre Discord; Join us on Discord: {} => Rejoins-nous sur Discord : {}; Our Discord isn't open yet. Come back soon! => Notre Discord n'est pas encore
  ouvert. Reviens bientôt !
- Add `/discord` to the "Other" line of `/i help`. In `discord-features.json` the line "Our Discord" goes from `soon` to `ok`, and `whatsnew.json` gets a line.

### 10. Hytale's own voice chat, near you
- **On: Sam decided it on Dec 24.** Look up point 12 first, then turn it on for the server, or report the exact setting if it's a server file outside this mod (then Sam
  changes it). Each player should still be able to turn it on or off for themselves: check that.
- A moderator's mute must also stop the voice, or say clearly in the report that it can't.
- A rule in the rules, in both languages. **Draft: Sam has to approve the words first, so ask before you put it in.**
  - English: "Voice chat: the same rules count when you talk. No shouting, loud music or sounds to annoy people, and don't record anyone without their yes."
  - French: "Chat vocal : les mêmes règles comptent quand tu parles. Pas de cris, de musique forte ni de sons pour déranger, et n'enregistre personne sans son accord."
  - The rules in `welcome/WelcomeService` are only written when `rules.txt` and `rules-fr.txt` don't exist, so the two files on the server need the line too.
- The line "Voice chat" in `discord-features.json` goes from `soon` to `ok`, and `whatsnew.json` gets a line.

## Test
- `tools/pull-22-tests/README.md`: the plain Java parts, without the server.
- `gradlew -q build`: 0 errors. Then in game: `/i` and `/island` alone, a few of its buttons, `/i home`, the 9 new places in the menu, a section's Randomize, `/mod` as moderator and as normal player, the card menu, a visit with a
  card (big, small, gone), a click on a player, a kick and a 1 minute ban by a moderator with a second account, and the same tried on staff, `/discord` with and without an address, voice with a second account, near and far, and muted, one sale if EssentialsPlus is there.
- `/islandadmin mute <player> <minutes>` probably needs `--minutes=10`; `/mod mute <player> 10` shouldn't. Check both.

## Report at the end
What was found for each "look up" point, what's coded, what couldn't be, the build result, the picture sizes that work, and what Sam must look at in game. Update the
description of PR #22 in plain words, and the "Waits" and "Not tested" parts with it.
