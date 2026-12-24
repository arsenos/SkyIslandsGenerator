# Sky Islands: notes for Claude

## What this is
Sky Islands is a Hytale server mod (Java, built in IntelliJ with Gradle) for Sam's server
"The Floating Isles". The Hytale jars are not in the repo (`*.jar` is gitignored, and
`libs/HytaleServer.jar` is a compile-only dependency), so the mod can't be built here.
Builds and tests happen on Sam's PC.

## Where it stands
- Last merged: Pull #15, version 0.9.0, PR #15 (Dec 22, 2026).
- PR #16 only added this file. Pull #17, version 0.10.0 (Dec 24, 2026): island licence, pterodactyl fix,
  creator menu and map fixes, new shapes. Not compiled or tested in game before the PR was opened.
- Pull #18, version 0.11.0 (Dec 24, 2026): Pull B, land and decor (mountains, ravines, boulders, cave entrances, grass and
  flowers, hanging plants, spawn areas), built on top of #17. Not compiled or tested in game before the PR was opened.
- Pull #19, version 0.12.0 (Dec 24, 2026): Pull C (water, biomes, structures), built on top of #18. PR #19 holds all three:
  Sam merges only that one, with a normal merge commit. Not compiled or tested in game before the PR was opened.

## Rules for any Claude working here (Sam's rules)
- Execute no mod code changes until Sam says go.
- Naming: say "Pull #N". Pull N must equal PR #N. 8 to 12 items per pull, one PR per pull.
- Every PR gets a full plain-words description listing every item and what changed.
- Every player-facing text in English and French.
- Every in-game list should get a UI menu, not chat text, where possible.
- Save usage: one thread per job, one agent, no helpers. Read this file, not old chats.
- Sam has a short memory: keep decisions written down, and give short recaps when picking a
  topic back up.

## Saving usage
- Keep build and command output short: build with `gradlew -q build`, and pipe long output
  through `tail` so only the end and the errors show.
- Name the exact files to change instead of searching the whole project.

## Repo layout (from a look on Dec 24, 2026)
- `build.gradle`, `settings.gradle`, `gradlew`: Gradle build, Java 25 toolchain.
  Build command (on Sam's PC): `gradlew build` (unsure if he builds from IntelliJ instead).
- `src/main/java/com/skyislands/`: the live source. `SkyIslandsPlugin.java` is the main class.
  One folder per feature, for example `worldgen`, `grid`, `command`, `ui`, `whales`,
  `licence`, `balloons`, `clouds`, `protect`, `economy`, `lobby`.
- `src/main/resources/`: `manifest.json` (plugin info), `whatsnew.json`, `Server/` and
  `Common/` assets (models, NPCs, UI, particles, weather), `lang/` (French text).
- French text: `lang/fr-messages.txt` and `lang/fr-ui.txt`, loaded by `social/Fr.java`,
  which looks up the English line and swaps in the French one.
- Version is set in four places, keep them in step:
  `build.gradle` (`version`), `SkyIslandsPlugin.java` (`VERSION`, which also names the pull),
  `manifest.json` (`Version`) and `whatsnew.json` (`version`).
- `server-scripts/`: Windows scripts for running and backing up the server.
  `SERVER-GUIDE.md`: notes for running the public server. `tools/`: island preview tools.
- No tests folder yet (`src/test` doesn't exist).
- Probably not live source, leave alone unless Sam asks (unsure what each is for):
  the root `SkyIslandsPlugin.java`, `backup-src-*`, `src-myedits-*`, `src-old-*`, `_deploy/`,
  `ap*.txt`, `m2part*.txt` (these look like packed archives), `next-batch.md` (older notes).
- Island terrain has versions, by the island's creation time: `terrainV17SinceMillis`, `terrainV18SinceMillis` and `terrainV19SinceMillis`
  (`SkyGrid`, `config.json`). Older islands must keep generating exactly as before, because their terrain is made as
  players walk into it. The Pull #18 land options live in `worldgen/LandV18.java`; `CreatorTerrain` calls it only for new islands.
  Pull #19 is in `worldgen/WaterV19.java` (rivers, lakes, ponds, sea), `MixV19.java` (biome mix) and `StructuresV19.java`.
- A new biome: `CuratedBiome`, then every `switch` in `BlockPalette` (blocks, decor, plants, looks, meadows, tint), `noFlowers` in
  `IslandCreatorPage` and `snowOk` in `CreatorTerrain`, and its French name.
- New island options: add a boxed field at the end of the `IslandSettings` record (null = saved before it existed), a default in
  `normalized()`, a `Field`, a row, help and values in `IslandCreatorPage`, and the French in `lang/fr-ui.txt`.
