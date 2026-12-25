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
- Changing a name must not change old islands: see the terrain versions in `CLAUDE.md`.

## Animals
- **No farm turkey:** there's a model, but no `Livestock_Turkey` role. The egg was taken out in Pull #22. **[jar]**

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
