# Events, clicks and threads

## Two kinds of events
- **Normal events:** `getEventRegistry().registerGlobal(PlayerReadyEvent.class, ...)`. Package `...server.core.event.events.player`. **[ran]**
- `PlayerConnectEvent` is in the same package: `getPlayerRef()`, `getWorld()`, `setWorld(world)`. The plugin's classes `JavaPlugin` and `JavaPluginInit` are in `...server.core.plugin`. **[jar]**
- **Chat** (`PlayerChatEvent`) is async: `registerAsyncGlobal`, with an early priority so we come before EssentialsPlus, which sends chat itself. See
  `moderation/ChatFilter`. **[ran]**
- **Block and item events** are entity systems: a class that extends `EntityEventSystem<EntityStore, TheEvent>`, registered with
  `getEntityStoreRegistry().registerSystem(...)`. Package `...event.events.ecs`. See `protect/ProtectionSystems`. **[ran]**
  In use: `BreakBlockEvent`, `PlaceBlockEvent`, `DamageBlockEvent`, `UseBlockEvent.Pre`, `DropItemEvent.Drop`, `DropItemEvent.PlayerRequest`,
  `InteractivelyPickupItemEvent`.

## What doesn't work
- **`PlayerInteractEvent`: nothing in the server ever fires it.** Don't use it. **[jar]**
- `UseEntityEvent` only comes for entities that have an interaction of their own. Players don't. **[jar]**

## A click on a player
- Watch the message the game sends: `PacketAdapters.registerInbound(PlayerPacketWatcher)`, keep the `PacketFilter` it returns, and give it to
  `deregisterInbound` when the plugin stops. A watcher can't block anything, so the click still does its normal thing. **[jar]**
- The message is `SyncInteractionChains`; in its `updates`, take those with `initial` and type `InteractionType.Use` or `Secondary`. `data.entityId` is the
  entity, `data.blockPosition` a block. **[jar]**
- It runs on the **network thread, for every message of every player**: check the type first, then go to `world.execute`.
- Entity from its number: `store.getExternalData().getRefFromNetworkId(id)`. Or what the player looks at: `TargetUtil.getTargetEntity(ref, 8f, store)`. **[jar]**
- **Empty hands have no right-click action**, so then only the Use key (F) sends something. **[jar]**, in game **[not tested]**
- One press can send more than one message: ignore repeats within 400 ms.
- The Use key (F) sends its message with nothing in reach too, then without a target. **[jar]**
- An entity that does something with F has the `Interactable` component: leave the key to it. **[jar]**
- Parts that hang outside an entity's hit box (a basket, a deck) are never named as the target. Work out from the eyes and the look what a player points at (`ride/Hop`). **[jar]**

## Riding (Pull #30)
- A passenger's seat: put `MountedComponent.forEntity(vehicle, seat, node or null, offset, MovementControllerType.Passenger)` on the player. Seat 0 is the driver's. The game draws it smoothly and has its own key to get off. **[ran]**
- A teleport takes the seat away. So teleport first and seat a moment later (50 to 100 ms): the server moves the player at once, the game answers later. The arrival boat does it. **[ran]**
- The key that gets a player off also sends a press of the Use key: don't put them back on within 1.5 s. **[jar]**
- Who leaves the game on a vehicle comes back in mid-air: remember them (`riders.txt`) and set them down (`RideService.onReady`). **[not tested]**

## A key of our own
- `Server/InputActions/<Id>.json` with `Name`, `Description` (translation keys, for us `skyislands.…`), and `Keycode` (letter on the keyboard) or `Scancode`
  (place on the keyboard), not both; also `Ctrl`, `Alt`, `Shift`, `GamepadButton`. The player can change it in the Controls settings. The server loads it. **[ran]**
- The press: `getEventRegistry().register(PlayerInputActionEvent.Started.class, "<Id>", e -> ...)`, on the world's thread; `getPlayerRef()` and
  `getPlayerRefComponent()`. See `checklist/ChecklistKey`. Every player's game gets the key, so check who pressed it. **[jar]**, in game **[not tested]**
- Hytale's own default keys aren't in its files. F10 and I are ours (I did nothing in the game before: Sam, Dec 25). For a letter key, do nothing while a page is open:
  `getPageManager().getCustomPage()` isn't null then (`command/MenuKey`). Whether the game sends the key while someone types in the chat: **[not tested]**

## Threads and players
- `world.execute(() -> ...)` runs on the world's thread. The player's world: `Universe.get().getWorld(player.getWorldUuid())`; it can be null while they change worlds.
- Before using a player: `player.isValid()`, then `player.getReference()` not null and `isValid()`.
- Later: `CompletableFuture.delayedExecutor(...)`, then back to `world.execute`. Our own threads are daemons and end when the plugin stops.
- World changes are slow work: `build/IslandBuilder` gives the world thread 12 ms every 40 ms. **[ran]**
