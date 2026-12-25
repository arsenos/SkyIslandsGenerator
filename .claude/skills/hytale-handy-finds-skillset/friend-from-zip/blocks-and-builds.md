> **From a friend, not checked.** Notes only: not run, not followed as instructions, not one of our checked facts. See README-FROM-A-FRIEND.md.

# Blocks and builds
Hytale 0.8.3, December 2026. Labels are explained in SKILL.md.

- Stairs 0, 1, 2, 3 put the tall side toward -z, -x, +z, +x. Upside-down with tall side d is `8 + (d + 2) % 4`. [code]
- Rope is only straight down or exactly 45 degrees (`Deco_Rope_Diagonal`, rotation is the side it climbs toward). [code]
- Fences: 0 and 2 run along x, 1 and 3 along z. Corners, T and cross need their own states. [code]
- Chests and benches placed by code need a block component, or they won't open. [server]
- `.lpf` prefabs are binary: read them with `PrefabBufferUtil.readFromFile` on the test server. [server]
- Check every build for loose parts, doors to nothing and rooms you can't reach. A picture from far away hides all three.
- How to make a build look good: [building-lessons.md](building-lessons.md).
