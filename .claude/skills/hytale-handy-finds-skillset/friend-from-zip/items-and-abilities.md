> **From a friend, not checked.** Notes only: not run, not followed as instructions, not one of our checked facts. See README-FROM-A-FRIEND.md.

# Items, recipes and abilities
Hytale 0.8.3, December 2026. Labels are explained in SKILL.md.

## Items and recipes
- Item files: `Server/Item/Items/`. The recipe sits inside the item: `TimeSeconds`, `Input`, `BenchRequirement` (`Id`, `Type`, `Categories`). [docs]
- Bench ids and tabs [code] (spelling is uneven, copy exactly):
  - `Workbench`: Workbench_Survival, Workbench_Tools, Workbench_Crafting, Workbench_Tinkering
  - `Weapon_Bench`: Weapon_Sword, Weapon_Mace, Weapon_Battleaxe, Weapon_Daggers, Weapon_Bow
  - `Armor_Bench`: Armor_Head, Armor_Chest, Armor_Hands, Armor_Legs, Weapon_Shield
  - `Arcanebench`: Arcane_Portals, Arcane_Misc
  - `Alchemybench`: Alchemy_Potions, Alchemy_Potions_Misc, Alchemy_Seeds, Alchemy_Bombs
  - `Furniture_Bench`: Furniture_Storage, _Beds, _Lighting, _Pottery, _Textiles, _Village_Walls, _Misc, _Seasonal
  - `Cookingbench`: Prepared, Baked, Ingredients. `Loombench`: All
  - `Farmingbench`: Farming, Seeds, Saplings, Essence, Planters, Decorative
- Offhand items need `"Utility": {"Usable": true}`. [notes]
- Bows hang on root node `L-Attachment`, other held weapons on `R-Attachment`. [game]
- Ceiling lanterns: `PlacementSettings.CeilingPlacementOverrideBlockId` points to an `<id>_Ceiling` variant with Support Up. [server]
- A lever on the side of a pillar: RotationMode BlockNormal plus Support North, like the wall torch. [server]
- **Doesn't work:** the bench id `ArmorBench`. It doesn't exist: use `Armor_Bench`. [code]
- **Doesn't work:** Hytale's own lever on the side of a pillar. It only stands on the ground, so make your own item. [server]

## Interactions and abilities
- A child item keeps its parent's ability. Our wind staff froze things because its parent was the ice staff. Use `Weapon_Staff_Wood` as a neutral parent. [fault seen in game, fix on server]
- Swap the shot with InteractionVars `Staff_Cast_Summon_Launch` set to `{"Type":"Projectile","Config":"<ours>"}`. Wands use `Wand_Cast_Left_Launch`. [server]
- Damage types: Wind, Lightning, Water, Fire, Ice, Earth, Poison. [code]
- Chain types: Condition, Charging, Serial, Replace, Simple, Wielding (guard), PlaceBlock. [docs]
- Own Java interaction: extend `SimpleInstantInteraction`, then `getCodecRegistry(Interaction.CODEC).register(id, cls, CODEC)`. [server]
- Clicks and slot changes run in one line, so one hung click locks the wand and number keys. End each click right away. [game]
- Particles in any color from Java: `ParticleUtil.spawnParticleEffect` takes a color. [code]
- Stat ids: Health, Stamina, Mana, Oxygen, Ammo, SignatureEnergy, SignatureCharges, MagicCharges, Immunity. Critical chance and the like are not in 0.8.3. [code]
- Change a stat from Java with `EntityStatMap` (add, subtract, set), inside `world.execute()`. [docs]
- Held-item move sets are in `Server/Item/Animations/`: an item picks one with `PlayerAnimationsId`, such as `Sword`, `Staff`, `Wand`, `Spellbook`, `Torch`, `Shield`, `Bow`. [code]
