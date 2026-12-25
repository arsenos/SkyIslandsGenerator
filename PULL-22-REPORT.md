# Pull #22, version 0.14.0: report

Branch `pull-22`, on top of `pull-21`. **Not merged.** No PR opened.

**Build:** `gradlew -q build --offline` passes with 0 errors on this PC (the Hytale jar is in `libs/`).
**Tests:** `tools/pull-22-tests`, all pass (exit 0): CardsTest (41 ok lines), DiscordTest (23 ok), RandomizeTest,
ModTimeTest (13 ok), MarketMoneyTest (20 checks, all ok, new), ModMuteTest (all ok, new).
**In game:** nothing has been run in game. Nothing on the running server, its folder or its mods was touched, and
the mod was not installed. No Hytale files are in Git.

Commits on `pull-22` (base `f86cf74`):

| Commit | Part |
|---|---|
| `1de90e8` | Part A: fixes to round 2 (market money, moderation, voice mute, feature text) |
| `b187d8a` | Part B1: Partners and Name and arrival buttons in the `/i` menu |
| `3bc9184` | Part B2: Character Card on a click on a player |
| `c8254f8` | Part B3: pixel-art card frames and ornaments (generator in `tools/card-art/`) |
| `5ab626a` | Part B4: Our Discord button on the Welcome page |

## 1. Part A: the fixes to round 2 (each checked by reading the code first)

Market money (`1de90e8`):
1. A slow answer from EssentialsPlus is not a failure at once. After 10 s the buyer is told "EssentialsPlus is slow to
   answer...". The purchase is not cancelled: if the money is taken late, the item is refunded, so nothing is lost.
2. Nothing waits on a world thread. `Currency` now returns futures; the item is handed out on the world thread only
   after the money really moved.
3. A failed refund or payout goes to the owed list (pending) and is paid later. A late success is never paid twice.
4. Availability is checked when it's needed (`isAvailable` each time). Missing EssentialsPlus means buying stays off.
5. A refused `decreaseBalance` (null, or a failed future) gives no item. Currency stays `none` by default.

Moderation (`1de90e8`):
6. `/mod untempban <name>` takes one plain name (letters, digits, `_`, `.`, `-`; 32 characters at most).
7. A moderator can only end a ban that a moderator gave. The record is kept in `mod-tempbans.json` (`ModBans`). Permanent
   bans and operator bans are refused: "...so only an operator can end that ban."
8. The moderator gets the result in chat: "Kicked {}." / "Couldn't kick {}." / "Banned {} for {}." / "Couldn't ban {}." /
   "Unbanned {}." / "Couldn't end the ban on {}.". The EssentialsPlus reply goes to the console, not to the moderator.
   The success check is `target.isValid()` for a kick, and EssentialsPlus's `isTempBanned` for a ban.
9. `all` and prefix matches are refused ("Name not allowed."). The name must be exact.
10. The reason has no backslashes, control or format characters, `< >` or quotes. It is cut to 120 characters.
11. The moderator's name goes only into the server log, not into the reason shown to the player.

Voice mute (`1de90e8`):
12. An old timer no longer ends a newer or longer mute (`VoiceMute.liftIfEnded` checks `ChatFilter.muteActive`).
13. Voice mutes are restored after a restart (`VoiceMute.restoreAll`, retried every 10 s, up to 12 times, until voice is up).

Text (`1de90e8`):
14. The feature "Island menu" now says "almost every island command" (EN) and "presque chaque commande d'île" (FR).

## 2. Part B: the missing parts

**B1, `/i` menu buttons (`b187d8a`).** Two buttons in "Your island": **Partners** (opens Settings, Partners tab: the
partners, requests with Accept and Decline, online neighbours with Ask, and End, which needs a second press) and **Name and
arrival** (opens Settings, Name tab: a text box with Save and Remove, and the two arrival buttons). Typing `partner` or `name`
alone opens the same tabs; the old chat forms still work. No kick, ban, unban or bans in the menu, as asked.
The buttons run the same commands as the player would type. **Not confirmed in game.**

**B2, Character Card (`3bc9184`).** A right-click (`InteractionType.Use`) on another player who has a Character Card shows
the card top right for 10 s: name, role, homeland and story, text only, read only, in the frame's colour. The click is
**not cancelled**, so the click does what it did before. A newer card replaces the old one. Nobody has to have a card (no
card, no picture). The listener is `CharacterCard.install`, called from `Cards.install`. Viewer side only.
**Not confirmed:** whether a click on a player arrives as `Use` in game. A left-click (attack) is not used.
Not checked in game: that the card does not block other clicks.

**B3, frames and ornaments (`c8254f8`).** Made by `tools/card-art/MakeCardArt.java` (our own drawing, no Hytale art):
- 13 big frames (840×440) and 13 small frames (460×110) for the Island Card, one per mood (NONE plus the 12 moods): navy
  inside, a band in the mood's colour, a thin gold line, corners cut in steps. Used with a 12 px nine-slice border.
- 13 ornaments (64×64): one pixel motif per mood (NONE plus 12; the brief said 12, the extra one is for NONE). Shown above
  the Island Card's title.
- 6 character frames (500×520), one per material: navy with a band in the material's colour, gold line and four gold rivets.
  Used with a 14 px border on the Character Card.
- Colours are read from `CardLook` by the generator, so they stay in step. Corners outside the cut are see-through; the
  navy interior is slightly see-through (alpha 0xE8).
- The colour edge stays underneath. If a texture doesn't load, the card still shows the colour edge.
**Not confirmed in game:** that the textures show and stretch (the repo already uses `TexturePath` with `Border` in
SkyStyle, so the syntax is the same as shipped UI). Not checked: how the 64 px ornament looks at the HUD's scale.

**B4, Welcome page (`5ab626a`).** An "Our Discord" button in the Welcome page footer. It is hidden while
`DiscordInvite.link()` is null, and it runs `/island discord` as the player. French text: "Notre Discord".

## 3. Not done, and why

- **Character Card in game:** the click type (`Use`) and the look (text sizes, the frame texture) are not checked. The two
  Card feature lines stay **`soon`** in `discord-features.json`, and no whatsnew line was added for the Character Card,
  because "works" can't be confirmed here. Set both to `ok` after the game test.
- **Avatar picture** and **the player pictures on the Island Card**: left alone, as the brief asked (another session does
  them).
- **On-screen blue chat line**: left alone, as the brief asked.
- **Notion "Every feature" page** (CLAUDE.md rule): **not updated.** No Notion call was made in this session. Do it by
  hand or ask for it in a new session.
- **Names with a space:** still not confirmed in EssentialsPlus or the server; the `/mod` wrappers take one word.
- **Voice mutes after a restart:** restored (item 13), but only once voice is up; a mute made by a timer that ends
  during a restart is lifted at the next start.
- **The server's `rules.txt` and `rules-fr.txt`** still need the voice line. The mod does not change them.
- **Items from round 1 and 2 still open** (from the old report, unchanged): the blue chat line place, balloon stations
  (nothing to add to `/i help`; the fare is Orbis's own setting), the turkey egg (removed; old eggs in bags have no
  definition), the stalagmite block names (no game block exists, nothing changed).

## 4. Decisions made here (Sam can redirect)

- "Frames with gold edges": the frame is navy with a band in the mood colour and a thin gold line inside. Gold is the edge
  line; the mood colour is the band.
- 13 ornaments, not 12 (NONE has one too).
- A right-click (`Use`) shows the Character Card. Left-click is not used, because it attacks.
- Whatsnew: two lines were added (Partners and Name and arrival; the Welcome Discord button). The Character Card line
  waits for the game test.
- `Our Discord` stays `ok` in the feature list (from round 2).

## 5. In-game test list for all of Pull #22

Test on a server copy, not the live one. Use two accounts where it says so.

1. `/i` (or `/island`) alone opens the menu. "Your island" has **Partners** and **Name and arrival**. Neither has kick, ban,
   unban or bans. The Help column has the chat buttons and **Our Discord**.
2. **Partners:** the tab lists partners and requests. Ask a neighbour (online), accept it, then End (press twice). Test
   `/island partner` alone too.
3. **Name and arrival:** set a name with the text box, clear it with Remove, press both arrival buttons (where I stand,
   island spawn). Test `/island name` alone too.
4. **Character Card:** with a character card, right-click that player from a second account. The card shows top right
   for about 10 s, with the right name, role, homeland, story and colour. Check that you can still click, open a
   menu, or hit things while it shows. A player with no card shows nothing. Note whether the click type is right
   (`Use`); if not, report what click shows it.
5. **Frames and ornaments:** the Island Card (visit an island with a card) shows a navy frame with a mood band and a gold
   line, and a small ornament above the title. The Character Card shows the frame of its material. If the textures do
   not show, the colour edge should still show; report which.
6. **Welcome page:** the Our Discord button shows only while EssentialsPlus has an invite. With no link it is hidden. With
   a link, it posts the invite in chat.
7. **Market:** stays off (`none`) until Sam sets `essentialsplus`. Then one sale with a second account. Check a slow
   answer (the "slow to answer" message), and that a refused payment gives no item.
8. **`/mod kick`, `/mod tempban`, `/mod untempban`:** a moderator kicks a player, bans for 10m, then ends that ban. A
   moderator cannot end a permanent or operator ban. `all` is refused. A reason with quotes or `<>` is cleaned.
9. **Voice mute:** a muted player can't be heard on voice (two accounts). A new, longer mute is not ended by an older
   timer. After a server restart the voice mute is still on.
10. **Feature text:** "Island menu" says "almost every island command" (English and French).
11. `/egg` no longer offers the turkey egg.

## 6. Files

New: `cards/CharacterCard.java`, `cards/CardLook`-based art in `Common/UI/.../SkyIslands/Card*.png` and `CharFrame_*.png`,
`CharacterHud.ui`, `tools/card-art/MakeCardArt.java`, `market/` (EssentialsPlus adapter, `FakeEconomyProvider` in tests),
`moderation/ModBans.java`, `tools/pull-22-tests/MarketMoneyTest.java`, `tools/pull-22-tests/ModMuteTest.java`.
Changed (main): `Cards.java`, `CardScreen.java`, `CardHud.ui`, `IslandSettingsPage` (.java and .ui), `IslandMenuPage` (.java and .ui),
`IslandPartnerCommands`, `IslandSocialCommands`, `IslandProtectCommands`, `IslandTrustCommands`, `WelcomePage` (.java and .ui),
`ModCommand`, `VoiceMute`, `ChatFilter`, `SkyIslandsPlugin` (ModBans.install), `Currency`, `EssentialsPlusCurrency`,
`OrbisHorizonCurrency`, `MarketService`, `MarketShopPage`, `discord-features.json`, `whatsnew.json`, `fr-messages.txt`,
`fr-ui.txt`, `tools/pull-22-tests/README.md`.
