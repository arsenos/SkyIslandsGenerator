# The other mods on the server

Learn how they work; never copy their code or files into this repo. Read a copy of a jar, never the one in the running server's folder.

| Mod | Version | What we know |
|---|---|---|
| EssentialsPlus | 1.22.0 | Money, kick, tempban, `/discord`, teleport requests. See `economy-market.md` and `moderation-voice.md` |
| Frames (Online Picture Frames) | 2.6.18-0.5 | Pictures while running (`DynamicAssetReloader`, `ImageProcessor`): adds files to its asset pack and reloads **for everyone**. Too heavy for cards |
| PartyPro | 1.0.52 | Sends avatars to one player (`avatar/SkinService`), our model for `PictureSender`. Made for Hytale below 0.8.2: the server warns at start |
| Orbis Horizon | 2.6.0 | Balloon stations. Rides cost life essences; its own setting "Paid ticket". `/balloon` and `/airship` are for operators |
| LuckPerms | 5.5.96 | Ranks and permissions |
| AFK-Experience, Ender Elevator | 1.1.1, 1.1.7 | Not looked into |

All of this is **[jar]**; the versions are the ones installed on Dec 24, 2026.

- **Why our own avatars and not PartyPro's:** its folder on the server is empty, its pictures expire after 24 hours, it sends the player's **name** to
  another website, and our cards would break with it.
- EssentialsPlus's Discord link: read from its settings (`social/DiscordInvite`), so there's one place for it.
- Reflection pattern: look the class and methods up once, keep null when something is missing, write one line in the log, turn that feature off.
  Good example: `market/EssentialsPlusCurrency`.
- A mod updated on the server? Check the names we use again with `scripts/find.sh Name path/to/copy.jar`.
- **EssentialsPlus shows each chat message twice** when `ignoreChatCancellations` is true: it ignores that we cancelled the message and sent our own. Set it to false. **[jar]**
- **Friends lists (Pull #33):** the server's jar has no way to read a player's Hytale friends, and PartyPro 1.0.52 has none either: its `PartyProAPI` only knows parties (`getPartyMembers`). So the mod has its own (`social/Friends`). **[jar]**
