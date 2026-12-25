# Visual upgrades (round 1): Pull #23, version 0.15.0

Branch `pull-23`, on top of `pull-22`. Not merged. No PR opened (you asked for a PR only when you say so).

**PR number caveat:** Pull #23 is the number pencilled in before. I could not look up GitHub's next free number here
(`gh` is not installed and the repo is private). Check the number on GitHub before opening the PR. If it is not 23,
rename the branch and the pull to match (Merge-Pull.bat needs PR number = pull number).

## What players see (round 1, one item)

1. **Landing sparkles.** When you land on an island, a gold sparkle burst now shows a little above the landing ring
   (the ring and the landing sound stay as they were). Code: `arrival/ArrivalService.java`, the `impact` method.
   Particle: `Magic_Sparks_GS`, checked in Hytale's own `Assets.zip` as a particle system (not a spawner).

Player text: English and French, in `discord-features.json` (line "Landing sparkles", state ok, since 0.15.0),
`whatsnew.json`. Version 0.15.0 is set in build.gradle, SkyIslandsPlugin.java (`"0.15.0 (Pull #23)"`),
manifest.json and whatsnew.json.

## What was checked, and what was left for later

| Idea | Decision | Why |
|---|---|---|
| Landing sparkle burst | **Done (round 1)** | Existing landing code, one call, name checked in Assets.zip |
| Gate burst when you go through a survival gate (`Teleport`) | Later | Real, name checked; needs the gate-enter hook in `PortalService`, not read yet |
| Burst when a card is saved (`Dust_Sparkles_Light`) | Later | Name checked; needs a hook in the card save path |
| Sparkle on a market sale | Later, not started | Sale flow is spread over `Sale`, `MarketService` and chests; a mistake could touch money, so it gets its own careful round |
| Leaves or butterflies on islands (`Leaves_Oak_Wind`, `Butterflies_GS`) | Later | Names checked; every island would send more packets, so it needs a limit and a server-speed test first |
| Brighter border sparkles | Skipped for now | Tuned in Pull #15; wait for Sam's in-game result first |
| New menu art or `.ui` look changes | Later | Can't see the menus here; needs an in-game check per screen |
| Intro film (was Pull #23) | Moved | Not in this round |

Names that are only **particle spawners** in `Assets.zip` (for example `Health_SmallSparksGlow`, `MagicPortal_Spawn`,
`Magic_Sparks`) are not used: `SpawnParticleSystem` and `ParticleUtil` take the particle **system** name. The mod's own
`SkyIslands_*` systems follow the same rule. Recorded in the skill.

## Tests

- `gradlew build --offline -x test` (JAVA_HOME set to the JDK 25 on this PC): **exit 0**. The deprecation warning at
  `ArrivalService.java:869` was there before (an old call), not from this change.
- `tools\pull-22-tests\run-all.bat` on the fresh build: **12 of 12 PASS**, including `AssetsTest` (checks every
  particle name in the code exists in the assets).
- Not tested: the sparkle itself (only Sam's game can show it). Not run on the test server.

## Server speed

One extra particle burst (9 small pieces per landing, sent to players within 64 blocks, the same way as the ring). Only on
landing, so the cost is small. No timer, no new loop.

## Art needed

- Round 1: **none.** The effect uses Hytale's own particle.
- Later rounds: none decided yet. If Sam wants a custom look (a sky-island trail or a card frame), that art needs Sam's
  friend or hand-building; nothing is invented here.

## Checkbox test list for Sam (in game, on the 0.15.0 build)

- [ ] The console says `SkyIslandsGenerator 0.15.0 (Pull #23) is running`.
- [ ] Land on an island (a new arrival, or walk through the arrival): a **gold sparkle burst** shows above the landing ring.
- [ ] The ring and the landing sound still play as before.
- [ ] The burst shows for other players nearby too (ask a friend to stand close).
- [ ] If the burst does **not** show: tell me. It only skips quietly (FINE log), so I'll need the console line set to show it.
- [ ] The Discord feature list (EN and FR channels) has the **Landing sparkles** line after the first start (no hand-posting).
- [ ] The What's new page shows the 0.15.0 line, in English and in French.
- [ ] Nothing else changed: the menu, cards and island creator look the same.
