# Pull #26: eggs, licence, map, effects and the night sky (version 0.18.0)

Branch `pull-26`, on top of `pull-25`. Not merged. The whole plan: [VISUAL-UPGRADES.md](VISUAL-UPGRADES.md).

## Every item, before and after

| # | Item | Before | After |
|---|---|---|---|
| 1 | The 7 animal eggs, picture and model | A plain spotted egg | Pixel art with a gold band and a gem: chicken red, cow teal, goat green, horse orange, pig pink, rabbit purple, sheep blue. In your hand the band goes around the egg |
| 2 | Island Licence, picture and model | A plain paper | Paper with a gold frame, a small island on it, and a gear seal with a purple crystal |
| 3 | Signs for the menus | Every page had the same gear | 21 small signs. The four gears of the main menu show a house, a map, a gift and a question mark; every page and list has its own in the top gear |
| 4 | Hytale's map (M) and compass | Nothing from us | Gear markers with names: lobby, market, survival gate, your own islands |
| 5 | Landing | Ring, thunder, sparkles | The same, plus three gears turning flat on the ground |
| 6 | Island border | Gold glow | The same glow, plus a turning gear on each corner |
| 7 | Survival gate | Light blue glow | Purple glow with teal specks, a small copper gear in each corner, and purple sparks when someone goes through |
| 8 | Fireflies | One color | A few gold and teal ones among them. Snow and wind stay: they're weather |
| 9 | Bursts | None | Gold sparks for a vote, an achievement, a purchase and a saved card. Three fireworks over a finished island |
| 10 | Meteors | Plain rock with ore | One purple or cyan crystal in each, and purple sparks where it lands. Lightning stays |
| 11 | Night sky | Blue-black, faint stars | Deep purple with a band of haze and brighter stars, some gold or teal. The day and the storm look as before |

## One new switch in `social.json`

- `mapMarkers`: `false` takes our markers off the map.

## Good to know

- The purchase sparks start after the money and the item are done. The money code itself didn't change.
- The crystal takes the place of one plain rock, so a meteor isn't bigger than before. **It's one more thing players can collect**: one crystal block per meteor.
- "Warning" was on the list of signs, but no page needs it, so I didn't draw it.

## Texts

English and French for every new text. New on the Discord feature list: "Places on the map", "A purple night sky", "Fireworks and sparks", "Crystals from the sky". What's new: three lines.
Testing Checklist: 12 new tests in "16. The Clockwork look".

## Tests

- Build: passes. All 13 plain-Java tests pass.
- The test copy starts and stops cleanly, and Hytale loads the new effects, the sky and the models without a warning about any of them.
- Pictures: "Clockwork previews\Pull 26" on the desktop.
- **Not checked:** the real game. Effects can't be drawn outside it, so their size, speed and brightness are my best estimate from Hytale's own files. Most likely to need a change:
  the size of the landing gears, the four gears in the gate, and how the stars sit near the horizon.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
