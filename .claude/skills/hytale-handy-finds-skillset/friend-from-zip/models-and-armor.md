> **From a friend, not checked.** Notes only: not run, not followed as instructions, not one of our checked facts. See README-FROM-A-FRIEND.md.

# Models, textures and armor
Hytale 0.8.3, December 2026. Labels are explained in SKILL.md.

## Models and textures
- `.blockymodel` sizes: 64 px per block for items, armor and players, 32 px for blocks. Wrong density gives wrong size, not an error. [docs]
- Texture sides must be multiples of 32, at least 32. Pad with see-through pixels on the right and bottom, so the paint stays in place (`tools/pad_textures.py`). [notes]
- A child's position counts from the parent's pivot plus the parent's shape offset. [notes]
- Parts more than about 64 model units from the origin weren't drawn on a creature model. Draw smaller and scale up. [game]
- Icons must sit under `Icons/Items/` or `Icons/ItemsGenerated/`. [game]
- `shadingMode` `fullbright` makes a part glow. [code]
- Blockbench 5.2.4 with the "Hytale Models" plugin opens our models.
- Look at close-ups before showing anyone. Far pictures hide gaps and loose parts.

## Armor
- Slots: Head, Chest, Hands, Legs. Boots are part of Legs. [notes]
- Each bone-named node (`Head`, `Chest`, `Pelvis`, `R-Foot`...) is its own root at the bone's absolute pivot: Head y 87, Chest y 68, Pelvis y 51. Never nest bones, or pieces float. [game]
- Set `isPiece` to true on every bone root, as Hytale does. Likely the floating-armor fix, not proven in game. [code]
- Skirts and robes: hinged front, back and side panels, not one solid block, or legs poke through.
- `DamageResistance` uses `Flat` or `Percent`. `StatModifiers` use `Additive` or `Multiplicative`. [notes]
- **Doesn't work:** nesting bone nodes inside each other, or putting the roots at 0,0,0. Pieces float, or the hat sits at the waist. [game]
- **Doesn't work:** one solid block for a skirt: walking legs poke through it. [notes]
- **Doesn't work:** `Multiplicative` in `DamageResistance`. Only `StatModifiers` take it. [notes]
