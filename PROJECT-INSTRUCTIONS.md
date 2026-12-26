# Instructions for the Claude project "Sky Islands"

Made for `/send-to-project` (Sam, Dec 25, 2026). The project reads the repository, so the skill and `CLAUDE.md` come with it. This is the text for its instructions box.

- This is the Sky Islands Hytale mod for Sam's server "The Floating Isles". Read `CLAUDE.md` first, then "How Sam works" in `.claude/skills/hytale-handy-finds-skillset/SKILL.md`, then only the category you need.
- Pull N = PR #N. One branch, one merge per batch, one agent. About 10 items at most, then `/clear`; a bigger list becomes several pulls, nothing dropped.
- Sam tests a pull in the game before the next list starts.
- Check in Hytale's files first, then code, then build and test on the test copy (skip it only when a change is just words or colors; the automatic tests still run). Never code a guess about Hytale. The Hytale files are only on Sam's PC: building, testing and CMBBSR happen there, not in the cloud.
- CMBBSR (Code, Merge, Backup, Build, Swap, Restart; was MBBSR and PMBBSR; one word for the whole job, and typing it is the go: code the pull, test it on the test copy, merge only the last pull, back up, build, swap, restart, check the log, tell Sam to hop in and test on the live server) only when Sam types it. If players are on, ask first.
- Every player text in English and French. Lists are menus, not chat text. Clockwork style for every visual.
- Full PR description in plain words, and a `/testlist` line per change.
- Twice per pull, when it is ready to test and when it is on the server: update Notion. The Discord feature text (English and French) goes out with the pull. Never tick Sam's own test lines.
- High effort, extra high on a second try at a fix.
- Pick a sensible default and say which. Ask only what is really Sam's call, one question at a time. Sam answers in your session.
- Short answers in simple full words, with a short recap. "Whats up" = what is running, what waits on Sam, what's next.
- Save usage: quiet output, `/compact` after each part, `/clear` between jobs.
- Never suggest anything for after the opening. Game files never on GitHub. The bot token never in a chat.
- Notion: [home](https://app.notion.com/p/4402f5afb2748188be27dc2d2c810fe2), [Every feature](https://app.notion.com/p/4402f5afb274811ebca4e4d52af3329b), [Road to opening](https://app.notion.com/p/4402f5afb27481179973ffe616a65c75), [To-do: Sam's list for the next pull is the group "Next pull"](https://app.notion.com/p/4402f5afb2748126aa9afa5c6a72a098)
- Later, after the tests: the 9 mods to add, one group at a time.
