# Pull #22, version 0.14.0: report

Branch `pull-22`, on top of `pull-21`. **Not merged.** No PR opened.

**Build:** `gradlew -q build --offline` passes with 0 errors on Sam's PC.
**Tests:** `tools/pull-22-tests`, all pass: CardsTest (41 checks), PicturesTest (49, new), DiscordTest (23), RandomizeTest,
ModTimeTest (13), MarketMoneyTest (27), ModMuteTest (46).
**In game: nothing has been tried yet.** The running server, its folder and its mods were not touched, and the mod was not
installed. No Hytale files are in Git. Everything below that says "works" means: it builds and passes its tests.

## 0. Finished on Dec 25, 2026 (the cut-off session's work, then the rest)

- **Checkpoint:** the uncommitted work of the cut-off session is committed (`5d15db6`). Its tests all pass.
- **Bug fixed:** a damaged feature-list state file stopped the Discord feature list at every start. It is now set aside and the links are asked for again (`a4bda84`). Test added to `DiscordTest`.
- **Tests:** `tools\pull-22-tests\run-all.bat` runs all 12 plain-Java tests (all pass). Build passes. The mod starts on a copy of the test server. Details: `TEST-RESULTS.md`.
- **In-game list:** `IN-GAME-TESTS.md`, with checkboxes. Only Sam can run it.
- **Merge helper:** `Merge-Pull.bat` lists the pulls, builds and tests the one you pick, merges its PR after you type MERGE, updates this folder, and offers the install. Tested on a copy with stand-ins for GitHub. Not merged for real.
- **Friend's notes:** in `.claude/skills/hytale-handy-finds-skillset/friend-from-zip/`, marked "from a friend, not checked". Nothing run.
- **Card preview picture:** `tools\pull-22-tests\CardPreview.java` makes the six-frame picture. Only two of the six cards have a real Crafthead avatar yet.
- **Notion:** the "Every feature" page now says Pull #22 is coded and waits for the in-game test.
- **Still open:** the GitHub CLI (`gh`) is not installed here, and the repo can't be read without a login, so the PR list was not checked. Whether a PR for pull 22 exists is unknown here. Card lines stay `soon` until the in-game test passes.

## 1. Last session, part A: pictures

**All pictures are off** until `"cardPictures": true` is in `social.json` (then restart the server).

| What | State |
|---|---|
| Avatar picture, fetched by itself on the first join | Works. Tried with the real service (Crafthead) for the 2 players saved on the test server: both came back as 128 x 128 pictures of about 13 and 23 KB, each with its own hair, clothes and face |
| Zoomed in: head and upper torso | Works |
| A saved picture is never lost | Works. Kept in `card-pictures/avatars/`. When the service is down, the card keeps the picture it has. Only a player who never had one gets a card without |
| "Update my picture" in the card menu | Works. Once every 5 minutes. The player is told when the picture is still the same (the service can take a day) |
| A picture reaches the game while the server runs | Built, **only a test in game can prove it** |
| Island Card picture: 5 views of the island, or the owner's own from Discord | Works up to the point above. The owner's own needs `discordPictureChannel` in `social.json`. Empty = nobody can load one |
| Staff remove a picture | `/mod cardpicture`, standing on the island. It's written to the server log |
| Blue chat line on screen | Built, off. `chatLineOnScreen`, `chatLineLeft` and `chatLineBottom` in `social.json`. It sits just under the chat box |

- **Only the player's Hytale id is sent** to Crafthead, nothing else.
- **Is it the real outfit?** The pictures look like two real, different characters, but the server doesn't save outfits, so
  there was nothing to compare with. Sam has to look (test 5).
- **What a picture costs players.** The Frames mod sends each picture to everyone online. We send it only to the player who
  is about to see it, the way PartyPro does. After each batch, that player's game puts its menu pictures together again;
  that is the part that could give a short hitch, and it **can't be measured without the game**. So: small pictures, 4 at a
  time, 3 seconds apart, each one once, and about 36 at most until the player logs in again.
- **Why not PartyPro's own pictures?** Its picture folder on the test server is empty, its pictures expire after 24 hours,
  it sends the player's name to another website, and our cards would break if PartyPro is removed.
- **No red cross:** a card is shown without the picture first. The picture comes in when the game has had time to get it.

## 2. Last session, part B: the 9 fixes

All 9 were real. None was skipped.

1. **Purchase:** ends in one way only. Either the buyer has the item, or the item and the money go back, once. The stall must
   still have the same owner and price, else the money goes back.
2. **`/mod untempban`:** the end of the ban must be the same as in EssentialsPlus's list (5 seconds apart at most). If an
   operator changed it, or the list can't be read, it's refused.
3. **Late answers** only redraw a menu that is still open. Otherwise the buyer is told in chat. (A late redraw of a closed
   menu could make the buttons of the next menu dead.)
4. **Voice mute:** the timer is set again when it comes a little early. A mute counts after leaving and coming back, because
   Hytale keeps its list by player id. Also fixed: a mute that ended while the server was off stayed on for good.
5. **Card pictures' paths:** the names set from Java were wrong, so no border would have shown. They are now named inside
   the `.ui` files, and Java only switches them on.
6. **`PlayerInteractEvent` is never fired by the server**, so the Character Card could never show. It now reads the message
   the game sends for each use or click, without changing it.
   **It is the Use key (F).** With empty hands the game has no right-click action, so a right-click likely sends nothing. A
   right-click with an item that has a right-click action should work too. The texts for players say F.
7. **A payment without an answer:** after 2 minutes the buyer may buy again, and the log says who and how much. The same for
   refunds, stall sales and payouts. Those are **not** paid again by themselves, or they could be paid twice.
8. **Kick and tempban** check again after a second. "Banned" is only said when it's true.
9. **Name box:** quotes are taken out, and a name over 24 characters says how long it is.

Found on the way: **the reason of `/mod kick` and `/mod tempban` was thrown away** by EssentialsPlus. Fixed.

## 3. Last session, part C: borders

- The 45 pictures of `pull-22-card-art` are in, at half size, fixed and not stretched: 420 x 220, 230 x 55 and 250 x 260.
- The ornament is gone from the card on screen (it's in the border) and stands beside the moods in the card menu.
- The longest texts fit, measured with the game's own font. Very wide texts, like all capitals, get a smaller size. The game
  may space lines a little differently.
- The colour edge only shows when a border picture is missing from the mod's file.
- The character card no longer has the line "Frame: Golden". The frame shows it, and the story needed the room.

## 4. Not done, and why

- **Tests in game:** see the list below. Until then both card lines stay `soon` in `discord-features.json`, and
  `whatsnew.json` says nothing about cards. **After the test: set both to `ok` and add the whatsnew lines.**
- **A second picture service** (hyvatar.io) isn't used: Crafthead worked.
- **Payouts and a crash:** if the server crashes in the second between taking money from "waiting earnings" and EssentialsPlus's
  answer, that payout can be lost or paid twice. It was like that before; the log line helps to find it.
- **The server's `rules.txt` and `rules-fr.txt`** still need the voice chat line. The mod doesn't change them.
- **Names with a space** can't be used in the `/mod` commands: they take one word.
- **Still open from earlier rounds:** balloon stations (the fare is Orbis's own setting), the turkey egg (removed), the
  stalagmite block names (no such block in the game).

## 5. Decisions made here (Sam can change them)

- Pictures from Discord only work from the server's own pictures channel. Before, an empty setting meant any channel.
- "Update my picture": once every 5 minutes. A failed first fetch is tried once more after 10 minutes, then at the next
  server start, or with the button.
- The small Island Card has no picture, only the border and the title.

## 6. In-game test list for all of Pull #22

Use a copy of the server, not the live one. **2** = needs two accounts.

**Cards, with pictures off (as installed)**
1. Make a character (card menu), pick a frame, save. **2:** the other account looks at you and presses **F**. The card shows
   top right for 10 seconds, with its frame, and no text runs over the border. Try a right-click too, with empty hands and with an
   item, and write down which one works.
2. While the card shows: you can still walk, click, hit and open menus. A player without a card shows nothing.
3. Make an Island Card and visit the island with another account (**2**). The big card shows top left for 30 seconds the first time
   (10 later), then the small one. Try 2 or 3 moods: border and ornament are right, also in the menu when you pick a mood.
4. Make the longest texts the menu accepts, in capitals too. They stay inside the border.

**Pictures: `"cardPictures": true` in `social.json`, restart**

5. Join. In the card menu, **your avatar's picture** shows after a few seconds. Is it really your outfit? Head and upper torso?
6. **2:** press F on a player: the card comes first, their picture a second or two later. **Is there a hitch at that moment?**
   A red cross anywhere? That's the most important thing to report.
7. "Update my picture": it answers. Press again at once: it asks you to wait.
8. Island Card: the picture is a view of the island. Then set `discordPictureChannel`, load your own from Discord, and remove it
   as a moderator with `/mod cardpicture`.

**Chat line: `"chatLineOnScreen": true` in `social.json`, restart**

9. The blue line is under the chat box and doesn't cover it. It changes with `/en`, `/fr`, `/all`, `/ic` and `/lang`, and it
   is still there after a trip to the survival world. Wrong place? Change `chatLineLeft` and `chatLineBottom`.

**Menus**

10. `/i` alone opens the menu. **Partners** and **Name and arrival** open their tabs. **2:** ask a neighbour, accept, End (press twice).
11. Island name: type `"My Island"` with the quotes: they're gone. Type a name over 24 characters: it says how long it is.
    Try `L'Auberge`. Remove the name. Try both arrival buttons.
12. The Randomize button of a creator section only changes that section.
13. The Welcome page has the Our Discord button only while EssentialsPlus has an invite.
14. `/egg` doesn't offer the turkey egg.

**Moderators (2)**

15. `/mod kick` with a reason in quotes: the player is gone, **the player sees the reason**, and you read "Kicked".
16. `/mod tempban <name> 10m "reason"`, then `/mod untempban`: both answer right.
17. Tempban a player as a moderator. An operator ends it and gives a longer one. `/mod untempban` as a moderator is refused.
18. `/mod mute <name> 1`: chat and voice stop. After a minute both work again. Mute for 2 minutes, let the player leave and come back: still
    muted. Mute for 1 minute, stop the server, wait 2 minutes, start: the voice works.

**Market (2), with `"currency": "essentialsplus"`**

19. Buy an item: money, item and the owner's payment are right. With a full inventory or not enough money: nothing is lost.
20. Press Buy and close the shop at once: the answer comes in chat, and the next menu's buttons work.
21. Change the price while the other player has the shop open, then let them buy: no sale at the old price.

## 0b. Testing Checklist (`/testlist`), added on Dec 25, 2026

- A menu in the game for the tests of 0.13.0 and 0.14.0, merged with IN-GAME-TESTS.md. Admins only (the admin permission).
- Tests in one data file: `src/main/resources/testing-checklist.json`. Later pulls add lines there.
- OK / X buttons. The ticks save to `testing-checklist.json` in the mod's data folder and stay after a restart.
- An X saves the test and the picked reasons, the item in hand, the block looked at, the position, the version and the last mod errors, in one file under `test-reports` in the data folder. Nothing from chat, nothing about other players.
- "Get it" gives the licence (only test that needs an item). "Take me there" runs the command.
- Not done: a keyboard key for the menu (Hytale's key files were not checked); the doc's own ticks were not copied (the checklist starts with nothing ticked); the block's name (only its position is read, the name is not confirmed in Hytale's files); the last mod errors depend on Hytale's logger passing messages to Java's logger, not confirmed.
- Tests: 13 of 13 pass with the new `ChecklistTest`. Not seen in the game.
