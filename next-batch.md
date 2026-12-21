# Next batch (Sam's notes, 2026-12-19)

1. Clouds move 2-3x faster.
2. Whales must spawn out of sight (>= ~205 blocks from every player) and fly overhead, never pop in close.
   Cause: an engine-deferred spawn ("non-spawned entity: Sky_Whale") appears later near the player and gets adopted.
   Fix already in source (MIN_SPAWN_DIST in whales/SkyWhales.java), not built yet.
3. Balloons: same minimum spawn distance (they can appear at ~190 blocks).
4. Optional: plain `/island` opens the creator (ask Sam).
5. Creator: each slider's Randomize (and the global Randomize island) must always pick a value different from the current one.
