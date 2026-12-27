# Pull #52, version 0.37.1: the missing commands are back (Dec 27, 2026)

Two reports from Sam in the game, Dec 27.

## Repaired
- **17 commands were missing since Pull #49** (live since 0.36.0): /i, /island, /iadmin, /market, /lang, /title, /stats, /ic, /chat, /en, /fr, /all, /chatbox, /report, /bug, /reports, /mod. Every menu button that uses one said "Command not found!", like Replay the arrival. Cause: the mod changed the permission of words the game had already locked, and the whole command was thrown away.
- **Hytale's chat box gets no messages while our chat is on.** Before, it showed the same lines as ours.

## Our chat has its own key: T
- **T opens our own chat window** for every player, with nothing to set up: no dark Hytale box behind it, the mouse free, the tabs, the gear and the arrows clickable, ready to type. The key left of Enter (\) still does the same. It was on Enter, but there Hytale's box always opened in its place.
- Every text says T now: the line in the chat, the key hints at the bottom right, All commands, Discord, What's new and the Testing Checklist, in English and French.

## Writing in the old chat by mistake
- A line sent in Hytale's box is stopped: nobody gets it. The page **Open the chat with Enter** opens, every time (Sam), and a line says it was the wrong chat. Back or "I'll keep T" shows our chat with their words in it; the words also wait for the next T when the page was left with Esc.
- The page shows three steps to put our chat on Enter: Esc, Settings, Controls; take Enter off Toggle Chat; give Enter to "Sky Islands: write in the chat". It is also behind the key **Enter key** in Chat settings.
- Commands typed in Hytale's box (/i, /tp...) work as before.

## What a server can't do
- **Enter still opens Hytale's box, with its dark background.** Key and background are part of each player's own game; a server can't take them away or change them. A server can't stop the typing either, only the line once it is sent. The box holds no messages now.

## Checked
- Build and all 26 automatic tests. A new test registers every command the way the server does; before the repair it failed on the same 17.
- Test copy: an earlier build of this pull started with 0 "Could not register", and /i, /island, /market and /iadmin answered in the console. The final build (T key, guide, stopped lines) passed the build and all 26 tests; its start on the test copy was not checked (Sam: save usage).
- Not tried in the game yet: the T key (that nothing in the game uses it, and that no t lands in the text box), the line stopped in the old box, Enter after the three steps, and the menu buttons.
