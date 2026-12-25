# Pull #22, round 2: handoff for Claude Code on Sam's PC

Delete this file when round 2 is done. Rules for working in this repo are in CLAUDE.md. Work on branch `pull-22` (draft PR #22, base `pull-21`), one agent,
don't merge. Look every Hytale name up in the jar or Assets.zip before using it. Start with the check, then code, then build until 0 errors.
Every player text in English and French (`lang/fr-ui.txt`, `lang/fr-messages.txt`). Old islands and saves must keep working.

## Done in round 1 (tested outside the game only, never compiled against Hytale)
- Randomize per creator section: `ui/IslandCreatorPage`, `ui/SectionHeader.ui`, `IslandSettings.reroll`.
- Menu of `/i` alone: `command/IslandMenuPage` + `.ui`, opened by `IslandCommand.execute`.
- `/mod mute, unmute, mutes, rollback`: `moderation/ModCommand`.
- Discord, one channel per language: feature list (`social/FeaturePosts`, `discord-features.json`), What's new (`social/DiscordNews`), online/offline posts.
- Cards without the screen part: package `cards/`. Off while `Cards.screen` is null: no command, no button, no file, nothing in chat.
- Block names: 7 of the 12 wrong names (leaves, mushrooms, boomshroom) are already right in `BlockPalette`. Only old backup folders have the wrong ones.

## Look up first
1. Does a player command that also has subcommands run its own `execute` when typed alone (`/i`)? If not, the menu needs another way in.
2. Setting a `TextField`'s `.Value` and a `DropdownBox`'s `.Value` from the server (`CardsPage`; the island creator already does dropdowns).
3. Drawing over the game while the player keeps moving. Known: `HudManager.addCustomHud`, with a `zOrder`. AFK-Experience, Orbis Horizon and PartyPro use some too.
4. Can that layer show a PNG from the mod as a frame, with text on top and see-through edges? Which sizes? Can it change while the game runs? Can it fade?
5. Can it show a PNG that the server made or downloaded while running (island views, Discord pictures)? If not: how does the Online Picture Frames mod do it?
6. A click on another player, without breaking what clicking does now.
7. A picture of the player's own avatar, head and torso. If impossible: the live 3D player on the card, or an uploaded picture.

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

## Test
- `tools/pull-22-tests/README.md`: the plain Java parts, without the server.
- `gradlew -q build`: 0 errors. Then in game: `/i` alone and `/i home`, a section's Randomize, `/mod` as moderator and as normal player, the card menu, a visit with a
  card (big, small, gone), a click on a player, one sale if EssentialsPlus is there.
- `/islandadmin mute <player> <minutes>` probably needs `--minutes=10`; `/mod mute <player> 10` shouldn't. Check both.

## Report at the end
What was found for each "look up" point, what's coded, what couldn't be, the build result, the picture sizes that work, and what Sam must look at in game. Update the
description of PR #22 in plain words, and the "Waits" and "Not tested" parts with it.
