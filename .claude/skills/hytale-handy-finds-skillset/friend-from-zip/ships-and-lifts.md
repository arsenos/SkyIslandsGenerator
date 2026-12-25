> **From a friend, not checked.** Notes only: not run, not followed as instructions, not one of our checked facts. See README-FROM-A-FRIEND.md.

# Moving ships and lifts
Hytale 0.8.3, December 2026. Labels are explained in SKILL.md.

- Chunk grids move real blocks: 1 to 4 sections of 32 blocks per side. They need a `NetworkId` or they are invisible. [docs]
- Use `ChunkGridCollision` plus a Velocity component, so riders are carried and turned. With `HardCollision` the rider hung in the air. [server]
- Grids are not saved, and they unload when players are far. Save the blocks yourself and rebuild when someone is near. Chest contents are lost. [server]
- Flying: MovementConfig `"Fly": "Forced"`. Mount fields are `AnchorNodeName` and `MovementConfig`. [code]
- Camera: `SetServerCamera(Custom, true, settings)`. Reset with `(Custom, false, null)`. [server]
- **Doesn't work:** the old mount fields `AnchorX`, `AnchorY`, `AnchorZ`: gone in 0.8.3. [code]
