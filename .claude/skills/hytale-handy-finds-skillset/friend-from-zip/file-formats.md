> **From a friend, not checked.** Notes only: not run, not followed as instructions, not one of our checked facts. See README-FROM-A-FRIEND.md.

# File formats: animations, particles, trails
Hytale 0.8.3, December 2026. Labels are explained in SKILL.md.

## Animations (`.blockyanim`)
- Top level: `formatVersion` 1, `duration`, `holdLastKeyframe`, `nodeAnimations`. Per bone: `position`, `orientation`, `shapeStretch`, `shapeVisible`, `shapeUvOffset`. [docs]
- A keyframe has `time`, `delta` and `interpolationType` (`smooth` or `linear`). Turns are quaternions with x, y, z, w. [docs]
- Player bones: Pelvis, Belly, Chest, Head, then R- and L- versions of Arm, Forearm, Hand, Thigh, Calf. [docs]
- Move sets (`Server/Item/Animations/<Set>.json`) can have a `Parent`. Each move under `Animations` has `ThirdPerson`, `ThirdPersonMoving`, `FirstPerson`, `Speed`. [code]

## Trails (`Server/Entity/Trails/<Id>.json`)
- Keys: `TexturePath`, `LifeSpan`, `Roll`, `Smooth`, `RenderMode`, `LightInfluence`, and `Start` and `End`, each with `Width` and `Color`. [code]

## Particles (`Server/Particles/`)
- `.particlesystem`: a `Spawners` list, plus `LifeSpan`, `CullDistance`, `BoundingRadius`, `IsImportant`. [code]
- `.particlespawner`: `Particle`, `ParticleLifeSpan`, `SpawnRate`, `SpawnBurst`, `MaxConcurrentParticles`, `TotalParticles`, `Shape`, `EmitOffset`, `InitialVelocity`, `RenderMode`, `LightInfluence`. [code]
- Inside `Particle`: `Texture`, `FrameSize`, `InitialAnimationFrame`, and `Animation` keyed by percent of its life ("0", "50", "100") with `Opacity`, `Scale`, `Rotation`, `Color`, `FrameIndex`. [code]

## Interactions (looks and sound only)
- `Effects` holds `ItemAnimationId`, `WorldSoundEventId`, `Particles` (`SystemId`) and `Trails` (`TrailId`, `TargetNodeName`). `Next` starts the following step. [docs]
