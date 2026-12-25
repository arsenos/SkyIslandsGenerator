# Pull #23: visual upgrades, round 1 (version 0.15.0)

Branch `pull-23`, on top of `pull-22`. Not merged. Full list of ideas and their decisions: [VISUAL-UPGRADES.md](VISUAL-UPGRADES.md).

## What players will see

- **Landing sparkles.** When you land on an island, a gold sparkle burst shows a little above the landing ring. The ring and the landing sound stay as they were.
  - *EN:* "Land on an island and a gold sparkle burst lights up above the landing ring."
  - *FR:* "Atterris sur une île et une gerbe d'étincelles dorées s'allume au-dessus du cercle d'atterrissage."
  - What's new (0.15.0), EN: "Landing sparkles: when you land on an island, a gold sparkle burst shows up above the landing ring."
  - What's new (0.15.0), FR: "Étincelles d'atterrissage : quand tu atterris sur une île, une gerbe d'étincelles dorées apparaît au-dessus du cercle d'atterrissage."

## What changed in the code

- `arrival/ArrivalService.java`: one more particle burst at the landing spot, sent to the same players as the ring. Its own try/catch, so a missing effect never stops the ring or the sound.
- Version 0.15.0 in `build.gradle`, `SkyIslandsPlugin.java` ("0.15.0 (Pull #23)"), `manifest.json` and `whatsnew.json`.
- `discord-features.json`: one new feature, "Landing sparkles", English and French, state ok, since 0.15.0. The mod posts it at the next start.
- `CLAUDE.md`: the "8 to 12 items" rule now says it is only for splitting a bigger batch.
- Skill note: a particle name must be a particle *system* (not a spawner) to spawn.

## Tests

- Build offline with JDK 25: passes.
- The 12 plain-Java tests in `tools/pull-22-tests`: 12 of 12 pass on the fresh build (includes a check that every particle name in the code exists in Hytale's assets).
- Not tested here: the sparkle itself. It needs Sam's game.

## Before opening the PR

- Check GitHub's next free number. If it is not 23, rename the branch and the pull to match.
- Sam tests in game with the checklist in [VISUAL-UPGRADES.md](VISUAL-UPGRADES.md).

🤖 Generated with [Claude Code](https://claude.com/claude-code)
