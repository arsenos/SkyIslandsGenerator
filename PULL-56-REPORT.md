# Pull #56, version 0.37.5: the arrival, the trailer and the World tab (Dec 27, 2026)

Four rows of Sam's list, checked against his video of Dec 27.

- **"Boat ride is jumpy."** Two causes. The boat itself shook: measured in the video, it dropped back and jumped forward again several times a second while the land stood still. The server moved it every 50 ms, which doesn't fit its 30 steps a second; now it moves in every step. The camera also stopped at each of the six views and then swung fast. The views and their order are the same, but the stops are short and the swings longer and more even. The view of the lobby from above comes slowly closer now; it stood still.
- **"Not dropped properly, stood in mid air."** The game doesn't let a player fall while a film has the camera, so Sam hung there until the film's last picture ran out, 12 seconds. Now the player gets their own view back at the jump and falls by themselves. This changes the end of the film: the jump is seen through your own eyes, no longer from the plaza. Whoever still isn't down after 6 seconds is put on the plaza.
- **"A flying avatar in shots of the trailer."** It was Sam's own character, parked 45 blocks above each island. It now waits at a height where none of the island's cameras sees it. Also higher up in the film of an island (Watch the film).
- **"World tab always on."** For everybody, staff too. A click on World changes nothing and says "The World chat is always on." (French too). Who had it off gets it back by itself. The same in Chat settings.

## Checked
- It compiles, and so does the changed test. No tests were run, no test copy (Sam). Nobody has seen it in the game yet.

## To look at in the game
- `/iadmin arrival test`: smooth boat, gliding camera, down on the plaza 1 or 2 seconds after the jump.
- `/i topfilm`: no character in the sky.
- Press T and click World: it stays on.
