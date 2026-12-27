# Pull #50, version 0.36.0

Everything from Pull #49, plus the new arrival boat. Built and tested without the game.

## What's in it
- **The new boat** (`Sky_Ship`): Sam's approved model, at the same size setting as before (6). It's 15 blocks wide with its wings, 16 long and 14 tall.
- **Four gears turn:** the one at the front, the big one at the back and one on each side. The ship's wheel stays still.
- **Two repairs in the model.** 44 faces were longer than their field in the picture, so the rails, the yards and the bottom would have been see-through in the game. They have their own fields now. Parts whose faces lay in the same plane moved a hair, because those flicker.
- **The film fits it:** the camera beside the boat stands 22 blocks away (it was 19), and the view over the shoulder stands further aside, so the sail and the back lanterns aren't in the way.
- **Standing place:** the same as before, on the deck beside the mast. A test checks that there's a floor under the feet and nothing in the way.
- **The old boat stays:** `/iadmin arrival oldboat` brings it back, `/iadmin arrival newboat` the new one. If the server doesn't know the new boat, the old one comes by itself.

## Checked
- `ShipTest` (new): at most 255 parts (it has 215), the picture's size, no see-through faces, no faces in the same plane, every turning part is there. Hytale's own reader for models reads the file.
- The film was flown over a pretend island from 8 sides, and drawn around the boat on both sides.

## Only the game can show
- If Hytale draws the whole boat in one piece. An older boat came apart at four times the size; this one stays at the normal size, but it has 215 parts and the old one 37.
- How the lanterns and crystals glow, and if the gears turn smoothly.
- If the wings touch something tall near the plaza: the boat stops 20 blocks above it (`height` in arrival.json).
