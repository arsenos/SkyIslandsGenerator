# Build, tests and looking things up

All scripts run in Git Bash from the repo's folder on Sam's PC. They need a JDK 25 in `~/.jdks` (or `JAVA_HOME`).

| Command | What it does |
|---|---|
| `bash .claude/skills/hytale-handy-finds-skillset/scripts/build.sh` | Quiet offline build: "build exit 0", or only the errors |
| `.../scripts/tests.sh` | Compiles and runs all of `tools/pull-22-tests` side by side: one line per test |
| `.../scripts/tests.sh com.skyislands.cards.CardsTest` | Only that one |
| `.../scripts/find.sh VoiceModule` | The class's full name and its public methods, from `libs/HytaleServer.jar` |
| `.../scripts/find.sh VoiceModule mute` | Only the lines with "mute" |
| `.../scripts/find.sh EconomyProvider "" copy.jar` | The same in another jar |

- Build first, then the tests: they use the built classes.
- `FrenchTest` also finds texts shown without asking for the French and French texts with English left inside. `-Dfrench.dump=<file>` writes every text with its
  French: make one before and one after a change to `Fr` and compare them. `PagePreviews` names French texts that don't fit or need much smaller letters. **[outside]**
- `ModelPreview model.blockymodel texture.png out.png 3 -38 [tilt]` draws a model: the 5th word turns it, the 6th looks from above or below. `PagePreviews <folder> checklist 1` with `-Dgroup=menus -Dfrom=20` draws another part of the test list. **[outside]**
- **Before choosing a distance, read how high things really fly:** I took 48 blocks for F, but whales' decks pass 100 to 190 blocks above the ground. The code that places them had the answer. **[outside]**
- Something in the world for one player (Pull #30): `tools/clockwork/BorderPreview.java` draws the walls of light from the player's eyes, with the very pieces the mod sends. The first look by day was a pale haze: seen in
  the drawing, not in the code. **[outside]**
- `libs/HytaleServer.jar` is the same file as the server's. Check that after a server update.
- **Hytale's version:** `unzip -p libs/HytaleServer.jar META-INF/MANIFEST.MF | grep Implementation-Version` says 0.8.3. **[jar]**
- **Check an id fast:** compare it with the file names under `Server/Item/Items/` and `Server/Item/Block/` in `Assets.zip`, without `.json`. Our `SkyIslands_*` items are in our own pack, not there. **[jar]**
- **Is a method really used?** Unpack the jar outside the repo and search the class files for the name: `grep -rl PlayerInteractEvent folder`. Only the class
  itself found = nobody fires it.
- **Read what a class does:** IntelliJ's decompiler, on class files unpacked outside the repo:
  `java -cp "<IntelliJ>/plugins/java-decompiler/lib/java-decompiler.jar" org.jetbrains.java.decompiler.main.decompiler.ConsoleDecompiler In.class outfolder`
- Names in `Assets.zip`: `unzip -l Assets.zip > list.txt` once (64,000 lines), then `grep` in the list.
- Keep new logic in plain Java classes without Hytale imports: those can be tested here. The rest only in game.
- Files have mixed line ends (CRLF and LF). Git's warnings about them are harmless.
- `.idea/vcs.xml` isn't ours to commit.
- What Sam must test in game is in `PULL-22-REPORT.md`, section 6.
- Terrain tests need a real date for `createdAtMillis` (`TerrainTest.DAY`): with a small number the looks, shores and caves from before Pull #17 are used, so the test passes without checking what players get.
- Things that wait for a player can be built on the test copy without one: put a class `extends SkyIslandsPlugin` in a copy of the jar, point `Main` in its `manifest.json` to it,
  load the sections, call the builder with reflection and write the blocks to a file. That found old gates stacked over the new one. Never commit it. **[ran]**

- **The real lobby without a player (Pull #38):** a second test folder with the newest backup of the live server, hard links to `Assets.zip` and `HytaleServer.jar`, and a copy of the jar whose `anyPlayerNear` says yes.
  Compare the blocks before and after: it found a board standing on its old self. With nobody online the land goes to sleep between two looks, so keep it loaded (`ensureLoaded` every 250 ms). Take webhook links out first. **[ran]**
- A Java error in a plain test can be hidden (Hytale's logger takes the error output): start its `main` from a small class that catches and prints. **[ran]**

## Discord bot (Pull #38)
- `moderation/DiscordTickets`: gateway over `java.net.http.WebSocket`, intents 0, buttons and forms only. A private thread is type 12; who manages threads can see it. Form questions have at most 45 letters, 5 per form. `TicketsTest` plays Discord. **[ran]**, with the real Discord **[not tested]**

## Reading the server's log from the mod
- Hytale's logger never reaches `java.util.logging` handlers. `HytaleLoggerBackend.subscribe(CopyOnWriteArrayList<LogRecord>)` adds every line of the
  whole server to that list, so give it a subclass whose `add` filters and keeps nothing (`checklist/ErrorTail`). `unsubscribe` at the stop. **[ran]** (ChecklistTest)
- An Island Licence handed out loose is taken back within 5 seconds: use `IslandLicences.forTester`.

## Sam's own game on the test copy (Pull #32)
- A server with `--auth-mode offline` refuses real players ("offline mode is only valid in singleplayer"). `offline` with `--singleplayer` crashes at the start without a token that only Hytale's launcher gives. **[server]**
- `--auth-mode insecure` starts fine, but the normal game refuses it: "Server requires development mode which is not supported in this build". **[game]**
- So a real game only joins with `--auth-mode authenticated`, as `C:\SkyIslandsTestRun\run-sam.sh` does, on `--bind 127.0.0.1`. That server needs its own login: `/auth status` shows it, `/auth login device` starts it, and Sam approves it himself. **[jar]**
- Pretend players still need `--auth-mode offline` (`run.sh`). **[server]**
- **The daily restart at 5:00 is on in the test copy too** (`social.json`, `dailyRestartEnabled`): a long run over the night stops there. **[server]**
- **Building away from Sam's PC works** with Java 25 and `HytaleServer.jar` in `libs/` (never commit it): `gradlew build`, or plain `javac`. Set `LC_ALL=C.UTF-8` for the tests on Linux. `AssetsTest` needs `Assets.zip`. **[ran]** (Pull #49)

- A list that stays at its newest line: `AutoScrollDown: true` on a scrolling Group (Hytale's own Chat.ui uses it with `BottomScrolling`; checked Dec 27, 2026). Not every property is in Assets.zip's .ui files: the game's own screens are in `%APPDATA%\Hytale\install\release\package\game\latest\Client\Data\Game\Interface`.
