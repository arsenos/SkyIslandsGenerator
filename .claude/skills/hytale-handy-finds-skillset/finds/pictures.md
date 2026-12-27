# Pictures

## Pictures that are in the mod
- PNG with see-through parts, next to the `.ui` file, named inside it: `Background: "CardBig_COZY.png"`. **[ran]** (simple ones; the card borders **[not tested]**)
- Path from Java: from `UI/Custom/`, so `"Pages/SkyIslands/X.png"`. Only the file name shows a red cross. **[jar]**

## Pictures made while the server runs
Hytale's own way for all assets: `CommonAssetModule` sends to **everyone** and lets every game rebuild. The Frames mod does that; it's too heavy for us.
Our way sends to one player (`cards/PictureSender`; PartyPro uses the same messages):
1. Per picture: `AssetInitialize(asset.toPacket(), size)`, one or more `AssetPart` (at most 2,621,440 bytes each), `AssetFinalize`.
   Package `com.hypixel.hytale.protocol.packets.setup`.
2. Per **batch**, once: `RequestCommonAssetsRebuild`. This is what costs the player: their game puts its UI pictures together again.
3. The asset's name starts with `UI/Custom/...`; in a menu or HUD it's used without that part.

**[jar]** for the names and the order. Whether it shows, and if it causes a hitch: **[not tested]**.

- Name a picture by its hash (`CommonAsset.hash(bytes)`): a changed picture gets a new name, so no old one stays in the player's memory.
- **A name the game doesn't have yet shows as a red cross.** Show the card without the picture, and set it about 1 s after sending.
- Limits we chose (`PictureQueue`): 4 per batch, 3 s between batches, 1,000,000 pixels in all per login, each picture once.
- A new login starts empty: remember what was sent per `PacketHandler`, not per player. `stillActive()` tells if the connection is alive.

## Avatars
- `https://crafthead.net/hytale/bust/{uuid}/{size}` gives the head and torso as a PNG. Also `/avatar/` and `/body/`. No key. Send only the UUID. **[outside]**
- An unknown player also gets status 200, with a picture of a letter. Real ones have the header `X-Crafthead-Has-Skin: true`, and
  `X-Crafthead-Renderer` without "fallback". **[outside]**
- It keeps a picture for up to 24 hours, so a new outfit can take a day.
- Head and upper torso (Sam's wish): the top 208 of 256 pixels, made 128 x 128, 13 to 23 KB. **[outside]**
- Crafthead answers 200 with a stand-in picture for a player it doesn't know: no `X-Crafthead-Has-Skin`, renderer `text-avatar-fallback`. Its own example players work with our code (Dec 25, 2026). **[outside]**
- Second choice, not used: hyvatar.io (the mod PlayerAvatarMarker uses it). `/render/<name>?size=256`, by name only; `x-fallback: true` = unknown player. **[outside]**
- The server has no call that draws an avatar. **[jar]**
- Is it the player's real outfit? The server doesn't save outfits, so only Sam can tell. **[not tested]**
- A saved avatar is never deleted or replaced by a failed one (Sam's wish).

## Pictures from players
- Only Discord's own picture addresses, no redirects, a size limit while reading, PNG or JPG, decoded and saved again by us (`cards/DiscordPicture`). **[outside]**

## Drawing a player ourselves (Pull #31)
- `PlayerSkin` holds the look, `CosmeticsModule.get().getRegistry()` the parts, `CommonAssetRegistry.getByName` their files once the server is up (not yet in plugin setup). **[server]**
- `.blockymodel`: a piece hangs on the **middle** of its bone and its own offset is ignored; a negative stretch mirrors it. Gray textures are colored through a gradient picture. `CosmeticsModule.createModel` gives only the bare body. **[outside]**
- `generateRandomSkin(new Random())` makes a look to test with. 24 random looks drew well, about 40 ms each. **[outside]**
- crafthead.net doesn't know looks made in the game: only a backup.

## The limit on menu pictures (Pull #32)
- A player's game puts all menu pictures (`Common/UI`, of Hytale and every mod) on one sheet. When it is full, the rest shows as red crosses, also in Hytale's own menus. **[game]**
- Seen with all the mods of our server: 13.4 million points of ours fit (0.22.0, 0 refused), 70.2 million don't (0.23.0, 616 refused). The exact limit isn't known. **[game]**
- Only the game's own log says it: `%APPDATA%\Hytale\UserData\Logs\*_client.log`, `Texture atlas rejected image`. The server's log stays clean. **[game]**
- One picture for several heights: `(TexturePath, HorizontalBorder, VerticalBorder)` with a plain strip between the borders. A picture shown smaller than its borders: show it without them. `Area` in `PatchStyle` exists, but none of the game's own menus use it. **[outside]**
- **Sending a new picture makes the game put all its pictures together again:** an open page flashes, or goes black for a moment (Sam's videos). Send them while no page is open, many in one go with one `RequestCommonAssetsRebuild`, and ahead of time (`PictureSender.ahead`). **[game]** (the cause), fix **[not tested]**
- **What stands on the screen (a HUD) loses its frame and backgrounds too** when new pictures arrive: only the words stay, until the whole file is sent again (Sam's join video, Dec 27; the game's log has `[AssetUpdate] ... Finished` at that moment). `ChatLine.again` draws it again. **[game]** (the cause), fix **[not tested]** (Pull #55)
- Models and pictures drawn at the start of the server and added as common assets are accepted by the server (12 panels, `lobby/BoardFace`). How they look, only the game shows. **[server]**
