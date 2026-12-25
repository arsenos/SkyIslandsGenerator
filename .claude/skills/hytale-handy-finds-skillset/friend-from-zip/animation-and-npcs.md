> **From a friend, not checked.** Notes only: not run, not followed as instructions, not one of our checked facts. See README-FROM-A-FRIEND.md.

# Animations, NPCs and pets
Hytale 0.8.3, December 2026. Labels are explained in SKILL.md.

## Animations
- `.blockyanim` time is in frames at 60 a second. Keyframes are changes from the rest pose. [notes]
- Placed blocks animate with `CustomModelAnimation` plus `Looping` true. Nothing runs on the server. [server]
- Player pose: own `ItemPlayerAnimations` asset (needs `WiggleWeights`) through `AnimationUtils.playAnimation` in the Action slot. To stop it, play null: `stopAnimation` never reached the player. [server]

## NPCs and pets
- Every state must be reachable from `StartState`, or the role won't load. [docs]
- Walk controller `Gravity` and `MaxFallSpeed` must be above 0. [game]
- Mixing walk and fly is buggy. `Template_Birds_Passive` has the workaround. [docs]
- A companion that follows and fights: Variant of `Template_Summoned_Ally`. [game: it spawned]
- Talking and trading: copy the `Kweebec_Merchant` pattern. [docs]
- Spawn from Java: `NPCPlugin.get().spawnNPC(store, roleId, null, position, rotation)`. Use `spawnNPCWithSpaceValidation` when there may be no room. [code]
- Saved model entities need a `NetworkId` again after loading, or nobody sees them. [docs]
- An entity reference dies when its owner changes worlds ("Incorrect store for entity reference"). Compare `getStore()` first and respawn it. [fault seen in game, fix on server]
- **Doesn't work:** the attack id `Root_NPC_Golem_Crystal_Thunder_Attack`: it isn't in 0.8.3, and the role fails to load. Leave the template's default attack. [game]
