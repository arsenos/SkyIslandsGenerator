# Prefabs and realistic scene drawings

Checked Dec 26, 2026, server 0.8.3. Tools, item list and first build live in `C:\SkyIslandsScenes` (outside Git, because they hold Hytale's and the mods' data).

## The look (Sam, Dec 26, 2026)
- Builds follow **pristine cyberpunk** on top of Clockwork: clean, polished, neon lines and lit panels, gold and copper frames, purple and teal glow, night sky, the wardens' lore (`lore/ShrineService`). Codes: `CLAUDE.md`, "The look".
- Exact item names only, from Hytale and all the server's mods.
- **In cement: our palette as blocks.** Navy `N1F_Wood_Bluewood_Planks`, `_Decorative`, `_Ornate` (purple and teal mosaic), `Rock_Runic_Teal_Brick` (the names mislead: `Rock_Runic_Dark_Brick` is LIGHT blue); gold `Rock_Gold_Brick_Smooth`, `_Decorative`, `_Ornate`; copper `Metal_Copper_Smooth`; purple `NoCube_Neon_Block_Purple`, `Rock_Crystal_Purple_*`, `Wood_Redwood_Roof_*_Purple`; teal `Furniture_Cybercity_Windows_*`, `Rock_Crystal_Cyan_*`, `NoCube_Neon_Block_Cyan`; near-black `Wood_Blackwood_Ornate` (gold inlay); clean neutral `Rock_Marble_Brick_*`. `Rock_Aqua_Brick*` is dark GREEN, not navy: an average color fooled us, so look at the icon too. Navy cloth: `Cloth_Roof_Blue_*`. **[jar]**
- Cyber pieces: `Furniture_Cybercity_Sign_Tea`, `_Sign_Fruit`, `Furniture_Cybercity_Windows_*` (lit panels, Hytale's own), `N1F_Lights_Kitchen_Cabinetlight1..9_<color>` (thin light strips), `N1F_City_Commerce_Register01`, `Purple_Crystal_Lights`, `Cyan_Crystal_Lights`. **[jar]**
- `Big_Cog` picks one of three pictures by chance, two of them rusty: not for a clean build. **[jar]**

## Items
- 10,733 item names: 3,925 from Hytale, 6,808 from 35 mod packs; 9,925 files have their own `BlockType`. Whole list with pack, light and turning: `C:\SkyIslandsScenes\ITEM-NAMES.csv`. After a mod change run `cat.py`, `hb.py`, then `names.py`. **[outside]**
- An item with `Parent` takes over everything it doesn't say itself. A state is written `*Name_State_Definitions_State` in a prefab. **[jar]**

## `.prefab.json`
- `version` 8, `blockIdVersion` 11, `anchorX/Y/Z`, `blocks` (`x y z name`, and when needed `rotation`, `filler`, `support`, `components`), and in some files `fluids` (`name`, `level`) and `entities`. `Empty` is a block name too. **[jar]**
- `rotation` = yaw + 4 x pitch + 16 x roll, each 0 to 3 (`RotationTuple.index`). Yaw 1 turns +z (south) to +x (east). Yaw was checked on Hytale's stalls; pitch and roll directions were not. **[jar]**
- A block bigger than one cell also needs its other cells: same name and rotation, plus `filler` = x + 32 z + 1024 y, each counted from the main block in 5 bits (-1 = 31). Tested on 700 Hytale prefabs: 4,707 of 4,707 right. The size comes from `HitboxType` (`Server/Item/Block/Hitboxes`). **[outside]**
- Good examples: `Server/Prefabs/**/Marketstall`, `Deco_Stalls`, `Kweebec_Market_001`.
- Loading one of ours in the game: **[not tested]**

## Block shapes (`.blockymodel`)
- 32 points = 1 block, origin in the middle of the floor. Children hang on the parent's middle, so with its `offset`. Picture parts: `offset`, `mirror`, `angle` (90, 180, 270 turn around the offset). `stretch` changes the size, not the picture. 16 items drawn and compared by eye with their own icons. **[outside]**

## Drawing a scene
- `blender -b --factory-startup -P C:\SkyIslandsScenes\scene.py -- job.json` draws any `.prefab.json` (Blender 5.3, Cycles on the graphics card, 4 pictures at once in 20 seconds). The job file: `prefab`, `out`, `eye`, `look`, `fov`, `night`, `size`, `samples`. `stall.py` makes a build, checks names and collisions, and writes the prefab and the jobs. **[outside]**
- `py.sh` runs Blender's own Python; there is no other Python on this PC. `sheet.py out.png 16 'regex'` makes a sheet of item icons to choose from. **[outside]**
- Not drawn yet: water (`fluids`), entities, moving parts, the game's own light and fog. Grass gets one fixed green.

## Craft rules for a build (studied Dec 26, 2026)
- **Stone and marble:** stepped base, column = foot (`_Pillar_Base`), shaft (`_Pillar_Middle`), gold head; then a decorated beam, then an eave one block out on brackets. Upside-down stairs as a bracket on a south face: `rotation` 10 (8 = upside down, + yaw).
- **Floor:** a field, a thin gold line, a border, one centerpiece with room around it.
- **Wood:** posts and beams stay visible, planks fill between them; `Wood_Blackwood_Ornate` for the beam, `Blackwood_Versailles` for floors.
- **Cyberpunk:** dark base, two glow colors at most, signs that stick out, light strips along edges, lit panels set back in the wall. No long run of one block.
- **Hytale's own rich builds to learn from:** `Slum_Market_001` (82 different blocks, pipes, awnings in layers), `Outlander_Houses_Tier3_002`.
- Several drawings at once need a picture folder each (`scene.py` does this now), else their pictures get mixed.
- A block with an `All` picture next to `UpDown`/`Sides`: `All` wins (seen on the icon of `N1F_Wood_Bluewood_Ornate`). **[outside]**
- Making a build: `kit.py` (`put`, `finish`: checks names, collisions and doubles, adds the extra cells of big blocks), `market.py` (second stall, 919 blocks), `draw.sh job job ...` (several drawings at once), all in `C:\SkyIslandsScenes`. **[outside]**

## Ideas and references (Sam, Dec 26, 2026: "note your ideas and references also in skill")
Ideas used in the Warden's Night Market (`market.py`):
- **Story:** a warden's shop. The big gear with the purple heart behind it "keeps the watch", like the shrines; crystals on marble plinths guard the steps; a telescope looks for the lost lands.
- **Layers from the ground up:** navy stone base with a line of light, white marble platform with gold corners, checker floor, gold field with a mosaic row, marble columns, black and gold beam, marble brackets, neon along the eave, purple roof with gold ribs, gold ridge, gear.
- **Clean, not dirty:** cyberpunk's glow, signs and pipes, without its rust and trash. White marble makes the neon look cleaner.
- **Life:** goods on the counter, stools, crates, books, lamps, two signs that stick out, copper pipes behind.

Ideas not built yet: a rounder gear with more teeth and stairs for the curves; bigger plants; a cloth awning in navy; a second stall in teal, so a row of them alternates; a marble street with light strips between them.

What each reference is good for (titles and summaries from web searches; not every page was read whole):
- Cyberpunk: [markets and cityscapes in LEGO](https://htbi-moc.com/blogs/ideas/how-to-build-cyberpunk-lego-markets-and-cityscapes) (stalls, signs, layers), [Neon Alley](https://www.curseforge.com/minecraft/mc-mods/neon-alley) (neon in blocks), [how Night City was built](https://domusweb.it/en/architecture/gallery/2020/12/21/night-city-how-the-cyberpunk-2077s-megalopolis-was-built.html) (building styles), [cyberpunk colors](https://www.media.io/color-palette/cyberpunk-city-color-palette.html). Our own palette always wins.
- Marble, stone, wood: [parts of classical buildings](https://www.worldhistory.org/article/486/a-visual-glossary-of-classical-architecture/) (base, column, head, beam), [floor medallions](https://stonetiledepot.com/collections/medallions?page=1) (centerpiece and border), [dougong](https://en.wikipedia.org/wiki/Dougong) (stacked wooden brackets under a roof).
- Building in Hytale: [The Spike's guide](https://www.thespike.gg/hytale/beginner-guides/building), [HostedGG's guide](https://hostedgg.com/blog/hytale-building-guide).
