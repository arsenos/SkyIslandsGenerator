# Pull #54, version 0.37.3: the messages stay in place when the chat opens (Dec 27, 2026)

Sam, Dec 27: "the chat log moves a bit make it stay the same".

- Closed, the messages stood from the top down; open, the list is scrolled to its end, so they jumped about 20 pixels down. The closed chat now keeps its last message at the very bottom too.
- When only a few messages are there, both start at the top, as before.
- While it's open, the start of an older message can still peek in at the top.

## Checked
- It compiles. No tests, no test copy (Sam). Enter opens our chat once Toggle Chat is unbound: seen by Sam in the game with Pull #53.

## The fade (Sam, Dec 27)
- The chat now waits 6 seconds after a message (it was 10), then fades for 6 seconds (it was 5), still 2% at a time.
