# Camera films, music, time and weather for one player

All [jar] in 0.8.3 unless it says otherwise. Our code: `film`, `music`.

## Camera
- `CameraSequenceBuilder` (`server.core.modules.camera`): `keyframeLookingAt(pos, lookAt, seconds, easing)` or `keyframe(pos, rotation, seconds, easing)`, `addFlag(byte)`: 1 = no steering, 2 = the player doesn't see themselves, 4 = back to the normal camera at the end. `sendTo(player)`. Seconds = the time to reach that point: 0.02 for the first one, never 0. A new sequence takes the place of the old one.
- The game only loads land around the player's body, not around the camera. For a film far away the player has to go along (`build/BuildSpectator`'s invisible seat). `ChunkTracker.getLoadingSectionsCount()` = 0: the land is there.
- `PageManager` calls `onDismiss` also when we close or replace a page ourselves: keep a flag. Client Esc comes there too.
- The bars and the rest of the screen: `HudManager.setVisibleHudComponents(player, set)`; keep the old set to put it back.
- No way found to play a video file in the game.
- **A player doesn't fall while a camera sequence is on** (Sam's video, Dec 27, 2026, 0.37.4): they hung in the air for 12 seconds and only fell once the camera was given back. Give it back at the jump.
- **`HideLocalPlayer` (flag 2) isn't enough** (same video): in the trailer Sam saw himself hang above an island although the flag was set. Keep the body out of the picture as well (`FilmShots.unseen`).
- **Something the server moves in front of a film camera has to move in every tick** (30 a second). Moved every 50 ms it missed one tick in three and shook about 25 pixels at 22 blocks; the land and the stars stood still [measured in the video; the repair isn't seen in the game yet].

## Time and weather for one player
- Time: send `UpdateTime`; the server sends the real one every second, so hold that back with `PacketAdapters.registerOutbound(PlayerPacketFilter)` (true = dropped). `deregisterOutbound` at the stop.
- Weather: `WeatherTracker.tryClaimOverride(owner, index)` and `releaseOverride(owner)`; the index from `Weather.getAssetMap().getIndex(id)`.

## Music
- `ForcedMusicTracker` on the player: `setCurrentContainerIndex(MusicContainer.getAssetMap().getIndex(id))`, 0 = the game's own music again. It's sent by itself.
- A container of type `Random` with `LoopCount` 0 and one child plays that song again and again (made from the game's own playlists). A track alone has `LoopCount` 1. Our 27 containers load [ran on the test copy]; not heard yet.
- A song is a file in an asset pack (`.ogg`). No web address.

- **A sound of our own, once, from the start** (Pull #40, loads on the test copy, not heard yet): a `SingleTrack` container with `LoopCount` 1, `TransitionType` `Immediate` and `ResumeMemoryDuration` 0. Without that last one the game goes on where it left off when it comes back within 30 seconds [jar].
- `Volume` and the categories are in dB. `AudioCat_Music_In_Game` stands at -14, its parent `AudioCat_Music` at 0: a voice goes on the parent. Both follow the player's Music slider.
- Force a silent container (`Music/Unique/Silence.ogg`) a second before, so the game's own music has faded.
- The server never hears back from the game when a track really starts: keep a delay that can be changed (`soundStartsAfterMs`).
- **Volume of our own sounds for one player** (Pull #42): a category of our own (`Server/Audio/AudioCategories`), sent again to that player with `UpdateAudioCategories(AddOrUpdate, {index: copy of toPacket()})` and another `volume`. In the packet that is a plain factor (1 = 0 dB), in the file it is dB [jar]. Loads and builds on the test copy [ran]; not heard yet.
- **Songs from a folder, no pack needed** (Pull #43): in `BootEvent`, add the bytes with `CommonAssetModule.addCommonAsset(pack, asset, false)` under `Music/...ogg`, then write each container as a .json in a temp folder and call `MusicContainer.getAssetStore().loadAssetsFromPaths(pack, files)`; the file name is the id [ran on the test copy]. The sound must be there first, the container checks it. Vorbis at 44100 or 48000.
- **Louder music** (Pull #59): a category below `AudioCat_Music_In_Game` starts 14 dB down; the trailer is below `AudioCat_Music`, so it was 15 dB louder than our songs. Put a category below `AudioCat_Music` for the same loudness. `Volume` in a file: -100 to 10 dB [jar]. The file's `Volume` is what a player's game has until a packet comes, so it must equal the default [not heard yet].
- Hytale's own songs measure -25 to -30 dB (RMS), our 8-bit ones about -12: `Volume` -14 makes them equal.

## Land for a camera that jumps between islands
- `ChunkTracker` [jar]: when the player's body moves, it takes back everything outside the new view and sends the new land from the middle out, at most `getMaxSectionsPerSecond()` a second: 360 for a player over the internet, 2560 on the same PC. `setMaxSectionsPerSecond` changes it per player. `isLoaded(sectionX, sectionY, sectionZ)`: this section was sent.
- The slow part is the server's own loading. Hold the next place first (`KeepLoaded.also`, 605 sections for 320 by 128 by 320 blocks: about 1 second), then only the sending is left at the cut.

## Land without a player
- On a server without players, sections go away within a second. `util/KeepLoaded.hold` them first, then `PortalFrames.ensureLoaded` until it says true (`/iadmin ambienttest`).

## Other mods
- Online Picture Frames downloads a picture once (`ImageProcessor`) and keeps a PNG in `mods/BoffmediaFrames/Common/Blocks/Frames`: a dead Discord link doesn't matter afterwards.
