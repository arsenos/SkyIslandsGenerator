# Pull #49, version 0.35.0

Written away from Sam's PC, against the real `HytaleServer.jar`. `gradlew build` works and the automatic tests pass. **Nothing here was seen in the game yet.** In game: `/testlist`, the lines of Pull 49.

## Repairs
- **I key and players' commands:** "You do not have permission" is gone. The players' commands had a permission that came with Hytale's Adventurer group, and a player can lose that group. They ask for none now; staff commands keep theirs. The I key opens the menu itself, without a command in between.
- **Shapes behind the line under the chat:** the line had a picture, and it showed pieces of other pictures after new ones were loaded (that cause is a guess from Sam's screenshot). It has only plain colors now.
- **Key hints:** 18 from the right edge, it was 44.
- **Trailer logo:** the castle, placed exactly as in the approved picture.

## Music
- Hytale's own music never plays in the island world. Our songs do, on from the start: random, never one of the last 4, 4 seconds of fade, and a quiet that grows from 15 seconds to 5 minutes.
- `/i music`: our songs left, Hytale's right, each on or off for that player alone. Play is for the owner and everybody on the island.
- My settings: a slider from 0 to 100, Mute, Hytale's music on or off.
- An island with one of Hytale's songs picked: only players who have that song on hear it. A volume over 100 is 100 now.

## Chat
- Tabs FR, EN, PARTY, ISLAND, PSST!, WORLD and ADMIN (staff only) always stand under the chat box. The line under them is lower, has the color of the tab, is bright for 5 seconds after a switch, faint for 10 seconds after a message, then gone.
- The chat window: right Alt, or `/chatbox`. Click a tab, write, Enter or Send. The gear opens My settings. Drag the other gear to resize; the size is saved.
- Ctrl+F1 to Ctrl+F7 pick a tab. All eight keys can be changed in the game's Controls.
- `/dm name message`, also /pst /psst /psst! /whisper /tell /pv /hey /mp /prive /shh /coucou /allo /chut /murmure /chuchoter /he. `/msg` stays with EssentialsPlus.
- My settings, Hide the quiet chat: Hytale's chat box goes away after 20 seconds. Off until a player turns it on.

## Arrival
- One shot of 25 seconds from 380 blocks out, as in the storyboard, with black bars and three titles. `film` in arrival.json switches it off. Numbers set by hand in arrival.json are kept.

## Defaults picked
- Left Alt is Hytale's walk key, so it's the **right** Alt. On a Canadian French keyboard that key also writes @, so it does nothing while a page is open. F1 to F12 are nearly all Hytale's, so the tabs use Ctrl.
- FR and EN show every message with its tag; the other tabs only their own. The FR and EN tabs don't switch the other chat off (`/fr` and `/en` still do).
- WORLD: everybody reads, the staff writes. Tab names are the same in both languages.

## Not possible, or not sure
- **Fading Hytale's own chat box:** a server can't. Hiding it is what there is. Not known: whether Enter still opens it while it's hidden.
- **PARTY** looks for PartyPro's `PartyProAPI.getPartyMembers` by name. Not tried with the real mod; the tab says so when it finds nothing.
- **Right Alt alone as a key, dragging, and the camera** are read in Hytale's files, not seen.
- `AssetsTest` wasn't run: it needs Hytale's `Assets.zip`, which is on Sam's PC.

## Left to do
- **The new boat model.** Its files are only on Sam's PC (C:\SkyIslandsScenes\boat). The film flies with today's boat. To swap: `Common/NPC/SkyIslands/Boat/Sky_Boat.blockymodel` and `Sky_Boat_Texture.png`, then check the seat (`ArrivalService.seatOffset`) and the camera's distances (`film/BoatShot`).

## How to undo
Put the 0.34.3 file from old-mods back in the mods folder, or undo the merge and build again.
