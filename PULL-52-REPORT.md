# Pull #52, version 0.37.1: the missing commands are back (Dec 27, 2026)

Two reports from Sam in the game, Dec 27.

## Repaired
- **17 commands were missing since Pull #49** (live since 0.36.0): /i, /island, /iadmin, /market, /lang, /title, /stats, /ic, /chat, /en, /fr, /all, /chatbox, /report, /bug, /reports, /mod. Every menu button that uses one said "Command not found!", like Replay the arrival. Cause: the mod changed the permission of words the game had already locked, and the whole command was thrown away.
- **Hytale's chat box gets no messages while our chat is on.** Before, it showed the same lines as ours.

## Not solved
- **Enter still opens Hytale's box.** It is the game's own key and no server can take it away. Sam decides what Enter should look like.

## Checked
- Build and all 26 automatic tests. A new test registers every command the way the server does; before the repair it failed on the same 17.
- Test copy: started with 0 "Could not register", and /i, /island, /market and /iadmin answered in the console.
- Not tried in the game yet: the menu buttons and the empty chat box.
