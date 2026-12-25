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
