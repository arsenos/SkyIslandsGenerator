# Commands and permissions

## Arguments
- A usage counts its words; there's no "rest of the line" argument. Free text with spaces: one usage per word count (`command/MultiWord`). **[ran]**
- `withOptionalArg` needs `--name=value` when typed. For `/mod mute Sam 10`, use `addUsageVariant(...)` instead. **[ran]**
- A command that should do something alone and also with words: the plain command, plus usage variants (`IslandTrustCommands.Trust`). **[ran]**
- Quotes: `"` or `'` at the **start** of a word opens a quoted text. A `'` inside a word (`L'Auberge`) is fine. In a command made by code,
  write `\'`. **[outside]** (tried with Hytale's own `Tokenizer`)
- `--name="several words"` stays one piece, and the quotes are taken off. **[outside]**

## Running a command from code
- As the player: `CommandManager.get().handleCommand(sender, "island home")`, without the `/`. **[jar]**
- As the console: `handleCommand(ConsoleSender.INSTANCE, "...")`. Skips the player's permissions. **[ran]**
- It returns a `CompletableFuture<Void>`: finished means the command ran, **not** that it did what you wanted. Check the result yourself.
- Clean every text from a player before it goes in a console command: no quotes, backslashes, `<` `>` or line breaks (`ModCommand.cleanReason`), and names only from
  the list of players online.

## Permissions
- **Renaming a command changes its permission name**, which is made from the command's name. Keep the old one with `generatePermissionNode()`. **[jar]**
- **A second name for a command:** `addAliases("old")` in the constructor; subcommands work under it too. **[ran]** on the test copy.
- Everyone may use a command: `setPermissionGroup(GameMode.Adventure)`. Without it, only operators. **[ran]**
- May this player use this command: look it up in `CommandManager.get().getCommandRegistration()`, go down to the subcommand and ask `command.hasPermission(player)` (`command/CommandGuide.may`). **[jar]**
- `player.hasPermission("...")`, and `PermissionsModule.get().addUserPermission(uuid, ...)` to give one. **[ran]**
- Never give moderators EssentialsPlus's own permissions: they come with `/kick all` and bans of any length. Use our `/mod` commands.
- Two mods with the same command name fight. Look at the installed mods first (`/discord` belongs to EssentialsPlus).
- Can a player's name have a space? No rule found. Our `/mod` commands take one word. **[not tested]**
- **Another mod can take our command's name after our start:** EssentialsPlus sets up after us and took `/lang`, `/unstuck` and `/rules`. The last one registered wins. Register through `command/OwnCommands`, which takes them back at `BootEvent`. **[server]**
- **`BootEvent`** (`server.core.event.events`) is sent once, after every mod has started: `getEventRegistry().register(BootEvent.class, …)`. Look up other mods' commands there, not in `start()`. **[server]**
- A command for everyone: `setPermissionGroup(GameMode.Adventure)`. More names: `addAliases`; the names of a subcommand need the parent's own map too (`FrenchCommands.name`). **[server]**
- The console garbles é è à, so test accents outside it (`FrenchCommandsTest`). **[server]**

- **A command is locked the moment it is added to another one** (`addSubCommand`, `addUsageVariant` set `hasBeenRegistered` on it): `requireNoPermission`, `requirePermission` and `addSubCommand` throw on it after that. Pull #49 lost 17 whole commands that way (/i, /island, /iadmin, /market...). Set permissions before adding, or see `command/OwnCommands.open`. After a start, `Could not register` in the server log must be 0. **[ran]** on the test copy (Pull #52)
- **LuckPerms and op** [jar, LuckPerms 5.5.96]: LuckPerms answers in place of Hytale's own permissions. `op add` then only puts the player in `hytale:Admin` in memory (`permissions.json` doesn't change), and that group no longer holds `*`: our `skyislands.admin` stays off. Give it by hand: `lp user <name> permission set skyislands.admin true`.
