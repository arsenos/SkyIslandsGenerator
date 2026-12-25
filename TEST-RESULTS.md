# Test results: Pull #22, version 0.14.0

Date: 2026-12-25. Branch `pull-22`. Tested on Sam's PC, outside the game. Nothing was merged. The live server was not touched.

## Summary in plain words

- The mod builds, and all 12 test programs pass.
- The mod starts on the test server copy (`C:\SkyIslandsTestRun`) and says it is running.
- **One bug found and fixed:** a damaged state file stopped the feature list on Discord from ever updating. See section 3.
- Nothing has been checked **in the game** yet. That list is in `IN-GAME-TESTS.md`.

## 1. What ran

| Check | Result |
|---|---|
| `gradlew build --offline` (JDK 25 from `C:\Users\arsen\.jdks\openjdk-25.0.2`) | Passes, 0 errors |
| `tools\pull-22-tests\run-all.bat` (12 test programs) | **All 12 pass** |
| JSON files `manifest.json`, `whatsnew.json`, `discord-features.json` | Valid |
| Version `0.14.0` in `build.gradle`, `SkyIslandsPlugin.java`, `manifest.json`, `whatsnew.json` | Same in all four |
| Test server (copy, 0.14.0 jar) starts | Loads SkyIslands 0.14.0, "is running", stopped cleanly |
| Zero-filled files in the repo (committed files) | None |

## 2. The 12 test programs

| Program | What it checks | Result |
|---|---|---|
| DiscordTest | Feature list and news posts, with a pretend Discord. Retries, refusals, one link per language | All ok |
| CardsTest | Character and Island Cards: texts, borders, moods, pictures | All ok |
| PicturesTest | Avatar pictures with a pretend service, picture sizes, `.ui` files against the Java | All ok |
| RandomizeTest | Each creator section's Randomize button changes only its own section (24,000 rolls) | All ok |
| ModTimeTest | `/mod tempban` limit (7 days), bad numbers | All ok |
| MarketMoneyTest | Money adapter: a slow answer is kept, a refusal is a failure, nothing blocks | All ok |
| ModMuteTest | Names, the reason clean-up, chat mute that the voice follows, saved bans across a restart | All ok |
| AssetsTest | 417 block, item, creature, sound and particle names against Hytale's assets | 0 wrong |
| CommandsTest | 934 mentions of commands in texts and buttons | 0 refused |
| FrenchTest | 1365 player texts, each with a French line | 0 without French |
| LogicTest | Board lines, portals and other logic | All ok |
| TerrainTest | 84 new islands in 21 biomes; old islands still match their saved baseline | 0 wrong |

## 3. Bug found and fixed

**Feature list on Discord stopped at every start.** The file `discord-features-link.json` held 374 bytes of zeros. The cut-off session left it that way. The log said only `could not be updated (IllegalStateException)` and tried again at each start.

- Fix (`social/FeaturePosts.java`): a file that is not a JSON object is moved to `discord-features-link.json.damaged`, a fresh file with empty links is written, and the log says so.
- Nothing is posted twice. The old posts are still in the `.damaged` file. Paste the two webhook links into the new file again.
- Test added: `DiscordTest` ("damaged state file"). It failed before the fix and passes after.
- Commit `a4bda84`.

## 4. Other things the test-server run showed (not bugs in the mod)

- Discord answers 404 for the feature list, the news posts and the online/offline posts. The test copy's webhook links are fake, and the log says to check them. Expected on the test copy.
- Market: "EssentialsPlus economy isn't available". The test server has no EssentialsPlus economy, so buying waits. Expected here.
- Other mods print "does not specify a target server version" and one "missing or invalid manifest.json" warning. Not ours.
- Hytale prints `[SERR] Reallocate` lines at start. They come from the engine, not from SkyIslands.

## 5. Left as they are, and why

- **Test-folder files zeroed by the cut-off:** `C:\SkyIslandsTestRun\run-discord.sh`, `discord\hosts.txt`, `discord\d.cer`, `discord\server.p12`, `discord\trust.p12`. They belong to the pretend Discord on the test copy only. Not in Git.
- **Other state readers:** about 20 files read their JSON with the same pattern as the feature list. Most sit inside a try block, so a damaged file gives a log line rather than a stop. Only the feature list was checked one by one in this session.
- **Stopped processes:** no test server or pretend Discord was running at the start. The only other java process is Gradle's own daemon, left running.

## 6. Not tested here (only Sam can)

- Anything that needs the game client: cards on screen, pictures, menus, chat line, market purchases, moderation, balloons, turkey egg, block names in the game. See `IN-GAME-TESTS.md`.
- Real Discord posts. Only the pretend Discord and the 404 path were tested.
- The real EssentialsPlus economy. Only the adapter was tested, with a stand-in.
- Crafthead pictures: two real skins were fetched in this session (the two test accounts). Eight other ids found in the logs had no skin, so they were not used.
