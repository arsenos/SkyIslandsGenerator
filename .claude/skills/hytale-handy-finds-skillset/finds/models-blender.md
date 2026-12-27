# Models: Blockbench and Blender

- **Blockbench with the official Hytale plugin** (JannisX11, `blockbench-plugins`) is the way to make `.blockymodel` and `.blockyanim`. **[outside]**
- **Limits**, from the plugin's page: 255 nodes per model (each group counts, and each cube except the first of a group). The picture's area must match the face's size.
  Scale keys stretch the cube only. 32 px per block for props and blocks, 64 px for characters. **[outside]**, not tried
- **Blender:** not installed on Sam's PC (Dec 25, 2026). The only way found is Hyblend (Nexus 164, v0.4.0, experimental), import and export. **[outside]**, not tried
- How a box finds its picture, and turning parts: `blocks-assets.md`.
- **A flat picture in the world:** a node of type `quad` with `settings.size` and `normal` `+Z`; `stretch` scales it. 64 units = 1 block at scale 1. The sides of a model's picture are multiples of 32. **[jar]**
- **Parts hung on a model** (attachments): a root node with `isPiece` true hangs on the bone of the same name, so each letter can be its own small model. **[jar]**
- **A model or picture made at the start:** `CommonAssetModule.addCommonAsset(pack, asset, false)` before anyone joins; it then comes with the login. **[jar]**
- An entity that only shows a model needs Transform, HeadRotation, UUID, ModelComponent, BoundingBox and NetworkId. **[jar]**
- A big crystal block needs a whole block under it, else it breaks. **[jar]**
- **A box face longer than its field in the picture is see-through there.** Blender drawings show it black or not at all. `ShipTest` counts such faces and faces in the same plane (those flicker): run it on every new model. **[ran]**
- A part that turns needs a node of its own around it (type `none`), and one more around that when it doesn't face front. The animation names the inner one. **[ran]** on the balloon
