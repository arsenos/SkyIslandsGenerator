# Pull #46, version 0.34.1

One change, Sam's yes on Dec 26, 2026: "bug" in the place of "bogue" in French, on Discord and in the mod.

## What changed
- Every French text of the mod says "bug": the rules board in the lobby, `/i rules`, `/bug` and its page, the message after a bug report, the tickets on Discord, the command guide and the feature list.
- Your server keeps its own copy of the rules board and of the French rules. That one line changes by itself at the start, only if nobody edited it.
- The tickets look for the French channel `bugs`. If there is only a `bogues`, they still use that one.
- `/bogue` still works, but it isn't shown any more. The French name is `/bug`, like the English one.

## Checked
- The build and the automatic tests. The ticket test ran twice: once with a channel called `bugs`, once with `bogues`.
- On the test copy, with the other mods: it starts, and the saved board and rules files got the new line.

Last gate passed before the live server: 6.

## Only the game can show
`/testlist`: "Bug, in French too". Tickets on Discord stay off until the bot token is in.

## How to undo
Undo this pull's merge on GitHub and build again. The two saved lines (`lobby-boards.json`, `rules-fr.txt`) then keep "bugs".
