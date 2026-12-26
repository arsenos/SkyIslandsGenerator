# Workflow gates: how a change gets proven before Sam's game

Adapted from the guide "How to build Hytale mods with Claude without spinning your wheels" (kept in Sam's OneDrive, not in the repo). Only the parts that fit this project are here. Everything that already works in the repo is marked with the tool that does it.

## The gates, in order

A change passes each gate before the next. Say in the pull's report and in the handoff the **last gate passed**. "It loads" is gate 5, not "it works". Looks, feel and controls count as unproven until Sam has seen them in the game.

| # | Gate | What it means here | Tool or file that does it | Stops |
|---|---|---|---|---|
| 1 | **Possible?** | Find the real Hytale class, method or asset the idea needs. Mark where the fact came from. | `find.sh`, the decompiler, `Assets.zip` list, `hytale-handy-finds-skillset` | Building on a guessed name (it broke Pull #19) |
| 2 | **Picture** | A drawing or preview Sam can mark keep, change or drop. | `BuildPreview.java`, `BorderPreview.java`, `Previews.java`, `UiPreview.java`, the "Clockwork previews" folder | Building the wrong thing well |
| 3 | **Look close** | Render with the real block shapes, from every side and up close. | `ModelPreview`, `PagePreviews`, `WorldArt.java` | Things that look fine from far away |
| 4 | **Checks** | Scripts for what eyes miss. | `build.sh`, `tests.sh` (`tools/pull-22-tests`), `FrenchTest`, `GuideTest`, `NextMenuTest`, `HopTest` | Compile errors, missing French, missing `commands.json` entries, dead menu buttons |
| 5 | **Test copy** | Boot the server on the test copy (`C:\SkyIslandsTestRun`) and read the log. Run the Testing Checklist (`/testlist`, F10). A plugin inside a copy of the jar can act as a pretend player. | `test-and-install.md`, `checklist/`, the "test plugin in a copy" trick (ran, see `build-tests.md`) | Crashes, dead buttons, stacked builds, lost saves |
| 6 | **Together** | Boot the test copy with the other mods loaded. Look for clashes. | Not written down yet (see "Open" below) | Two mods that work alone and break each other |
| 7 | **Sam's game** | Only with Sam's yes. Back up, then PMBBSR. Sam gets a short try list, each line tick or X. | `PMBBSR.bat` (only when Sam types it), `IN-GAME-TESTS.md`, the "section 6" lists in each `PULL-N-REPORT.md` | How it looks, moves and feels |
| 8 | **Log it** | Fix the X's, bump the version in its four places, write the pull report, update the Discord feature list and Notion. | `PULL-N-REPORT.md`, `TEST-RESULTS.md`, `discord-features.json`, CLAUDE.md "Where it stands" | Lost history, "you said it worked" loops |

## The habits from the guide that we add

- **Name the gate.** Every pull report and handoff says which gate was the last one passed, and which were skipped and why. If a gate can't run where Claude is working, say so; don't go quiet.
- **Two failed fixes, stop.** After two failed attempts at the same problem, write down what is known, what was tried and what is still unknown, then change approach. Read the actual error before changing code.
- **Short feedback steers.** "It doesn't go down" is a good report. Ask for the exact symptom, the screenshot or the log line.
- **One piece per thread.** One pull, one agent, one branch (already Sam's rule in CLAUDE.md). Finish one before starting the next.
- **Handoff at the end.** Each finished pull leaves a handoff in its report: what works and how we know, what is not checked yet, what is broken, what was tried and failed, the files and how to undo them, the next step, and what it waits on.
- **Save at each milestone,** not only at the end, in case a usage limit is hit.
- **Make it a script if it is done twice,** and note the script in the relevant report.

## Facts: labels

The skill's labels stay: `[jar]`, `[code]`, `[ran]`, `[outside]`, `[server]`. Add one: **`[game]`** = seen in Sam's real game. A guess is never written as a fact.

## What we already had (so nobody rebuilds it)

- A private server from our own copy of the game: `test-and-install.md` has the Java 25, `--auth-mode offline`, `--bind` and `--mods` command, marked `[server]`.
- Pretend-player testing: the Testing Checklist, `checklist/`, and the copy-of-the-jar test plugin.
- Build, tests and French checks: `build.sh`, `tests.sh`, `FrenchTest`.
- Picture tools and the try lists: `IN-GAME-TESTS.md` and the section 6 list in each pull report.

## Open (not decided, not built)

- **Gate 4 checks the guide suggests and we don't have yet:** "every block touches its neighbours", "a player can walk to every floor", "no two mods contain the same file path". Worth a script if build-building work grows.
- **Gate 6:** no written record of how the test copy runs with the other mods. Write one down the first time it is done.
- **Tracked Hytale files:** the guide says never to publish Hytale's own files. `_deploy/` (for example `Gondola.blockymodel.bak-full` and the `.tar.xz`) is in git. Check whether those are Hytale's files before the next push. Not changed here.
