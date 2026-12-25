# Pull #22, round 2: report

Version **0.14.0**, branch `pull-22`, on top of `pull-21`. Not merged.

**Build:** `gradlew -q build` passes with 0 errors (run on this PC, which has the Hytale jar in `libs/`).
**Tests:** `tools/pull-22-tests`: DiscordTest, CardsTest, RandomizeTest and the new ModTimeTest all pass (exit 0).
Nothing was run in game. Nothing on the running server, its folder or its mods was changed. Only the read-only copies
below were made.

## 1. What each check found

Hytale names were checked in `libs/HytaleServer.jar` (javap, JDK 25 in `C:\Users\arsen\.jdks\openjdk-25.0.2`) and in
the installed mods (copies, read only). Nothing was guessed.

1. **A menu button runs a command as the player.** `CommandManager.handleCommand(CommandSender, String)` takes any
   `CommandSender`, and `PlayerRef` implements `CommandSender`. `IslandMenuPage` already calls it this way (round 1).
   Not yet proven in game. Console-run commands are used by other parts of the mod.
2. **A player command with subcommands run alone.** `AbstractCommandCollection.isNoArgVariant()` exists, and the repo
   already uses the usage-variant pattern (`IslandTrustCommands.Trust`). Not changed this round.
3. **Player names with a space.** No name rule in the jar (only `PermissionValidation` has a pattern). **Not confirmed.**
   Our `/mod kick` and `/mod tempban` take a name, as the other `/mod` commands do.
4. **Setting a `TextField` or dropdown from the server.** `UICommandBuilder.set(selector + ".Value", ...)` is used by the
   creator page already. Not needed this round (the card and partner tabs weren't built).
5. **Drawing over the game.** `HudManager.addCustomHud(PlayerRef, CustomUIHud)` with a `zOrder` (the `CustomUIHud`
   constructor takes it). It calls `show()` itself. Used by the card screen.
6. **A PNG from the mod as a frame, text on top, see-through.** The repo already ships static PNGs (`WingLeft.png`,
   `SkyCaret.png`) in `Common/UI`, and `.ui` files reference them. Sizes that work: **not tested**. Images can't change
   from the server: `UICommandBuilder` has no call that sends image bytes, and the protocol has no texture upload. Fade:
   not checked.
7. **A PNG the server made while running.** **No.** The UI API only takes texture paths that exist in the client's
   assets. The Frames mod (`Frames-2.6.18-0.5.jar`, `ImageProcessor`, `DynamicAssetReloader`) gets around it by writing
   textures into the asset pack and reloading. Not done here (a big change and it touches assets). Island and Discord
   pictures stay out of the screen.
8. **A click on another player.** `PlayerInteractEvent` has `getTargetEntity()`, so a listener that doesn't cancel
   can see a click on a player. Not coded this round (Character Card click is not done).
9. **Avatar picture.** No API found for a live preview or a head-and-torso picture. **Not possible here.** Not coded.
10. **EssentialsPlus 1.22.0** (`/c/HytaleServerTest/mods/EssentialsPlus-1.22.0.jar`, copy read):
    - `/kick` (aliases `ekick`) needs `essentialsplus.kick.other`. A target with `essentialsplus.kick.bypass` can't be
      kicked (that is the staff protection). `/kick all` needs `essentialsplus.kick.all`.
    - `/tempban` and `/untempban` need `essentialsplus.tempban`. `/tempban` has **no maximum length**
      (`ArgTypeTimeDuration`, time units `s m h d w mo y`).
    - `/mute` needs `essentialsplus.mute`. `/discord` needs `essentialsplus.discord`.
    - The invite text is EssentialsPlus's own: `/discord` shows `essentialsplus.discord.message` with
      `ConfigManager.getDiscord().getLink()`, set in EssentialsPlus's config. The message uses a `<url:...>` tag. It
      is in English and French (`fr-FR.lang`).
    - Commands are classes under `features/...`. The permission strings are built at run time, and the list above is
      from reading them.
11. **A clickable link.** `Message.link(String)` exists in the jar. EssentialsPlus's own `/discord` message uses the
    `<url:...>` tag, so the link works the same way for players. **Not tested in game.**
12. **Voice chat.** `VoiceModule` (server core, not a mod): config key `VoiceEnabled`, **default true**, 32 blocks
    (`MaxHearingDistance`), 4 at full volume. `/voice enabled`, `/voice mute`, `/voice maxdistance` and
    `/voice status` exist and need `hytale:Admin`. `VoiceModule.mutePlayer` / `unmutePlayer` / `isPlayerMuted` exist.
    **Per player:** `PlayerVoiceSettings` defaults to `voiceChatEnabled = false` and `voiceInputEnabled = false`. So a
    player may need to switch voice on in their own client. **Check in game** (see below).
    Our `ChatFilter.mute` did **not** stop voice before this round. It does now (see item 10).

Also checked, for the balloon, turkey and block-name items:

- **Balloon stations (Orbis Horizon):** rides are paid at the station master with **life essences** (1 concentrated or 100
  essences), not coins. The setting is "Paid ticket" (`orbis_horizon.ui.config.fare`), in Orbis's own server config.
  Its player-facing rides use no command. `/balloon` and `/airship` are operator tools with no player permission.
  **So nothing was added to `/i help`.**
- **Turkey:** the base assets have a Turkey model (`Common/NPC/Livestock/Turkey`) but **no Livestock_Turkey role** (the
  role list has Chicken, Cow, Goat and the others, not Turkey). The egg was taken out (item 5).
- **Block names:** checked by file name against `Assets.zip` (the list of block files). The Shale stalactite names
  exist (`Rock_Shale_Stalactites_Small` and `_Large`), and the code already tries them as a second name. **No block
  exists for a stalagmite** (only `Stalagmites_*.prefab.json` prefabs), so nothing can replace `Rock_Stone_Stalagmite*`.
  The file-name check cannot see plants and other blocks whose ids are defined another way, so those were not verified.

## 2. What was built, item by item

| # | Item | Status |
|---|------|--------|
| 1 | Cards on screen | **Partly.** `CardScreen` (a HUD layer, `cards/CardScreen.java`) shows the Island Card top left: big, then small. It is set in `Cards.java`, so the cards are **on** (commands, menu buttons, the name in island chat). Text only: no picture, and the mood's colour is the edge and the mood's name. Character Card on click and the avatar picture: **not done**. |
| 2 | Blue chat line on screen | **Not done.** Hytale's files don't give the chat box's place, so it stays in the chat (the brief's fallback). Needs a try in game. |
| 3 | Buying with EssentialsPlus | **Done (default off).** `market/EssentialsPlusCurrency.java` (reflection on `EconomyProvider`). `market-config.json` `currency: "essentialsplus"`. Default stays `none`. A timeout or error counts as failed, and nothing is taken or given. |
| 4 | Balloon stations | **Checked, nothing added** (see above). |
| 5 | Turkey egg | **Done.** Removed from `AnimalEggs`, `EggCommand` (2 texts), the item JSON and textures, and both `skyislands.lang` files. Old turkey eggs in players' bags will have no item definition: tell players. |
| 6 | Block names | **Checked.** No safe change made. The stalagmite names have no game block (see above). |
| 7 | Every `/i` command in the menu | **Partly.** Added as buttons: **welcome**, **chat** (English and French, the menu stays open), **setvisit** (two buttons, "where I stand" and "island spawn": owners only) and **discord**. Still missing: **kick, ban, unban, bans, partner, name**. These need the Settings tabs (Kick and ban, Partners, Name and arrival) and a name picker. **Not done.** |
| 8 | Moderators: kick and temporary ban | **Done, with our own commands.** `/mod kick <player> [reason]`, `/mod tempban <player> <time> [reason]` (10m, 2h, 7d, 1w: **7 days at most**), `/mod untempban <player>`. Each checks the caller is staff, the target is online, and staff can't be targeted unless the caller is an admin (`protectedStaff`). Each then runs EssentialsPlus's own command **as the console**. Moderators get **no** EssentialsPlus permission (so no `/kick all`, no longer bans). **A permanent ban stays with operators.** |
| 9 | `/discord` | **Done, except the Welcome button.** `/i discord` runs EssentialsPlus's `/discord` as the player (EssentialsPlus owns the command, we never register one). The invite comes from EssentialsPlus's own config (reflection). With no link: "Our Discord isn't open yet. Come back soon!", and the menu button is hidden. `essentialsplus.discord` is in the basic permissions, so everyone has it. The line "Our Discord" is `ok` in the feature list, as the brief says. **Not yet:** a button or line on the Welcome page. |
| 10 | Hytale voice, near you | **Done in code, test in game.** `social/VoiceChat.turnOn()` turns voice on at start (it is already the default). A chat mute now also mutes the voice (`moderation/VoiceMute`, and the mute lifts when a timed mute ends). The rule was added in English and French (`welcome/WelcomeService`). The two `rules.txt` and `rules-fr.txt` files **on the server** are not changed: they only get the line if they are deleted. The feature line "Voice chat" is `ok`, with a `whatsnew` line. |
| 11 | A link | **Checked.** `Message.link` exists. Our own messages don't use links yet. |
| 12 | Voice settings | **Checked** (see above). |

The "Look" table of moods and the picture sizes are in the card code (`cards/CardLook`). No picture files were made.

## 3. Picture sizes (item 1)

- **Working:** static PNGs in the mod's `Common/UI` assets (the repo already does this). Sizes: not tested.
- **Not working:** pictures made or downloaded while the server runs (see point 7).
- **Used:** the fallback from the brief: a navy box with a thin edge in the mood's colour and the mood's name in that
  colour. The 13 big frames, 13 small frames, 12 ornaments and 6 character frames have **not been made**.

## 4. Decisions for Sam

- **Kick and tempban for moderators:** done through our `/mod` wrappers, not by giving moderators EssentialsPlus's raw
  permissions. The cap is 7 days (`ModCommand.MAX_TEMP_BAN_MS`). A permanent ban stays with operators.
- **`/discord` address:** read from EssentialsPlus's config, so there is one place for it. If you'd rather have a
  `discordInvite` in `social.json`, that is a small change.
- **Currency:** coded, default `none`. Switch to `essentialsplus` in `market-config.json` when buying opens. A timeout
  (10 s) counts as failed.
- **Voice wording:** the handoff file calls it approved; your message calls it a draft. The rule uses the handoff's
  words (English "Voice chat: the same rules count when you talk. No shouting, loud music or sounds to annoy people.",
  French "Chat vocal : les mêmes règles comptent quand tu parles. Pas de cris, de musique forte ni de sons pour déranger.").
  Change it in `WelcomeService` if the words change.
- **"Our Discord" is `ok`** in the feature list before the invite exists. Set it back to `soon` if you prefer.
- **Cards are on** (`Cards.screen` is set). The commands, the menu buttons and the name in island chat now show, as round
  1 was built to allow. The Character Card click and the avatars are still missing.
- **Setvisit** is two buttons, not the "Name and arrival" tab (the tab is not built).

## 5. What couldn't be done, and why

- Items 7 (kick, ban, unban, bans, partner, name): need the Settings tabs and a name picker. Not started.
- Item 1: the Character Card click and the avatar picture (point 8 and 9 above); pictures in the Island Card (point 7);
  the frames and ornaments (no files yet).
- Item 2: no place for the chat line on the screen is known.
- Item 4: nothing to add to `/i help` (no player commands). The "Paid ticket" switch is Sam's, in Orbis's config.
- Welcome page button for `/discord`.
- Names with a space: not confirmed. The `/mod` wrappers take one word.
- The voice mutes don't survive a restart (the chat mutes do). The voice mutes of a timed chat mute are lifted by a timer
  and are lost on restart.
- The server's `rules.txt` and `rules-fr.txt` need the voice line (they are not changed by the mod).

## 6. What to test in game

1. `/i` and `/island` alone: the menu opens, and it is taller. Check the Help column (Replay the arrival, English
   chat, French chat, Our Discord) and "Your island" (the two arrival buttons, owners only).
2. The chat buttons: each flips on and off, the text changes, and the menu stays open. Turn chats off first: the buttons
   hide.
3. `/i discord` with no link: "Our Discord isn't open yet". With the link set in EssentialsPlus: its message with the link.
   A normal player can run it.
4. `/mod kick Name` and `/mod kick Name "too loud"` as a moderator, on a normal player (works) and on another moderator or
   an admin (refused: "is staff").
5. `/mod tempban Name 10m` works. `/mod tempban Name 8d` and `/mod tempban Name 1mo` are refused. `/mod untempban Name`
   is sent (check whether it works for a banned player, who can't be online).
6. A moderator mute: the player can't write in chat, and can't be heard on voice (two accounts). A timed mute ends
   both.
7. Voice: a second account, near and far (the range is 32 blocks), and muted. **Check whether a new player's voice is
   off until they switch it on** (`PlayerVoiceSettings` defaults to off).
8. The Island Card: visit an island with a card (big for 30 s the first time, then 10 s later, then small). Check the
   text, the edge colour and that it goes away when you leave. The round-1 cards commands should now show.
9. The turkey egg is gone from `/egg`. Old turkey eggs in bags: tell players.
10. `/i help` shows "/i discord" in Other.
11. Market: `essentialsplus` only after Sam sets it. Test one sale with a second account if EssentialsPlus is there.

Not tested anywhere: everything in game. The plain Java tests pass.

## 7. Files

Changed: `SkyIslandsPlugin`, `Cards`, `IslandCommand`, `IslandMenuPage` (.java and .ui), `AnimalEggs`, `EggCommand`, `MarketConfig`,
`ChatFilter`, `ModCommand`, `SocialConfig`, `WelcomeService`, both `skyislands.lang`, `discord-features.json`,
`fr-messages.txt`, `fr-ui.txt`, `whatsnew.json`, the test README.
New: `cards/CardScreen`, `market/EssentialsPlusCurrency`, `moderation/VoiceMute`, `social/DiscordInvite`,
`social/VoiceChat`, `CardHud.ui`, `tools/pull-22-tests/ModTimeTest.java`.
Removed: the turkey egg item and textures. `PULL-22-ROUND-2.md` was deleted, as its own note asks.
