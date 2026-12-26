# Pull #46, version 0.34.1

Two changes. Sam's yes on Dec 26, 2026: "bug" in the place of "bogue" in French, on Discord and in the mod. And his report the same day: "I had a hard time having 2 on", about the English and French chat keys in My settings.

## The chat keys
- **What went wrong:** the key told the server "switch this chat", not "turn it on". A press that counted twice, or a second press while the answer was slow, switched it back. The page also attached its keys again after every change, so one press could count more than once. And Hytale's server ignores every click until the player's game has confirmed the change before it: that is the lag.
- **Now:** a key says exactly on or off, so pressing it again changes nothing. The keys are attached once, and each change sends less to the game.
- The same goes for Island music and Key hints on that page.
- One of the two chats still always stays on, as before.

## The word
- Every French text of the mod says "bug": the rules board in the lobby, `/i rules`, `/bug` and its page, the message after a bug report, the tickets on Discord, the command guide and the feature list.
- Your server keeps its own copy of the rules board and of the French rules. That one line changes by itself at the start, only if nobody edited it.
- The tickets look for the French channel `bugs`. If there is only a `bogues`, they still use that one.
- `/bogue` still works, but it isn't shown any more. The French name is `/bug`, like the English one.

## Checked
- The build and the automatic tests. New: `ChatKeysTest` presses every key from every start, 1 to 4 times, and 20,000 times at random. It also plays the old way, and gets the bug. The ticket test ran twice: once with a channel called `bugs`, once with `bogues`.
- On the test copy, with the other mods: it starts, and the saved board and rules files got the new line.

Last gate passed before the live server: 6.

## Only the game can show
`/testlist`: "Both chats on" and "Bug, in French too". That Hytale's game counts a press twice when a key is attached twice is likely, not proven: nobody could press the keys in a real game here. Tickets on Discord stay off until the bot token is in.

## How to undo
Undo this pull's merge on GitHub and build again. The two saved lines (`lobby-boards.json`, `rules-fr.txt`) then keep "bugs".
