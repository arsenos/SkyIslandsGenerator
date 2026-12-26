# Camera films, music, time and weather for one player

All [jar] in 0.8.3 unless it says otherwise. Our code: `film`, `music`.

## Camera
- `CameraSequenceBuilder` (`server.core.modules.camera`): `keyframeLookingAt(pos, lookAt, seconds, easing)` or `keyframe(pos, rotation, seconds, easing)`, `addFlag(byte)`: 1 = no steering, 2 = the player doesn't see themselves, 4 = back to the normal camera at the end. `sendTo(player)`. Seconds = the time to reach that point: 0.02 for the first one, never 0. A new sequence takes the place of the old one.
- The game only loads land around the player's body, not around the camera. For a film far away the player has to go along (`build/BuildSpectator`'s invisible seat). `ChunkTracker.getLoadingSectionsCount()` = 0: the land is there.
- `PageManager` calls `onDismiss` also when we close or replace a page ourselves: keep a flag. Client Esc comes there too.
- The bars and the rest of the screen: `HudManager.setVisibleHudComponents(player, set)`; keep the old set to put it back.
- No way found to play a video file in the game.

## Time and weather for one player
- Time: send `UpdateTime`; the server sends the real one every second, so hold that back with `PacketAdapters.registerOutbound(PlayerPacketFilter)` (true = dropped). `deregisterOutbound` at the stop.
- Weather: `WeatherTracker.tryClaimOverride(owner, index)` and `releaseOverride(owner)`; the index from `Weather.getAssetMap().getIndex(id)`.

## Music
- `ForcedMusicTracker` on the player: `setCurrentContainerIndex(MusicContainer.getAssetMap().getIndex(id))`, 0 = the game's own music again. It's sent by itself.
- A container of type `Random` with `LoopCount` 0 and one child plays that song again and again (made from the game's own playlists). A track alone has `LoopCount` 1. Our 27 containers load [ran on the test copy]; not heard yet.
- A song is a file in an asset pack (`.ogg`). No web address.

## Land without a player
- On a server without players, sections go away within a second. `util/KeepLoaded.hold` them first, then `PortalFrames.ensureLoaded` until it says true (`/iadmin ambienttest`).

## Other mods
- Online Picture Frames downloads a picture once (`ImageProcessor`) and keeps a PNG in `mods/BoffmediaFrames/Common/Blocks/Frames`: a dead Discord link doesn't matter afterwards.
