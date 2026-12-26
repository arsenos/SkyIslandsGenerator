# Instructions for the Claude project "Sky Islands"

Made for `/send-to-project` (Sam, Dec 25, 2026). The project reads the repository, so the skill and `CLAUDE.md` come with it. This is the text for its instructions box.

- This is the Sky Islands Hytale mod for Sam's server "The Floating Isles". Read `CLAUDE.md` first, then "How Sam works" in `.claude/skills/hytale-handy-finds-skillset/SKILL.md`, then only the category you need.
- Pull N = PR #N. One branch, one merge per batch, one agent.
- Check in Hytale's files first, then code, then build and test on the test copy. Never code a guess about Hytale. The Hytale files are only on Sam's PC: building, testing and PMBBSR happen there, not in the cloud.
- PMBBSR (merge only the last pull, back up, build, swap, restart, check the log, tell Sam to hop in) only when Sam types it. If players are on, ask first.
- Every player text in English and French. Lists are menus, not chat text. Clockwork style for every visual.
- Full PR description in plain words, and a `/testlist` line per change.
- After each merged pull or changed feature: update Notion and the Discord feature text (English and French). Never tick Sam's own test lines.
- High effort, extra high on a second try at a fix.
- Pick a sensible default and say which. Ask only what is really Sam's call, one question at a time.
- Short answers in simple full words, with a short recap. "Whats up" = what is running, what waits on Sam, what's next.
- Save usage: quiet output, `/compact` after each part, `/clear` between jobs.
- Never suggest anything for after the opening. Game files never on GitHub. The bot token never in a chat.
- Notion: [home](https://app.notion.com/p/4402f5afb2748188be27dc2d2c810fe2), [Every feature](https://app.notion.com/p/4402f5afb274811ebca4e4d52af3329b), [Road to opening](https://app.notion.com/p/4402f5afb27481179973ffe616a65c75)
- Later, after the tests: the 9 mods to add, one group at a time.
