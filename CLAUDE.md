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
- After that: Pull B (land and decor), then Pull C (water, biomes, structures). Each waits for Sam's go.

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
- Island shape changes only apply to islands made after `terrainV17SinceMillis` (`SkyGrid`, `config.json`); older
  islands must keep generating exactly as before, because their terrain is made as players walk into it.
