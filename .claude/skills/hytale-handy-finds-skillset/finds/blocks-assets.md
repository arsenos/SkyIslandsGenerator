# Blocks and assets

`Assets.zip` is in the test server's folder. Never copy a file from it into Git.

## Where things are in `Assets.zip`
| Folder | What |
|---|---|
| `Server/Item/Items` | Items, and most blocks: the file name is the id |
| `Server/Item/Block` | Shared block parts |
| `Server/NPC/Roles` | Animals and NPCs: the role's name is the file name |
| `Server/Prefabs` | Buildings, trees, rocks: **not** blocks |
| `Server/Particles`, `Server/Audio/SoundEvents` | Effects and sounds |
| `Common/UI/Custom` | Hytale's own `.ui` files, good examples |
| `Common/NPC` | Models. A model without a role can't be spawned |

## Blocks
- Check a name in code: `BlockType.getAssetMap().getAsset(id)`, null when it doesn't exist. **[ran]**
- `BlockPalette` tries several names and writes "No block found for any of: ..." in the server's log when none exists. **[ran]**
- **There's no stalagmite block**, only prefabs. `Rock_Stone_Stalagmite*` always uses the fallback, seen in the log. **[ran]**
- `Rock_Shale_Stalactites_Small` and `_Large` exist. **[jar]**
- Some plants get their id another way than by file name, so "no file" isn't proof for those.
- `Plant_Bush_Dry`, `Plant_Vine_Dry` (only an icon) and `Rock_Sandstone_Brick_Red` aren't items. `id(first, second)` falls back to `Plant_Bush_Dead`, `Plant_Vine` and
  `Rock_Sandstone_Brick`, which exist. Check the fallback before calling a name wrong. **[jar]**
- Item ids are `Category_Name`: `Ore_Adamantite`, `Ingredient_Bar_Copper`, `Tool_Pickaxe_Adamantite`. **[jar]**
- Changing a name must not change old islands: see the terrain versions in `CLAUDE.md`.

## Animals
- **There is a farm turkey:** the role is `Turkey` (`Server/NPC/Roles/Creature/Livestock/Turkey.json`), with `Turkey_Chick`, `Tamed_Turkey` and `Tamed_Turkey_Chick`, and a
  group of the same name. Model: `Appearance: Turkey`. `Livestock_Turkey` doesn't exist: that wrong name is why the egg was taken out in Pull #22. **[jar]**
- **Farm animals:** the roles are `Cow`, `Pig`, `Sheep`, `Chicken`, `Goat`, `Horse`, `Rabbit`, `Bunny`. No `Livestock_*` role exists; `eggs/AnimalEggs` tries the plain name first,
  so it works. **[jar]**
- **Pterodactyl:** role `Pterodactyl` (`Roles/Avian/Raptor`). Animations in `Common/NPC/Flying_Beast/Pterodactyl/Animations`, among them `Default/Idle`, `Fly/Fly_Idle`, `Fly/Fly_Glide`,
  `Swim/Swim_Idle`. None for holding or carrying. **[jar]**, the hold in game **[not tested]**

## Our own assets
- In `src/main/resources/Common` (what players download) and `Server`. The log says "Loaded pack: com.skyislands:SkyIslandsGenerator" when they're in. **[ran]**
- The log also says it skips a pack in our data folder because of a missing manifest. That's only our settings folder: harmless.

## Particles
- **System or spawner:** `Assets.zip` has `*.particlesystem` and `*.particlespawner` files. Spawn with the **system** name (`ParticleUtil.spawnParticleEffect`, `SpawnParticleSystem`). A name that exists only as a spawner (e.g. `Health_SmallSparksGlow`, `MagicPortal_Spawn`) is not a system. Check the file type in the zip. **[jar]**
- **Names used in Pull #23:** `Magic_Sparks_GS` is a system in the zip (checked by name, not seen in game). **[jar]**
- **Check a name fast:** list the zip entries under `Server/Particles/` and match the file name. Our own `SkyIslands_*` systems follow the same rule.

## For clockwork builds and effects (names checked in Assets.zip, Dec 25, 2026)
- No gear block exists. Metal: `Metal_Copper`, `_Smooth`, `_Ornate`, `_Decorative`, `_Half`, `_Stairs`, `_Roof`, `_Fence`; pipes `Metal_Copper_Pipe_*`,
  `Metal_Bronze_Pipe_*`, `Metal_Gold_Pipe_*`; `Rock_Gold_Brick` and its shapes; `Rock_Crystal_Purple_Block`, `_Cyan_`, `_Yellow_`, `_Blue_`. **[jar]**
- A gear picture for particles: `Particles/Textures/Shapes/Gear.png`. Particle systems: `Firework_GS`, `Teleport`, `Dust_Sparkles_Light`. **[jar]**

## Builds and vehicles (Pull #27)

- Crystals named `Rock_Crystal_<color>_Large` need a full block under them, and give light. `Furniture_Temple_Light_Brazier` has a Use interaction. **[jar]**, placed **[server]**
- `cs.getChunkSectionReferenceAtBlockAsync(x, y, z)` loads one section of 16 blocks. With nobody near it unloads quickly, so join all the loads and build right after in `world.execute`. **[server]**
- A turning part of a vehicle: `Idle.blockyanim` with 3 keys of 120 degrees, linear (Hytale does this in `Campfire_Spinning.blockyanim`). **[jar]**, not seen in game
- Several turning parts: each needs a node name of its own in the model and its own entry in the animation (`Gear_Front`, `Gear_Left`...). **[jar]**, not seen in game
- A block that isn't a full cube (pipe, crystal, half block) is no ground for `PortalFrames.groundY`; a full metal block is. Look for the ground with `Builds.groundUnder`, or a build climbs on itself.

## Particles and sky (Pull #26)

- One burst: `"SpawnBurst": true` with the same number in `SpawnRate`, `TotalParticles` and `MaxConcurrentParticles`. `Color` goes inside the frames of `Animation`. A `.particlesystem`
  places its spawners with `PositionOffset`, and can wait with `StartDelay`. Render modes: `BlendAdd`, `BlendLinear`, `Erosion`, `Distortion`. **[jar]**
- Flat on the ground: `ParticleRotationInfluence` `None` and `Rotation` X 90 in `InitialAnimationFrame` (Hytale does this in `Cosmetic_Partner3_Gear`). Turning: `Rotation` Z from frame 0 to 100. **[jar]**
- An effect that is sent again and again overlaps itself. A gear with 8 teeth that turns an eighth per send looks like one gear. **[not tested]**
- `Stars` of a weather is one round dome picture, 2048 by 2048, not see-through; a night `SkyTopColors` with alpha 00 shows it fully. Own pictures go under `Common/Sky/`. **[jar]**, loads **[server]**
- A `.blockymodel` box finds its picture with `textureLayout.<side>.offset` in pixels; a wider texture keeps the old offsets, so boxes can be added on the right. **[server]**
- Reading Hytale's `Assets.zip`: Git Bash's `unzip` doesn't match folders with `*`. `C:/Windows/System32/tar.exe -xf Assets.zip -C out Server/Particles` unpacks a whole folder in 3 seconds.
- **`Opacity` in `InitialAnimationFrame` must be above 0:** the values in `Animation` multiply it (scale too; rotation adds), so 0 = never seen. Fade in with frame 0 of `Animation`. None of Hytale's 2516 does 0; eight of ours did until Pull #29. **[jar]**
- **A particle system is only drawn within its `CullDistance`** (blocks from the player). Hytale uses 30 to 3000. Our border had 64, so nobody saw it from the middle of an island. `BlendAdd` hardly shows against a bright sky; `BlendLinear` does. **[jar]**, new look **[not tested]**

## Shapes of light for one player (Pull #30)
- The packet `DisplayDebug(shape, matrix, color, seconds, flags, null, opacity, null)` draws a cube, ball, cylinder, disc, text and more on one player's screen, without blocks or particles:
  `player.getPacketHandler().write(packet)`. Hytale sends it that way to one player for its wilderness areas (32 wide cubes, opacity 0.1). `DebugUtils` sends to the whole world. **[jar]**, look **[not tested]**
- The cube is 1 wide with its middle at 0: `new Matrix4d().translate(middle).scale(size)`, then `Matrix4dUtil.asFloatData` (16 numbers, else the game ignores it). Colors are 0 to 1. Flags: 1 fades out,
  2 no edge lines, 4 no faces. The game takes it away after `seconds`; `ClearDebugShapes` takes all of them away at once. No permission or setting that hides them was found. **[jar]**
- One see-through wall against a bright sky is hard to see: use solid bars, and make them thicker further away (0.3 at 30 blocks, 3 at 300). Drawn with `BorderPreview.java`. **[outside]**
- Quick look in the game, for an operator: `/debug shape cube`. **[jar]**
- **Setting a block to empty leaves its water or lava:** that lives in a `FluidSection` of its own. Clear both (`fluids.setFluid(x, y, z, 0, (byte) 0)`), and look again after a while: what's left flows on. See `build/IslandBuilder`, `build/OldWater`. **[server]**
- **How busy a world is:** `world.getBufferedTickLengthMetricSet().getLastValue()` = nanoseconds of real work in the last tick, our `world.execute` jobs included, the waiting between ticks not. `getTickStepNanos()` = what a tick may take (33 ms). See `build/BuildPace`. **[server]**
- **The game already limits how much land a player loads** (`ChunkTracker`: sections per second and per tick, for each player). Walking over land cost 1 to 4 ms of 33 a tick, so nothing of ours has to slow it. **[server]**
- The builder fills only the land that was already saved. The rest of a new island is made by the world generator when somebody comes near. Deleting goes through all of it: 33 minutes for 3000 wide. **[server]**
- An entity can only be put in land that is loaded: load it first (`PortalFrames.ensureLoaded`). **[server]**
