# Menus and HUD

Packages: `...server.core.entity.entities.player.pages` (menus), `...player.hud` (HUD), `...server.core.ui` and `.ui.builder`.

## Menus (pages)
- Base classes `CustomUIPage` and `InteractiveCustomUIPage`; opened with `player.getPageManager().openCustomPage(ref, store, page)`. **[ran]**
- `getPageManager().getCustomPage()` is the page that's open now, or null. `ui/OpenPages.isOpen(player, page)` wraps it. **[jar]**
- `sendUpdate(cmd, false)` changes parts of an open page and keeps the rest, also what the player has typed. **[ran]**
- **Late updates:** the server counts each page update and waits for the game to confirm it. One sent to a closed page is never confirmed, and
  then clicks in the next menu are ignored. So check `isOpen` first. **[jar]**
- **Closing and opening in one go:** `PageManager.handleLegacyCustomPageEvent` applies a "Dismiss" to whatever page is open when it arrives, and a click without a page is dropped
  silently. So `close()` followed by `openCustomPage` can leave a page with dead buttons. Open the next page over the old one (`openCustomPage` replaces it), or use `ui/OpenPages.run`.
  Server half **[jar]**; that the game sends Dismiss after a server-side close is **[not tested]**. Sam saw the dead buttons in 0.19.0: the same page works
  when its command is typed and is dead when the menu opened it. **[ran]**
- Buttons: `events.addEventBinding(CustomUIEventBindingType.Activating, "#Button", EventData, false)`. A field's text comes along by naming
  `"#Field.Value"` in the event data. Setting `.Value` of a text field or dropdown from Java works. **[ran]**
- A button can run a command as the player: `CommandManager.get().handleCommand(sender, "island home")`; `PlayerRef` is a `CommandSender`. **[jar]**
- **Write something in the player's chat box** for them to finish: `player.getPacketHandler().write(new OpenChatWithCommand("/i visit "))`. Hytale's own command list does it (`CommandListPage`). Close our page first. **[jar]**, in game **[not tested]**
- **A window over a page:** one more `Group` with `Anchor: (Full: 0)` at the end of the file, `Visible: false` until it's needed. The Java side ignores every button under it while it's open (`ui/CommandsPage`). **[not tested]**
- A text box with several lines: `MultilineTextField` (`$S.@ClockTextBox`), its text is `.Value` like a TextField's. **[jar]**

## Layers on screen (HUD)
- Extend `CustomUIHud(player, key, zOrder)`, fill `build(cmd)`. `getHudManager().addCustomHud(player, hud)` shows it (no own `show()` needed),
  `removeCustomHud(player, key)` takes it away, `getCustomHud(key)` is the one shown now. **[jar]**
- Change it while shown: `hud.update(false, cmd)`. `true` would clear it first. Check first that `getCustomHud(key)` is still the same object
  (`cards/CardHuds.change`). **[jar]**
- No zoom or transition in `.ui` files. A thing grows by sending a new `Anchor` a few times: `cmd.setObject(selector + ".Anchor", anchor)`
  (`cards/CardArt`). **[jar]**, look **[not tested]**
- A HUD's `build` gets no event builder, so it can't know the mouse is on it. Use a key of our own (`Server/InputActions`). **[jar]**
- A HUD takes no clicks. Each has its own key. Ours: Island Card zOrder 10, Character Card 11, chat line 9. **[not tested]**
- Fading: nothing found.
- **The chat box's place isn't in Hytale's files.** The blue chat line uses `chatLineLeft` and `chatLineBottom` in `social.json`. **[not tested]**

## `.ui` files
- Ours are in `src/main/resources/Common/UI/Custom/Pages/SkyIslands/`. From Java: `cmd.append("Pages/SkyIslands/Name.ui")`. **[ran]**
- Shared pieces come from Hytale's common file as `$C.@Name`: `@PageOverlay`, `@BackButton`, `@TextField`, `@DropdownBox`, `@FloatSlider`. **[ran]**
- **Several looks:** put one hidden `Group` per look in the `.ui` file (`Visible: false`) and set only `.Visible` from Java. Safer than a
  path from Java. See `CharacterHud.ui`. **[jar]**
- A plain colour from Java: `cmd.setObject("#X.Background", new PatchStyle().setColor(Value.of("#RRGGBB")))`. **[jar]**
- A fixed picture isn't stretched when the `Group` has exactly its size. Ours are drawn at twice the size they're shown at. **[not tested]**
- `LabelStyle`: `Wrap`, `ShrinkTextToFit` with `MinShrinkTextToFitFontSize` (for text on one line). Long wrapped text isn't shrunk, so we keep a second
  label with smaller letters and pick one with `cards/TextFit`. **[not tested]**
- The game's letters are Nunito Sans. `TextFit` has the average widths; the longest French texts were measured with it. **[outside]**

## Texts for players
- English in Java; the French line goes in `lang/fr-ui.txt` or `lang/fr-messages.txt` as `English => French`, `{}` for each changing part. A
  missing line shows in English without an error, so search the file for every new text.
- `Message.raw`, `Message.translation`, `Message.join`, and `.link(url)` for a clickable link. **[jar]**

## Pictures and movement in menus (Dec 25, 2026)
- **Moving picture:** `Sprite { TexturePath; Frame: (Width, Height, PerRow, Count); FramesPerSecond; }`, all frames in one PNG. Hytale's
  `@DefaultSpinner` is one. `Frame` counts in shown pixels: half the size of an `X@2x.png`. `RepeatCount: 0` is forever; `Angle` turns it. **[jar]**, look **[not tested]**
- **`X@2x.png`:** name `X.png` in the `.ui` file; the game takes the `@2x` one, at half its size. **[jar]**
- **Button states:** `Default`, `Hovered`, `Pressed`, `Disabled`, each with `Background` and (for `TextButton`) `LabelStyle`. A text that moves with the
  key: `VerticalAlignment` `Start`, `Center`, `End` in a box a bit taller than the line. **[jar]**, movement **[not tested]**
- **Stretch without bending corners:** `(TexturePath, Border)` or `HorizontalBorder` and `VerticalBorder`. The middle stretches, so put rivets on their own. **[jar]**
- **`PatchStyle.setHorizontalBorder` from Java throws the player out:** the server writes it as `HorizonzalBorder`, the game answers "Failed to apply CustomUI HUD commands" and leaves. In a `.ui` file the same border is fine: put it there and switch `Visible`. **[game]** (Pull #44)
- `LabelStyle` has `OutlineColor`; Hytale uses it in the game's own `BossBar.ui` and `CombatText.ui`. No shadow. On our menus it shows as
  dark boxes behind the words, so we don't use it. **[ran]**
- A `Sprite` whose `Anchor` differs from its `Frame` size is scaled (`GoblinBreach.ui`). **[jar]**
- `ProgressBar`: `BarTexturePath`, and a picture at its end with `EffectTexturePath`, `EffectWidth`, `EffectHeight`, `EffectOffset`. **[jar]**
- `tools/clockwork/UiPreview.java` draws a `.ui` file without the game and names texts that don't fit. **[outside]**
- **Best place to check a `.ui` name:** the game's own 231 menu files, `%APPDATA%/Hytale/install/release/package/game/latest/Client/Data/Game/Interface`, and
  the 166 server menus in `Assets.zip` (`Common/UI/Custom`). A name that's only in the documentation is a guess: `SliderStyle.Fill` is one.
- **An item's picture:** `ItemIcon #Icon { Anchor; }`, then `cmd.set("#Icon.ItemId", id)`. Hytale's barter shop does it. An unknown id: use `"Unknown"`
  (`ItemModule.exists(id)`). `ui/Clock.item` wraps it. **[jar]**
- **Never set a text to a `Message.join`:** the game disconnects with "CustomUI Set command couldn't set value ... No parameterless constructor defined for type 'System.String'". **[ran]**
  We use plain Strings only. An item's name: `I18nModule.get().getMessage(player.getLanguage(), item.getTranslationKey())`, else `DEFAULT_LANGUAGE`. `ui/Clock.name` wraps it. **[jar]**
- **A menu crash shows in the game's own log**, not the server's: `%APPDATA%/Hytale/UserData/Logs/*_client.log`, search "Disconnecting with error". **[ran]**
- `ScrollbarStyle`: `Size`, `Spacing`, `OnlyVisibleWhenHovered`, `Background`, `Handle`, `HoveredHandle`, `DraggedHandle`. **[jar]**
- A box at the root with only `Width` and `Height` stands in the middle of the screen, both ways: every page of ours does. **[ran]** The same for a line on screen (`RideHint.ui`). **[not tested]**
- **Centering:** `LayoutMode: Middle` stacks from top to bottom and centers the stack; `Center` does it from left to right. Hidden parts take no room, so what's left stays centered
  (Hytale's own menus use both about 60 times). A row whose keys are all hidden must be hidden too. **[jar]**
- A `Label` with `Wrap: true` and no height grows with its text inside a `LayoutMode: Top` group. **[jar]**
- A key can't change its colour from Java: put it in the file once per colour and switch `Visible` (`ui/Clock.tab`, `Clock.key`).
- The documentation: hytalemodding.dev, "Official Documentation", "Custom UI", "Type Documentation".

## Messages on the screen
- `NotificationUtil.sendNotification...(title, second line, icon, style)`; `EventTitleUtil.showEventTitleToPlayer(player, title, second line, major, icon,
  duration, fade in, fade out)`. Both take an icon's path, **but the game's own title files (`InGame/Hud/EventTitle`) have no place for it**: only the notification shows one
  (48 by 48). The version with a `boolean` is going away; use `EventTitleStyle.Major`. **[jar]**
- A notification's icon path starts below `Common/`: `"NotificationIcons/SkyIslands/Vote.png"` for `Common/NotificationIcons/SkyIslands/Vote@2x.png` (Hytale does the
  same with `Icons/AssetNotifications/...`). `player.getPacketHandler()` is its first argument. See `social/Notice`. **[jar]**
- **Color of a name or floating text:** `nameplate.setColor(new Color(r, g, b))` (bytes), or one of 11 `NameColor`s. It's sent with the text. `new Nameplate(text)` on a player
  drops the color they had. See `util/Names`. **[jar]**, look **[not tested]**
- **Letters:** nameplates use the game's own letter set, without signs like a diamond, star, dot or arrow; `»` and accents exist (`Client/Data/Shared/NunitoSans-VariableFontGlyphs.json`). **[jar]**
- `ItemContainer.countItemStacks(test)` adds up the amounts, not the number of stacks. **[jar]**
- `MapMarker` has `markerImage` and `compassImage`. **[jar]**
- **Own markers on the map (M) and compass:** `world.getWorldMapManager().addMarkerProvider(key, provider)`; `provider.update(world, player, collector)` is asked often, once per
  player, so keep the list for a few seconds. `new MapMarkerBuilder(id, "X.png", transform).withName(Message).build()`, then `collector.addIgnoreViewDistance(marker)` (always) or
  `add` (only nearby). The picture is `Common/UI/WorldMap/MapMarkers/X.png`, 64 by 64. See `hub/SkyMarkers`. **[jar]**, loads **[server]**, look **[not tested]**
- **A key of an event is filled from the screen only when it starts with `@`** (`append("@Name", "#NameInput.Value")`), else the server gets the words `#NameInput.Value`. Hytale's own pages do the same (`@SearchQuery`). **[jar]** (Pull #35: four boxes of ours were wrong)
- **Close, then open a page two steps later = dead buttons** on the new one. Open over the old page (`OpenPages.run`). **[game]** (the bug), fix **[not tested]**
- **A key while a menu is open** never reaches the server. What works: a hidden text box with `AutoFocus`, which reports the letter typed (`OpenPages.keys`). **[jar]**, **[not tested]** in game
- The menu fonts have no arrow characters: draw arrows as pictures. No clipboard for mods: a text field with `AutoSelectAll` (in Hytale's UI docs, not in its own `.ui` files), then Ctrl+C. **[jar]**
- **Hytale's own key list at the bottom right** (Inventory Tab, Map M) is `HudComponent.InputBindings`, at Right 50 / Bottom 50: `HudManager.hideHudComponents(player, HudComponent.InputBindings)` takes it off, `showHudComponents` brings it back. It grows with a block in the hand, while gliding and on a mount. A weapon's Abilities sit in the same corner (Right 50, Bottom 40, 136 high). (Pull #45, read in the files)
- **A column that grows upward:** `LayoutMode: Bottom` with hidden rows: a row with `Visible: false` takes no room. A see-through color is `#RRGGBB(0.6)`. Both are in Hytale's own `.ui` files. (Pull #45)
- **A server can't read a player's own key bindings.** Show Hytale's first keys. (Pull #45)
- **Clicks are dropped while a page change is on its way:** `PageManager` ignores every Data event until the client has acknowledged each `CustomPage` it was sent. So a key must say what it wants (on, off), and updates stay small: `sendUpdate(cmd, false)` without binding the keys again. **[jar]** (Pull #46)
- **Hytale's chat box can't be faded, moved or resized by a server,** and a server isn't told when somebody starts to type. `HudComponent.Chat` can be hidden and shown. Every line a player gets passes `PacketAdapters.registerOutbound` as a `ServerMessage` (`social/ChatTabs`). **[jar]** (Pull #49)
- **Pictures in a layer that's always on** showed pieces of other pictures after new ones were loaded: use plain colors there. **[game]** (what Sam saw), cause **[not tested]** (Pull #49)
- **Keys:** `Server/InputActions` takes `Scancode` or `Keycode`, and `Ctrl`, `Alt`, `Shift`. `RAlt` and `LAlt` are keys too; Left Alt is Hytale's walk. **[jar]** (Pull #49)
- **A camera path for one player:** `CameraSequenceBuilder`: flag 1 no steering, 2 hides the player, 4 the film is over. Turn the look by angle between two views, not from point to point, or it spins when the camera passes near the point (`film/BoatShot`). **[jar]** (Pull #49)

- **Enter always opens Hytale's own chat box**, also while `HudComponent.Chat` is hidden (seen by Sam, Dec 27, 2026). It is the game's own key ("Toggle Chat" in Controls) and a server can't take it: a server key with the name of a built-in one is ignored (the game program says so). Our own key on Enter did not open our window in Sam's game. What a server can do: send that box no messages (`ChatTabs`). (Pull #52) Our chat is on T, and on Enter too: once the player unbinds Toggle Chat, a server key on `Return` works (seen by Sam, Pull #53). **[game]** The dark background of that box is a picture in the game's own folder (`InGame/Hud/ChatFullPatch@2x.png`), not something a server sends. A server key has no priority setting (`InputActionConfig`). **[jar]**
