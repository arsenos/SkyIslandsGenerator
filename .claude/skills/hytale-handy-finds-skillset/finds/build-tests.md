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
- `libs/HytaleServer.jar` is the same file as the server's. Check that after a server update.
- **Is a method really used?** Unpack the jar outside the repo and search the class files for the name: `grep -rl PlayerInteractEvent folder`. Only the class
  itself found = nobody fires it.
- **Read what a class does:** IntelliJ's decompiler, on class files unpacked outside the repo:
  `java -cp "<IntelliJ>/plugins/java-decompiler/lib/java-decompiler.jar" org.jetbrains.java.decompiler.main.decompiler.ConsoleDecompiler In.class outfolder`
- Names in `Assets.zip`: `unzip -l Assets.zip > list.txt` once (64,000 lines), then `grep` in the list.
- Keep new logic in plain Java classes without Hytale imports: those can be tested here. The rest only in game.
- Files have mixed line ends (CRLF and LF). Git's warnings about them are harmless.
- `.idea/vcs.xml` isn't ours to commit.
- What Sam must test in game is in `PULL-22-REPORT.md`, section 6.

## Reading the server's log from the mod
- Hytale's logger never reaches `java.util.logging` handlers. `HytaleLoggerBackend.subscribe(CopyOnWriteArrayList<LogRecord>)` adds every line of the
  whole server to that list, so give it a subclass whose `add` filters and keeps nothing (`checklist/ErrorTail`). `unsubscribe` at the stop. **[ran]** (ChecklistTest)
- An Island Licence handed out loose is taken back within 5 seconds: use `IslandLicences.forTester`.
