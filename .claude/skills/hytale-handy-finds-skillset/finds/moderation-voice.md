# Moderation, voice and PvP

## Kick and tempban (EssentialsPlus 1.22.0)
- We run its commands as the console: `kick Name --reason="..."`, `tempban Name 10m --reason="..."`, `untempban Name`. **[jar]**
- **The reason only counts as `--reason="..."`.** Plain words after the name are thrown away. **[jar]**
- `/tempban` has no longest time of its own. Ours is 7 days (`ModCommand`).
- Permissions: `essentialsplus.kick.other`, `.kick.all`, `.tempban`, `.mute`, `.discord`. Someone with `essentialsplus.kick.bypass` can't be kicked. **[jar]**
- A kicked player needs a moment to be gone: check about 1 s later.

## Its ban list (reading, by reflection)
- `de.fof1092.essentialsplus.EssentialsPlus.getUserManager()`, then `isTempBanned(String)`, or
  `getUserIfExists(UUID)` → `getTempBannedUser()` → `getBanEndTimestamp()`. **[jar]**
- The end is in milliseconds; **-1 means forever**. `getTempBannedUser()` null = not banned. **[jar]**
- Look up by **UUID**: by name it only finds players loaded since the server started. **[jar]**
- Is it still the moderator's ban? Compare the end time with the one we saved (`ModBans.refusal`).

## Voice chat (Hytale's own `VoiceModule`)
- `VoiceModule.get()` is null until it's ready: try again later. On by default, heard up to 32 blocks. **[ran]** (from the server's log)
- `mutePlayer(uuid)`, `unmutePlayer(uuid)`, `isPlayerMuted(uuid)`, `setVoiceEnabled(boolean)`. **[jar]**
- **The mute list goes by UUID and is saved by Hytale.** So it still counts after leaving, coming back and a restart. A mute that ended while the server was
  off must be lifted by us at the next start (`VoiceMute.restoreAll`). **[jar]**
- A player's own voice settings start as **off** (`voiceChatEnabled`, `voiceInputEnabled`): they may have to turn voice on themselves. **[jar]**
- `/voice` commands need the Admin group. **[jar]**
- Hytale's own chat mute doesn't exist for us: `ChatFilter` holds the mutes, and every mute goes on to `VoiceMute`.

## PvP
- Each world has its own switch, off by default: `world.getWorldConfig().isPvpEnabled()` and `setPvpEnabled(boolean)`. Both names are right. **[jar]**
  (`protect/WorldPvp` still looks them up by reflection; a direct call would work.)
