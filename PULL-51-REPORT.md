# Pull #51, version 0.37.0: our own chat in place of Hytale's (Dec 27, 2026)

Built from Sam's 7 chat rows and the 5 final drawings ("Pull 51 drawing 1 to 5"). Started in Claude Duet, finished in Claude Code.

## What players get
- **One chat only.** Ours stands at the bottom left from the moment you join. Hytale's chat box is hidden, also after a world change, a death or a reconnect. Its messages show in ours.
- **Enter writes.** It frees the mouse. Enter sends and closes, Send keeps it open, Esc closes. The right Alt key is gone.
- **Tabs** turn each chat on or off (FR or EN always stays on). Every message shows its chat. French players read GROUPE, ÎLE and MONDE, as drawn (until now the tab names were English for everybody).
- **The gold button** left of the text box picks where you talk.
- **Scrolling:** the mouse wheel and a bar on the right go back in the messages.
- **Size:** two small arrows, top edge for height and right edge for width, five sizes each, kept for each player, centred on the gold line at all 25 sizes.
- **Auto-hide:** 10 seconds after a message the chat turns 75% see-through, never gone. On for everyone, can be switched off.
- **The gear** opens Chat settings. Under the mouse it grows, glows, turns and says its name. A note points at it the first time.
- **Chat settings:** Chats I read, I talk in, Text size, Dark background, Auto-hide, Sound for a new Psst!, Normal settings. Also opened from My settings.

## For admins
- `/iadmin chat ours|hytale|normal|status`: our chat (the start), our messages with Hytale's box to write in, or Hytale's normal chat. The key left of Enter (\) frees the mouse in the last two.

## Checked
- The build and all automatic tests pass.
- Menu pictures drawn by the preview tool, English and French.

## Not checked
- Nothing was tried in the game or on the test copy yet. In particular: what Enter opens while Hytale's chat is hidden, the gear turning, the mouse wheel, and the see-through copy.
- `/testlist` has 11 new tests (chat-51-*); the old ones that no longer fit were changed or removed.
