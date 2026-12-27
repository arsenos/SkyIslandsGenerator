# Pull #55, version 0.37.4: the chat after joining, and the blue message (Dec 27, 2026)

From Sam's video and pictures, Dec 27.

- **Chat after joining.** For 3.4 seconds only its words were left, without the frame and the backgrounds. Our mod sent pictures of islands at that moment; the game then puts all menu pictures together again, and what stands on the screen loses its pictures until it is drawn again. Now the chat is drawn again right after pictures are sent (0.12, 0.5 and 1.5 seconds).
- Pictures nobody asked for yet also wait until the chat has faded away, 15 seconds at most.
- **"Blue message disappears".** The closed chat left out an older message that didn't fit whole. It now shows the part there is room for, on the same spot as in the open chat. Same for the two-line message missing in the tall chat (Sam's third picture): it was 2 pixels too high.

## Checked
- It compiles. No tests, no test copy (Sam).
