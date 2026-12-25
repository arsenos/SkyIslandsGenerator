# Pull #25: cards, titles, corner messages and lists (version 0.17.0)

Branch `pull-25`, on top of `pull-24`. Not merged. The whole plan: [VISUAL-UPGRADES.md](VISUAL-UPGRADES.md).

## Every item, before and after

| # | Item | Before | After |
|---|---|---|---|
| 1 | Island Card, big: 13 moods | A painted border per mood | Gold frame with rivets. A gear on top holds the mood's own sign (lantern, bat, leaf, eye, sun, moon, skull, lotus, drop, snowflake, crown, mug). Its color and pattern stay |
| 2 | Island Card, small, and the pictures in the mood picker | Small painted borders | A low gold plate with the same gear on its left |
| 3 | Character Card: 6 frames | Thin painted frames | Six metals with a gear and gems: gold, wood, stone, leaf green, crystal, cloud silver. The card is 16 taller |
| 4 | Chat line on the screen (off by default) | Blue text | The same line in light blue, on a gold plate with a teal gem |
| 5 | Big titles (Welcome, The Starter Lobby) | Hytale's plain title | A gold plate under three turning gears, for about 5 seconds |
| 6 | Vote, achievement, daily reward, first steps, stall sale, a visitor, bounty done | Lines in the chat that got lost | A message in the corner of the screen, each with its own picture (heart, cup, gift, check, coin, person, scroll) |
| 7 | Names above heads | White | Stall keepers gold, the boss light red, [AFK] players gray |
| 8 | Floating texts (lobby boards, places board, rent signs, reset sign) | White lines | Titles gold, lines cream, and lines that say what to click or type teal |
| 9 | Colors of our chat messages | About 17 colors, picked one by one | Five: gold = news, teal = it worked, light red = refused, lilac = tips, cream = plain lines |
| 10 | The menu buttons that answered in the chat | Long lists in the chat | One list page for all of them, with headings, crystals, pages and a gold button for the next step |

**The list page** is used by: Island info, Who visited, Block log, Where things are, Top islands (10, was 5), Sky Bounties, Hand in items, Bounty ranking (20 and yourself, was 10),
Achievements, My stats, First steps, Server rules, All commands. I added three more lists that also filled the chat: banned players, market stalls (all of them, was 20) and other players'
stats. Sky Bounties show a picture of each item and a bar with how many you carry. Typed commands open the same page. The server console still gets text.

## A bug fixed on the way

- A player who came back from [AFK] lost the color of their name. They get it back now.

## Two new switches in `social.json`

- `cornerMessages`: `false` puts the corner messages back in the chat.
- `clockworkTitles`: `false` brings back Hytale's own title.

## Different from the plan

- The plan said that Hytale's title takes a picture. The call does, but the game's own title has no place to show it. So the title is a layer of ours.
- The plan wanted signs like a diamond in the floating texts. The game's letters don't have them, so the "~" stays. Colors do work there, says Hytale's code.
- The two language chats and the island chat keep their colors, because those have a meaning.

## Texts

English and French for every new text. New on the Discord feature list: "Bounties you can see", "Messages in the corner", "Lists in their own page". What's new: three lines.
Testing Checklist: 12 new tests in "16. The Clockwork look".

## Tests

- Build: passes. All 13 plain-Java tests pass.
- The mod starts and stops cleanly on the test copy, and three lists were read from its console.
- The pages, title and plates were drawn with our preview program in English and French: no text is too long. Pictures: "Clockwork previews\Pull 25" on the desktop.
- **Not checked:** the real game. Above all: whether the corner messages show our pictures, whether the title sits well on the screen, the colors of the names, and scrolling a long list.
  The cards are still off in the game, as before.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
