# In-game tests: Pull #22, version 0.14.0

Tick the boxes as you go. Use a **copy** of the server, not the live one.
**(2)** = needs a second account. Write down anything strange, with the time.

**Quicker in game:** type `/testlist` (admins only). It shows these same tests with OK, X, "Get it" and "Take me there" buttons. An X saves a report file for Claude (see CLAUDE.md, "Testing Checklist").

## What I already checked here (no game)

- The mod builds, and all 12 test programs pass. Details: `TEST-RESULTS.md`.
- The mod starts on a copy of the test server and says it is running.
- I found and fixed one bug: the feature list on Discord never updated. Its state file was zeros, left by the cut-off.
  Now the file is moved to `discord-features-link.json.damaged`, and you paste the two links again.

## Before you start

- [ ] Use a copy of the server. Keep the live one closed or untouched.
- [ ] Start the copy with the 0.14.0 jar in its `mods` folder. Check the log says `SkyIslandsGenerator 0.14.0 (Pull #22) is running`.
- [ ] **Pictures stay off** for the first round: `"cardPictures": false` in `social.json`.

## 1. Character cards (pictures off)

- [ ] Make a character in the card menu. Pick a frame and save.
- [ ] **(2)** The other account looks at you and presses **F**. Your card shows at the top right for 10 seconds, with its frame.
- [ ] No text runs over the border, even with the longest texts.
- [ ] Try a **right-click** too, with empty hands and with an item. Write down which one shows the card. (Empty hands: probably only F works.)
- [ ] While the card shows, you can still walk, click, hit things and open menus.
- [ ] A player with no card shows nothing.
- [ ] Try the longest text the menu takes, also in capitals. It stays inside the border.
- [ ] Try 2 or 3 frames and 2 or 3 moods. The border and the ornament are right, and also in the menu.

## 2. Island cards

- [ ] Make an Island Card. **(2)** Visit the island with the other account.
- [ ] The big card shows at the top left for 30 seconds the first time, and for 10 seconds after that. Then the small one.
- [ ] Border and title are right.

## 3. Pictures (turn on with `"cardPictures": true` in `social.json`, then restart)

- [ ] Join. After a few seconds your avatar's picture shows in your card menu.
- [ ] **Is it really your outfit?** Head and upper body. (The test accounts in my check were two real skins.)
- [ ] **(2)** Press F on a player. The card comes first, the picture a second or two later.
- [ ] **Is there a hitch at that moment? Any red cross?** This is the most important thing to report.
- [ ] "Update my picture" answers. Press it again at once: it asks you to wait.
- [ ] Island Card picture: a view of the island. Then set `discordPictureChannel`, load your own picture from Discord, and remove it with `/mod cardpicture`.

## 4. Chat line (turn on with `"chatLineOnScreen": true`, then restart)

- [ ] The blue line is under the chat box and doesn't cover it.
- [ ] It changes with `/en`, `/fr`, `/all`, `/ic` and `/lang`.
- [ ] It is still there after a trip to the survival world.
- [ ] Wrong place? Change `chatLineLeft` and `chatLineBottom` in `social.json`.

## 5. Menus and names

- [ ] `/i` alone opens the menu.
- [ ] **Partners** and **Name and arrival** open their tabs.
- [ ] **(2)** Ask a neighbour to be a partner: accept, then End (press twice).
- [ ] Island name `"My Island"` with the quotes: the quotes disappear.
- [ ] A name over 24 characters says how long it is.
- [ ] Try `L'Auberge`. Remove the name. Try both arrival buttons.
- [ ] The Randomize button of one creator section changes only that section.
- [ ] The Welcome page shows **Our Discord** only while EssentialsPlus has an invite.
- [ ] `/egg` does not offer the turkey egg.

## 6. Moderators (two accounts: one moderator, one player)

- [ ] `/mod kick <name> "reason"`: the player is gone, **the player sees the reason**, and you read "Kicked".
- [ ] `/mod tempban <name> 10m "reason"`, then `/mod untempban`: both answer right.
- [ ] A moderator tempbans a player. An operator ends it and gives a longer one. `/mod untempban` as a moderator is refused.
- [ ] `/mod mute <name> 1`: chat and voice stop. After a minute both work again.
- [ ] Mute for 2 minutes, let the player leave and come back: still muted.
- [ ] Mute for 1 minute, stop the server, wait 2 minutes, start it: the voice works.

## 7. Market (two accounts, with `"currency": "essentialsplus"`)

- [ ] Buy an item: the money, the item and the owner's payment are all right.
- [ ] With a full inventory, or not enough money: nothing is lost.
- [ ] Press Buy and close the shop at once: the answer comes in chat, and the next menu's buttons still work.
- [ ] The owner changes the price while the buyer has the shop open. Buying then does **not** sell at the old price.

## 8. Discord (real Discord, the English and French channels)

- [ ] Paste the English link in `discord-features-link.json` as `webhook_en`, and the French one as `webhook_fr`. Restart.
- [ ] The feature list appears in both channels: English in English, French in French. Never both in one channel.
- [ ] After a second restart, nothing is posted again.
- [ ] The "what's new" post appears once in each language.

## 9. Things that may have changed in Hytale's files

- [ ] Balloon stations: the fare is set by Orbis, not by us. Check it works.
- [ ] Block names: no `Plant_Mushroom_Red`-style fallbacks in the game where a block should be.

## When you are done

- [ ] Tell me which boxes failed, with the time and the log lines.
- [ ] If all of section 1 to 7 pass, I can set the card lines to `ok` in `discord-features.json` and add the `whatsnew` lines.
